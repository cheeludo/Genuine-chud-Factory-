package net.gallerytheater.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.client.gallery.Images;
import net.gallerytheater.client.theater.Ffmpeg;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;

/** Settings: the gallery and videos folders, video and picture quality, and the video player (ffmpeg). */
@Environment(EnvType.CLIENT)
public class SettingsScreen extends Screen {
    private static final int W = 420, PH = 222;
    private final Screen back;
    private EditBox galleryBox, videoBox;
    private int left, top, ffmpegY;
    private final String galleryBefore, videoBefore;

    public SettingsScreen(Screen back) {
        super(Component.literal("Gallery & Theater settings"));
        this.back = back;
        galleryBefore = Folders.gallery().toString();
        videoBefore = Folders.videos().toString();
    }

    @Override
    protected void init() {
        Config c = Config.get();
        left = (width - W) / 2;
        top = Math.max(4, (height - PH) / 2);
        int y = top + 20;
        galleryBox = folderRow(y, Folders.gallery(), "Gallery folder (your pictures)");
        y += 34;
        videoBox = folderRow(y, Folders.videos(), "Videos folder (what the theater plays)");
        y += 38;
        int half = (W - 24) / 2;
        addRenderableWidget(Button.builder(Component.literal("Video quality: " + c.videoQuality + "p"), b -> {
            c.videoQuality = c.videoQuality == 480 ? 720 : c.videoQuality == 720 ? 1080 : 480;
            b.setMessage(Component.literal("Video quality: " + c.videoQuality + "p"));
        }).tooltip(Tooltip.create(Component.literal("Higher looks sharper on a big screen and needs a faster computer"))).bounds(left + 8, y, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Smoothest: " + c.maxFps + " fps"), b -> {
            c.maxFps = c.maxFps == 24 ? 30 : c.maxFps == 30 ? 60 : 24;
            b.setMessage(Component.literal("Smoothest: " + c.maxFps + " fps"));
        }).tooltip(Tooltip.create(Component.literal("The most pictures per second a video plays at (a 24 fps movie stays 24)"))).bounds(left + 16 + half, y, half, 20).build());
        y += 24;
        addRenderableWidget(Button.builder(Component.literal("Picture quality: " + c.pictureQuality + " px"), b -> {
            c.pictureQuality = c.pictureQuality == 512 ? 1024 : c.pictureQuality == 1024 ? 2048 : 512;
            b.setMessage(Component.literal("Picture quality: " + c.pictureQuality + " px"));
        }).tooltip(Tooltip.create(Component.literal("How sharp big framed pictures are (more uses more graphics memory)"))).bounds(left + 8, y, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Pictures glow: " + (c.glowingPictures ? "On" : "Off")), b -> {
            c.glowingPictures = !c.glowingPictures;
            b.setMessage(Component.literal("Pictures glow: " + (c.glowingPictures ? "On" : "Off")));
        }).tooltip(Tooltip.create(Component.literal("On: framed pictures are always bright. Off: lit like the room, like paintings"))).bounds(left + 16 + half, y, half, 20).build());
        y += 24;
        addRenderableWidget(Button.builder(Component.literal("Pause movie with game: " + (c.pauseWithGame ? "On" : "Off")), b -> {
            c.pauseWithGame = !c.pauseWithGame;
            b.setMessage(Component.literal("Pause movie with game: " + (c.pauseWithGame ? "On" : "Off")));
        }).tooltip(Tooltip.create(Component.literal("In single player, the movie pauses while the game's menu is open"))).bounds(left + 8, y, half, 20).build());
        addRenderableWidget(new RangeSlider(left + 16 + half, y, half));
        y += 28;
        ffmpegY = y;
        addRenderableWidget(Button.builder(Component.literal(Ffmpeg.windows() ? "Get video player" : "How to get it"), b -> {
            if (Ffmpeg.windows()) Ffmpeg.download();
            else Ffmpeg.downloadStatus = "Install ffmpeg with your package manager (it's found on PATH)";
        }).tooltip(Tooltip.create(Component.literal("Downloads ffmpeg (free, about 150 MB) into the game's config/gallerytheater folder")))
            .bounds(left + W - 8 - 110, y, 110, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(left + W - 8 - 80, top + PH - 26, 80, 20).build());
    }

    private EditBox folderRow(int y, Path current, String label) {
        EditBox box = new EditBox(font, left + 8, y + 11, W - 16 - 128, 18, Component.literal(label));
        box.setMaxLength(1024);
        box.setValue(current.toString());
        addRenderableWidget(box);
        addRenderableWidget(Button.builder(Component.literal("Choose…"), b -> pickFolder(box, label)).bounds(left + W - 8 - 122, y + 11, 60, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Open"), b -> Folders.open(Folders.path(box.getValue().trim(), current))).bounds(left + W - 8 - 58, y + 11, 58, 20).build());
        return box;
    }

    /** The system's folder picker (on its own thread, so the game keeps drawing). */
    private void pickFolder(EditBox box, String title) {
        String start = box.getValue().trim();
        Thread t = new Thread(() -> {
            String picked = null;
            try {
                Class<?> td = Class.forName("org.lwjgl.util.tinyfd.TinyFileDialogs");
                picked = (String) td.getMethod("tinyfd_selectFolderDialog", CharSequence.class, CharSequence.class).invoke(null, title, start);
            } catch (Throwable e) {
                Ffmpeg.downloadStatus = "No folder picker here: type the folder's path";
            }
            String p = picked;
            if (p != null && !p.isBlank()) minecraft.execute(() -> box.setValue(p));
        }, "gallerytheater-pick-folder");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void onClose() {
        Config c = Config.get();
        String g = galleryBox.getValue().trim(), v = videoBox.getValue().trim();
        c.galleryFolder = g.equals(defaultGallery()) ? "" : g;
        c.videoFolder = v.equals(defaultVideos()) ? "" : v;
        c.save();
        if (!Folders.gallery().toString().equals(galleryBefore)) Images.clear();
        Folders.ensure(Folders.gallery());
        Folders.ensure(Folders.videos());
        minecraft.gui.setScreen(back);
    }

    private static String defaultGallery() {
        String saved = Config.get().galleryFolder;
        Config.get().galleryFolder = "";
        String d = Folders.gallery().toString();
        Config.get().galleryFolder = saved;
        return d;
    }

    private static String defaultVideos() {
        String saved = Config.get().videoFolder;
        Config.get().videoFolder = "";
        String d = Folders.videos().toString();
        Config.get().videoFolder = saved;
        return d;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g.fill(0, 0, width, height, Ui.BACKDROP);
        Ui.panel(g, left, top, left + W, top + PH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.text(font, "Gallery & Theater settings", left + 8, top + 7, Ui.TEXT, true);
        g.text(font, "Gallery folder (your pictures)", left + 8, top + 21, Ui.MUTED, false);
        g.text(font, "Videos folder (what the theater plays)", left + 8, top + 55, Ui.MUTED, false);
        Path f = Ffmpeg.find();
        String player = f != null ? "Video player: ready (" + Ui.fit(font, f.toString(), W - 250) + ")" : "Video player: missing (needed for videos)";
        int y = ffmpegY;
        g.text(font, Ui.fit(font, player, W - 140), left + 8, y + 6, f != null ? Ui.GOOD : Ui.WARN, false);
        if (!Ffmpeg.downloadStatus.isEmpty()) g.text(font, Ui.fit(font, Ffmpeg.downloadStatus, W - 140), left + 8, y + 18, Ui.MUTED, false);
        g.text(font, "Tip: drag pictures and videos onto the game window.", left + 8, top + PH - 20, Ui.MUTED, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private final class RangeSlider extends AbstractSliderButton {
        RangeSlider(int x, int y, int w) {
            super(x, y, w, 20, Component.empty(), (Config.get().speakerRange - 16) / 112.0);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Speakers carry: " + (16 + (int) Math.round(value * 112)) + " blocks"));
        }

        @Override
        protected void applyValue() {
            Config.get().speakerRange = 16 + (int) Math.round(value * 112);
        }
    }
}
