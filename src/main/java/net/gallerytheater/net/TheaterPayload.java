package net.gallerytheater.net;

import net.gallerytheater.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * From a screen's controls (the theater or a TV): play (text = video, value = from ms), pause, resume, seek (value = ms),
 * skip (value = +- ms), stop, width, volume, mode (value), ended (text = the next video, value = the timeline serial);
 * theater only: link (value = range in blocks: every speaker around joins this screen); TV only: folder (text), shape
 * (value), aspect (value = the video's width / height x 1000).
 */
public record TheaterPayload(BlockPos pos, String action, String text, long value) implements CustomPacketPayload {
    public static final Type<TheaterPayload> TYPE = new Type<>(ModContent.id("theater"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TheaterPayload> STREAM_CODEC = StreamCodec.composite(
        BlockPos.STREAM_CODEC, TheaterPayload::pos,
        ByteBufCodecs.stringUtf8(16), TheaterPayload::action,
        ByteBufCodecs.stringUtf8(1024), TheaterPayload::text,
        ByteBufCodecs.VAR_LONG, TheaterPayload::value,
        TheaterPayload::new
    );

    @Override
    public Type<TheaterPayload> type() {
        return TYPE;
    }
}
