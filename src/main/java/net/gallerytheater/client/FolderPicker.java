package net.gallerytheater.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.system.MemoryUtil;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The system's "choose a folder" window. Asked through the game's own window library; if that can't show one on
 * Windows, through Windows' own folder window instead. (A folder can also be dragged onto the mod's screens, or typed.)
 */
@Environment(EnvType.CLIENT)
public final class FolderPicker {
    private static SDL_DialogFileCallback live;
    private static long liveSince;
    /** Why no window could be shown the last time ("" if one was). */
    public static volatile String problem = "";
    /** Tests: how many answers came back from the window library. */
    public static volatile int answers;

    private FolderPicker() {
    }

    /**
     * Opens the folder window; {@code answer} gets the chosen folder on the game's thread, or null if you cancelled or
     * no window could be shown (then {@link #problem} says so).
     */
    public static void pick(Minecraft mc, String title, Path start, Consumer<Path> answer) {
        problem = "";
        if (live != null && System.currentTimeMillis() - liveSince < 60_000) {
            problem = "A folder window is already open";
            return;
        }
        String from = start != null && Files.isDirectory(start) ? start.toString() : System.getProperty("user.home", "");
        try {
            SDL_DialogFileCallback cb = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
                // (may come on another thread)
                String picked = null;
                boolean failed = false;
                try {
                    if (filelist == 0L) failed = true; // an error (no way to show a window here)
                    else {
                        long first = MemoryUtil.memGetAddress(filelist);
                        if (first != 0L) picked = MemoryUtil.memUTF8(first); // (none: cancelled)
                    }
                } catch (Throwable t) {
                    failed = true;
                }
                final String p = picked;
                final boolean f = failed;
                answers++;
                mc.execute(() -> {
                    release();
                    if (f) fallback(mc, title, from, answer);
                    else answer.accept(toPath(p));
                });
            });
            live = cb; // (one that never answered is left alone: freeing it could crash the game if it answers later)
            liveSince = System.currentTimeMillis();
            SDLDialog.SDL_ShowOpenFolderDialog(cb, 0L, mc.getWindow().handle(), from, false);
        } catch (Throwable t) {
            GalleryTheater.LOGGER.warn("[gallerytheater] the folder window can't be shown: {}", t.toString());
            fallback(mc, title, from, answer);
        }
    }

    private static void release() {
        SDL_DialogFileCallback old = live;
        live = null;
        if (old != null) {
            try {
                old.free();
            } catch (Throwable ignored) {
            }
        }
    }

    private static Path toPath(String s) {
        try {
            return s == null || s.isBlank() ? null : Path.of(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static void fallback(Minecraft mc, String title, String from, Consumer<Path> answer) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            problem = "No folder window here: type the folder's path, or drag the folder onto this window";
            answer.accept(null);
            return;
        }
        Thread t = new Thread(() -> {
            String picked = null;
            try {
                Process p = new ProcessBuilder(WindowsFolderWindow.command(title, from)).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                p.getOutputStream().close();
                byte[] out = p.getInputStream().readAllBytes();
                if (!p.waitFor(10, TimeUnit.MINUTES)) p.destroyForcibly();
                picked = new String(out, StandardCharsets.UTF_8).trim();
            } catch (Exception e) {
                problem = "No folder window here: type the folder's path, or drag the folder onto this window";
            }
            final String ps = picked;
            mc.execute(() -> answer.accept(toPath(ps)));
        }, "gallerytheater-pick-folder");
        t.setDaemon(true);
        t.start();
    }
}
