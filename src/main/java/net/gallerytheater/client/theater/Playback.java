package net.gallerytheater.client.theater;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.SpeakerBlockEntity;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.Folders;
import net.gallerytheater.client.Pixels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * One Theater Screen playing in your game: its video's pictures (ffmpeg -> a texture) and sound (ffmpeg -> every
 * speaker), both following the screen's clock. Whenever the timeline changes (play, pause, skip, seek, next video)
 * both start again at the new moment.
 */
@Environment(EnvType.CLIENT)
public final class Playback {
    /** At most this many speakers sound at once (the game can only stream a few sounds): the ones nearest you. */
    public static final int MAX_OUTS = 6;
    private static final Identifier EVENT = Identifier.fromNamespaceAndPath(GalleryTheater.MOD_ID, "stream");
    private static int counter;

    public final BlockPos pos;
    TheaterScreenBlockEntity be;
    private long serial = Long.MIN_VALUE;
    private String video = "";
    private boolean playing;
    public Path file;
    public volatile MediaInfo info = MediaInfo.NONE;
    private volatile VideoDecoder vd;
    private volatile TheaterAudio.Song song;
    private volatile int generation;
    private long startedAt;
    private boolean outsStarted, endSent, frozen;
    /** What the screen shows when there's no picture: "" (the picture), "idle", "missing", "audio", "noffmpeg", "loading". */
    public volatile String status = "idle";
    public String message = "";
    // the picture
    private final Identifier texId;
    private DynamicTexture tex;
    private int texW, texH;
    public boolean hasPicture;
    // the sound
    private final Map<String, Out> outs = new HashMap<>();
    private int outTimer;
    /** Tests: pictures uploaded; restarts; the time of the newest picture shown and its brightness, and when (ms). */
    public int uploads, restarts;
    public double shownTime = -1;
    public int shownBrightness = -1;
    public long shownAtMs;
    public final List<long[]> flashLog = new ArrayList<>();

    Playback(TheaterScreenBlockEntity be) {
        this.be = be;
        this.pos = be.getBlockPos().immutable();
        texId = Identifier.fromNamespaceAndPath(GalleryTheater.MOD_ID, "dynamic/theater_" + (counter++));
    }

    /** The video's time now (seconds). */
    public double clock() {
        return be.positionNow() / 1000.0;
    }

    public TheaterScreenBlockEntity screen() {
        return be;
    }

    public Identifier texture() {
        return hasPicture ? texId : null;
    }

    public int textureWidth() {
        return texW;
    }

    public int textureHeight() {
        return texH;
    }

    public VideoDecoder decoder() {
        return vd;
    }

    public TheaterAudio.Song song() {
        return song;
    }

    public int outCount() {
        return outs.size();
    }

    public List<String> outKeys() {
        return new ArrayList<>(outs.keySet());
    }

    public List<TheaterAudio.Tap> taps() {
        List<TheaterAudio.Tap> t = new ArrayList<>();
        for (Out o : outs.values()) t.add(o.tap);
        return t;
    }

    // ---------------------------------------------------------------- every tick

    void tick(Minecraft mc) {
        if (frozen) return;
        if (be.serial != serial || !be.video.equals(video) || be.playing != playing) restart(mc);
        VideoDecoder v = vd;
        if (v != null && v.behind && playing) {
            GalleryTheater.LOGGER.info("[gallerytheater] the picture fell behind: catching up at {}s", String.format(Locale.ROOT, "%.1f", clock()));
            restart(mc);
        }
        if (playing) {
            // the sound joins once there's a bit of it decoded (or a moment passed)
            TheaterAudio.Song s = song;
            if (s != null && !outsStarted) {
                long want = Math.round((clock() - s.startSec + 0.3) * TheaterAudio.RATE);
                if (s.decoded() >= want || s.ended() || System.currentTimeMillis() - startedAt > 1500) {
                    outsStarted = true;
                    outTimer = 0;
                }
            }
            if (outsStarted && s != null && --outTimer <= 0) {
                outTimer = 10;
                arrangeOuts(mc, s);
            }
            float vol = be.volume / 100f;
            double now = clock();
            for (Out o : outs.values()) {
                o.tap.volume = vol;
                long[] w = SoundCard.where(mc, o);
                if (w != null) o.tap.observeQueue((int) w[0], w[1], now);
            }
            if (!outs.isEmpty()) mc.getMusicManager().stopPlaying(); // the game's own music steps aside
            checkEnded();
        }
    }

    /** Over? Tell the server (it knows what comes next: the next video, repeat, or stop). */
    private void checkEnded() {
        if (endSent || file == null || System.currentTimeMillis() - startedAt < 1000) return;
        MediaInfo i = info;
        double t = clock();
        boolean over;
        if (i.duration() > 0) over = t >= i.duration() + 0.25;
        else {
            VideoDecoder v = vd;
            TheaterAudio.Song s = song;
            over = (v == null || v.ended) && (s == null || s.ended()) && (v != null || s != null) && t > 3;
        }
        if (!over) return;
        endSent = true;
        TheaterClient.sendEnded(this, TheaterClient.neighbor(video, 1));
    }

    /** Starts the picture and sound again at the screen's moment (or shows the still picture when paused). */
    void restart(Minecraft mc) {
        stopSound(mc);
        closeDecoders();
        serial = be.serial;
        video = be.video;
        playing = be.playing;
        endSent = false;
        outsStarted = false;
        startedAt = System.currentTimeMillis();
        restarts++;
        int gen = ++generation;
        file = null;
        message = "";
        if (video.isEmpty()) {
            status = "idle";
            hasPicture = false;
            return;
        }
        Path f = Folders.videos().resolve(video).normalize();
        if (!f.startsWith(Folders.videos().normalize()) || !Files.isRegularFile(f)) {
            status = "missing";
            message = "\"" + video + "\" isn't in your videos folder";
            hasPicture = false;
            return;
        }
        if (Ffmpeg.find() == null) {
            status = "noffmpeg";
            message = "The video player (ffmpeg) is missing: Settings → Get video player";
            hasPicture = false;
            return;
        }
        file = f;
        if (!hasPicture) status = "loading";
        final boolean play = playing;
        final double from = Math.max(0, clock() + (play ? 0.2 : 0)); // (a moment ahead: ffmpeg needs a moment to start)
        Thread t = new Thread(() -> start(gen, f, from, play), "gallerytheater-start");
        t.setDaemon(true);
        t.start();
    }

    /** (Its own thread: asking ffmpeg what's in the file and starting it takes a moment.) */
    private void start(int gen, Path f, double from, boolean play) {
        try {
            MediaInfo i = Ffmpeg.probe(f);
            if (gen != generation) return;
            info = i;
            String ss = String.format(Locale.ROOT, "%.3f", from);
            VideoDecoder v = null;
            if (i.video()) {
                Config c = Config.get();
                int h = Math.min(c.videoQuality, Math.max(2, i.height()));
                int w = (int) Math.round(h * i.aspect() / 2) * 2;
                if (w > 1920) {
                    w = 1920;
                    h = (int) Math.round(w / i.aspect() / 2) * 2;
                }
                h = Math.max(2, h - h % 2);
                w = Math.max(2, w);
                double fps = Math.min(i.fps(), c.maxFps);
                String fpsS = String.format(Locale.ROOT, "%.6f", fps);
                List<String> a = new ArrayList<>(List.of("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", ss, "-i", f.toString(),
                    "-map", "0:v:0", "-an", "-sn", "-dn", "-vf", "fps=" + fpsS + ",scale=" + w + ":" + h + ":flags=bilinear,setsar=1,format=rgba",
                    "-f", "rawvideo", "-pix_fmt", "rgba"));
                if (!play) a.addAll(List.of("-frames:v", "1"));
                a.add("pipe:1");
                Process p = Ffmpeg.start(a);
                v = new VideoDecoder(p, p.getInputStream(), w, h, fps, from, this::clock, !play);
            }
            TheaterAudio.Song s = null;
            if (play && i.audio()) {
                Process p = Ffmpeg.start(List.of("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", ss, "-i", f.toString(),
                    "-map", "0:a:0", "-vn", "-sn", "-dn", "-ac", "2", "-ar", String.valueOf(TheaterAudio.RATE), "-f", "s16le", "pipe:1"));
                s = new TheaterAudio.Song(from, p.getInputStream(), p, this::clock);
            }
            synchronized (this) {
                if (gen != generation) {
                    if (v != null) v.close();
                    if (s != null) s.close();
                    return;
                }
                vd = v;
                song = s;
                if (!i.video()) status = i.audio() ? "audio" : "missing";
                if (!i.video() && !i.audio()) message = "ffmpeg can't read \"" + video + "\"";
            }
        } catch (Exception e) {
            GalleryTheater.LOGGER.warn("[gallerytheater] could not play {}: {}", f.getFileName(), e.toString());
            if (gen == generation) {
                status = "missing";
                message = "Can't play \"" + video + "\": " + e.getMessage();
            }
        }
    }

    /** On the render thread: the newest due picture into the texture. */
    public void upload() {
        VideoDecoder v = vd;
        if (v == null) return;
        VideoDecoder.Frame fr = v.take();
        if (fr == null) return;
        try {
            if (tex == null || texW != v.width || texH != v.height) {
                if (tex != null) Minecraft.getInstance().getTextureManager().release(texId);
                tex = new DynamicTexture(() -> "theater screen", new NativeImage(v.width, v.height, false));
                Minecraft.getInstance().getTextureManager().register(texId, tex);
                texW = v.width;
                texH = v.height;
            }
            NativeImage img = tex.getPixels();
            if (img != null) {
                Pixels.copy(fr.pixels, img, v.width, v.height);
                tex.upload();
                uploads++;
                hasPicture = true;
                status = "";
                shownTime = fr.time;
                shownBrightness = fr.midBrightness;
                shownAtMs = System.currentTimeMillis();
                if (TheaterClient.recordFlashes && flashLog.size() < 4000) flashLog.add(new long[]{System.nanoTime(), Math.round(fr.time * 1000), fr.midBrightness});
            }
        } finally {
            v.recycle(fr);
        }
    }

    // ---------------------------------------------------------------- the speakers

    private record Spot(String key, Vec3 at, int channel, float reach) {
    }

    /** Which speakers sound now: the ones linked to this screen nearest you (the screen's own two ends if there are none). */
    private void arrangeOuts(Minecraft mc, TheaterAudio.Song s) {
        if (mc.level == null) return;
        Vec3 ear = mc.getCameraEntity() != null ? mc.getCameraEntity().getEyePosition() : mc.player.getEyePosition();
        float range = Config.get().speakerRange;
        List<Spot> spots = new ArrayList<>();
        for (SpeakerBlockEntity sp : Tracked.speakersOf(mc.level, pos)) {
            BlockPos p = sp.getBlockPos();
            spots.add(new Spot(p.getX() + "," + p.getY() + "," + p.getZ() + "/" + sp.channel, Vec3.atCenterOf(p), sp.channel, range / 16f));
        }
        if (spots.isEmpty()) {
            float reach = Math.max(range, be.screenWidth() * 1.5f) / 16f;
            spots.add(new Spot("screen-left", be.screenPoint(-0.75, 0.5), 1, reach));
            spots.add(new Spot("screen-right", be.screenPoint(0.75, 0.5), 2, reach));
        }
        spots.sort(Comparator.comparingDouble(sp -> sp.at().distanceToSqr(ear)));
        // keep the ones already playing if they're still about as near as the newcomers (no swapping back and forth)
        List<Spot> want = new ArrayList<>(spots.subList(0, Math.min(MAX_OUTS, spots.size())));
        if (spots.size() > MAX_OUTS) {
            double cut = want.get(want.size() - 1).at().distanceTo(ear) + 3;
            for (Spot sp : spots.subList(MAX_OUTS, spots.size())) {
                if (outs.containsKey(sp.key()) && sp.at().distanceTo(ear) <= cut) {
                    for (int i = want.size() - 1; i >= 0; i--) {
                        if (!outs.containsKey(want.get(i).key())) {
                            want.set(i, sp);
                            break;
                        }
                    }
                }
            }
        }
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (Spot sp : want) keys.add(sp.key());
        for (String k : new ArrayList<>(outs.keySet())) {
            if (keys.contains(k)) continue;
            Out o = outs.remove(k);
            mc.getSoundManager().stop(o);
            s.drop(o.tap);
        }
        for (Spot sp : want) {
            Out o = outs.get(sp.key());
            if (o != null && mc.getSoundManager().isActive(o)) continue;
            if (o != null) {
                // (stopped by the game: its sound list was full, or it was paused away) start it again
                outs.remove(sp.key());
                s.drop(o.tap);
            }
            if (s.ended() && s.decoded() <= Math.round((clock() - s.startSec) * TheaterAudio.RATE)) continue;
            TheaterAudio.Tap tap = s.tap(sp.channel(), be.volume / 100f);
            Out out = new Out(tap, sp.at(), sp.reach());
            outs.put(sp.key(), out);
            mc.getSoundManager().play(out);
        }
    }

    private void stopSound(Minecraft mc) {
        for (Out o : outs.values()) mc.getSoundManager().stop(o);
        outs.clear();
    }

    private synchronized void closeDecoders() {
        generation++;
        if (vd != null) vd.close();
        if (song != null) song.close();
        vd = null;
        song = null;
    }

    /** The game is paused: stop the picture and sound where they are (they start again when it goes on). */
    void freeze(Minecraft mc) {
        frozen = true;
        stopSound(mc);
        closeDecoders();
    }

    void unfreeze() {
        frozen = false;
        serial = Long.MIN_VALUE; // starts again at the screen's moment
    }

    void close(Minecraft mc) {
        stopSound(mc);
        closeDecoders();
        if (tex != null) mc.getTextureManager().release(texId);
        tex = null;
        hasPicture = false;
    }

    /** One speaker's sound, from its spot. */
    static final class Out extends AbstractSoundInstance {
        final TheaterAudio.Tap tap;

        Out(TheaterAudio.Tap tap, Vec3 at, float reach) {
            super(EVENT, SoundSource.RECORDS, RandomSource.create());
            this.tap = tap;
            this.x = at.x;
            this.y = at.y;
            this.z = at.z;
            this.volume = reach; // the sound carries 16 blocks per 1
            this.pitch = 1f;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
        }

        @Override
        public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary loader, Identifier id, boolean repeatInstantly) {
            return CompletableFuture.completedFuture(tap);
        }
    }
}
