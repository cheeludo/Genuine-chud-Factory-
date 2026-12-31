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
