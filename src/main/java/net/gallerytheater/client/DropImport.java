package net.gallerytheater.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import net.gallerytheater.client.gallery.GalleryScreen;
import net.gallerytheater.client.gallery.Images;
import net.gallerytheater.client.theater.ControlsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWDropCallback;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Drag pictures and videos from Explorer onto the game window: pictures are copied into your gallery folder, videos
 * into your videos folder (folders too: everything in them). Works in the gallery, the theater controls, or just
 * while playing; other game screens (resource packs, worlds) keep their own drop.
 */
@Environment(EnvType.CLIENT)
public final class DropImport {
    private static GLFWDropCallback previous;
    private static boolean installed;
    /** For the screens: "Adding 12 of 40…", then "Added 40 pictures" (and when). */
    public static volatile String status = "";
    public static volatile long statusAt;
    public static volatile boolean busy;
    /** Tests: the last finished import. */
    public static volatile Importer.Result last;

    private DropImport() {
    }

    /** Hooks the window's drop (once the window exists), keeping the game's own drop for its other screens. */
    public static void install(Minecraft mc) {
        if (installed) return;
        installed = true;
        long window = mc.getWindow().handle();
        GLFWDropCallback mine = GLFWDropCallback.create((win, count, names) -> {
            List<Path> paths = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                try {
                    paths.add(Path.of(GLFWDropCallback.getName(names, i)));
                } catch (Exception ignored) {
                }
            }
            var screen = mc.gui.screen();
            if (screen == null || screen instanceof GalleryScreen || screen instanceof ControlsScreen || screen instanceof SettingsScreen) {
                importFiles(paths);
            } else if (previous != null) {
                previous.invoke(win, count, names);
            }
        });
        GLFWDropCallback old = GLFW.glfwSetDropCallback(window, mine);
        previous = old;
        GalleryTheater.LOGGER.info("[gallerytheater] drag and drop ready (game's own drop kept: {})", old != null);
    }

    public static boolean installed() {
        return installed;
    }

    /** Copies the dropped files in the background. */
    public static void importFiles(List<Path> paths) {
        if (paths.isEmpty()) return;
        busy = true;
        status = "Adding " + paths.size() + (paths.size() == 1 ? " file…" : " files…");
        statusAt = System.currentTimeMillis();
        Thread t = new Thread(() -> {
            Importer.Result r = Importer.copy(paths, Folders.gallery(), Folders.videos(), m -> status = m);
            last = r;
            for (String err : r.errors()) GalleryTheater.LOGGER.warn("[gallerytheater] could not copy {}", err);
            busy = false;
            Images.relist(Folders.gallery());
            StringBuilder sb = new StringBuilder();
            if (r.pictures() > 0) sb.append("Added ").append(r.pictures()).append(r.pictures() == 1 ? " picture" : " pictures");
            if (r.videos() > 0) sb.append(sb.isEmpty() ? "Added " : " and ").append(r.videos()).append(r.videos() == 1 ? " video" : " videos");
            if (sb.isEmpty()) sb.append("Nothing added: drop pictures (jpg, png, webp, heic…) or videos (mp4, mkv, mov…)");
            if (r.failed() > 0) sb.append(" · ").append(r.failed()).append(" couldn't be copied");
            status = sb.toString();
            statusAt = System.currentTimeMillis();
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.player != null && mc.gui.screen() == null) mc.player.sendSystemMessage(Component.literal("🖼 " + status).withColor(0xFFB8E0FF));
            });
        }, "gallerytheater-import");
        t.setDaemon(true);
        t.start();
    }
}
