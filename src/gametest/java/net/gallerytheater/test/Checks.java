package net.gallerytheater.test;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.gallerytheater.GalleryTheater;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.phys.Vec3;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Verdicts, pictures and pixel checks for the game test. */
final class Checks {
    static int passed, failed;
    static final List<String> FAILED = new ArrayList<>();

    private Checks() {
    }

    static boolean check(String name, boolean ok, Object detail) {
        GalleryTheater.LOGGER.info("GT CHECK {} {} {}", name, detail, ok ? "PASS" : "FAIL");
        if (ok) passed++;
        else {
            failed++;
            FAILED.add(name);
        }
        return ok;
    }

    static void note(String msg, Object... args) {
        GalleryTheater.LOGGER.info("GT NOTE " + msg, args);
    }

    /** A picture of the game; returns it (null if it couldn't be read). */
    static BufferedImage shot(ClientGameTestContext ctx, String name) {
        try {
            Path p = ctx.takeScreenshot(name);
            return ImageIO.read(p.toFile());
        } catch (Exception e) {
            note("screenshot {} unreadable: {}", name, e.toString());
            return null;
        }
    }

    /** Where a point of the world shows in a picture taken through your eyes now: {x, y} pixels, or null if behind you. */
    static int[] project(ClientGameTestContext ctx, Vec3 p, BufferedImage img) {
        double[] cam = ctx.computeOnClient(mc -> {
            Vec3 e = mc.player.getEyePosition();
            return new double[]{e.x, e.y, e.z, mc.player.getYRot(), mc.player.getXRot(), mc.options.fov().get()};
        });
        double yaw = Math.toRadians(cam[3]), pitch = Math.toRadians(cam[4]);
        Vec3 f = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        Vec3 r = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3 u = r.cross(f);
        Vec3 d = p.subtract(cam[0], cam[1], cam[2]);
        double z = d.dot(f);
        if (z <= 0.01) return null;
        double t = Math.tan(Math.toRadians(cam[5]) / 2), aspect = img.getWidth() / (double) img.getHeight();
        double sx = img.getWidth() / 2.0 * (1 + d.dot(r) / z / t / aspect), sy = img.getHeight() / 2.0 * (1 - d.dot(u) / z / t);
        return new int[]{(int) Math.round(sx), (int) Math.round(sy)};
    }

    /** The average colour of a small square around a pixel. */
    static int[] rgb(BufferedImage img, int[] at, int r) {
        long R = 0, G = 0, B = 0;
        int n = 0;
        for (int y = at[1] - r; y <= at[1] + r; y++) for (int x = at[0] - r; x <= at[0] + r; x++) {
            if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) continue;
            int c = img.getRGB(x, y);
            R += c >> 16 & 255;
            G += c >> 8 & 255;
            B += c & 255;
            n++;
        }
        return n == 0 ? new int[]{-1, -1, -1} : new int[]{(int) (R / n), (int) (G / n), (int) (B / n)};
    }

    static String hex(int[] c) {
        return String.format("#%02X%02X%02X", Math.max(0, c[0]), Math.max(0, c[1]), Math.max(0, c[2]));
    }

    /** How many distinct-ish colours a region has (a video vs a flat screen). */
    static int variety(BufferedImage img, int x0, int y0, int x1, int y1) {
        java.util.Set<Integer> s = new java.util.HashSet<>();
        for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y += 3)
            for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x += 3) s.add(img.getRGB(x, y) >> 4 & 0x0F0F0F);
        return s.size();
    }

    /** Window pixels per unit of the open screen (the mouse is moved in window pixels). */
    private static double[] scale(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> new double[]{mc.getWindow().getScreenWidth() / (double) mc.getWindow().getGuiScaledWidth(),
            mc.getWindow().getScreenHeight() / (double) mc.getWindow().getGuiScaledHeight()});
    }

    /** Clicks a button of the open screen by its text, with the real mouse (the left button, as the game numbers it). */
    static boolean click(ClientGameTestContext ctx, String label) {
        double[] at = ctx.computeOnClient(mc -> {
            Screen s = mc.gui.screen();
            if (s == null) return null;
            for (var c : s.children()) {
                if (c instanceof AbstractWidget w && w.getMessage().getString().equals(label) && w.active) return new double[]{w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
            }
            return null;
        });
        if (at == null) {
            note("no button \"{}\" on the screen", label);
            return false;
        }
        clickAt(ctx, at[0], at[1]);
        return true;
    }

    /** Clicks a spot of the open screen (in the screen's own units) with the real mouse. */
    static void clickAt(ClientGameTestContext ctx, double x, double y) {
        double[] g = scale(ctx);
        ctx.getInput().setCursorPos(x * g[0], y * g[1]);
        ctx.waitTick();
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(2);
    }

    /** Presses the mouse at one spot of the open screen, moves it to another, and lets go. */
    static void drag(ClientGameTestContext ctx, double x0, double y0, double x1, double y1) {
        double[] g = scale(ctx);
        ctx.getInput().setCursorPos(x0 * g[0], y0 * g[1]);
        ctx.waitTick();
        ctx.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTick();
        for (int i = 1; i <= 4; i++) {
            ctx.getInput().setCursorPos((x0 + (x1 - x0) * i / 4.0) * g[0], (y0 + (y1 - y0) * i / 4.0) * g[1]);
            ctx.waitTick();
        }
        ctx.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(2);
    }

    /** Moves the mouse out of the way (no button lit up, no tooltip), then takes a picture of the screen. */
    static BufferedImage uiShot(ClientGameTestContext ctx, String name) {
        ctx.getInput().setCursorPos(1, 1);
        ctx.waitTicks(2);
        return shot(ctx, name);
    }

    static List<String> buttons(Minecraft mc) {
        List<String> out = new ArrayList<>();
        Screen s = mc.gui.screen();
        if (s != null) for (var c : s.children()) if (c instanceof AbstractWidget w) out.add(w.getMessage().getString());
        return out;
    }

    /** Waits (up to max ticks) for something to come true; returns the ticks waited (max if it never did). Never fails. */
    static int until(ClientGameTestContext ctx, java.util.function.Predicate<Minecraft> p, int max) {
        for (int t = 0; t < max; t++) {
            if (ctx.computeOnClient(p::test)) return t;
            ctx.waitTick();
        }
        return max;
    }

    static int threads(String prefix) {
        int n = 0;
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.isAlive() && t.getName().startsWith(prefix)) n++;
        return n;
    }
}
