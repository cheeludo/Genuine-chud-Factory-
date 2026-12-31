package net.gallerytheater.client.theater;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import net.gallerytheater.client.Config;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * ffmpeg: the free video tool that reads every kind of video (and the odd picture) for the mod. It runs as its own
 * little program next to the game: config/gallerytheater/ffmpeg.exe, or one on your PATH.
 */
@Environment(EnvType.CLIENT)
public final class Ffmpeg {
    private static volatile Path found;
    private static volatile long foundAt;
    /** Download progress for the settings screen: "" when idle. */
    public static volatile String downloadStatus = "";

    private Ffmpeg() {
    }

    public static boolean windows() {
        Boolean t = windowsForTest;
        return t != null ? t : System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** Tests: act as if this were (or weren't) Windows, where "Get video player" downloads ffmpeg.exe. */
    public static volatile Boolean windowsForTest;

    private static String exe() {
        return windows() ? "ffmpeg.exe" : "ffmpeg";
    }

    public static Path bundled() {
        return Config.dataDir().resolve(exe());
    }

    /** Tests: act as if there were no ffmpeg. */
    public static volatile boolean hiddenForTest;

    /** The ffmpeg to use, or null if there's none. */
    public static Path find() {
        if (hiddenForTest) return null;
        long now = System.currentTimeMillis();
        if (now - foundAt < 10_000) return found;
        Path p = null;
        String cfg = Config.get().ffmpegPath;
        if (!cfg.isBlank() && Files.isRegularFile(Path.of(cfg))) p = Path.of(cfg);
        if (p == null && Files.isRegularFile(bundled())) p = bundled();
        if (p == null) {
            String path = System.getenv("PATH");
            if (path != null) for (String dir : path.split(java.io.File.pathSeparator)) {
                try {
                    Path c = Path.of(dir.replace("\"", "")).resolve(exe());
                    if (Files.isRegularFile(c)) {
                        p = c;
                        break;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        found = p;
        foundAt = now;
        return p;
    }

    public static void forget() {
        foundAt = 0;
    }

    /** Starts ffmpeg with these arguments; its messages go nowhere (they'd fill the pipe). */
    public static Process start(List<String> args) throws java.io.IOException {
        Path f = find();
        if (f == null) throw new java.io.IOException("ffmpeg not found");
        List<String> cmd = new ArrayList<>();
        cmd.add(f.toString());
        cmd.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).redirectInput(ProcessBuilder.Redirect.PIPE);
        int slow = slowStartForTest;
        if (slow > 0) {
            try {
                Thread.sleep(slow);
            } catch (InterruptedException ignored) {
            }
        }
        Process p = pb.start();
        try {
            p.getOutputStream().close(); // (no keyboard for it)
        } catch (Exception ignored) {
        }
        LIVE.add(p);
        return p;
    }

    /** Tests: every start takes this many milliseconds longer (a slow computer). */
    public static volatile int slowStartForTest;

    /** Every ffmpeg the mod started that may still run (tests: none may be left behind). */
    public static final java.util.Set<Process> LIVE = ConcurrentHashMap.newKeySet();

    public static int running() {
        LIVE.removeIf(p -> !p.isAlive());
        return LIVE.size();
    }

    public static void killAll() {
        for (Process p : LIVE) p.destroyForcibly();
        LIVE.clear();
    }

    // ---------------------------------------------------------------- what's in a video

    private static final Map<String, MediaInfo> INFO = new ConcurrentHashMap<>();

    /** What's in a video (cached; asks ffmpeg the first time, so not on the render thread when it can be helped). */
    public static MediaInfo probe(Path file) {
        String key;
        try {
            key = file.toAbsolutePath() + "|" + Files.size(file) + "|" + Files.getLastModifiedTime(file).toMillis();
        } catch (Exception e) {
            return MediaInfo.NONE;
        }
        MediaInfo i = INFO.get(key);
        if (i != null) return i;
        Path f = find();
        if (f == null) return MediaInfo.NONE;
        try {
            Process p = new ProcessBuilder(f.toString(), "-hide_banner", "-nostdin", "-i", file.toString()).redirectErrorStream(true).start();
            LIVE.add(p);
            byte[] out;
            try (InputStream in = p.getInputStream()) {
                out = in.readNBytes(1 << 20);
            }
            if (!p.waitFor(15, TimeUnit.SECONDS)) p.destroyForcibly();
            i = MediaInfo.parse(new String(out, StandardCharsets.UTF_8));
        } catch (Exception e) {
            GalleryTheater.LOGGER.warn("[gallerytheater] could not read {}: {}", file.getFileName(), e.toString());
            i = MediaInfo.NONE;
        }
        INFO.put(key, i);
        return i;
    }

    // ---------------------------------------------------------------- getting it (Windows)

    /** Downloads ffmpeg into config/gallerytheater (Windows). Runs on its own thread; watch {@link #downloadStatus}. */
    public static void download() {
        if (!downloadStatus.isEmpty() && !downloadStatus.startsWith("Failed") && !downloadStatus.startsWith("Done")) return;
        downloadStatus = "Starting…";
        Thread t = new Thread(() -> {
            try {
                FfmpegDownload.fetch(FfmpegDownload.URL, Config.dataDir(), m -> downloadStatus = m);
                forget();
                downloadStatus = "Done: videos are ready to play";
            } catch (Exception e) {
                downloadStatus = "Failed: " + e.getMessage();
                GalleryTheater.LOGGER.warn("[gallerytheater] ffmpeg download failed: {}", e.toString());
            }
        }, "gallerytheater-get-ffmpeg");
        t.setDaemon(true);
        t.start();
    }
}
