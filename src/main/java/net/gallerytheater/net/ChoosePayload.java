package net.gallerytheater.net;

import net.gallerytheater.ModContent;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * The picture (and size, style, slideshow) the next Picture Frame you place will show, and the pictures after it (one
 * name per line) for the frames placed after that.
 */
public record ChoosePayload(String image, int size, int style, int slideSec, float aspect, String next) implements CustomPacketPayload {
    public static final Type<ChoosePayload> TYPE = new Type<>(ModContent.id("choose"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ChoosePayload> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.stringUtf8(1024), ChoosePayload::image,
        ByteBufCodecs.VAR_INT, ChoosePayload::size,
        ByteBufCodecs.VAR_INT, ChoosePayload::style,
        ByteBufCodecs.VAR_INT, ChoosePayload::slideSec,
        ByteBufCodecs.FLOAT, ChoosePayload::aspect,
        ByteBufCodecs.stringUtf8(32767), ChoosePayload::next,
        ChoosePayload::new
    );

    @Override
    public Type<ChoosePayload> type() {
        return TYPE;
    }
}
