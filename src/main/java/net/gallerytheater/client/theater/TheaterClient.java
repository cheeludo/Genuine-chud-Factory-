package net.gallerytheater.client.theater;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.Folders;
import net.gallerytheater.net.TheaterPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Every Theater Screen near you, playing. */
@Environment(EnvType.CLIENT)
public final class TheaterClient {
    private static final Map<BlockPos, Playback> PLAYING = new HashMap<>();
    private static final Map<BlockPos, Long> PAUSED_AT = new HashMap<>();
    private static boolean wasPaused;
    private static long unfreezeAt;
    /** Tests: keep a log of every picture shown (for the sound / picture timing check). */
    public static boolean recordFlashes;
    /** Tests: "ended" messages sent. */
    public static int endedSent;

    private TheaterClient() {
    }

    /** How near you must be for a screen to play (bigger screens further). */
    public static double range(TheaterScreenBlockEntity be) {
        return Math.max(112, be.screenWidth() * 2.5 + 32);
    }

    public static Playback get(BlockPos pos) {
        return PLAYING.get(pos);
    }

    public static List<Playback> all() {
        return new ArrayList<>(PLAYING.values());
    }

    public static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            closeAll(mc);
            return;
        }
        Vec3 eye = mc.getCameraEntity() != null ? mc.getCameraEntity().getEyePosition() : mc.player.getEyePosition();
        // the screens near you play; ones you left behind (or broke) stop
        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
        for (TheaterScreenBlockEntity be : Tracked.all(mc.level, TheaterScreenBlockEntity.class)) {
            double r = range(be);
            double d = Math.min(be.screenCenter().distanceTo(eye), Vec3.atCenterOf(be.getBlockPos()).distanceTo(eye));
            Playback p = PLAYING.get(be.getBlockPos());
            if (p == null && d <= r) {
                p = new Playback(be);
                PLAYING.put(p.pos, p);
            }
            if (p != null && d <= r + 16) {
                p.be = be; // (a reloaded chunk gives a new block entity)
                seen.add(p.pos);
            }
        }
        for (BlockPos k : new ArrayList<>(PLAYING.keySet())) {
            if (!seen.contains(k)) PLAYING.remove(k).close(mc);
        }
        // the game paused (single player): the movie pauses too, and goes on from the same moment. (The game stops all
        // sound while it's paused, so even with this setting off, the sound has to start again afterwards.)
        boolean paused = mc.getSingleplayerServer() != null && mc.gui.screen() != null && mc.gui.screen().isPauseScreen();
        boolean hold = Config.get().pauseWithGame;
        if (paused && !wasPaused) {
            for (Playback p : PLAYING.values()) {
                if (!hold) continue;
                if (p.be.playing) PAUSED_AT.put(p.pos, p.be.positionNow());
                p.freeze(mc);
            }
        } else if (!paused && wasPaused) {
            for (Map.Entry<BlockPos, Long> e : PAUSED_AT.entrySet())
                ClientPlayNetworking.send(new TheaterPayload(e.getKey(), "seek", "", e.getValue()));
            PAUSED_AT.clear();
            unfreezeAt = System.currentTimeMillis() + 150; // (the server's answer comes first)
        }
        wasPaused = paused;
        if (unfreezeAt != 0 && System.currentTimeMillis() >= unfreezeAt) {
            unfreezeAt = 0;
            for (Playback p : PLAYING.values()) p.unfreeze();
        }
        if (paused && hold) return;
        for (Playback p : PLAYING.values()) p.tick(mc);
    }

    public static void closeAll(Minecraft mc) {
        for (Playback p : PLAYING.values()) p.close(mc);
        PLAYING.clear();
        PAUSED_AT.clear();
        wasPaused = false;
        unfreezeAt = 0;
    }

    static void sendEnded(Playback p, String next) {
        endedSent++;
        ClientPlayNetworking.send(new TheaterPayload(p.pos, "ended", next, p.be.serial));
    }

    public static void send(BlockPos pos, String action, String text, long value) {
        ClientPlayNetworking.send(new TheaterPayload(pos, action, text == null ? "" : text, value));
    }

    /** The video before / after this one in your videos folder (by name, wrapping round), or "" if there are none. */
    public static String neighbor(String current, int dir) {
        List<Folders.Entry> list = Folders.list(Folders.videos(), false);
        if (list.isEmpty()) return "";
        int i = -1;
        for (int k = 0; k < list.size(); k++) if (list.get(k).name().equals(current)) i = k;
        if (i < 0) return list.get(dir >= 0 ? 0 : list.size() - 1).name();
        return list.get(Math.floorMod(i + dir, list.size())).name();
    }
}
