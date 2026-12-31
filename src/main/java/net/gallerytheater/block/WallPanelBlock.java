package net.gallerytheater.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A thin panel that hangs on a wall (or stands at the back of its block on the floor), facing you. */
public abstract class WallPanelBlock extends Block implements EntityBlock {
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    private final VoxelShape[] shapes;

    protected WallPanelBlock(Properties properties, double depth) {
        super(properties);
        double d = 16 - depth;
        shapes = new VoxelShape[]{
            Block.box(0, 0, d, 16, 16, 16),     // facing north: on the wall to its south
            Block.box(0, 0, 0, 16, 16, depth),  // south
            Block.box(d, 0, 0, 16, 16, 16),     // west
            Block.box(0, 0, 0, depth, 16, 16)   // east
        };
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        return defaultBlockState().setValue(FACING, face.getAxis().isHorizontal() ? face : context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> shapes[1];
            case WEST -> shapes[2];
            case EAST -> shapes[3];
            default -> shapes[0];
        };
    }
}
