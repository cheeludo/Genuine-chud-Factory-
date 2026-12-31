package net.gallerytheater.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.PictureFrameBlockEntity;
import net.gallerytheater.block.RemoteItem;
import net.gallerytheater.block.SpeakerBlockEntity;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.block.TvBlockEntity;
import net.gallerytheater.block.VideoScreenBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class Network {
    /** What each player picked in the gallery for the next frame they place. */
    public record Choice(String image, int size, int style, int slideSec, float aspect) {
    }

    public static final Map<UUID, Choice> CHOICES = new ConcurrentHashMap<>();

    private Network() {
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(FramePayload.TYPE, FramePayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ChoosePayload.TYPE, ChoosePayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(TheaterPayload.TYPE, TheaterPayload.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(FramePayload.TYPE, (p, ctx) -> frame(ctx.player(), p));
        ServerPlayNetworking.registerGlobalReceiver(ChoosePayload.TYPE, (p, ctx) ->
            CHOICES.put(ctx.player().getUUID(), new Choice(p.image(), p.size(), p.style(), p.slideSec(), p.aspect())));
        ServerPlayNetworking.registerGlobalReceiver(TheaterPayload.TYPE, (p, ctx) -> theater(ctx.player(), p));
    }

    static void frame(ServerPlayer player, FramePayload p) {
        if (player.distanceToSqr(Vec3.atCenterOf(p.pos())) > 96 * 96) return;
        if (player.level().getBlockEntity(p.pos()) instanceof PictureFrameBlockEntity be) be.set(p.image(), p.size(), p.style(), p.slideSec(), p.aspect());
    }

    static void theater(ServerPlayer player, TheaterPayload p) {
        if (player.distanceToSqr(Vec3.atCenterOf(p.pos())) > (RemoteItem.RANGE + 16) * (RemoteItem.RANGE + 16)) return;
        if (!(player.level().getBlockEntity(p.pos()) instanceof VideoScreenBlockEntity be)) return;
        long v = p.value();
        switch (p.action()) {
            case "play" -> be.play(p.text(), v);
            case "pause" -> be.pause();
            case "resume" -> be.resume();
            case "seek" -> be.seek(v);
            case "skip" -> be.skip(v);
            case "stop" -> be.stop();
            case "width" -> be.setWidth((int) v);
            case "volume" -> be.setVolume((int) v);
            case "mode" -> be.setMode((int) v);
            case "ended" -> be.ended(p.text(), v);
            // a TV's own folder, its shape, and the shape of the video it plays (told by the game that plays it)
            case "folder" -> {
                if (be instanceof TvBlockEntity tv) tv.setFolder(p.text());
            }
            case "shape" -> {
                if (be instanceof TvBlockEntity tv) tv.setShape((int) v);
            }
            case "aspect" -> {
                if (be instanceof TvBlockEntity tv) tv.setAspect(v / 1000f);
            }
            // every speaker around joins this theater screen
            case "link" -> {
                if (!(be instanceof TheaterScreenBlockEntity)) return;
                int n = 0;
                double r = Math.clamp(v, 4, 128);
                for (SpeakerBlockEntity s : Tracked.all(player.level(), SpeakerBlockEntity.class)) {
                    if (s.getBlockPos().distSqr(p.pos()) <= r * r || Vec3.atCenterOf(s.getBlockPos()).distanceToSqr(be.screenCenter()) <= r * r) {
                        if (!s.linkedTo(p.pos())) s.link(p.pos());
                        n++;
                    }
                }
                player.sendSystemMessage(Component.literal("🔊 " + n + (n == 1 ? " speaker plays" : " speakers play") + " for this screen").withColor(0xFFB8E0FF), true);
            }
            default -> {
            }
        }
    }
}
