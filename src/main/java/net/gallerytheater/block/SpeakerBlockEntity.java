package net.gallerytheater.block;

import net.gallerytheater.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Which screen a speaker plays for, and which channel. */
public class SpeakerBlockEntity extends BlockEntity {
    public static final double LINK_RANGE = 64;
    public static final String[] CHANNELS = {"both channels", "the left channel", "the right channel"};
    public boolean linked;
    public BlockPos screen = BlockPos.ZERO;
    /** 0 both (mono mix), 1 left, 2 right. */
    public int channel;

    public SpeakerBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.SPEAKER_BE, pos, state);
    }

    public boolean linkedTo(BlockPos p) {
        return linked && screen.equals(p);
    }

    /** Linked to a screen that is still there. */
    public boolean hasLiveLink() {
        return linked && level != null && level.getBlockEntity(screen) instanceof TheaterScreenBlockEntity;
    }

    public void link(BlockPos p) {
        linked = p != null;
        screen = p == null ? BlockPos.ZERO : p.immutable();
        changed();
    }

    public void setChannel(int c) {
        channel = Math.floorMod(c, CHANNELS.length);
        changed();
    }

    private void changed() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        linked = input.getBooleanOr("Linked", false);
        screen = new BlockPos(input.getIntOr("SX", 0), input.getIntOr("SY", 0), input.getIntOr("SZ", 0));
        channel = Math.floorMod(input.getIntOr("Channel", 0), CHANNELS.length);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putBoolean("Linked", linked);
        output.putInt("SX", screen.getX());
        output.putInt("SY", screen.getY());
        output.putInt("SZ", screen.getZ());
        output.putInt("Channel", channel);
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
