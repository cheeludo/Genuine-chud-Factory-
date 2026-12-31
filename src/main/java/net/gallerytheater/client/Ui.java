package net.gallerytheater.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The look shared by the mod's screens: dark panels, light text, one blue accent. */
@Environment(EnvType.CLIENT)
public final class Ui {
    public static final int BACKDROP = 0xD00E0F12, PANEL = 0xF01A1C21, PANEL_EDGE = 0xFF2E323A, TEXT = 0xFFEDEFF2, MUTED = 0xFF9BA3AE,
        ACCENT = 0xFF5AB4E6, GOOD = 0xFF8FD9A8, WARN = 0xFFF2C46D, BAD = 0xFFF08A8A, CELL = 0xFF23262C, CELL_HOVER = 0xFF2F343C;

    private Ui() {
    }

    public static void panel(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        g.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, PANEL_EDGE);
        g.fill(x0, y0, x1, y1, PANEL);
    }

    /** "1:05" / "1:02:05". */
    public static String time(double seconds) {
        long t = Math.max(0, (long) Math.floor(seconds));
        long h = t / 3600, m = t / 60 % 60, s = t % 60;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s) : String.format(java.util.Locale.ROOT, "%d:%02d", m, s);
    }

    /** Cuts text to fit a width, with "…". */
    public static String fit(Font font, String s, int w) {
        if (font.width(s) <= w) return s;
        return font.plainSubstrByWidth(s, Math.max(0, w - font.width("…"))) + "…";
    }

    /** Cuts text to fit a width, keeping its end ("…\\Videos\\Cats": the end of a folder's path is what tells folders apart). */
    public static String fitTail(Font font, String s, int w) {
        if (font.width(s) <= w) return s;
        int room = Math.max(0, w - font.width("…"));
        int from = s.length();
        while (from > 0 && font.width(s.substring(from - 1)) <= room) from--;
        return "…" + s.substring(from);
    }

    public static String count(int n, String one, String many) {
        return String.format(java.util.Locale.ROOT, "%,d", n) + " " + (n == 1 ? one : many);
    }
}
