package net.gallerytheater.block;

import net.gallerytheater.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** The Theater Screen: 4 to 96 blocks wide, 16:9, playing the videos folder from Settings; Speakers can link to it. */
public class TheaterScreenBlockEntity extends VideoScreenBlockEntity {
    public static final int MIN_WIDTH = 4, MAX_WIDTH = 96;

    public TheaterScreenBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.SCREEN_BE, pos, state, 24);
    }

    @Override
    public int minWidth() {
        return MIN_WIDTH;
    }

    @Override
    public int maxWidth() {
        return MAX_WIDTH;
    }

    @Override
    public float screenWidth() {
        return width;
    }

    @Override
    public float screenHeight() {
        return width * 9f / 16f;
    }
}
