package net.gallerytheater.block;

import net.gallerytheater.Tracked;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A TV: place as many as you like; each plays the videos of its own folder (right-click it to choose), over and over,
 * with its own sound. Its picture is 1 to 32 blocks on its longer side and takes the shape of the video.
 */
public class TvBlock extends WallPanelBlock {
    public TvBlock(Properties properties) {
        super(properties, 2);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TvBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) Tracked.openScreen.accept(pos);
        return InteractionResult.SUCCESS;
    }
}
