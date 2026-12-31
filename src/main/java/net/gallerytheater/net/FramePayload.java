package net.gallerytheater.net;

import net.gallerytheater.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Set a frame's picture, size, style and slideshow (from the gallery screen). */
public record FramePayload(BlockPos pos, String image, int size, int style, int slideSec, float aspect) implements CustomPacketPayload {
    public static final Type<FramePayload> TYPE = new Type<>(ModContent.id("frame"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FramePayload> STREAM_CODEC = StreamCodec.composite(
        BlockPos.STREAM_CODEC, FramePayload::pos,
        ByteBufCodecs.stringUtf8(1024), FramePayload::image,
        ByteBufCodecs.VAR_INT, FramePayload::size,
        ByteBufCodecs.VAR_INT, FramePayload::style,
        ByteBufCodecs.VAR_INT, FramePayload::slideSec,
        ByteBufCodecs.FLOAT, FramePayload::aspect,
        FramePayload::new
    );

    @Override
    public Type<FramePayload> type() {
        return TYPE;
    }
}
