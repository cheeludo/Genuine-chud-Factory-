package net.gallerytheater.client.theater;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.ModContent;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.client.Quads;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** The giant screen: a thin dark bezel, the video (fitted, black bars round a different shape), glowing. */
@Environment(EnvType.CLIENT)
public class TheaterRenderer implements BlockEntityRenderer<TheaterScreenBlockEntity, TheaterRenderer.State> {
    private static final Identifier IDLE = ModContent.id("textures/screen/idle.png"), MISSING = ModContent.id("textures/screen/missing.png"),
        AUDIO = ModContent.id("textures/screen/audio.png"), LOADING = ModContent.id("textures/screen/loading.png");

    public static class State extends BlockEntityRenderState {
        Direction facing = Direction.NORTH;
        float w = 24, h = 13.5f;
        Identifier pic, still;
        float aspect = 16 / 9f;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    public boolean shouldRenderOffScreen() {
        return true;
    }

    public int getViewDistance() {
        return 256;
    }

    @Override
    public void extractRenderState(TheaterScreenBlockEntity be, State state, float partialTick, Vec3 cameraPos, ModelFeatureRenderer.CrumblingOverlay crumbling) {
        BlockEntityRenderState.extractBase(be, state, crumbling);
        state.facing = be.facing();
        state.w = be.screenWidth();
        state.h = be.screenHeight();
        state.pic = null;
        state.still = IDLE;
        Playback p = TheaterClient.get(be.getBlockPos());
        if (p == null) return;
        p.upload();
        String st = p.status;
        if (p.texture() != null && !be.video.isEmpty() && !st.equals("missing") && !st.equals("noffmpeg")) {
            state.pic = p.texture();
            state.aspect = p.textureWidth() / (float) Math.max(1, p.textureHeight());
        } else {
            state.still = switch (st) {
                case "missing", "noffmpeg" -> MISSING;
                case "audio" -> AUDIO;
                case "loading" -> LOADING;
                default -> IDLE;
            };
        }
        if (st.equals("audio")) {
            state.pic = null;
            state.still = AUDIO;
        }
    }

    @Override
    public void submit(State s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(Quads.facing(s.facing));
        pose.translate(0, 0, 0.5 - 2.05 / 16.0);
        final int light = Quads.FULL_BRIGHT;
        float W = s.w, H = s.h, bez = Math.clamp(W * 0.008f, 0.06f, 0.35f);
        float xl = W / 2, xr = -W / 2, yb = -0.5f, yt = yb + H;
        float il = xl - bez, ir = xr + bez, ib = yb + bez, it = yt - bez;
        collector.submitCustomGeometry(pose, RenderTypes.entityCutout(Quads.WHITE), (p, vc) -> {
            Quads.front(p, vc, xl, xr, yb, yt, 0.004f, 0, 0, 1, 1, light, 0xFF1B1B1E);
            Quads.front(p, vc, il, ir, ib, it, 0.002f, 0, 0, 1, 1, light, 0xFF000000);
            Quads.back(p, vc, xl, xr, yb, yt, 2.0f / 16.0f, light, 0xFF141416);
        });
        if (s.pic != null) {
            float[] f = Quads.fit(s.aspect, il - ir, it - ib);
            float cx = (il + ir) / 2, cy = (ib + it) / 2;
            float pl = cx + f[0] / 2, pr = cx - f[0] / 2, pb = cy - f[1] / 2, pt = cy + f[1] / 2;
            collector.submitCustomGeometry(pose, RenderTypes.entityCutout(s.pic), (p, vc) -> Quads.front(p, vc, pl, pr, pb, pt, 0, 0, 0, 1, 1, light, -1));
        } else {
            Identifier still = s.still;
            collector.submitCustomGeometry(pose, RenderTypes.entityCutout(still), (p, vc) -> Quads.front(p, vc, il, ir, ib, it, 0, 0, 0, 1, 1, light, -1));
        }
        pose.popPose();
    }
}
