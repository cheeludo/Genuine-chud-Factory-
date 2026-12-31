package net.gallerytheater.block;

import net.gallerytheater.Tracked;
import net.gallerytheater.net.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A Picture Frame: shows one of your pictures (from your gallery folder), from 1 to 48 blocks wide, optionally as a
 * slideshow. Right-click it (or the picture) to choose. A frame you place takes the picture you picked last in the
 * gallery.
 */
public class PictureFrameBlock extends WallPanelBlock {
    public PictureFrameBlock(Properties properties) {
        super(properties, 1);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PictureFrameBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide() && placer instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof PictureFrameBlockEntity be) {
            Network.Choice c = Network.CHOICES.get(sp.getUUID());
            if (c != null) be.set(c.image(), c.size(), c.style(), c.slideSec(), c.aspect());
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) Tracked.openFrame.accept(pos);
        return InteractionResult.SUCCESS;
    }
}
