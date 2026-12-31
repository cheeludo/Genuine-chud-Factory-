package net.gallerytheater.block;

import net.gallerytheater.Tracked;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** The Remote: right-click anywhere to get the controls of the nearest Theater Screen or TV (up to 160 blocks away). */
public class RemoteItem extends Item {
    public static final double RANGE = 160;

    public RemoteItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide()) {
            VideoScreenBlockEntity s = Tracked.nearestVideoScreen(level, player.getEyePosition(), RANGE);
            if (s != null) Tracked.openScreen.accept(s.getBlockPos());
            else player.sendSystemMessage(Component.literal("📺 No theater screen or TV within " + (int) RANGE + " blocks").withColor(0xFFB8E0FF));
        }
        return InteractionResult.SUCCESS;
    }
}
