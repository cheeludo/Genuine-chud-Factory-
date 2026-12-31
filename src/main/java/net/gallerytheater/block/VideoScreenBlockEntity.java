package net.gallerytheater.block;

import net.gallerytheater.Tracked;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * A screen that plays videos (the Theater Screen, or a TV): which video (its name in the screen's folder), playing or
 * paused, and where in it. The server keeps the time; every game that sees the screen plays the same moment.
 */
public abstract class VideoScreenBlockEntity extends BlockEntity {
    public static final String[] MODES = {"Play next", "Repeat", "Stop at end"};
    public String video = "";
    public boolean playing;
    /** The position (ms) at {@link #anchorMs} (this computer's clock). */
    public long posMs, anchorMs = System.currentTimeMillis();
    /** The picture's size in blocks (the theater: its width; a TV: its longer side). */
    public int width;
    public int volume = 80, mode;
    /** Goes up each time the timeline changes (play, pause, skip, seek, next): games restart their players on it. */
    public long serial;

    protected VideoScreenBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state, int width) {
        super(type, pos, state);
        this.width = width;
    }

    public abstract int minWidth();

    public abstract int maxWidth();

    /** The picture's size in blocks. */
    public abstract float screenWidth();

    public abstract float screenHeight();

    /** A TV (its own folder, built-in speakers) rather than the theater? */
    public boolean isTv() {
        return false;
    }

    public static long now() {
        return System.currentTimeMillis();
    }

    /** Where the video is right now, in ms. */
    public long positionNow() {
        return playing ? posMs + Math.max(0, now() - anchorMs) : posMs;
    }

    public Direction facing() {
        BlockState st = getBlockState();
        return st.hasProperty(WallPanelBlock.FACING) ? st.getValue(WallPanelBlock.FACING) : Direction.NORTH;
    }

    public Tracked.Rect rect() {
        return Tracked.rect(worldPosition, facing(), screenWidth(), screenHeight());
    }

    /** The picture's bottom edge (world y): it stands on the block's bottom when taller than a block, else it's centred. */
    public double screenBottom() {
        float h = screenHeight();
        return worldPosition.getY() + (h >= 1 ? 0 : 0.5 - h / 2);
    }

    /** The middle of the picture, in the world. */
    public Vec3 screenCenter() {
        return screenPoint(0, 0.5);
    }

    /** A point on the screen: across from -1 (your left as you face it) to 1, up from 0 (bottom) to 1. */
    public Vec3 screenPoint(double across, double up) {
        Vec3 c = Vec3.atCenterOf(worldPosition);
        Direction f = facing();
        Direction left = f.getClockWise();
        double a = -across * screenWidth() / 2; // +across = your right = -left
        return new Vec3(c.x - f.getStepX() * 0.4 + left.getStepX() * a, screenBottom() + up * screenHeight(), c.z - f.getStepZ() * 0.4 + left.getStepZ() * a);
    }

    // ---------------------------------------------------------------- changes (server)

    protected void changed(boolean timeline) {
        if (timeline) serial++;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public void play(String file, long fromMs) {
        video = file == null ? "" : file;
        posMs = Math.max(0, fromMs);
        anchorMs = now();
        playing = !video.isEmpty();
        changed(true);
    }

    public void pause() {
        posMs = positionNow();
        anchorMs = now();
        playing = false;
        changed(true);
    }

    public void resume() {
        if (video.isEmpty()) return;
        anchorMs = now();
        playing = true;
        changed(true);
    }

    public void seek(long ms) {
        posMs = Math.max(0, ms);
        anchorMs = now();
        changed(true);
    }

    public void skip(long deltaMs) {
        seek(positionNow() + deltaMs);
    }

    public void stop() {
        video = "";
        playing = false;
        posMs = 0;
        anchorMs = now();
        changed(true);
    }

    public void setWidth(int w) {
        width = Math.clamp(w, minWidth(), maxWidth());
        changed(false);
    }

    public void setVolume(int v) {
        volume = Math.clamp(v, 0, 100);
        changed(false);
    }

    public void setMode(int m) {
        mode = Math.floorMod(m, MODES.length);
        changed(false);
    }

    /** A game says the video ended (it knows its length); only the first such message for this timeline counts. */
    public void ended(String next, long forSerial) {
        if (forSerial != serial || !playing) return;
        switch (mode) {
            case 1 -> play(video, 0);
            case 2 -> {
                posMs = positionNow();
                anchorMs = now();
                playing = false;
                changed(true);
            }
            default -> {
                if (next == null || next.isEmpty()) stop();
                else play(next, 0);
            }
        }
    }

    // ---------------------------------------------------------------- saving and sending

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        video = input.getStringOr("Video", "");
        playing = input.getBooleanOr("Playing", false);
        // the position as it was when saved / sent; it goes on from here, from now
        posMs = Math.max(0, input.getLongOr("Pos", 0L));
        anchorMs = now();
        volume = Math.clamp(input.getIntOr("Volume", 80), 0, 100);
        mode = Math.floorMod(input.getIntOr("Mode", 0), MODES.length);
        serial = input.getLongOr("Serial", 0L);
        loadExtra(input);
        width = Math.clamp(input.getIntOr("Width", width), minWidth(), maxWidth());
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putString("Video", video);
        output.putBoolean("Playing", playing);
        output.putLong("Pos", positionNow());
        output.putInt("Width", width);
        output.putInt("Volume", volume);
        output.putInt("Mode", mode);
        output.putLong("Serial", serial);
        saveExtra(output);
    }

    protected void loadExtra(ValueInput input) {
    }

    protected void saveExtra(ValueOutput output) {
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
