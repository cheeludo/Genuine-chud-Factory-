package net.gallerytheater;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerBlockEntityEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.gallerytheater.net.Network;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gallery & Theater: Picture Frames that show your own photos, a giant Theater Screen that plays your videos, Speakers
 * (as many as you like) that play its sound in sync, and a Remote.
 */
public class GalleryTheater implements ModInitializer {
    public static final String MOD_ID = "gallerytheater";
    public static final Logger LOGGER = LoggerFactory.getLogger("gallerytheater");

    @Override
    public void onInitialize() {
        ModContent.register();
        Network.register();
        ServerBlockEntityEvents.BLOCK_ENTITY_LOAD.register((be, level) -> Tracked.SERVER.add(be));
        ServerBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((be, level) -> Tracked.SERVER.remove(be));
        // a click on a big picture or the giant screen lands on the wall behind it: it opens that frame / screen
        UseBlockCallback.EVENT.register(Tracked::useOnBigThing);
        LOGGER.info("Gallery & Theater loaded");
    }
}
