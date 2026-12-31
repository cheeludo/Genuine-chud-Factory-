package net.gallerytheater.client.gallery;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.block.PictureFrameBlockEntity;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.Folders;
import net.gallerytheater.client.Quads;
import net.gallerytheater.client.theater.TheaterClient;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** A Picture Frame: the frame around the picture's box, and the picture fitted inside it. */
@Environment(EnvType.CLIENT)
public class FrameRenderer implements BlockEntityRenderer<PictureFrameBlockEntity, FrameRenderer.State> {
    /** Frame colours: wood, gold, black, white. */
    private static final int[] FRAME = {0xFF5B3A22, 0xFFC9A23B, 0xFF151515, 0xFFEDEDED};
    private static final int[] LIP = {0xFF3E2716, 0xFF8E6E1E, 0xFF2A2A2A, 0xFFCFCFCF};

    public static class State extends BlockEntityRenderState {
        Direction facing = Direction.NORTH;
        float w = 1, h = 1, border;
        int style;
        Identifier pic;
        float picAspect = 1;
        boolean empty, loading;
        /** Tests: which picture it shows now. */
        public String showing = "";
    }

    /** Tests: what each frame showed last (by position). */
    public static final java.util.Map<net.minecraft.core.BlockPos, String> SHOWING = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public boolean shouldRenderOffScreen() {
        return true; // a big picture reaches far past its block
    }

    @Override
    public int getViewDistance() {
        return 192;
    }

    /** Which picture a frame shows now: its own, or the slideshow's turn. */
    public static String current(PictureFrameBlockEntity be) {
        if (be.slideSec <= 0 || be.image.isEmpty()) return be.image;
        List<Folders.Entry> album = Images.album(be.image);
        if (album.size() < 2) return be.image;
        int start = 0;
        for (int i = 0; i < album.size(); i++) if (album.get(i).name().equals(be.image)) start = i;
        long step = System.currentTimeMillis() / 1000 / be.slideSec;
        return album.get((int) ((start + step) % album.size())).name();
    }

    @Override
    public void extractRenderState(PictureFrameBlockEntity be, State state, float partialTick, Vec3 cameraPos, ModelFeatureRenderer.CrumblingOverlay crumbling) {
        BlockEntityRenderState.extractBase(be, state, crumbling);
        state.facing = be.facing();
        state.w = be.pictureWidth();
        state.h = be.pictureHeight();
        state.border = be.border();
        state.style = be.style;
        state.empty = be.image.isEmpty();
        state.pic = null;
        state.loading = false;
        if (state.empty) return;
        String name = current(be);
        state.showing = name;
        SHOWING.put(be.getBlockPos().immutable(), name);
        Images.Pic p = Images.frame(name, Images.pixelsFor(be.size));
        if (p == null) return;
        if (p.state != Images.State.READY || p.id == null) {
            Images.Pic any = Images.anyReady(name);
            if (any != null && any.id != null) p = any;
        }
        if (p.state == Images.State.READY && p.id != null) {
            state.pic = p.id;
            state.picAspect = p.width / (float) Math.max(1, p.height);
            if (be.aspect <= 0 && name.equals(be.image)) {
                // the frame doesn't know its picture's shape yet (it was hung before the picture was read): it takes
                // the picture's, and the server is told so it's kept
                float a = Math.clamp(state.picAspect, 0.1f, 10f);
                state.h = be.size / a;
                tellAspect(be, a);
            }
        } else state.loading = p.state == Images.State.LOADING;
    }

    private static final java.util.Map<BlockPos, Long> TOLD = new java.util.HashMap<>();

    private static void tellAspect(PictureFrameBlockEntity be, float aspect) {
        long now = System.currentTimeMillis();
        Long last = TOLD.get(be.getBlockPos());
        if (last != null && now - last < 2000) return;
        if (TOLD.size() > 4096) TOLD.clear();
        TOLD.put(be.getBlockPos().immutable(), now);
        TheaterClient.send(be.getBlockPos(), "frame_aspect", be.image, Math.round(aspect * 1000));
    }

    /** How far the frame's face stands off the wall (blocks). */
    public static final float DEPTH = 1.0f / 16.0f;

    @Override
    public void submit(State s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(Quads.facing(s.facing));
        // (its face stands this far off the wall, its mount behind it; a small picture a hair further out than a big
        // one, so a small one hung over a big one shows in front of it)
        pose.translate(0, 0, 0.5 - DEPTH - 0.004 - 0.02 * (1 - Math.min(s.w, 48f) / 48f));
        // the frame is lit like the room; the picture glows (its own colours, at any hour) or is lit like the room too
        final boolean glow = Config.get().glowingPictures;
        final int light = s.lightCoords;
        float b = s.border, W = s.w + 2 * b, H = s.h + 2 * b;
        // the whole thing stands on the block's bottom when it's bigger than a block, else it's centred
        float bottom = H >= 1 ? -0.5f : -H / 2, top = bottom + H;
        float xl = W / 2, xr = -W / 2;
        float ib = bottom + b, it = top - b, il = xl - b, ir = xr + b;
        final int style = s.style;
        // where the picture goes (fitted inside the frame; a slideshow's other shapes get the mat round them)
        final boolean has = s.pic != null;
        float[] f = has ? Quads.fit(s.picAspect, s.w, s.h) : new float[]{0, 0};
        float cx = (il + ir) / 2, cy = (ib + it) / 2;
        final float pl = cx + f[0] / 2, pr = cx - f[0] / 2, pb = cy - f[1] / 2, pt = cy + f[1] / 2;
        final int mat = s.empty ? 0xFF8A8A8A : 0xFF0C0C0C;
        // everything lies in one plane, side by side (frame, lip, mat, picture): nothing to flicker from far away
        collector.submitCustomGeometry(pose, RenderTypes.entityCutout(Quads.WHITE), (p, vc) -> {
            if (style < 4) {
                float lip = Math.min(b * 0.35f, 0.08f);
                Quads.ring(p, vc, xl, xr, bottom, top, il + lip, ir - lip, ib - lip, it + lip, 0, light, FRAME[style]);
                Quads.ring(p, vc, il + lip, ir - lip, ib - lip, it + lip, il, ir, ib, it, 0, light, LIP[style]);
            }
            if (has) Quads.ring(p, vc, il, ir, ib, it, pl, pr, pb, pt, 0, light, mat);
            else Quads.front(p, vc, il, ir, ib, it, 0, 0, 0, 1, 1, light, mat);
            // its thin sides and its back (it stands a little off the wall)
            Quads.sides(p, vc, xl, xr, bottom, top, 0, DEPTH, light, style < 4 ? LIP[style] : 0xFF0C0C0C);
            Quads.back(p, vc, xl, xr, bottom, top, DEPTH, light, 0xFF2A2A2A);
        });
        if (has) {
            // (glowing: drawn like a map or a sign's text, with no shading, so the colours are the photo's own)
            if (glow) collector.submitCustomGeometry(pose, RenderTypes.text(s.pic), (p, vc) -> Quads.front(p, vc, pl, pr, pb, pt, 0, 0, 0, 1, 1, Quads.FULL_BRIGHT, -1));
            else collector.submitCustomGeometry(pose, RenderTypes.entityCutout(s.pic), (p, vc) -> Quads.front(p, vc, pl, pr, pb, pt, 0, 0, 0, 1, 1, light, -1));
        }
        pose.popPose();
    }
}
