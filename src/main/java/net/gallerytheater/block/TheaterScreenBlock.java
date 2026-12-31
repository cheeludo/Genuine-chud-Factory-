package net.gallerytheater.block;

import net.gallerytheater.Tracked;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * The Theater Screen: place it at the bottom middle of where the screen should be; the screen rises from it (4 to 96
 * blocks wide, 16:9). Right-click it, the picture, or use the Remote for the controls.
 */
public class TheaterScreenBlock extends WallPanelBlock {
    public TheaterScreenBlock(Properties properties) {
        super(properties, 2);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TheaterScreenBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof TheaterScreenBlockEntity be) {
            // speakers around that aren't playing for a screen yet join this one
            for (SpeakerBlockEntity s : Tracked.all(level, SpeakerBlockEntity.class)) {
                if (s.getBlockPos().distSqr(pos) <= 48 * 48 && !s.hasLiveLink()) s.link(pos);
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) Tracked.openScreen.accept(pos);
        return InteractionResult.SUCCESS;
    }
}
