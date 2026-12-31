package net.gallerytheater.client.theater;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.client.DropImport;
import net.gallerytheater.client.Folders;
import net.gallerytheater.client.SettingsScreen;
import net.gallerytheater.client.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The theater controls, at the bottom of your screen so the movie stays in view: what's playing, a bar to jump
 * anywhere, previous / back 10 s / pause / forward 10 s / next, volume; the list of your videos; screen size, what
 * happens at the end, and the speakers. Space pauses, the arrow keys go back / forward 10 seconds.
 */
@Environment(EnvType.CLIENT)
public class ControlsScreen extends Screen {
    private static final int H = 96, ROW = 14, LIST_ROWS = 10;
    private int W = 440;
    private final BlockPos pos;
    private int left, top;
    private Button playButton, listButton, modeButton;
    private boolean listOpen, seeking;
    private double seekPreview;
    private int listScroll;
    private volatile List<Folders.Entry> videos = List.of();
    private long listedAt;
    /** Durations of the videos in the list (read on a helper thread). */
    private static final java.util.Map<String, Double> DURATIONS = new java.util.concurrent.ConcurrentHashMap<>();

    public ControlsScreen(BlockPos pos) {
        super(Component.literal("Theater"));
        this.pos = pos;
    }

    private TheaterScreenBlockEntity be() {
        if (minecraft == null || minecraft.level == null) return null;
        return minecraft.level.getBlockEntity(pos) instanceof TheaterScreenBlockEntity s ? s : null;
    }

    private void send(String action, String text, long value) {
        TheaterClient.send(pos, action, text, value);
    }

    @Override
    protected void init() {
        TheaterScreenBlockEntity be = be();
        W = Math.min(440, width - 8);
        left = (width - W) / 2;
        top = height - H - 8;
        int y = top + 38;
        int x = left + 10;
        addRenderableWidget(Button.builder(Component.literal("⏮"), b -> previous())
            .tooltip(Tooltip.create(Component.literal("Previous video"))).bounds(x, y, 26, 20).build());
        addRenderableWidget(Button.builder(Component.literal("⏪ 10s"), b -> send("skip", "", -10_000))
            .tooltip(Tooltip.create(Component.literal("Back 10 seconds (←)"))).bounds(x + 30, y, 50, 20).build());
        playButton = addRenderableWidget(Button.builder(Component.literal(playLabel()), b -> togglePause())
            .tooltip(Tooltip.create(Component.literal("Pause / play (space)"))).bounds(x + 84, y, 66, 20).build());
        addRenderableWidget(Button.builder(Component.literal("10s ⏩"), b -> send("skip", "", 10_000))
            .tooltip(Tooltip.create(Component.literal("Forward 10 seconds (→)"))).bounds(x + 154, y, 50, 20).build());
        addRenderableWidget(Button.builder(Component.literal("⏭"), b -> next())
            .tooltip(Tooltip.create(Component.literal("Next video"))).bounds(x + 208, y, 26, 20).build());
        int vw = Math.min(150, W - 20 - 240);
        addRenderableWidget(new VolumeSlider(left + W - 10 - vw, y, vw, be == null ? 80 : be.volume));
        y += 26;
        // left: the list, the size, the end; right: speakers, settings, done
        listButton = addRenderableWidget(Button.builder(Component.literal(listOpen ? "Videos ▾" : "Videos ▴"), b -> {
            listOpen = !listOpen;
            b.setMessage(Component.literal(listOpen ? "Videos ▾" : "Videos ▴"));
        }).bounds(x, y, 62, 20).build());
        addRenderableWidget(new SizeSlider(x + 66, y, 96, be == null ? 24 : be.width));
        modeButton = addRenderableWidget(Button.builder(Component.literal(modeLabel()), b -> {
            TheaterScreenBlockEntity s = be();
            if (s != null) send("mode", "", (s.mode + 1) % TheaterScreenBlockEntity.MODES.length);
        }).tooltip(Tooltip.create(Component.literal("What happens when a video ends"))).bounds(x + 166, y, 84, 20).build());
        int rx = left + W - 10;
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(rx - 40, y, 40, 20).build());
        addRenderableWidget(Button.builder(Component.literal("⚙"), b -> minecraft.gui.setScreen(new SettingsScreen(this)))
            .tooltip(Tooltip.create(Component.literal("Settings: folders, quality, the video player"))).bounds(rx - 64, y, 20, 20).build());
        int linkW = W >= 440 ? 80 : 50;
        addRenderableWidget(Button.builder(Component.literal(W >= 440 ? "Link speakers" : "Link"), b -> send("link", "", 48))
            .tooltip(Tooltip.create(Component.literal("Every speaker within 48 blocks plays for this screen"))).bounds(rx - 68 - linkW, y, linkW, 20).build());
    }

    private String playLabel() {
        TheaterScreenBlockEntity be = be();
        if (be == null || be.video.isEmpty()) return "▶ Play";
        return be.playing ? "⏸ Pause" : "▶ Play";
    }

    private String modeLabel() {
        TheaterScreenBlockEntity be = be();
        return "At end: " + switch (be == null ? 0 : be.mode) {
            case 1 -> "Repeat";
            case 2 -> "Stop";
            default -> "Next";
        };
    }

    // ---------------------------------------------------------------- what the buttons do

    private void togglePause() {
        TheaterScreenBlockEntity be = be();
        if (be == null) return;
        if (be.video.isEmpty()) {
            String first = TheaterClient.neighbor("", 1);
            if (!first.isEmpty()) send("play", first, 0);
            else listOpen = true;
        } else if (be.playing) send("pause", "", 0);
        else {
            // paused at the very end: start again
            Playback p = TheaterClient.get(pos);
            if (p != null && p.info.duration() > 0 && be.positionNow() / 1000.0 >= p.info.duration() - 0.5) send("seek", "", 0);
            send("resume", "", 0);
        }
    }

    private void next() {
        TheaterScreenBlockEntity be = be();
        if (be == null) return;
        String n = TheaterClient.neighbor(be.video, 1);
        if (!n.isEmpty()) send("play", n, 0);
    }

    private void previous() {
        TheaterScreenBlockEntity be = be();
        if (be == null) return;
        // a few seconds in: back to the start of this one (like any player); else the one before
        if (!be.video.isEmpty() && be.positionNow() > 4000) send("seek", "", 0);
        else {
            String n = TheaterClient.neighbor(be.video, -1);
            if (!n.isEmpty()) send("play", n, 0);
        }
    }

    // ---------------------------------------------------------------- input

    private int barX0() {
        return left + 10;
    }

    private int barX1() {
        return left + W - 10;
    }

    private int barY() {
        return top + 26;
    }

    private double duration() {
        Playback p = TheaterClient.get(pos);
        return p == null ? 0 : p.info.duration();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        double mx = event.x(), my = event.y();
        if (event.button() == 0 && duration() > 0 && mx >= barX0() - 2 && mx <= barX1() + 2 && my >= barY() - 4 && my <= barY() + 7) {
            seeking = true;
            seekPreview = Math.clamp((mx - barX0()) / (barX1() - barX0()), 0, 1) * duration();
            return true;
        }
        if (listOpen && event.button() == 0) {
            int i = listRowAt(mx, my);
            if (i >= 0 && i < videos.size()) {
                send("play", videos.get(i).name(), 0);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (seeking) {
            seekPreview = Math.clamp((event.x() - barX0()) / (barX1() - barX0()), 0, 1) * duration();
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (listOpen && dy != 0 && y < top) {
            listScroll = Math.clamp(listScroll - (int) Math.signum(dy), 0, Math.max(0, videos.size() - LIST_ROWS));
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int k = event.key();
        if (k == InputConstants.KEY_SPACE) {
            togglePause();
            return true;
        }
        if (k == InputConstants.KEY_LEFT || k == InputConstants.KEY_RIGHT) {
            send("skip", "", k == InputConstants.KEY_LEFT ? -10_000 : 10_000);
            return true;
        }
        return super.keyPressed(event);
    }

    private int listTop() {
        return top - 8 - LIST_ROWS * ROW - 18;
    }

    private int listRowAt(double mx, double my) {
        int y0 = listTop() + 16;
        if (mx < left || mx > left + W || my < y0 || my >= y0 + LIST_ROWS * ROW) return -1;
        return listScroll + (int) ((my - y0) / ROW);
    }

    @Override
    public void tick() {
        super.tick();
        TheaterScreenBlockEntity be = be();
        if (be == null || minecraft.player == null || minecraft.player.distanceToSqr(center(be)) > 176 * 176) {
            onClose();
            return;
        }
        playButton.setMessage(Component.literal(playLabel()));
        modeButton.setMessage(Component.literal(modeLabel()));
        // a seek drag ends when the mouse button comes up
        if (seeking && org.lwjgl.glfw.GLFW.glfwGetMouseButton(minecraft.getWindow().handle(), 0) != org.lwjgl.glfw.GLFW.GLFW_PRESS) {
            seeking = false;
            send("seek", "", Math.round(seekPreview * 1000));
        }
        if (System.currentTimeMillis() - listedAt > 3000) {
            listedAt = System.currentTimeMillis();
            Thread t = new Thread(() -> {
                List<Folders.Entry> v = Folders.list(Folders.videos(), false);
                videos = v;
                for (Folders.Entry e : v) {
                    if (DURATIONS.containsKey(e.name())) continue;
                    DURATIONS.put(e.name(), Ffmpeg.find() == null ? 0.0 : Ffmpeg.probe(e.path()).duration());
                }
            }, "gallerytheater-videos");
            t.setDaemon(true);
            t.start();
        }
    }

    private static net.minecraft.world.phys.Vec3 center(TheaterScreenBlockEntity be) {
        return net.minecraft.world.phys.Vec3.atCenterOf(be.getBlockPos());
    }

    /** Tests: show the video list. */
    public void openListForTest() {
        listOpen = true;
        listButton.setMessage(Component.literal("Videos ▾"));
    }

    /** Presses a control by name (tests): prev, back, pause, forward, next. */
    public void pressForTest(String what) {
        switch (what) {
            case "prev" -> previous();
            case "back" -> send("skip", "", -10_000);
            case "pause" -> togglePause();
            case "forward" -> send("skip", "", 10_000);
            case "next" -> next();
            default -> {
            }
        }
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        Ui.panel(g, left, top, left + W, top + H);
        if (listOpen) Ui.panel(g, left, listTop(), left + W, top - 8);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        TheaterScreenBlockEntity be = be();
        if (be == null) return;
        Playback p = TheaterClient.get(pos);
        double dur = p == null ? 0 : p.info.duration();
        double now = seeking ? seekPreview : be.positionNow() / 1000.0;
        if (dur > 0) now = Math.min(now, dur);
        String title = be.video.isEmpty() ? "Nothing playing" : Folders.title(be.video);
        String time = be.video.isEmpty() ? "" : Ui.time(now) + (dur > 0 ? " / " + Ui.time(dur) : "");
        g.text(font, (be.video.isEmpty() ? "■ " : be.playing ? "▶ " : "⏸ ") + Ui.fit(font, title, W - 40 - font.width(time)), left + 10, top + 9, Ui.TEXT, true);
        g.text(font, time, left + W - 10 - font.width(time), top + 9, Ui.MUTED, false);
        // the seek bar
        int x0 = barX0(), x1 = barX1(), y = barY();
        g.fill(x0, y, x1, y + 3, 0xFF3A3F48);
        if (dur > 0) {
            int fx = x0 + (int) Math.round((x1 - x0) * Math.clamp(now / dur, 0, 1));
            g.fill(x0, y, fx, y + 3, Ui.ACCENT);
            g.fill(fx - 2, y - 2, fx + 3, y + 5, 0xFFFFFFFF);
            if (mouseX >= x0 && mouseX <= x1 && mouseY >= y - 4 && mouseY <= y + 7 && !seeking) {
                String t = Ui.time((mouseX - x0) / (double) (x1 - x0) * dur);
                g.text(font, t, mouseX - font.width(t) / 2, y - 12, Ui.TEXT, true);
            }
        }
        // speakers and messages, above the panel
        int speakers = minecraft.level == null ? 0 : Tracked.speakersOf(minecraft.level, pos).size();
        String sp = speakers == 0 ? "No speakers: the screen plays its own sound" : Ui.count(speakers, "speaker", "speakers")
            + (p != null && p.outCount() > 0 ? " (" + p.outCount() + " nearest playing)" : "");
        String msg = p != null && !p.message.isEmpty() ? p.message
            : DropImport.busy || System.currentTimeMillis() - DropImport.statusAt < 6000 ? DropImport.status : "";
        int my = (listOpen ? listTop() : top) - 12;
        g.text(font, sp, left + 2, my, Ui.MUTED, true);
        if (!msg.isEmpty()) g.text(font, Ui.fit(font, msg, W - 8 - font.width(sp)), left + W - 2 - Math.min(font.width(msg), W - 8 - font.width(sp)), my,
            p != null && !p.message.isEmpty() ? Ui.WARN : Ui.GOOD, true);
        if (listOpen) drawList(g, be, mouseX, mouseY);
    }

    private void drawList(GuiGraphicsExtractor g, TheaterScreenBlockEntity be, int mouseX, int mouseY) {
        int y0 = listTop();
        g.text(font, "Your videos  ·  " + Ui.count(videos.size(), "video", "videos") + "  ·  drop videos onto this window to add them", left + 8, y0 + 4, Ui.MUTED, false);
        if (videos.isEmpty()) {
            g.text(font, "None yet: put videos in " + Ui.fit(font, Folders.videos().toString(), W - 120), left + 8, y0 + 22, Ui.TEXT, false);
            return;
        }
        listScroll = Math.clamp(listScroll, 0, Math.max(0, videos.size() - LIST_ROWS));
        int hover = listRowAt(mouseX, mouseY);
        for (int r = 0; r < LIST_ROWS; r++) {
            int i = listScroll + r;
            if (i >= videos.size()) break;
            Folders.Entry e = videos.get(i);
            int y = y0 + 16 + r * ROW;
            boolean now = e.name().equals(be.video);
            if (i == hover) g.fill(left + 4, y - 1, left + W - 4, y + ROW - 2, 0xFF2F343C);
            g.text(font, (now ? "▶ " : "   ") + Ui.fit(font, e.name(), W - 70), left + 8, y + 2, now ? Ui.ACCENT : Ui.TEXT, false);
            Double d = DURATIONS.get(e.name());
            if (d != null && d > 0) {
                String t = Ui.time(d);
                g.text(font, t, left + W - 8 - font.width(t), y + 2, Ui.MUTED, false);
            }
        }
        if (videos.size() > LIST_ROWS) {
            int track = LIST_ROWS * ROW, knob = Math.max(10, track * LIST_ROWS / videos.size());
            int ky = y0 + 16 + (track - knob) * listScroll / Math.max(1, videos.size() - LIST_ROWS);
            g.fill(left + W - 4, ky, left + W - 2, ky + knob, 0xC0C8CDD4);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private final class VolumeSlider extends AbstractSliderButton {
        VolumeSlider(int x, int y, int w, int volume) {
            super(x, y, w, 20, Component.empty(), volume / 100.0);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Volume: " + Math.round(value * 100) + "%"));
        }

        @Override
        protected void applyValue() {
            // (the sound follows right away; the server hears it when you let go)
            TheaterScreenBlockEntity be = be();
            if (be != null) be.volume = (int) Math.round(value * 100);
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            super.onRelease(event);
            send("volume", "", Math.round(value * 100));
        }
    }

    private final class SizeSlider extends AbstractSliderButton {
        SizeSlider(int x, int y, int w, int width) {
            super(x, y, w, 20, Component.empty(), (width - TheaterScreenBlockEntity.MIN_WIDTH) / (double) (TheaterScreenBlockEntity.MAX_WIDTH - TheaterScreenBlockEntity.MIN_WIDTH));
            updateMessage();
        }

        private int blocks() {
            return TheaterScreenBlockEntity.MIN_WIDTH + (int) Math.round(value * (TheaterScreenBlockEntity.MAX_WIDTH - TheaterScreenBlockEntity.MIN_WIDTH));
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Size: " + blocks() + " wide"));
        }

        @Override
        protected void applyValue() {
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            super.onRelease(event);
            send("width", "", blocks());
        }
    }
}
