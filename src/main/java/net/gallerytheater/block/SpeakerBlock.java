package net.gallerytheater.block;

import net.gallerytheater.Tracked;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A Speaker: plays the sound of the Theater Screen it's linked to, from where it stands, in sync with the picture.
 * Place as many as you like; each links to the nearest screen (64 blocks) when placed. Right-click: the next channel
 * (both / left / right), or, for a speaker without a screen, join the nearest one.
 */
public class SpeakerBlock extends Block implements EntityBlock {
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 16, 14);

    public SpeakerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SpeakerBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof SpeakerBlockEntity be)) return;
        TheaterScreenBlockEntity s = Tracked.nearestScreen(level, Vec3.atCenterOf(pos), SpeakerBlockEntity.LINK_RANGE);
        if (s != null) be.link(s.getBlockPos());
        if (placer instanceof ServerPlayer sp) sp.sendSystemMessage(Component.literal(s != null
            ? "🔊 Linked to the screen " + Math.round(Math.sqrt(s.getBlockPos().distSqr(pos))) + " blocks away (" + Tracked.speakersOf(level, s.getBlockPos()).size() + " speakers)"
            : "🔊 No theater screen within " + (int) SpeakerBlockEntity.LINK_RANGE + " blocks yet").withColor(0xFFB8E0FF), true);
    }

    /**
     * A right-click: a speaker with no screen joins the nearest one; one that has a screen goes on to its next channel
     * (both, left, right). No sneaking, so it works whatever you're holding.
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(level.getBlockEntity(pos) instanceof SpeakerBlockEntity be)) return InteractionResult.SUCCESS;
        String msg;
        if (be.hasLiveLink()) {
            be.setChannel(be.channel + 1);
            msg = "🔊 This speaker plays " + SpeakerBlockEntity.CHANNELS[be.channel] + " (right-click for the next)";
        } else {
            TheaterScreenBlockEntity s = Tracked.nearestScreen(level, Vec3.atCenterOf(pos), SpeakerBlockEntity.LINK_RANGE);
            if (s == null) msg = "🔊 No theater screen within " + (int) SpeakerBlockEntity.LINK_RANGE + " blocks";
            else {
                be.link(s.getBlockPos());
                msg = "🔊 Linked to the screen " + Math.round(Math.sqrt(s.getBlockPos().distSqr(pos))) + " blocks away · plays " + SpeakerBlockEntity.CHANNELS[be.channel];
            }
        }
        level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.5f, 1.3f);
        if (player instanceof ServerPlayer sp) sp.sendSystemMessage(Component.literal(msg).withColor(0xFFB8E0FF), true);
        return InteractionResult.SUCCESS;
    }
}
