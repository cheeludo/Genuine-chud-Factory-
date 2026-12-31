package net.gallerytheater.client.theater;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Gets the Windows build of ffmpeg: downloads the zip and takes ffmpeg.exe out of it. */
public final class FfmpegDownload {
    /** The current Windows build from the FFmpeg-Builds project (linked from ffmpeg.org's download page). */
    public static final String URL = "https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/ffmpeg-master-latest-win64-gpl.zip";

    private FfmpegDownload() {
    }

    /** Downloads the zip at {@code url} and puts its ffmpeg.exe into {@code dir}; returns where it is. */
    public static Path fetch(String url, Path dir, Consumer<String> status) throws Exception {
        Files.createDirectories(dir);
        Path zip = dir.resolve("ffmpeg-download.zip");
        try {
            download(url, zip, status);
            status.accept("Unpacking…");
            return unpack(zip, dir);
        } finally {
            try {
                Files.deleteIfExists(zip);
            } catch (Exception ignored) {
            }
        }
    }

    static void download(String url, Path to, Consumer<String> status) throws Exception {
        HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).connectTimeout(Duration.ofSeconds(20)).build();
        HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        if (r.statusCode() != 200) {
            r.body().close();
            throw new IOException("the download site answered " + r.statusCode());
        }
        long total = r.headers().firstValueAsLong("content-length").orElse(-1);
        try (InputStream in = r.body(); var out = Files.newOutputStream(to)) {
            byte[] buf = new byte[1 << 16];
            long got = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                got += n;
                status.accept(total > 0 ? "Downloading… " + (got * 100 / total) + "%" : "Downloading… " + (got >> 20) + " MB");
            }
            if (total > 0 && got != total) throw new IOException("the download stopped early (" + got + " of " + total + " bytes)");
        }
    }

    /** Takes ffmpeg.exe (in the zip's bin folder) out of the zip into {@code dir}. It must look like a Windows program. */
    public static Path unpack(Path zip, Path dir) throws IOException {
        Path part = dir.resolve("ffmpeg.exe.part"), exe = dir.resolve("ffmpeg.exe");
        try (ZipInputStream zin = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                String name = e.getName().replace('\\', '/');
                if (e.isDirectory() || !(name.endsWith("/bin/ffmpeg.exe") || name.equals("ffmpeg.exe") || name.equals("bin/ffmpeg.exe"))) continue;
                Files.copy(zin, part, StandardCopyOption.REPLACE_EXISTING);
                byte[] head = new byte[2];
                try (InputStream in = Files.newInputStream(part)) {
                    if (in.readNBytes(head, 0, 2) != 2 || head[0] != 'M' || head[1] != 'Z') {
                        Files.deleteIfExists(part);
                        throw new IOException("the ffmpeg.exe in the download isn't a Windows program");
                    }
                }
                Files.move(part, exe, StandardCopyOption.REPLACE_EXISTING);
                return exe;
            }
        }
        throw new IOException("no ffmpeg.exe in the download");
    }
}
