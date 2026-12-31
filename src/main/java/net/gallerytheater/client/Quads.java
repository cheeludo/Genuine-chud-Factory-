package net.gallerytheater.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.ModContent;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

/** Flat quads facing out of a wall panel (local +x is your left as you look at it, +y up, -z towards you). */
@Environment(EnvType.CLIENT)
public final class Quads {
    public static final Identifier WHITE = ModContent.id("textures/misc/white.png");
    public static final int FULL_BRIGHT = 0xF000F0;

    private Quads() {
    }

    /** Front-facing quad from (xl, yt) at the top left (as you see it) to (xr, yb); uv (u0, v0) at the top left. */
    public static void front(PoseStack.Pose p, VertexConsumer vc, float xl, float xr, float yb, float yt, float z,
                             float u0, float v0, float u1, float v1, int light, int color) {
        vc.addVertex(p, xl, yb, z).setColor(color).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, -1);
        vc.addVertex(p, xr, yb, z).setColor(color).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, -1);
        vc.addVertex(p, xr, yt, z).setColor(color).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, -1);
        vc.addVertex(p, xl, yt, z).setColor(color).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, -1);
    }

    /** The same rectangle seen from behind (so the back of a big screen isn't see-through). */
    public static void back(PoseStack.Pose p, VertexConsumer vc, float xl, float xr, float yb, float yt, float z, int light, int color) {
        vc.addVertex(p, xl, yt, z).setColor(color).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, 1);
        vc.addVertex(p, xr, yt, z).setColor(color).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, 1);
        vc.addVertex(p, xr, yb, z).setColor(color).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, 1);
        vc.addVertex(p, xl, yb, z).setColor(color).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, 0, 0, 1);
    }

    /**
     * A band round a rectangle: the outer rectangle (xl..xr, yb..yt) without the inner one (il..ir, ib..it), as up to
     * four strips. Nothing overlaps, so a frame, its mat and its picture can all lie in one plane (no flicker from far away).
     */
    public static void ring(PoseStack.Pose p, VertexConsumer vc, float xl, float xr, float yb, float yt, float il, float ir, float ib, float it,
                            float z, int light, int color) {
        final float e = 1e-4f;
        il = Math.clamp(il, xr, xl);
        ir = Math.clamp(ir, xr, xl);
        ib = Math.clamp(ib, yb, yt);
        it = Math.clamp(it, yb, yt);
        if (yt - it > e) front(p, vc, xl, xr, it, yt, z, 0, 0, 1, 1, light, color); // above
        if (ib - yb > e) front(p, vc, xl, xr, yb, ib, z, 0, 0, 1, 1, light, color); // below
        if (xl - il > e && it - ib > e) front(p, vc, xl, il, ib, it, z, 0, 0, 1, 1, light, color); // on your left
        if (ir - xr > e && it - ib > e) front(p, vc, ir, xr, ib, it, z, 0, 0, 1, 1, light, color); // on your right
    }

    /** The four thin sides of a panel that stands off the wall: from its face (z0) back to z1. Seen from either side. */
    public static void sides(PoseStack.Pose p, VertexConsumer vc, float xl, float xr, float yb, float yt, float z0, float z1, int light, int color) {
        side(p, vc, xl, yb, xl, yt, z0, z1, 1, 0, light, color);
        side(p, vc, xr, yt, xr, yb, z0, z1, -1, 0, light, color);
        side(p, vc, xl, yt, xr, yt, z0, z1, 0, 1, light, color);
        side(p, vc, xr, yb, xl, yb, z0, z1, 0, -1, light, color);
    }

    private static void side(PoseStack.Pose p, VertexConsumer vc, float xa, float ya, float xb, float yb, float z0, float z1, float nx, float ny, int light, int color) {
        for (int pass = 0; pass < 2; pass++) {
            // (both ways round, so it shows whichever way the game culls)
            float[][] v = pass == 0 ? new float[][]{{xa, ya, z0}, {xb, yb, z0}, {xb, yb, z1}, {xa, ya, z1}} : new float[][]{{xa, ya, z1}, {xb, yb, z1}, {xb, yb, z0}, {xa, ya, z0}};
            for (float[] q : v) vc.addVertex(p, q[0], q[1], q[2]).setColor(color).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, nx, ny, 0);
        }
    }

    /** Fits a picture of aspect a (w/h) inside a box bw x bh: {width, height}. */
    public static float[] fit(float a, float bw, float bh) {
        float w = bw, h = bw / a;
        if (h > bh) {
            h = bh;
            w = bh * a;
        }
        return new float[]{w, h};
    }

    /** A rotation for a panel facing this way. */
    public static org.joml.Matrix4f facing(net.minecraft.core.Direction facing) {
        return new org.joml.Matrix4f().rotationY((float) Math.toRadians(-facing.toYRot() + 180));
    }
}
