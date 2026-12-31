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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * Settings: the gallery folder and the theater's videos folder, picture and video quality, how far sound carries, how
 * many TVs play at once, and the video player (ffmpeg). Small enough to fit the game's smallest screen.
 */
@Environment(EnvType.CLIENT)
public class SettingsScreen extends Screen {
    private static final int W = 420, PH = 218;
    private final Screen back;
    private EditBox galleryBox, videoBox;
    private int left, top, ffmpegY;
    private final String galleryBefore;

    public SettingsScreen(Screen back) {
        super(Component.literal("Gallery & Theater settings"));
        this.back = back;
        galleryBefore = Folders.gallery().toString();
    }

    @Override
    protected void init() {
        Config c = Config.get();
        left = (width - W) / 2;
        top = Math.max(2, (height - PH) / 2);
        int y = top + 18;
        galleryBox = folderRow(y, galleryBox != null ? galleryBox.getValue() : Folders.gallery().toString(), "Choose the folder your gallery's pictures are in");
        y += 32;
        videoBox = folderRow(y, videoBox != null ? videoBox.getValue() : Folders.videos().toString(), "Choose the folder the theater plays videos from");
        y += 36;
        int cw = (W - 16 - 8) / 3, x0 = left + 8, x1 = x0 + cw + 4, x2 = x1 + cw + 4;
        // the theater's picture, and framed pictures
        cycle(x0, y, cw, "Theater: ", new int[]{480, 720, 1080}, c.videoQuality, v -> v + "p", v -> c.videoQuality = v,
            "The theater's picture. Higher is sharper on a big screen and needs a faster computer.");
        cycle(x1, y, cw, "Smoothest: ", new int[]{24, 30, 60}, c.maxFps, v -> v + " fps", v -> c.maxFps = v,
            "The most pictures per second a video plays at (a 24 fps movie stays 24).");
        cycle(x2, y, cw, "Pictures: ", new int[]{512, 1024, 2048}, c.pictureQuality, v -> v + " px", v -> c.pictureQuality = v,
            "How sharp big framed pictures are (more uses more graphics memory).");
        y += 24;
        toggle(x0, y, cw, "Pictures glow: ", c.glowingPictures, v -> c.glowingPictures = v,
            "On: framed pictures are always bright. Off: they're lit like the room, like paintings.");
        toggle(x1, y, cw, "Pause with game: ", c.pauseWithGame, v -> c.pauseWithGame = v,
            "In single player, videos pause while the game's menu is open and go on where they were.");
        toggle(x2, y, cw, "GPU decoding: ", c.gpuDecoding, v -> c.gpuDecoding = v,
            "Lets your graphics card read the videos: much lighter on the processor with lots of TVs. Turn it off if a video looks wrong.");
        y += 24;
        // sound, and how many TVs
        addRenderableWidget(new IntSlider(x0, y, cw, 16, 128, c.speakerRange, v -> "Speakers: " + v + " blocks", v -> c.speakerRange = v));
        addRenderableWidget(new IntSlider(x1, y, cw, 8, 48, c.tvSoundRange, v -> "TV sound: " + v + " blocks", v -> c.tvSoundRange = v));
        addRenderableWidget(new IntSlider(x2, y, cw, 1, 64, c.maxTvs, v -> "TVs at once: " + v, v -> c.maxTvs = v));
        y += 24;
        cycle(x0, y, cw, "TV picture: ", new int[]{0, 240, 360, 480, 720}, c.tvQuality, v -> v == 0 ? "Auto" : v + "p", v -> c.tvQuality = v,
            "Auto: a TV's picture is as sharp as its size needs (small TVs stay light). Or pick one for every TV.");
        ffmpegY = y;
        addRenderableWidget(Button.builder(Component.literal(Ffmpeg.windows() ? "Get video player" : "How to get it"), b -> {
            if (Ffmpeg.windows()) Ffmpeg.download();
            else Ffmpeg.downloadStatus = "Install ffmpeg with your package manager (it's found on the PATH)";
        }).tooltip(Tooltip.create(Component.literal("Videos are read by ffmpeg, a free video tool. This downloads it (about 150 MB) into the game's config/gallerytheater folder.")))
            .bounds(x2, y, cw, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(left + W - 8 - 70, top + PH - 24, 70, 20).build());
    }

    private void cycle(int x, int y, int w, String label, int[] values, int current, IntFunction<String> show, IntConsumer set, String tip) {
        int[] at = {0};
        for (int i = 0; i < values.length; i++) if (values[i] == current) at[0] = i;
        addRenderableWidget(Button.builder(Component.literal(label + show.apply(values[at[0]])), b -> {
            at[0] = (at[0] + 1) % values.length;
            set.accept(values[at[0]]);
            b.setMessage(Component.literal(label + show.apply(values[at[0]])));
        }).tooltip(Tooltip.create(Component.literal(tip))).bounds(x, y, w, 20).build());
    }

    private void toggle(int x, int y, int w, String label, boolean current, java.util.function.Consumer<Boolean> set, String tip) {
        boolean[] on = {current};
        addRenderableWidget(Button.builder(Component.literal(label + (on[0] ? "On" : "Off")), b -> {
            on[0] = !on[0];
            set.accept(on[0]);
            b.setMessage(Component.literal(label + (on[0] ? "On" : "Off")));
        }).tooltip(Tooltip.create(Component.literal(tip))).bounds(x, y, w, 20).build());
    }

    private EditBox folderRow(int y, String current, String title) {
        EditBox box = new EditBox(font, left + 8, y + 10, W - 16 - 124, 18, Component.literal(title));
        box.setMaxLength(1024);
        box.setValue(current);
        addRenderableWidget(box);
        addRenderableWidget(Button.builder(Component.literal("Choose…"), b -> FolderPicker.pick(minecraft, title, Folders.path(box.getValue().trim(), null), picked -> {
            if (picked != null) box.setValue(picked.toString());
            else if (!FolderPicker.problem.isEmpty()) Ffmpeg.downloadStatus = FolderPicker.problem;
        })).tooltip(Tooltip.create(Component.literal("You can also drag a folder from your computer onto its box"))).bounds(left + W - 8 - 120, y + 9, 62, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Open"), b -> {
            Path p = Folders.path(box.getValue().trim(), null);
            if (p != null) Folders.open(p);
        }).bounds(left + W - 8 - 54, y + 9, 54, 20).build());
        return box;
    }

    /** A folder dropped here goes into the box under the mouse (the gallery's if it's over neither); files are added as usual. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        for (Path p : paths) {
            if (Files.isDirectory(p)) {
                double my = minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
                (my >= videoBox.getY() - 12 && my <= videoBox.getY() + 24 ? videoBox : galleryBox).setValue(p.toString());
                return;
            }
        }
        DropImport.importFiles(paths);
    }

    @Override
    public void onClose() {
        Config c = Config.get();
        String g = galleryBox.getValue().trim(), v = videoBox.getValue().trim();
        // (the folder it would be with nothing set stays "nothing set", so it follows your Pictures / Videos folder)
        c.galleryFolder = "";
        c.videoFolder = "";
        if (!g.isEmpty() && !g.equals(Folders.gallery().toString())) c.galleryFolder = g;
        if (!v.isEmpty() && !v.equals(Folders.videos().toString())) c.videoFolder = v;
        c.save();
        if (!Folders.gallery().toString().equals(galleryBefore)) Images.clear();
        Folders.ensure(Folders.gallery());
        Folders.ensure(Folders.videos());
        minecraft.gui.setScreen(back);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g.fill(0, 0, width, height, Ui.BACKDROP);
        Ui.panel(g, left, top, left + W, top + PH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.text(font, "Gallery & Theater settings", left + 8, top + 6, Ui.TEXT, true);
        g.text(font, "Gallery folder (your pictures)", left + 8, top + 18, Ui.MUTED, false);
        g.text(font, "Theater's videos folder (each TV has its own: right-click a TV)", left + 8, top + 50, Ui.MUTED, false);
        Path f = Ffmpeg.find();
        int cw = (W - 16 - 8) / 3;
        String dl = Ffmpeg.downloadStatus;
        boolean getting = dl.startsWith("Starting") || dl.startsWith("Downloading") || dl.startsWith("Unpacking");
        String player = f != null ? "Video player: ready" : getting ? "Video player: getting it…" : "Video player: missing";
        g.text(font, Ui.fit(font, player, cw + 4), left + 8 + cw + 6, ffmpegY + 6, f != null ? Ui.GOOD : Ui.WARN, false);
        String status = Ffmpeg.downloadStatus.isEmpty() ? "Tip: drag pictures and videos onto the game window to add them." : Ffmpeg.downloadStatus;
        g.text(font, Ui.fit(font, status, W - 16 - 78), left + 8, top + PH - 18, Ui.MUTED, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** A slider over whole numbers. */
    private static final class IntSlider extends AbstractSliderButton {
        private final int min, max;
        private final IntFunction<String> show;
        private final IntConsumer set;

        IntSlider(int x, int y, int w, int min, int max, int current, IntFunction<String> show, IntConsumer set) {
            super(x, y, w, 20, Component.empty(), (Math.clamp(current, min, max) - min) / (double) (max - min));
            this.min = min;
            this.max = max;
            this.show = show;
            this.set = set;
            updateMessage();
        }

        private int number() {
            return min + (int) Math.round(value * (max - min));
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal(show.apply(number())));
        }

        @Override
        protected void applyValue() {
            set.accept(number());
        }
    }
}
