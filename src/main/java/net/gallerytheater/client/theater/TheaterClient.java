package net.gallerytheater.client.theater;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.VideoScreenBlockEntity;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.Folders;
import net.gallerytheater.net.TheaterPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Every Theater Screen and TV near you, playing. This is also where lots of screens are kept light: only the nearest
 * TVs in view decode their pictures (the rest hold the one they have), and only the few nearest speakers sound.
 */
@Environment(EnvType.CLIENT)
public final class TheaterClient {
    /** At most this many sounds at once (the game can only stream a few): the nearest speakers and TVs. */
    public static final int MAX_SOUNDS = 6;
    private static final Map<BlockPos, Playback> PLAYING = new HashMap<>();
    private static final Map<BlockPos, Long> PAUSED_AT = new HashMap<>();
    private static boolean wasPaused;
    private static long unfreezeAt;
    private static int soundTimer;
    /** Tests: keep a log of every picture shown (for the sound / picture timing check). */
    public static boolean recordFlashes;
    /** Tests: "ended" messages sent. */
    public static int endedSent;

    private TheaterClient() {
    }

    /** How near you must be for a screen to play at all (bigger screens further). */
    public static double range(VideoScreenBlockEntity be) {
        return Limits.range(be.isTv(), be.width);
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
        var cam = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
        Vec3 eye = cam.getEyePosition();
        Vec3 look = cam.getViewVector(1f);
        // the screens near you play; ones you left behind (or broke) stop
        Set<BlockPos> seen = new HashSet<>();
        List<Limits.Candidate<Playback>> tvs = new ArrayList<>();
        for (VideoScreenBlockEntity be : Tracked.all(mc.level, VideoScreenBlockEntity.class)) {
            double r = range(be);
            Vec3 c = be.screenCenter();
            double d = Math.min(c.distanceTo(eye), Vec3.atCenterOf(be.getBlockPos()).distanceTo(eye));
            Playback p = PLAYING.get(be.getBlockPos());
            if (p == null && d <= r) {
                p = new Playback(be);
                PLAYING.put(p.pos, p);
            }
            if (p != null && d <= r + 16) {
                p.be = be; // (a reloaded chunk gives a new block entity)
                seen.add(p.pos);
                if (be.isTv() && d <= r && Limits.inView(xyz(eye), xyz(look), xyz(c), Math.max(be.screenWidth(), be.screenHeight()) / 2)) tvs.add(new Limits.Candidate<>(p, d, p.videoOn));
            }
        }
        for (BlockPos k : new ArrayList<>(PLAYING.keySet())) {
            if (!seen.contains(k)) PLAYING.remove(k).close(mc);
        }
        // the game paused (single player): the movie pauses too, and goes on from the same moment. (The game holds
        // every sound back while it's paused, so even with this setting off, the sound starts afresh afterwards.)
        boolean paused = mc.isPaused();
        boolean hold = Config.get().pauseWithGame;
        if (paused && !wasPaused) {
            for (Playback p : PLAYING.values()) {
                if (!hold) continue;
                if (p.be.playing) PAUSED_AT.put(p.pos, p.be.positionNow());
                p.freeze(mc);
            }
        } else if (!paused && wasPaused) {
            for (Map.Entry<BlockPos, Long> e : PAUSED_AT.entrySet()) send(e.getKey(), "seek", "", e.getValue());
            PAUSED_AT.clear();
            if (hold) unfreezeAt = System.currentTimeMillis() + 150; // (the server's answer comes first)
            else for (Playback p : PLAYING.values()) p.stopOuts(mc);
        }
        wasPaused = paused;
        if (unfreezeAt != 0 && System.currentTimeMillis() >= unfreezeAt) {
            unfreezeAt = 0;
            for (Playback p : PLAYING.values()) p.unfreeze();
        }
        if (paused && hold) return;
        // pictures: the theater always; TVs: the nearest ones in view, up to the limit
        Set<Playback> on = new HashSet<>(Limits.nearest(tvs, Config.get().maxTvs, 3));
        for (Playback p : PLAYING.values()) p.tick(mc, !p.be.isTv() || on.contains(p));
        // sounds: the nearest few of every screen's speakers
        if (--soundTimer <= 0) {
            soundTimer = 5;
            arrangeSounds(mc, eye);
        }
        boolean any = false;
        for (Playback p : PLAYING.values()) {
            p.tickSound(mc);
            any |= p.outCount() > 0;
        }
        if (any) mc.getMusicManager().stopPlaying(); // the game's own music steps aside
    }

    private static double[] xyz(Vec3 v) {
        return new double[]{v.x, v.y, v.z};
    }

    /** Which speakers sound: the loudest few where you stand, of all screens together. */
    private static void arrangeSounds(Minecraft mc, Vec3 ear) {
        List<Limits.Candidate<Playback.Spot>> all = new ArrayList<>();
        for (Playback p : PLAYING.values()) {
            Set<String> playingNow = new HashSet<>(p.outKeys());
            for (Playback.Spot sp : p.spots(mc)) {
                double d = sp.at().distanceTo(ear);
                if (d > sp.reach() * 1.1 + 2) continue; // out of earshot
                // (how quiet it is where you stand, 0 = right at it; "distance" in units of its reach)
                all.add(new Limits.Candidate<>(sp, d / sp.reach() / Math.max(0.05, p.be.volume / 100.0), playingNow.contains(sp.key())));
            }
        }
        List<Playback.Spot> chosen = Limits.nearest(all, MAX_SOUNDS, 0.08);
        Map<Playback, List<Playback.Spot>> by = new HashMap<>();
        for (Playback.Spot sp : chosen) by.computeIfAbsent(sp.owner(), k -> new ArrayList<>()).add(sp);
        for (Playback p : PLAYING.values()) p.sound(mc, by.getOrDefault(p, List.of()));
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

    /** The videos in a screen's folder, by name. */
    public static List<Folders.Entry> videos(VideoScreenBlockEntity be) {
        Path folder = Playback.folderOf(be);
        return folder == null ? List.of() : Folders.list(folder, false);
    }

    /** The video before / after this one in the screen's folder (by name, wrapping round), or "" if there are none. */
    public static String neighbor(VideoScreenBlockEntity be, String current, int dir) {
        return Limits.neighbor(videos(be).stream().map(Folders.Entry::name).toList(), current, dir);
    }
}
