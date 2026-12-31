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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class Network {
    /**
     * What each player picked in the gallery for the next frame they place, and the pictures that come after it (each
     * frame placed takes the next one, so a whole folder can be hung by placing frames in a row).
     */
    public record Choice(String image, int size, int style, int slideSec, float aspect, List<String> next) {
        /** The choice for the frame after this one. */
        public Choice following() {
            if (next.isEmpty()) return this;
            return new Choice(next.get(0), size, style, slideSec, 0, List.copyOf(next.subList(1, next.size()))); // (its shape isn't known yet)
        }
    }

    /** At most this many pictures are remembered to follow a pick. */
    public static final int MAX_NEXT = 256;

    /** The names in a payload's list (one per line). */
    public static List<String> names(String lines) {
        List<String> out = new ArrayList<>();
        if (lines != null) for (String n : lines.split("\n")) {
            if (!n.isBlank() && out.size() < MAX_NEXT) out.add(n);
        }
        return List.copyOf(out);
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
            CHOICES.put(ctx.player().getUUID(), new Choice(p.image(), p.size(), p.style(), p.slideSec(), p.aspect(), names(p.next()))));
        ServerPlayNetworking.registerGlobalReceiver(TheaterPayload.TYPE, (p, ctx) -> theater(ctx.player(), p));
    }

    static void frame(ServerPlayer player, FramePayload p) {
        if (player.distanceToSqr(Vec3.atCenterOf(p.pos())) > 96 * 96) return;
        if (player.level().getBlockEntity(p.pos()) instanceof PictureFrameBlockEntity be) be.set(p.image(), p.size(), p.style(), p.slideSec(), p.aspect());
    }

    static void theater(ServerPlayer player, TheaterPayload p) {
        if (player.distanceToSqr(Vec3.atCenterOf(p.pos())) > (RemoteItem.RANGE + 16) * (RemoteItem.RANGE + 16)) return;
        long v = p.value();
        if (p.action().equals("frame_aspect")) {
            // the shape of a frame's picture, from a game that has read it
            if (player.level().getBlockEntity(p.pos()) instanceof PictureFrameBlockEntity f) f.learnAspect(p.text(), v / 1000f);
            return;
        }
        if (!(player.level().getBlockEntity(p.pos()) instanceof VideoScreenBlockEntity be)) return;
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
