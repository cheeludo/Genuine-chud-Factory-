package net.gallerytheater.client.theater;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.ModContent;
import net.gallerytheater.block.ScreenShape;
import net.gallerytheater.block.TvBlockEntity;
import net.gallerytheater.block.VideoScreenBlockEntity;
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

/** A video screen (the theater or a TV): a thin dark bezel and the video (fitted, black round a different shape), glowing. */
@Environment(EnvType.CLIENT)
public class TheaterRenderer implements BlockEntityRenderer<VideoScreenBlockEntity, TheaterRenderer.State> {
    private static final Identifier IDLE = ModContent.id("textures/screen/idle.png"), IDLE_TV = ModContent.id("textures/screen/idle_tv.png"),
        MISSING = ModContent.id("textures/screen/missing.png"), AUDIO = ModContent.id("textures/screen/audio.png"), LOADING = ModContent.id("textures/screen/loading.png");
    /** The mod's own pictures for a screen with no video are 16:9. */
    private static final float STILL_ASPECT = 16f / 9f;

    public static class State extends BlockEntityRenderState {
        Direction facing = Direction.NORTH;
        float w = 24, h = 13.5f;
        Identifier pic, still;
        float aspect = 16 / 9f;
        boolean tv;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public boolean shouldRenderOffScreen() {
        return true; // the picture reaches far past its block
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    @Override
    public void extractRenderState(VideoScreenBlockEntity be, State state, float partialTick, Vec3 cameraPos, ModelFeatureRenderer.CrumblingOverlay crumbling) {
        BlockEntityRenderState.extractBase(be, state, crumbling);
        state.facing = be.facing();
        state.w = be.screenWidth();
        state.h = be.screenHeight();
        state.tv = be.isTv();
        state.pic = null;
        state.still = state.tv ? IDLE_TV : IDLE;
        Playback p = TheaterClient.get(be.getBlockPos());
        if (p == null) return;
        p.upload();
        String st = p.status;
        if (p.texture() != null && !be.video.isEmpty() && !st.equals("missing") && !st.equals("noffmpeg") && !st.equals("audio")) {
            state.pic = p.texture();
            state.aspect = p.textureWidth() / (float) Math.max(1, p.textureHeight());
            // a TV on Auto takes the shape of the picture it has right now
            if (be instanceof TvBlockEntity tv && tv.shape == ScreenShape.AUTO) {
                float[] d = ScreenShape.dims(tv.width, ScreenShape.clampAspect(state.aspect));
                state.w = d[0];
                state.h = d[1];
            }
        } else {
            state.still = switch (st) {
                case "missing", "noffmpeg" -> MISSING;
                case "audio" -> AUDIO;
                case "loading" -> LOADING;
                default -> state.tv ? IDLE_TV : IDLE;
            };
        }
    }

    /** How far a screen's face stands off the wall (blocks). */
    public static final float DEPTH = 2.0f / 16.0f;

    @Override
    public void submit(State s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(Quads.facing(s.facing));
        pose.translate(0, 0, 0.5 - DEPTH - 0.004); // (its face stands this far off the wall; its mount is behind it)
        final int light = s.lightCoords; // (the bezel is lit like the room; the picture glows)
        float W = s.w, H = s.h;
        float bez = s.tv ? Math.clamp(Math.max(W, H) * 0.012f, 0.03f, 0.2f) : Math.clamp(W * 0.008f, 0.06f, 0.35f);
        // the picture: it stands on the block's bottom when it's taller than a block, else it's centred in it
        float il = W / 2, ir = -W / 2, ib = H >= 1 ? -0.5f : -H / 2, it = ib + H;
        // the bezel goes round it
        float xl = il + bez, xr = ir - bez, yb = ib - bez, yt = it + bez;
        final Identifier tex = s.pic != null ? s.pic : s.still;
        float[] f = Quads.fit(s.pic != null ? s.aspect : STILL_ASPECT, il - ir, it - ib);
        float cx = (il + ir) / 2, cy = (ib + it) / 2;
        final float pl = cx + f[0] / 2, pr = cx - f[0] / 2, pb = cy - f[1] / 2, pt = cy + f[1] / 2;
        // bezel, black round a picture of another shape, and the picture: side by side in one plane (nothing flickers from far away)
        collector.submitCustomGeometry(pose, RenderTypes.entityCutout(Quads.WHITE), (p, vc) -> {
            Quads.ring(p, vc, xl, xr, yb, yt, il, ir, ib, it, 0, light, 0xFF1B1B1E);
            Quads.ring(p, vc, il, ir, ib, it, pl, pr, pb, pt, 0, light, 0xFF000000);
            Quads.sides(p, vc, xl, xr, yb, yt, 0, DEPTH, light, 0xFF141416);
            Quads.back(p, vc, xl, xr, yb, yt, DEPTH, light, 0xFF141416);
        });
        // (drawn like a map or a sign's text: no shading, so the colours are the video's own whichever way the screen faces)
        collector.submitCustomGeometry(pose, RenderTypes.text(tex), (p, vc) -> Quads.front(p, vc, pl, pr, pb, pt, 0, 0, 0, 1, 1, Quads.FULL_BRIGHT, -1));
        pose.popPose();
    }
}
