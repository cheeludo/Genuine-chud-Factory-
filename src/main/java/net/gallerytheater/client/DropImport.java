package net.gallerytheater.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import net.gallerytheater.client.gallery.Images;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Drag pictures and videos from your file manager onto the game window: pictures are copied into your gallery folder,
 * videos into your videos folder (or the folder of the TV whose controls are open); a dropped folder becomes an album.
 * Works in the gallery, the theater / TV controls, the settings, on the pause menu, or just while playing; other game
 * screens (resource packs, worlds) keep their own drop.
 */
@Environment(EnvType.CLIENT)
public final class DropImport {
    /** For the screens: "Adding 12 of 40…", then "Added 40 pictures" (and when). */
    public static volatile String status = "";
    public static volatile long statusAt;
    public static volatile boolean busy;
    /** Tests: the last finished import. */
    public static volatile Importer.Result last;

    private DropImport() {
    }

    /** A drop the game itself would ignore (no screen open, or the pause menu): the mod takes it. True if it did. */
    public static boolean takeDrop(List<String> names) {
        Minecraft mc = Minecraft.getInstance();
        Screen s = mc.gui.screen();
        if (mc.level == null || (s != null && !(s instanceof PauseScreen))) return false;
        importFiles(paths(names));
        return true;
    }

    public static List<Path> paths(List<String> names) {
        List<Path> paths = new ArrayList<>();
        for (String n : names) {
            try {
                paths.add(Path.of(n));
            } catch (Exception ignored) {
            }
        }
        return paths;
    }

    /** Shows a message on the mod's screens for a few seconds. */
    public static void say(String message) {
        status = message;
        statusAt = System.currentTimeMillis();
    }

    /** Copies the dropped files in the background: pictures to the gallery, videos to the videos folder. */
    public static void importFiles(List<Path> paths) {
        importFiles(paths, Folders.videos(), null);
    }

    /**
     * Copies the dropped files in the background: pictures to the gallery, videos to {@code videoFolder}.
     *
     * @param after told the result on the game's thread when it's done (may be null)
     */
    public static void importFiles(List<Path> paths, Path videoFolder, Consumer<Importer.Result> after) {
        if (paths.isEmpty()) return;
        busy = true;
        say("Adding " + paths.size() + (paths.size() == 1 ? " file…" : " files…"));
        Thread t = new Thread(() -> {
            Importer.Result r = Importer.copy(paths, Folders.gallery(), videoFolder, m -> status = m);
            for (String err : r.errors()) GalleryTheater.LOGGER.warn("[gallerytheater] could not copy {}", err);
            Images.relist(Folders.gallery());
            StringBuilder sb = new StringBuilder();
            if (r.pictures() > 0) sb.append("Added ").append(r.pictures()).append(r.pictures() == 1 ? " picture" : " pictures");
            if (r.videos() > 0) sb.append(sb.isEmpty() ? "Added " : " and ").append(r.videos()).append(r.videos() == 1 ? " video" : " videos");
            if (sb.isEmpty()) sb.append("Nothing added: drop pictures (jpg, png, webp, heic…) or videos (mp4, mkv, mov…)");
            if (r.failed() > 0) sb.append(" · ").append(r.failed()).append(" couldn't be copied");
            say(sb.toString());
            last = r;
            busy = false;
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                Screen s = mc.gui.screen();
                if (mc.player != null && (s == null || s instanceof PauseScreen)) mc.player.sendSystemMessage(Component.literal("🖼 " + status).withColor(0xFFB8E0FF));
                if (after != null) after.accept(r);
            });
        }, "gallerytheater-import");
        t.setDaemon(true);
        t.start();
    }
}
