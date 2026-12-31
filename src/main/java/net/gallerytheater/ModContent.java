package net.gallerytheater;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.gallerytheater.block.PictureFrameBlock;
import net.gallerytheater.block.PictureFrameBlockEntity;
import net.gallerytheater.block.RemoteItem;
import net.gallerytheater.block.SpeakerBlock;
import net.gallerytheater.block.SpeakerBlockEntity;
import net.gallerytheater.block.TheaterScreenBlock;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.block.TvBlock;
import net.gallerytheater.block.TvBlockEntity;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.Set;
import java.util.function.Function;

public final class ModContent {
    public static Block PICTURE_FRAME, THEATER_SCREEN, TV, SPEAKER;
    public static Item PICTURE_FRAME_ITEM, THEATER_SCREEN_ITEM, TV_ITEM, SPEAKER_ITEM, REMOTE;
    public static BlockEntityType<PictureFrameBlockEntity> FRAME_BE;
    public static BlockEntityType<TheaterScreenBlockEntity> SCREEN_BE;
    public static BlockEntityType<TvBlockEntity> TV_BE;
    public static BlockEntityType<SpeakerBlockEntity> SPEAKER_BE;

    private ModContent() {
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(GalleryTheater.MOD_ID, path);
    }

    private static Block block(String name, Function<BlockBehaviour.Properties, Block> make, float strength, SoundType sound) {
        Identifier id = id(name);
        return Registry.register(BuiltInRegistries.BLOCK, id, make.apply(BlockBehaviour.Properties.of()
            .strength(strength).sound(sound).noOcclusion().setId(ResourceKey.create(BuiltInRegistries.BLOCK.key(), id))));
    }

    private static Item blockItem(Block block, String name) {
        Identifier id = id(name);
        return Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block, new Item.Properties().useBlockDescriptionPrefix().setId(ResourceKey.create(BuiltInRegistries.ITEM.key(), id))));
    }

    public static void register() {
        PICTURE_FRAME = block("picture_frame", PictureFrameBlock::new, 0.4f, SoundType.WOOD);
        THEATER_SCREEN = block("theater_screen", TheaterScreenBlock::new, 0.8f, SoundType.GLASS);
        TV = block("tv", TvBlock::new, 0.6f, SoundType.GLASS);
        SPEAKER = block("speaker", SpeakerBlock::new, 0.8f, SoundType.WOOD);
        PICTURE_FRAME_ITEM = blockItem(PICTURE_FRAME, "picture_frame");
        THEATER_SCREEN_ITEM = blockItem(THEATER_SCREEN, "theater_screen");
        TV_ITEM = blockItem(TV, "tv");
        SPEAKER_ITEM = blockItem(SPEAKER, "speaker");
        Identifier rid = id("remote");
        REMOTE = Registry.register(BuiltInRegistries.ITEM, rid, new RemoteItem(new Item.Properties().stacksTo(1).setId(ResourceKey.create(BuiltInRegistries.ITEM.key(), rid))));
        FRAME_BE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("picture_frame"), new BlockEntityType<>(PictureFrameBlockEntity::new, Set.of(PICTURE_FRAME)));
        SCREEN_BE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("theater_screen"), new BlockEntityType<>(TheaterScreenBlockEntity::new, Set.of(THEATER_SCREEN)));
        TV_BE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("tv"), new BlockEntityType<>(TvBlockEntity::new, Set.of(TV)));
        SPEAKER_BE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("speaker"), new BlockEntityType<>(SpeakerBlockEntity::new, Set.of(SPEAKER)));
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(out -> {
            out.accept(PICTURE_FRAME_ITEM);
            out.accept(THEATER_SCREEN_ITEM);
            out.accept(TV_ITEM);
            out.accept(SPEAKER_ITEM);
            out.accept(REMOTE);
        });
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(out -> out.accept(REMOTE));
    }
}
