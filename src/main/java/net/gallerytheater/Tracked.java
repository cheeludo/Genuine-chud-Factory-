package net.gallerytheater;

import net.gallerytheater.block.PictureFrameBlockEntity;
import net.gallerytheater.block.SpeakerBlockEntity;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.block.VideoScreenBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The frames, screens and speakers that are loaded right now, one list for the server and one for your game (so a
 * speaker can find the nearest screen, and a click on a big picture can find its frame).
 */
public final class Tracked {
    public static final Set<BlockEntity> SERVER = ConcurrentHashMap.newKeySet();
    public static final Set<BlockEntity> CLIENT = ConcurrentHashMap.newKeySet();
    /** Set by the client: open a frame's editor / a screen's controls. */
    public static Consumer<BlockPos> openFrame = p -> {
    }, openScreen = p -> {
    };

    private Tracked() {
    }

    public static Set<BlockEntity> of(Level level) {
        return level.isClientSide() ? CLIENT : SERVER;
    }

    public static <T extends BlockEntity> List<T> all(Level level, Class<T> type) {
        List<T> out = new ArrayList<>();
        for (BlockEntity be : of(level)) {
            if (type.isInstance(be) && be.getLevel() == level && !be.isRemoved()) out.add(type.cast(be));
        }
        return out;
    }

    /** The nearest Theater Screen (the one kind Speakers play for). */
    public static TheaterScreenBlockEntity nearestScreen(Level level, Vec3 at, double range) {
        return nearest(level, at, range, TheaterScreenBlockEntity.class);
    }

    /** The nearest Theater Screen or TV. */
    public static VideoScreenBlockEntity nearestVideoScreen(Level level, Vec3 at, double range) {
        return nearest(level, at, range, VideoScreenBlockEntity.class);
    }

    private static <T extends VideoScreenBlockEntity> T nearest(Level level, Vec3 at, double range, Class<T> type) {
        T best = null;
        double bd = range * range;
        for (T s : all(level, type)) {
            double d = s.screenCenter().distanceToSqr(at);
            double d2 = Vec3.atCenterOf(s.getBlockPos()).distanceToSqr(at);
            d = Math.min(d, d2);
            if (d <= bd) {
                bd = d;
                best = s;
            }
        }
        return best;
    }

    public static List<SpeakerBlockEntity> speakersOf(Level level, BlockPos screen) {
        List<SpeakerBlockEntity> out = new ArrayList<>();
        for (SpeakerBlockEntity s : all(level, SpeakerBlockEntity.class)) if (s.linkedTo(screen)) out.add(s);
        return out;
    }

    // ---------------------------------------------------------------- the big flat things on walls

    /** Where a flat thing hangs: its block, which way it faces, and its picture's edges (block units, from the block's middle). */
    public record Rect(BlockPos pos, Direction facing, float left, float right, float bottom, float top) {
        /** Does this point (on the wall behind it, or on its face) fall on the picture? */
        public boolean contains(Vec3 p) {
            Vec3 c = Vec3.atCenterOf(pos);
            Vec3 d = p.subtract(c);
            double depth = d.x * facing.getStepX() + d.z * facing.getStepZ();
            if (depth < -0.56 || depth > -0.3) return false;
            Direction l = facing.getClockWise();
            double lx = d.x * l.getStepX() + d.z * l.getStepZ();
            return lx >= -right && lx <= left && d.y >= bottom && d.y <= top;
        }
    }

    /** A picture W wide, H tall: centered on the block if it's smaller than a block, else standing on the block's bottom. */
    public static Rect rect(BlockPos pos, Direction facing, float w, float h) {
        float bottom = h >= 1 ? -0.5f : -h / 2, top = bottom + h;
        return new Rect(pos, facing, w / 2, w / 2, bottom, top);
    }

    public static InteractionResult useOnBigThing(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        // (whatever you hold: a click on a picture or a screen is for it, like a click on a chest. Sneak to place a
        // block against the wall behind it, as with a chest.)
        if (hand != InteractionHand.MAIN_HAND || player.isShiftKeyDown()) return InteractionResult.PASS;
        Vec3 p = hit.getLocation();
        if (level.getBlockEntity(hit.getBlockPos()) instanceof PictureFrameBlockEntity || level.getBlockEntity(hit.getBlockPos()) instanceof VideoScreenBlockEntity)
            return InteractionResult.PASS; // the block's own click
        for (BlockEntity be : of(level)) {
            if (be.getLevel() != level || be.isRemoved()) continue;
            if (Vec3.atCenterOf(be.getBlockPos()).distanceToSqr(p) > 120 * 120) continue;
            if (be instanceof PictureFrameBlockEntity f && f.rect().contains(p)) {
                if (level.isClientSide()) openFrame.accept(f.getBlockPos());
                return InteractionResult.SUCCESS;
            }
            if (be instanceof VideoScreenBlockEntity s && s.rect().contains(p)) {
                if (level.isClientSide()) openScreen.accept(s.getBlockPos());
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }
}
