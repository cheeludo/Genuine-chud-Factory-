package net.gallerytheater.block;

import net.gallerytheater.ModContent;
import net.gallerytheater.Tracked;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Which picture a frame shows (its path inside the gallery folder), how big, the frame style and the slideshow. */
public class PictureFrameBlockEntity extends BlockEntity {
    public static final int MAX_SIZE = 48;
    public static final String[] STYLES = {"Wood", "Gold", "Black", "White", "No frame"};
    public static final int[] SLIDES = {0, 5, 10, 30, 60, 300};
    public String image = "";
    public int size = 1, style, slideSec;
    /**
     * The picture's width / height (the frame's shape; a slideshow's other pictures fit inside it). 0: not known yet
     * (the game that shows the picture tells the server once it has read it).
     */
    public float aspect = 1;

    private static float cleanAspect(float a) {
        return Float.isFinite(a) && a > 0 ? Math.clamp(a, 0.1f, 10f) : 0;
    }

    public PictureFrameBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.FRAME_BE, pos, state);
    }

    public void set(String image, int size, int style, int slideSec, float aspect) {
        this.image = image == null ? "" : image;
        this.size = Math.clamp(size, 1, MAX_SIZE);
        this.style = Math.floorMod(style, STYLES.length);
        this.slideSec = Math.clamp(slideSec, 0, 3600);
        this.aspect = cleanAspect(aspect);
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    /** The shape of the picture it shows, told by a game that has read it (only while it isn't known). */
    public void learnAspect(String ofImage, float a) {
        if (aspect > 0 || !image.equals(ofImage) || cleanAspect(a) <= 0) return;
        aspect = cleanAspect(a);
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public Direction facing() {
        BlockState st = getBlockState();
        return st.hasProperty(WallPanelBlock.FACING) ? st.getValue(WallPanelBlock.FACING) : Direction.NORTH;
    }

    /** Picture size in blocks (the frame's border is around it). */
    public float pictureWidth() {
        return size;
    }

    public float pictureHeight() {
        return size / (aspect > 0 ? aspect : 1);
    }

    public Tracked.Rect rect() {
        float b = border();
        return Tracked.rect(worldPosition, facing(), pictureWidth() + 2 * b, pictureHeight() + 2 * b);
    }

    /** The frame's border width in blocks. */
    public float border() {
        if (style == 4) return 0;
        return Math.min(0.5f, 0.05f + 0.025f * size);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        image = input.getStringOr("Image", "");
        size = Math.clamp(input.getIntOr("Size", 1), 1, MAX_SIZE);
        style = Math.floorMod(input.getIntOr("Style", 0), STYLES.length);
        slideSec = Math.clamp(input.getIntOr("Slide", 0), 0, 3600);
        aspect = cleanAspect(input.getFloatOr("Aspect", 1f));
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("Image", image);
        output.putInt("Size", size);
        output.putInt("Style", style);
        output.putInt("Slide", slideSec);
        output.putFloat("Aspect", aspect);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }
}
