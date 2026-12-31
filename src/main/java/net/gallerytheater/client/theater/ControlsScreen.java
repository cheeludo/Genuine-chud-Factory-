package net.gallerytheater.client.theater;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.TvBlockEntity;
import net.gallerytheater.block.VideoScreenBlockEntity;
import net.gallerytheater.client.DropImport;
import net.gallerytheater.client.FolderPicker;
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
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The controls of a screen (the theater or a TV), at the bottom of your view so the picture stays visible: what's
 * playing, a bar to jump anywhere, previous / back 10 s / pause / forward 10 s / next, volume; the list of its
 * videos; its size, and what happens at the end. The theater also links speakers; a TV also has its own folder and
 * shape. Space pauses, the arrow keys go back / forward 10 seconds. Videos dropped on the window are added to the
 * screen's folder; a folder dropped on a TV becomes its folder.
 */
@Environment(EnvType.CLIENT)
public class ControlsScreen extends Screen {
    private static final int H = 96, ROW = 14, MAX_LIST_ROWS = 10;
    private final BlockPos pos;
    private int W = 440, left, top;
    private Button playButton, listButton, modeButton, shapeButton;
    private boolean listOpen, seeking;
    private double seekPreview;
    private int listScroll;
    private volatile List<Folders.Entry> videos = List.of();
    private long listedAt;
    private String listedFolder = "";
    /** Lengths of the videos in the list (read on a helper thread), by file. */
    private static final Map<String, Double> DURATIONS = new ConcurrentHashMap<>();

    public ControlsScreen(BlockPos pos) {
        super(Component.literal("Screen controls"));
        this.pos = pos;
    }

    private VideoScreenBlockEntity be() {
        if (minecraft.level == null) return null;
        return minecraft.level.getBlockEntity(pos) instanceof VideoScreenBlockEntity s ? s : null;
    }

    private boolean isTv() {
        return be() instanceof TvBlockEntity;
    }

    private void send(String action, String text, long value) {
        TheaterClient.send(pos, action, text, value);
    }

    @Override
    protected void init() {
        VideoScreenBlockEntity be = be();
        boolean tv = be instanceof TvBlockEntity;
        W = Math.min(440, width - 8);
        left = (width - W) / 2;
        top = height - H - 8;
        int x = left + 10, right = left + W - 10;
        // the transport row
        int y = top + 38;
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
        addRenderableWidget(new VolumeSlider(x + 238, y, right - (x + 238), be == null ? 80 : be.volume));
        // the second row: from the right: Done, settings, then the theater's speakers or the TV's folder and shape
        y += 26;
        int rx = right;
        rx -= 38;
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(rx, y, 38, 20).build());
        rx -= 24;
        addRenderableWidget(Button.builder(Component.literal("⚙"), b -> minecraft.gui.setScreen(new SettingsScreen(this)))
            .tooltip(Tooltip.create(Component.literal("Settings: folders, quality, the video player"))).bounds(rx, y, 20, 20).build());
        if (tv) {
            rx -= 56;
            addRenderableWidget(Button.builder(Component.literal("Folder…"), b -> chooseFolder())
                .tooltip(Tooltip.create(Component.literal("Choose the folder this TV plays. You can also drag a folder from your computer onto this window.")))
                .bounds(rx, y, 52, 20).build());
            rx -= 72;
            shapeButton = addRenderableWidget(Button.builder(Component.literal(shapeLabel()), b -> {
                if (be() instanceof TvBlockEntity t) send("shape", "", (t.shape + 1) % TvBlockEntity.SHAPES.length);
            }).tooltip(Tooltip.create(Component.literal("Auto: the TV takes the shape of each video (wide or tall). Wide / Tall: it keeps that shape.")))
                .bounds(rx, y, 68, 20).build());
        } else {
            int linkW = W >= 380 ? 80 : 44;
            rx -= linkW + 4;
            addRenderableWidget(Button.builder(Component.literal(W >= 380 ? "Link speakers" : "Link"), b -> send("link", "", 48))
                .tooltip(Tooltip.create(Component.literal("Every speaker within 48 blocks plays for this screen"))).bounds(rx, y, linkW, 20).build());
        }
        // from the left: the list, what happens at the end, and the size slider takes the room that's left
        listButton = addRenderableWidget(Button.builder(Component.literal(listOpen ? "Videos ▾" : "Videos ▴"), b -> {
            listOpen = !listOpen;
            if (listOpen) showCurrentInList();
            b.setMessage(Component.literal(listOpen ? "Videos ▾" : "Videos ▴"));
        }).bounds(x, y, 56, 20).build());
        modeButton = addRenderableWidget(Button.builder(Component.literal(modeLabel()), b -> {
            VideoScreenBlockEntity s = be();
            if (s != null) send("mode", "", (s.mode + 1) % VideoScreenBlockEntity.MODES.length);
        }).tooltip(Tooltip.create(Component.literal("What happens when a video ends: the next one in the folder (round and round), the same one again, or stop")))
            .bounds(x + 60, y, 70, 20).build());
        int sx = x + 134, sw = rx - 4 - sx;
        if (be != null && sw >= 40) addRenderableWidget(new SizeSlider(sx, y, sw, be));
    }

    private String playLabel() {
        VideoScreenBlockEntity be = be();
        if (be == null || be.video.isEmpty()) return "▶ Play";
        return be.playing ? "⏸ Pause" : "▶ Play";
    }

    private String modeLabel() {
        VideoScreenBlockEntity be = be();
        return "End: " + switch (be == null ? 0 : be.mode) {
            case 1 -> "Repeat";
            case 2 -> "Stop";
            default -> "Next";
        };
    }

    private String shapeLabel() {
        return "Shape: " + (be() instanceof TvBlockEntity t ? TvBlockEntity.SHAPES[t.shape] : "Auto");
    }

    // ---------------------------------------------------------------- what the buttons do

    private void togglePause() {
        VideoScreenBlockEntity be = be();
        if (be == null) return;
        if (be.video.isEmpty()) {
            String first = TheaterClient.neighbor(be, "", 1);
            if (!first.isEmpty()) send("play", first, 0);
            else {
                listOpen = true;
                listButton.setMessage(Component.literal("Videos ▾"));
            }
        } else if (be.playing) send("pause", "", 0);
        else {
            // paused at the very end: start again
            Playback p = TheaterClient.get(pos);
            if (p != null && p.info.duration() > 0 && be.positionNow() / 1000.0 >= p.info.duration() - 0.5) send("seek", "", 0);
            send("resume", "", 0);
        }
    }

    private void next() {
        VideoScreenBlockEntity be = be();
        if (be == null) return;
        String n = TheaterClient.neighbor(be, be.video, 1);
        if (!n.isEmpty()) send("play", n, 0);
    }

    private void previous() {
        VideoScreenBlockEntity be = be();
        if (be == null) return;
        // a few seconds in: back to the start of this one (like any player); else the one before
        if (!be.video.isEmpty() && be.positionNow() > 4000) send("seek", "", 0);
        else {
            String n = TheaterClient.neighbor(be, be.video, -1);
            if (!n.isEmpty()) send("play", n, 0);
        }
    }

    /** The system's folder window, for a TV. */
    private void chooseFolder() {
        if (!(be() instanceof TvBlockEntity t)) return;
        FolderPicker.pick(minecraft, "Choose the folder this TV plays", Folders.tvFolder(t.folder), picked -> {
            if (picked != null) setFolder(picked);
            else if (!FolderPicker.problem.isEmpty()) DropImport.say(FolderPicker.problem);
        });
    }

    /** This TV plays that folder from now on, starting with its first video. */
    public void setFolder(Path folder) {
        if (!isTv() || folder == null) return;
        send("folder", folder.toString(), 0);
        listedAt = 0;
        Thread t = new Thread(() -> {
            List<Folders.Entry> list = Folders.list(folder, false);
            minecraft.execute(() -> {
                if (!list.isEmpty()) send("play", list.get(0).name(), 0);
                DropImport.say(list.isEmpty() ? "This TV's folder is set. There are no videos in it yet: drag some onto this window"
                    : "This TV now plays " + Ui.count(list.size(), "video", "videos") + " from " + folder.getFileName());
            });
        }, "gallerytheater-tv-folder");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        VideoScreenBlockEntity be = be();
        if (be == null || paths.isEmpty()) return;
        if (be instanceof TvBlockEntity) {
            // a folder dropped on a TV: the TV plays it (nothing is copied)
            for (Path p : paths) {
                if (Files.isDirectory(p)) {
                    setFolder(p);
                    return;
                }
            }
        }
        Path folder = Playback.folderOf(be);
        if (folder == null) {
            DropImport.say("This TV has no folder yet: press Folder…, or drag a folder here");
            return;
        }
        // files: videos into this screen's folder (pictures into the gallery); if nothing is playing, the first new one starts
        DropImport.importFiles(paths, folder, r -> {
            listedAt = 0;
            VideoScreenBlockEntity now = be();
            if (now == null || !now.video.isEmpty() || r.videos() == 0) return;
            for (Path c : r.copied()) {
                if (Folders.isVideo(c) && c.startsWith(folder)) {
                    send("play", folder.relativize(c).toString().replace('\\', '/'), 0);
                    return;
                }
            }
        });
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
        boolean leftButton = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
        if (leftButton && duration() > 0 && mx >= barX0() - 2 && mx <= barX1() + 2 && my >= barY() - 4 && my <= barY() + 7) {
            seeking = true;
            seekPreview = Math.clamp((mx - barX0()) / (barX1() - barX0()), 0, 1) * duration();
            return true;
        }
        if (listOpen && leftButton) {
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
    public boolean mouseReleased(MouseButtonEvent event) {
        if (seeking) {
            seeking = false;
            send("seek", "", Math.round(seekPreview * 1000));
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (listOpen && dy != 0 && y < top) {
            listScroll = Math.clamp(listScroll - (int) Math.signum(dy), 0, Math.max(0, videos.size() - listRows()));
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

    /** How many videos the list shows at once: as many as fit above the controls (with a line for messages above it). */
    private int listRows() {
        return Math.clamp((top - 8 - 18 - 14) / ROW, 1, MAX_LIST_ROWS);
    }

    private int listTop() {
        return top - 8 - listRows() * ROW - 18;
    }

    /** Scrolls the list so the video that's playing is on it. */
    private void showCurrentInList() {
        VideoScreenBlockEntity be = be();
        if (be == null) return;
        for (int i = 0; i < videos.size(); i++) {
            if (videos.get(i).name().equals(be.video)) {
                if (i < listScroll || i >= listScroll + listRows()) listScroll = Math.clamp(i - listRows() / 2, 0, Math.max(0, videos.size() - listRows()));
                return;
            }
        }
    }

    private int listRowAt(double mx, double my) {
        int y0 = listTop() + 16;
        if (mx < left || mx > left + W || my < y0 || my >= y0 + listRows() * ROW) return -1;
        return listScroll + (int) ((my - y0) / ROW);
    }

    @Override
    public void tick() {
        super.tick();
        VideoScreenBlockEntity be = be();
        if (be == null || minecraft.player == null || minecraft.player.distanceToSqr(Vec3.atCenterOf(be.getBlockPos())) > 176 * 176) {
            onClose();
            return;
        }
        playButton.setMessage(Component.literal(playLabel()));
        modeButton.setMessage(Component.literal(modeLabel()));
        if (shapeButton != null) shapeButton.setMessage(Component.literal(shapeLabel()));
        // the list of this screen's videos, read again every few seconds (and at once when its folder changes)
        Path folder = Playback.folderOf(be);
        String fk = folder == null ? "" : folder.toString();
        if (!fk.equals(listedFolder) || System.currentTimeMillis() - listedAt > 3000) {
            listedFolder = fk;
            listedAt = System.currentTimeMillis();
            Thread t = new Thread(() -> {
                List<Folders.Entry> v = folder == null ? List.of() : Folders.list(folder, false);
                videos = v;
                for (Folders.Entry e : v) {
                    String key = e.path().toString();
                    if (!DURATIONS.containsKey(key)) DURATIONS.put(key, Ffmpeg.find() == null ? 0.0 : Ffmpeg.probe(e.path()).duration());
                }
            }, "gallerytheater-videos");
            t.setDaemon(true);
            t.start();
        }
    }

    /** Tests: show the video list. */
    public void openListForTest() {
        listOpen = true;
        showCurrentInList();
        listButton.setMessage(Component.literal("Videos ▾"));
    }

    /** Tests: the list's box on the screen {x0, y0, x1, y1} (null when it's closed), and where the row of a video is (its middle). */
    public int[] listBoxForTest() {
        return listOpen ? new int[]{left, listTop(), left + W, top - 8} : null;
    }

    public int[] listRowForTest(String name) {
        for (int i = 0; i < videos.size(); i++) {
            if (!videos.get(i).name().equals(name)) continue;
            int r = i - listScroll;
            return listOpen && r >= 0 && r < listRows() ? new int[]{left + W / 3, listTop() + 16 + r * ROW + ROW / 2} : null;
        }
        return null;
    }

    /** Tests: the seek bar {x0, x1, y}. */
    public int[] seekBarForTest() {
        return new int[]{barX0(), barX1(), barY() + 1};
    }

    /** Tests: the videos listed for this screen. */
    public List<String> listedForTest() {
        List<String> names = new ArrayList<>();
        for (Folders.Entry e : videos) names.add(e.name());
        return names;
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
        VideoScreenBlockEntity be = be();
        if (be == null) return;
        Playback p = TheaterClient.get(pos);
        double dur = p == null ? 0 : p.info.duration();
        double now = seeking ? seekPreview : be.positionNow() / 1000.0;
        if (dur > 0) now = Math.min(now, dur);
        String title = be.video.isEmpty() ? (be.isTv() ? "TV: nothing playing" : "Nothing playing") : Folders.title(be.video);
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
        // one line above the panel: where the sound comes from (the theater) or the folder (a TV), and any message
        String info;
        if (be instanceof TvBlockEntity tv) {
            Path folder = Folders.tvFolder(tv.folder);
            info = folder == null ? "No folder yet: press Folder…, or drag a folder here" : "Folder: " + folder;
        } else {
            int speakers = minecraft.level == null ? 0 : Tracked.speakersOf(minecraft.level, pos).size();
            info = speakers == 0 ? "No speakers: the screen plays its own sound" : Ui.count(speakers, "speaker", "speakers")
                + (p != null && p.outCount() > 0 ? " (" + p.outCount() + " nearest playing)" : "");
        }
        boolean recent = DropImport.busy || System.currentTimeMillis() - DropImport.statusAt < 6000;
        String msg = recent ? DropImport.status : p != null ? p.message : "";
        int my = (listOpen ? listTop() : top) - 12;
        if (!msg.isEmpty()) g.text(font, Ui.fit(font, msg, W - 4), left + 2, my, recent ? Ui.GOOD : Ui.WARN, true);
        else if (info.startsWith("Folder: ")) g.text(font, "Folder: " + Ui.fitTail(font, info.substring(8), W - 4 - font.width("Folder: ")), left + 2, my, Ui.MUTED, true);
        else g.text(font, Ui.fit(font, info, W - 4), left + 2, my, Ui.MUTED, true);
        if (listOpen) drawList(g, be, mouseX, mouseY);
    }

    private void drawList(GuiGraphicsExtractor g, VideoScreenBlockEntity be, int mouseX, int mouseY) {
        int y0 = listTop();
        Path folder = Playback.folderOf(be);
        String head = (be.isTv() ? "This TV's videos" : "Your videos") + "  ·  " + Ui.count(videos.size(), "video", "videos") + "  ·  drop videos onto this window to add them";
        g.text(font, Ui.fit(font, head, W - 16), left + 8, y0 + 4, Ui.MUTED, false);
        if (videos.isEmpty()) {
            String none = folder == null ? "This TV has no folder yet: press Folder…, or drag a folder here" : "None yet: put videos in " + folder;
            g.text(font, Ui.fit(font, none, W - 16), left + 8, y0 + 22, Ui.TEXT, false);
            return;
        }
        int rows = listRows();
        listScroll = Math.clamp(listScroll, 0, Math.max(0, videos.size() - rows));
        int hover = listRowAt(mouseX, mouseY);
        for (int r = 0; r < rows; r++) {
            int i = listScroll + r;
            if (i >= videos.size()) break;
            Folders.Entry e = videos.get(i);
            int y = y0 + 16 + r * ROW;
            boolean now = e.name().equals(be.video);
            if (i == hover) g.fill(left + 4, y - 1, left + W - 4, y + ROW - 2, 0xFF2F343C);
            g.text(font, (now ? "▶ " : "   ") + Ui.fit(font, e.name(), W - 70), left + 8, y + 2, now ? Ui.ACCENT : Ui.TEXT, false);
            Double d = DURATIONS.get(e.path().toString());
            if (d != null && d > 0) {
                String t = Ui.time(d);
                g.text(font, t, left + W - 8 - font.width(t), y + 2, Ui.MUTED, false);
            }
        }
        if (videos.size() > rows) {
            int track = rows * ROW, knob = Math.max(10, track * rows / videos.size());
            int ky = y0 + 16 + (track - knob) * listScroll / Math.max(1, videos.size() - rows);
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
            // (you hear it right away; the server is told when you let go)
            VideoScreenBlockEntity be = be();
            if (be != null) be.volume = (int) Math.round(value * 100);
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            super.onRelease(event);
            send("volume", "", Math.round(value * 100));
        }
    }

    private final class SizeSlider extends AbstractSliderButton {
        private final int min, max;

        SizeSlider(int x, int y, int w, VideoScreenBlockEntity be) {
            super(x, y, w, 20, Component.empty(), (be.width - be.minWidth()) / (double) (be.maxWidth() - be.minWidth()));
            min = be.minWidth();
            max = be.maxWidth();
            updateMessage();
        }

        private int blocks() {
            return min + (int) Math.round(value * (max - min));
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Size: " + blocks()));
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
