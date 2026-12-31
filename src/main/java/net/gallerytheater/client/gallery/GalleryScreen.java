package net.gallerytheater.client.gallery;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.gallerytheater.block.PictureFrameBlockEntity;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.DropImport;
import net.gallerytheater.client.Folders;
import net.gallerytheater.client.SettingsScreen;
import net.gallerytheater.client.Ui;
import net.gallerytheater.net.ChoosePayload;
import net.gallerytheater.net.FramePayload;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The gallery: every picture in your gallery folder as a grid you can scroll and search. Drop pictures onto the
 * window to add them. Opened from a frame, a click puts the picture in that frame; opened with the key (I), it picks the
 * picture for the next frame you place. Size, frame style and slideshow are at the bottom.
 */
@Environment(EnvType.CLIENT)
public class GalleryScreen extends Screen {
    /** Small cells, so a screenful shows a lot of pictures (the name of the one under the mouse is at the bottom). */
    private static final int CELL_W = 60, CELL_H = 40, LABEL = 0, GAP = 3, TOP = 50;
    private final BlockPos frame;
    private EditBox search;
    private String query = "";
    private List<Folders.Entry> shown = List.of();
    private int cols = 1, rowsVisible = 1, scroll, gridLeft, gridBottom, total;
    private String selected = "";
    private float selectedAspect = 1;
    private int size, style, slide;
    private Button styleButton, slideButton;
    private boolean draggingBar;
    private long lastClickAt;
    private String lastClickName = "";
    private long listedVersion = -1;

    /** @param frame the frame to fill, or null to choose for the next frame you place */
    public GalleryScreen(BlockPos frame) {
        super(Component.literal("Gallery"));
        this.frame = frame;
        Config c = Config.get();
        size = c.frameSize;
        style = c.frameStyle;
        slide = c.frameSlide;
    }

    private PictureFrameBlockEntity frameEntity() {
        if (frame == null || minecraft == null || minecraft.level == null) return null;
        return minecraft.level.getBlockEntity(frame) instanceof PictureFrameBlockEntity f ? f : null;
    }

    @Override
    protected void init() {
        PictureFrameBlockEntity f = frameEntity();
        if (f != null && listedVersion == -1) {
            selected = f.image;
            selectedAspect = f.aspect;
            if (!f.image.isEmpty()) {
                size = f.size;
                style = f.style;
                slide = f.slideSec;
            }
        }
        listedVersion = 0;
        // top bar
        int right = width - 8;
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(right - 60, 6, 60, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Settings"), b -> minecraft.gui.setScreen(new SettingsScreen(this))).bounds(right - 126, 6, 62, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Open folder"), b -> Folders.open(Folders.gallery()))
            .tooltip(Tooltip.create(Component.literal("Your gallery folder: " + Folders.gallery() + "\nPut pictures here, or drop them onto this window")))
            .bounds(right - 210, 6, 80, 18).build());
        search = new EditBox(font, 10, 28, 130, 16, Component.literal("Search"));
        search.setMaxLength(100);
        search.setHint(Component.literal("Search pictures…"));
        search.setValue(query);
        search.setResponder(v -> {
            query = v;
            scroll = 0;
        });
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.literal(Config.get().sortNewest ? "Newest first" : "By name"), b -> {
            Config.get().sortNewest = !Config.get().sortNewest;
            Config.get().save();
            b.setMessage(Component.literal(Config.get().sortNewest ? "Newest first" : "By name"));
        }).bounds(144, 27, 80, 18).build());
        // bottom: size, frame, slideshow (and "empty" for a frame), sized to fit the game's narrowest screens
        int by = height - 24;
        int emptyW = frame != null ? 76 : 0, styleW = 96, slideW = 104;
        int sizeW = Math.clamp(width - 20 - styleW - slideW - emptyW - (frame != null ? 12 : 8), 80, 150);
        int bx = 10;
        addRenderableWidget(new SizeSlider(bx, by, sizeW));
        bx += sizeW + 4;
        styleButton = addRenderableWidget(Button.builder(Component.literal("Frame: " + PictureFrameBlockEntity.STYLES[style]), b -> {
            style = (style + 1) % PictureFrameBlockEntity.STYLES.length;
            b.setMessage(Component.literal("Frame: " + PictureFrameBlockEntity.STYLES[style]));
            changed();
        }).bounds(bx, by, styleW, 20).build());
        bx += styleW + 4;
        slideButton = addRenderableWidget(Button.builder(Component.literal(slideLabel()), b -> {
            int i = 0;
            for (int k = 0; k < PictureFrameBlockEntity.SLIDES.length; k++) if (PictureFrameBlockEntity.SLIDES[k] == slide) i = k;
            slide = PictureFrameBlockEntity.SLIDES[(i + 1) % PictureFrameBlockEntity.SLIDES.length];
            b.setMessage(Component.literal(slideLabel()));
            changed();
        }).tooltip(Tooltip.create(Component.literal("Slideshow: the frame goes through the pictures in the same folder as this one")))
            .bounds(bx, by, slideW, 20).build());
        bx += slideW + 4;
        if (frame != null) addRenderableWidget(Button.builder(Component.literal("Empty frame"), b -> {
            selected = "";
            changed();
        }).bounds(bx, by, emptyW, 20).build());
        layoutGrid();
        setFocused(search);
    }

    private String slideLabel() {
        return slide <= 0 ? "Slideshow: Off" : slide < 60 ? "Slideshow: " + slide + "s" : "Slideshow: " + slide / 60 + " min";
    }

    private void layoutGrid() {
        cols = Math.max(1, (width - 20 + GAP) / (CELL_W + GAP));
        gridLeft = (width - (cols * (CELL_W + GAP) - GAP)) / 2;
        gridBottom = height - 46;
        rowsVisible = Math.max(1, (gridBottom - TOP + GAP) / (CELL_H + LABEL + GAP));
    }

    /** The pictures to show (searched, sorted). */
    private List<Folders.Entry> memoAll;
    private String memoQuery;
    private boolean memoNewest;
    private List<Folders.Entry> memo = List.of();

    private List<Folders.Entry> entries() {
        List<Folders.Entry> all = Images.listing(Folders.gallery());
        total = all.size();
        if (all == memoAll && query.equals(memoQuery) && memoNewest == Config.get().sortNewest) return memo;
        memoAll = all;
        memoQuery = query;
        memoNewest = Config.get().sortNewest;
        List<Folders.Entry> out = new ArrayList<>();
        String q = query.toLowerCase(Locale.ROOT).trim();
        for (Folders.Entry e : all) if (q.isEmpty() || e.name().toLowerCase(Locale.ROOT).contains(q)) out.add(e);
        if (Config.get().sortNewest) out.sort(Comparator.comparingLong(Folders.Entry::modified).reversed());
        memo = out;
        return out;
    }

    private int rows() {
        return (shown.size() + cols - 1) / cols;
    }

    private int maxScroll() {
        return Math.max(0, rows() - rowsVisible);
    }

    /** Send what's chosen: to the frame, or as the pick for the next frame. */
    private void changed() {
        Config c = Config.get();
        c.frameSize = size;
        c.frameStyle = style;
        c.frameSlide = slide;
        c.save();
        if (frame != null) ClientPlayNetworking.send(new FramePayload(frame, selected, size, style, slide, selectedAspect));
        else if (!selected.isEmpty()) ClientPlayNetworking.send(new ChoosePayload(selected, size, style, slide, selectedAspect));
    }

    private void pick(Folders.Entry e, Images.Pic p) {
        selected = e.name();
        selectedAspect = p != null && p.state == Images.State.READY && p.height > 0 ? p.width / (float) p.height : 1;
        changed();
        long now = System.currentTimeMillis();
        boolean dbl = now - lastClickAt < 350 && lastClickName.equals(e.name());
        lastClickAt = now;
        lastClickName = e.name();
        if (dbl && frame != null) onClose();
    }

    /** Tests: scroll to this row; the frame this screen fills (null: the next frame you place); pictures shown. */
    public void scrollForTest(int row) {
        scroll = Math.clamp(row, 0, maxScroll());
    }

    public int scrollRowForTest() {
        return scroll;
    }

    public int maxScrollForTest() {
        return maxScroll();
    }

    public BlockPos frameForTest() {
        return frame;
    }

    public int shownForTest() {
        return shown.size();
    }

    /** Tests: the pictures on screen now that are ready / still loading / failed. */
    public int[] visibleStatesForTest() {
        int ready = 0, loading = 0, bad = 0;
        int start = scroll * cols;
        for (int i = start; i < Math.min(shown.size(), start + rowsVisible * cols); i++) {
            Images.Pic p = Images.thumb(shown.get(i));
            if (p.state == Images.State.READY) ready++;
            else if (p.state == Images.State.LOADING || p.width == -1) loading++;
            else bad++;
        }
        return new int[]{ready, loading, bad};
    }

    /** Picks a picture by name (tests). */
    public void pickForTest(String name) {
        for (Folders.Entry e : entries()) if (e.name().equals(name)) pick(e, Images.thumb(e));
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        double mx = event.x(), my = event.y();
        if (event.button() == 0 && mx >= width - 9 && mx <= width - 3 && my >= TOP && my <= gridBottom && maxScroll() > 0) {
            draggingBar = true;
            dragBar(my);
            return true;
        }
        int i = cellAt(mx, my);
        if (event.button() == 0 && i >= 0 && i < shown.size()) {
            Folders.Entry e = shown.get(i);
            pick(e, Images.thumb(e));
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingBar) {
            dragBar(event.y());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingBar) {
            draggingBar = false;
            return true;
        }
        return super.mouseReleased(event);
    }

    /** Pictures (and videos) dropped on the window are added to your folders. */
    @Override
    public void onFilesDrop(List<java.nio.file.Path> paths) {
        DropImport.importFiles(paths);
    }

    private void dragBar(double my) {
        double t = (my - TOP) / Math.max(1.0, gridBottom - TOP);
        scroll = (int) Math.round(Math.clamp(t, 0, 1) * maxScroll());
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy != 0) {
            scroll = Math.clamp(scroll - (int) Math.signum(dy) * Math.max(1, (int) Math.round(Math.abs(dy))), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int k = event.key();
        if (k == com.mojang.blaze3d.platform.InputConstants.KEY_PAGEDOWN) {
            scroll = Math.min(maxScroll(), scroll + rowsVisible);
            return true;
        }
        if (k == com.mojang.blaze3d.platform.InputConstants.KEY_PAGEUP) {
            scroll = Math.max(0, scroll - rowsVisible);
            return true;
        }
        return super.keyPressed(event);
    }

    private int cellAt(double mx, double my) {
        if (my < TOP || my >= gridBottom || mx < gridLeft) return -1;
        int c = (int) ((mx - gridLeft) / (CELL_W + GAP)), r = (int) ((my - TOP) / (CELL_H + LABEL + GAP));
        if (c >= cols || r >= rowsVisible) return -1;
        int x = gridLeft + c * (CELL_W + GAP), y = TOP + r * (CELL_H + LABEL + GAP);
        if (mx > x + CELL_W || my > y + CELL_H + LABEL) return -1;
        return (scroll + r) * cols + c;
    }

    @Override
    public void tick() {
        super.tick();
        if (frame != null && frameEntity() == null) onClose(); // (the frame was broken)
    }

    // ---------------------------------------------------------------- drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        g.fill(0, 0, width, height, Ui.BACKDROP);
        g.fill(0, 0, width, 48, 0xF0141519);
        g.fill(0, height - 42, width, height, 0xF0141519);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        Images.pump();
        shown = entries();
        scroll = Math.clamp(scroll, 0, maxScroll());
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        String title = frame != null ? "Pick a picture" : "Gallery";
        g.text(font, title, 10, 11, Ui.TEXT, true);
        String count = !Images.listed(Folders.gallery()) ? "reading…" : shown.size() == total ? Ui.count(total, "picture", "pictures")
            : shown.size() + " of " + Ui.count(total, "picture", "pictures");
        g.text(font, count, 14 + font.width(title), 11, Ui.MUTED, false);
        // what a drop is doing / did
        boolean recentDrop = DropImport.busy || System.currentTimeMillis() - DropImport.statusAt < 6000;
        if (recentDrop) g.text(font, Ui.fit(font, DropImport.status, width - 240), 230, 32, DropImport.busy ? Ui.WARN : Ui.GOOD, false);
        // the grid
        int hover = cellAt(mouseX, mouseY);
        int start = scroll * cols;
        for (int r = 0; r < rowsVisible; r++) {
            for (int c = 0; c < cols; c++) {
                int i = start + r * cols + c;
                if (i >= shown.size()) break;
                Folders.Entry e = shown.get(i);
                int x = gridLeft + c * (CELL_W + GAP), y = TOP + r * (CELL_H + LABEL + GAP);
                boolean sel = e.name().equals(selected);
                g.fill(x, y, x + CELL_W, y + CELL_H, i == hover ? Ui.CELL_HOVER : Ui.CELL);
                Images.Pic p = Images.thumb(e);
                if (p.state == Images.State.READY && p.id != null) {
                    float a = p.width / (float) Math.max(1, p.height);
                    int bw = CELL_W - 4, bh = CELL_H - 4;
                    int w = bw, h = Math.round(bw / a);
                    if (h > bh) {
                        h = bh;
                        w = Math.round(bh * a);
                    }
                    int px = x + (CELL_W - w) / 2, py = y + (CELL_H - h) / 2;
                    g.blit(p.id, px, py, px + w, py + h, 0f, 1f, 0f, 1f);
                } else if (p.state == Images.State.FAILED && p.width != -1) {
                    g.centeredText(font, "?", x + CELL_W / 2, y + CELL_H / 2 - 4, Ui.BAD);
                } else {
                    // loading: a soft pulse
                    int a = (int) (40 + 30 * Math.sin(System.currentTimeMillis() / 250.0 + i));
                    g.fill(x + 2, y + 2, x + CELL_W - 2, y + CELL_H - 2, a << 24 | 0x5A6270);
                }
                if (sel) g.outline(x - 1, y - 1, CELL_W + 2, CELL_H + 2, Ui.ACCENT);
            }
        }
        if (shown.isEmpty() && Images.listed(Folders.gallery())) {
            if (total == 0) {
                g.centeredText(font, "No pictures yet.", width / 2, TOP + 30, Ui.TEXT);
                g.centeredText(font, "Drag some from your computer onto this window,", width / 2, TOP + 46, Ui.MUTED);
                g.centeredText(font, "or put them in your gallery folder (Open folder).", width / 2, TOP + 58, Ui.MUTED);
            } else g.centeredText(font, Ui.fit(font, "No pictures match \"" + query + "\"", width - 20), width / 2, TOP + 40, Ui.MUTED);
        }
        // scrollbar
        if (maxScroll() > 0) {
            int track = gridBottom - TOP;
            int knob = Math.max(16, track * rowsVisible / Math.max(1, rows()));
            int ky = TOP + (track - knob) * scroll / maxScroll();
            g.fill(width - 7, TOP, width - 4, gridBottom, 0x40FFFFFF);
            g.fill(width - 8, ky, width - 3, ky + knob, draggingBar ? Ui.ACCENT : 0xC0C8CDD4);
        }
        // the full name of the picture under the mouse, and what's chosen
        String foot = hover >= 0 && hover < shown.size() ? shown.get(hover).name()
            : !selected.isEmpty() ? (frame != null ? "In the frame: " : "The next frame you place shows: ") + selected
            : (frame != null ? "Click a picture to put it in the frame." : "Click a picture, then place a Picture Frame.") + " Drag pictures onto this window to add more.";
        g.text(font, Ui.fit(font, foot, width - 20), 10, height - 38, Ui.MUTED, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Frame size in blocks (1 - 48). */
    private final class SizeSlider extends AbstractSliderButton {
        SizeSlider(int x, int y, int w) {
            super(x, y, w, 20, Component.empty(), (size - 1) / 47.0);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Size: " + size + (size == 1 ? " block" : " blocks")));
        }

        @Override
        protected void applyValue() {
            size = 1 + (int) Math.round(value * 47);
            updateMessage();
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            super.onRelease(event);
            changed();
        }
    }
}
