package net.gallerytheater.block;

import net.gallerytheater.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * A TV: a small, light screen with its own folder of videos and built-in speakers. Its picture takes the shape of the
 * video it plays (wide or tall), unless the shape is locked.
 */
public class TvBlockEntity extends VideoScreenBlockEntity {
    public static final int MIN_SIZE = 1, MAX_SIZE = 32;
    public static final String[] SHAPES = {"Auto", "Wide", "Tall"};
    /** The folder it plays: a full path, or a name inside the main videos folder. Empty: none chosen yet. */
    public String folder = "";
    public int shape;
    /** The playing video's width / height (told by the game that plays it), for the Auto shape. */
    public float aspect = ScreenShape.WIDE;

    public TvBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.TV_BE, pos, state, 2);
    }

    @Override
    public boolean isTv() {
        return true;
    }

    @Override
    public int minWidth() {
        return MIN_SIZE;
    }

    @Override
    public int maxWidth() {
        return MAX_SIZE;
    }

    /** The picture's width / height as shown. */
    public float shownAspect() {
        return ScreenShape.aspect(shape, aspect);
    }

    @Override
    public float screenWidth() {
        return ScreenShape.dims(width, shownAspect())[0];
    }

    @Override
    public float screenHeight() {
        return ScreenShape.dims(width, shownAspect())[1];
    }

    /** A new folder: whatever was playing stops (the game that set it then starts the folder's first video). */
    public void setFolder(String f) {
        folder = f == null ? "" : f.trim();
        video = "";
        playing = false;
        posMs = 0;
        anchorMs = now();
        changed(true);
    }

    public void setShape(int s) {
        shape = Math.floorMod(s, SHAPES.length);
        changed(false);
    }

    public void setAspect(float a) {
        float c = ScreenShape.clampAspect(a);
        if (Math.abs(c - aspect) < 0.004f) return;
        aspect = c;
        changed(false);
    }

    @Override
    protected void loadExtra(ValueInput input) {
        folder = input.getStringOr("Folder", "");
        shape = Math.floorMod(input.getIntOr("Shape", 0), SHAPES.length);
        aspect = ScreenShape.clampAspect(input.getFloatOr("Aspect", ScreenShape.WIDE));
    }

    @Override
    protected void saveExtra(ValueOutput output) {
        output.putString("Folder", folder);
        output.putInt("Shape", shape);
        output.putFloat("Aspect", aspect);
    }
}
