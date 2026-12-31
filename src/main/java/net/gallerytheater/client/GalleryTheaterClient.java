package net.gallerytheater.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.gallerytheater.ModContent;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.RemoteItem;
import net.gallerytheater.block.VideoScreenBlockEntity;
import net.gallerytheater.client.gallery.FrameRenderer;
import net.gallerytheater.client.gallery.GalleryScreen;
import net.gallerytheater.client.gallery.Images;
import net.gallerytheater.client.theater.ControlsScreen;
import net.gallerytheater.client.theater.Ffmpeg;
import net.gallerytheater.client.theater.TheaterClient;
import net.gallerytheater.client.theater.TheaterRenderer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.network.chat.Component;

@Environment(EnvType.CLIENT)
public class GalleryTheaterClient implements ClientModInitializer {
    public static KeyMapping GALLERY, THEATER;

    @Override
    public void onInitializeClient() {
        BlockEntityRenderers.register(ModContent.FRAME_BE, ctx -> new FrameRenderer());
        BlockEntityRenderers.register(ModContent.SCREEN_BE, ctx -> new TheaterRenderer());
        BlockEntityRenderers.register(ModContent.TV_BE, ctx -> new TheaterRenderer());
        ClientBlockEntityEvents.BLOCK_ENTITY_LOAD.register((be, level) -> Tracked.CLIENT.add(be));
        ClientBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((be, level) -> Tracked.CLIENT.remove(be));
        Tracked.openFrame = pos -> Minecraft.getInstance().gui.setScreen(new GalleryScreen(pos));
        Tracked.openScreen = pos -> Minecraft.getInstance().gui.setScreen(new ControlsScreen(pos));

        KeyMapping.Category cat = KeyMapping.Category.register(ModContent.id("main"));
        // (U and V: free in the game itself, and with Sodium and Iris, whose shader list has I)
        GALLERY = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.gallerytheater.gallery", InputConstants.KEY_U, cat));
        THEATER = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.gallerytheater.theater", InputConstants.KEY_V, cat));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player != null) {
                // (with F3 held, letters are the game's own debug keys: leave them to it)
                boolean debugKeys = InputConstants.isKeyDown(InputConstants.KEY_F3);
                while (GALLERY.consumeClick()) if (mc.gui.screen() == null && !debugKeys) mc.gui.setScreen(new GalleryScreen(null));
                while (THEATER.consumeClick()) {
                    if (mc.gui.screen() != null || mc.level == null || debugKeys) continue;
                    VideoScreenBlockEntity s = Tracked.nearestVideoScreen(mc.level, mc.player.getEyePosition(), RemoteItem.RANGE);
                    if (s != null) mc.gui.setScreen(new ControlsScreen(s.getBlockPos()));
                    else mc.player.sendSystemMessage(Component.literal("📺 No theater screen or TV within " + (int) RemoteItem.RANGE + " blocks").withColor(0xFFB8E0FF));
                }
            }
            TheaterClient.tick(mc);
            Images.pump();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(() -> {
            TheaterClient.closeAll(mc);
            Tracked.CLIENT.clear();
        }));
        // never leave a video player running after the game closes
        Runtime.getRuntime().addShutdownHook(new Thread(Ffmpeg::killAll, "gallerytheater-cleanup"));
    }
}
