package net.gallerytheater.client.theater;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.ScreenShape;
import net.gallerytheater.block.SpeakerBlockEntity;
import net.gallerytheater.block.TvBlockEntity;
import net.gallerytheater.block.VideoScreenBlockEntity;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.Folders;
import net.gallerytheater.client.Pixels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One screen (the theater or a TV) playing in your game: its video's pictures (ffmpeg -> a texture) and sound (ffmpeg
 * -> speakers), both following the screen's clock. Whenever the timeline changes (play, pause, skip, seek, next
 * video) both start again at the new moment.
 *
 * <p>To stay light with lots of screens, the picture is only decoded while the screen is one of the nearest in view
 * (a TV you turn away from stops after a few seconds and picks up at the right moment when you look back), and the
 * sound only while one of its speakers is among the few nearest you.
 */
@Environment(EnvType.CLIENT)
public final class Playback {
    /** A picture nobody looks at keeps decoding this long (ms), so a glance away doesn't restart it. */
    static final long VIDEO_GRACE = 3000, AUDIO_GRACE = 3000;
    private static int counter;
    /** Starting ffmpeg takes a moment: a few at a time, so a wall of TVs doesn't start thirty at once. */
    private static final ExecutorService STARTER = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "gallerytheater-start");
        t.setDaemon(true);
        return t;
    });

    public final BlockPos pos;
    VideoScreenBlockEntity be;
    // the timeline it follows
    private long serial = Long.MIN_VALUE;
    private String video = "", folderKey = "";
    private boolean playing;
    public Path file;
    public volatile MediaInfo info = MediaInfo.NONE;
    private volatile boolean probed;
    private long startedAt;
    private boolean endSent, frozen;
    // the picture
    private volatile VideoDecoder vd;
    private volatile boolean videoStarting;
    private volatile int vGen;
    private long videoIdleSince;
    private boolean haveStill;
    private final Identifier texId;
    private DynamicTexture tex;
    private int texW, texH;
    public boolean hasPicture;
    // the sound
    private volatile TheaterAudio.Song song;
    private volatile boolean audioStarting;
    private volatile int aGen;
    private long audioIdleSince;
    private volatile long audioStartedAt;
    private boolean audioReady;
    private final Map<String, Out> outs = new HashMap<>();
    /** What the screen shows when there's no picture: "" (the picture), "idle", "missing", "audio", "noffmpeg", "loading". */
    public volatile String status = "idle";
    public volatile String message = "";
    /** Tests: pictures uploaded; restarts after falling behind; decoders started; the newest picture shown (its time, brightness, when). */
    public int uploads, restarts;
    public volatile int videoStarts, audioStarts;
    public double shownTime = -1;
    public int shownBrightness = -1;
    public long shownAtMs;
    public final List<long[]> flashLog = new ArrayList<>();
    /** Is the picture being decoded right now (it's near, in view and within the limit)? */
    public boolean videoOn;

    Playback(VideoScreenBlockEntity be) {
        this.be = be;
        this.pos = be.getBlockPos().immutable();
        texId = Identifier.fromNamespaceAndPath(GalleryTheater.MOD_ID, "dynamic/screen_" + (counter++));
    }

    /** The video's time now (seconds). */
    public double clock() {
        return be.positionNow() / 1000.0;
    }

    public VideoScreenBlockEntity screen() {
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

    /** Tests: the loudness (0..1) each of its sounds is set to right now. */
    public List<Float> outVolumes() {
        List<Float> v = new ArrayList<>();
        for (Out o : outs.values()) v.add(o.getVolume());
        return v;
    }

    /** The folder a screen plays from: the theater's is the one in Settings, a TV has its own (null: none chosen). */
    public static Path folderOf(VideoScreenBlockEntity be) {
        return be instanceof TvBlockEntity tv ? Folders.tvFolder(tv.folder) : Folders.videos();
    }

    private static String folderKeyOf(VideoScreenBlockEntity be) {
        return be instanceof TvBlockEntity tv ? tv.folder : Folders.videos().toString();
    }

    // ---------------------------------------------------------------- every tick

    /** @param on should the picture be decoded now (near, in view, within the limit)? */
    void tick(Minecraft mc, boolean on) {
        videoOn = on;
        if (frozen) return;
        String fk = folderKeyOf(be);
        if (be.serial != serial || !be.video.equals(video) || be.playing != playing || !fk.equals(folderKey)) newTimeline(mc, fk);
        long now = System.currentTimeMillis();
        if (file == null) {
            // (the video isn't there any more: after a moment, on to the next one)
            if (playing && status.equals("missing") && !endSent && now - startedAt > 2000) {
                endSent = true;
                TheaterClient.sendEnded(this, TheaterClient.neighbor(be, video, 1));
            }
            return;
        }
        if (probed && !info.video()) {
            if (playing) checkEnded(); // (a song, or something ffmpeg can't read: no pictures to decode)
            return;
        }
        VideoDecoder v = vd;
        if (v != null && !v.single && v != leadFrom && v.firstFrameNanos != 0) {
            // how long this start took: the next one is asked for that much ahead
            leadFrom = v;
            videoLead = Decoding.lead(v.startTook());
        }
        if (v != null && v.behind && playing) {
            GalleryTheater.LOGGER.info("[gallerytheater] a picture fell behind: catching up at {}s", String.format(Locale.ROOT, "%.1f", clock()));
            restarts++;
            closeVideo();
            v = null;
        }
        if (playing) {
            if (on) {
                videoIdleSince = 0;
                if (v == null && !videoStarting) startVideo(true);
            } else if (v != null) {
                if (videoIdleSince == 0) videoIdleSince = now;
                else if (now - videoIdleSince > VIDEO_GRACE) closeVideo();
            } else if (!hasPicture && !haveStill && !videoStarting) {
                startVideo(false); // (never had a picture and isn't playing for you: one still, so it isn't blank)
            }
            checkEnded();
        } else if (!haveStill && v == null && !videoStarting && (on || !hasPicture)) {
            startVideo(false); // paused: the one picture of that moment
        }
        if (be instanceof TvBlockEntity tv && hasPicture && texH > 0 && !status.equals("audio")) {
            // tell the server the video's shape (a TV on Auto takes it)
            float a = ScreenShape.clampAspect(texW / (float) texH);
            if (Math.abs(a - tv.aspect) > 0.01f && now - aspectSentAt > 1000) {
                aspectSentAt = now;
                TheaterClient.send(pos, "aspect", "", Math.round(a * 1000));
            }
        }
    }

    private long aspectSentAt;
    /** How far ahead of the clock the pictures are asked for ({@link Decoding#lead}), and the decoder it was measured on. */
    private volatile double videoLead = Decoding.MIN_LEAD;
    private VideoDecoder leadFrom;

    public double videoLead() {
        return videoLead;
    }

    /** Over? Tell the server (it knows what comes next: the next video, repeat, or stop). */
    private void checkEnded() {
        if (endSent || !probed || System.currentTimeMillis() - startedAt < 1000) return;
        MediaInfo i = info;
        double t = clock();
        boolean over;
        if (!i.video() && !i.audio()) over = System.currentTimeMillis() - startedAt > 2000; // (unreadable: move on)
        else if (i.duration() > 0) over = t >= i.duration() + 0.25;
        else {
            // (no length known: over when both the pictures and the sound have run out)
            VideoDecoder v = vd;
            TheaterAudio.Song s = song;
            over = (v != null || s != null) && (v == null || v.ended) && (s == null || s.ended()) && t > 3;
        }
        if (!over) return;
        endSent = true;
        TheaterClient.sendEnded(this, TheaterClient.neighbor(be, video, 1));
    }

    /** The timeline changed: everything stops and starts again at the screen's moment. */
    private void newTimeline(Minecraft mc, String fk) {
        stopOuts(mc);
        closeVideo();
        closeAudio();
        serial = be.serial;
        video = be.video;
        playing = be.playing;
        folderKey = fk;
        endSent = false;
        haveStill = false;
        probed = false;
        info = MediaInfo.NONE;
        startedAt = System.currentTimeMillis();
        file = null;
        message = "";
        Path folder = folderOf(be);
        if (video.isEmpty() || folder == null) {
            status = "idle";
            hasPicture = false;
            return;
        }
        Path f = folder.resolve(video).normalize();
        if (!f.startsWith(folder.normalize()) || !Files.isRegularFile(f)) {
            status = "missing";
            message = "\"" + video + "\" isn't in " + (be.isTv() ? "this TV's folder" : "your videos folder");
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
        // what's in it (its length, for knowing when it ends), even if nothing of it is decoded for you right now
        final Path pf = f;
        final long forSerial = serial;
        STARTER.execute(() -> {
            MediaInfo i = Ffmpeg.probe(pf);
            if (forSerial == serial && pf.equals(file)) {
                info = i;
                probed = true;
                if (!i.video()) {
                    status = i.audio() ? "audio" : "missing";
                    if (!i.audio()) message = "ffmpeg can't read \"" + video + "\"";
                }
            }
        });
    }

    // ---------------------------------------------------------------- the picture

    /** Starts the pictures at the screen's moment ({@code continuous}), or grabs the one picture of that moment. */
    private void startVideo(boolean continuous) {
        videoStarting = true;
        videoStarts++;
        if (!continuous) haveStill = true;
        final int gen = ++vGen;
        final Path f = file;
        final boolean tv = be.isTv();
        final int blocks = be.width;
        STARTER.execute(() -> {
            try {
                MediaInfo i = Ffmpeg.probe(f);
                if (gen != vGen) return;
                if (!i.video()) {
                    // (a song: the screen shows a note; nothing to decode)
                    info = i;
                    probed = true;
                    return;
                }
                Config c = Config.get();
                int[] size = Decoding.size(i, tv, blocks, c.tvQuality, c.videoQuality);
                double fps = Math.min(i.fps(), c.maxFps);
                // (a moment ahead: ffmpeg needs a moment to start; on one of the video's own pictures, so each shows at its time)
                double from = continuous ? Decoding.snap(clock() + videoLead, i.fps()) : Math.max(0, clock());
                long asked = System.nanoTime();
                Process p = Ffmpeg.start(Decoding.videoArgs(f, from, size[0], size[1], fps, Decoding.threads(i, tv), c.gpuDecoding, !continuous));
                VideoDecoder d = new VideoDecoder(p, p.getInputStream(), size[0], size[1], fps, from, this::clock, !continuous, asked);
                synchronized (this) {
                    if (gen != vGen) {
                        d.close();
                        return;
                    }
                    vd = d;
                }
            } catch (Exception e) {
                GalleryTheater.LOGGER.warn("[gallerytheater] could not play {}: {}", f.getFileName(), e.toString());
                if (gen == vGen) {
                    status = "missing";
                    message = "Can't play \"" + f.getFileName() + "\": " + e.getMessage();
                }
            } finally {
                if (gen == vGen) videoStarting = false;
            }
        });
    }

    private synchronized void closeVideo() {
        vGen++;
        videoStarting = false;
        videoIdleSince = 0;
        if (vd != null) vd.close();
        vd = null;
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
                tex = new DynamicTexture(() -> "video screen", new NativeImage(v.width, v.height, false));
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
        if (v.single) closeVideo(); // (that was the one picture: its buffers aren't needed any more)
    }

    // ---------------------------------------------------------------- the sound

    /** A place this screen's sound can come from: one of its speakers, or the screen itself. */
    public record Spot(Playback owner, String key, Vec3 at, int channel, int reach) {
    }

    /** Where this screen's sound would come from right now (nothing if it's paused, silent or has no sound). */
    List<Spot> spots(Minecraft mc) {
        List<Spot> out = new ArrayList<>();
        if (frozen || !playing || file == null || be.volume <= 0 || mc.level == null || (probed && !info.audio())) return out;
        Config c = Config.get();
        if (be.isTv()) {
            // a TV's own speakers
            out.add(new Spot(this, "tv", be.screenCenter(), 0, c.tvSoundRange));
            return out;
        }
        for (SpeakerBlockEntity sp : Tracked.speakersOf(mc.level, pos)) {
            BlockPos p = sp.getBlockPos();
            out.add(new Spot(this, p.getX() + "," + p.getY() + "," + p.getZ() + "/" + sp.channel, Vec3.atCenterOf(p), sp.channel, c.speakerRange));
        }
        if (out.isEmpty()) {
            // no speakers linked: the screen's own two ends
            int reach = (int) Math.min(160, Math.max(c.speakerRange, be.screenWidth() * 1.5f));
            out.add(new Spot(this, "screen-left", be.screenPoint(-0.75, 0.5), 1, reach));
            out.add(new Spot(this, "screen-right", be.screenPoint(0.75, 0.5), 2, reach));
        }
        return out;
    }

    /** The spots of this screen that sound now (chosen among every screen's: the few nearest you). */
    void sound(Minecraft mc, List<Spot> mine) {
        long now = System.currentTimeMillis();
        if (mine.isEmpty()) {
            stopOuts(mc);
            if (song != null || audioStarting) {
                if (audioIdleSince == 0) audioIdleSince = now;
                else if (now - audioIdleSince > AUDIO_GRACE) closeAudio();
            }
            return;
        }
        audioIdleSince = 0;
        TheaterAudio.Song s = song;
        if (s == null) {
            if (!audioStarting) startAudio();
            return;
        }
        if (!audioReady) {
            // the game takes the first 4 seconds of a sound at once: wait until that much is decoded (it takes a moment)
            long want = Math.round((clock() - s.startSec + 4.5) * TheaterAudio.RATE);
            if (s.decoded() >= want || s.ended() || now - audioStartedAt > 2500) audioReady = true;
            else return;
        }
        Set<String> keys = new HashSet<>();
        for (Spot sp : mine) keys.add(sp.key());
        for (String k : new ArrayList<>(outs.keySet())) {
            if (keys.contains(k)) continue;
            Out o = outs.remove(k);
            o.stopped = true;
            mc.getSoundManager().stop(o);
            s.drop(o.tap);
        }
        for (Spot sp : mine) {
            Out o = outs.get(sp.key());
            if (o != null && mc.getSoundManager().isActive(o)) continue;
            if (o != null) {
                // (stopped by the game: its sound list was full, or it was held back) start it again
                outs.remove(sp.key());
                o.stopped = true;
                s.drop(o.tap);
            }
            if (s.ended() && s.decoded() <= Math.round((clock() - s.startSec) * TheaterAudio.RATE)) continue; // (the sound is over)
            Out out = new Out(this, s.tap(sp.channel()), sp.at(), sp.reach());
            outs.put(sp.key(), out);
            mc.getSoundManager().play(out);
        }
    }

    /** Every tick: the sounds follow the volume at once, and stay on the video's clock. */
    void tickSound(Minecraft mc) {
        if (outs.isEmpty()) return;
        double now = clock();
        for (Out o : outs.values()) {
            long[] w = SoundCard.where(mc, o);
            if (w != null) o.tap.observeQueue((int) w[0], w[1], now);
        }
    }

    private void startAudio() {
        audioStarting = true;
        audioStarts++;
        audioReady = false;
        audioStartedAt = System.currentTimeMillis();
        final int gen = ++aGen;
        final Path f = file;
        STARTER.execute(() -> {
            try {
                MediaInfo i = Ffmpeg.probe(f);
                if (gen != aGen) return;
                if (!i.audio()) {
                    info = i;
                    probed = true;
                    return;
                }
                double from = Math.max(0, clock() + 0.2);
                Process p = Ffmpeg.start(Decoding.audioArgs(f, from));
                TheaterAudio.Song s = new TheaterAudio.Song(from, p.getInputStream(), p, this::clock);
                synchronized (this) {
                    if (gen != aGen) {
                        s.close();
                        return;
                    }
                    song = s;
                    audioStartedAt = System.currentTimeMillis(); // (the wait for its first seconds counts from here: ffmpeg may have been slow to start)
                }
            } catch (Exception e) {
                GalleryTheater.LOGGER.warn("[gallerytheater] could not play the sound of {}: {}", f.getFileName(), e.toString());
            } finally {
                if (gen == aGen) audioStarting = false;
            }
        });
    }

    private synchronized void closeAudio() {
        aGen++;
        audioStarting = false;
        audioIdleSince = 0;
        audioReady = false;
        if (song != null) song.close();
        song = null;
    }

    void stopOuts(Minecraft mc) {
        if (outs.isEmpty()) return;
        TheaterAudio.Song s = song;
        for (Out o : outs.values()) {
            o.stopped = true;
            mc.getSoundManager().stop(o);
            if (s != null) s.drop(o.tap);
        }
        outs.clear();
    }

    // ---------------------------------------------------------------- pausing with the game, leaving

    /** The game is paused: stop the picture and sound where they are (they start again when it goes on). */
    void freeze(Minecraft mc) {
        frozen = true;
        stopOuts(mc);
        closeVideo();
        closeAudio();
    }

    void unfreeze() {
        frozen = false;
        serial = Long.MIN_VALUE; // starts again at the screen's moment
    }

    void close(Minecraft mc) {
        stopOuts(mc);
        closeVideo();
        closeAudio();
        if (tex != null) mc.getTextureManager().release(texId);
        tex = null;
        hasPicture = false;
    }

    /** The sound event whose reach (how far it carries, in blocks) is nearest the wanted one (sounds.json has 8 to 160 in fours). */
    static Identifier streamEvent(int reach) {
        int r = Math.clamp(Math.round(reach / 4f) * 4, 8, 160);
        return Identifier.fromNamespaceAndPath(GalleryTheater.MOD_ID, "stream_" + r);
    }

    /** One speaker's sound, from its spot. Its loudness is the screen's volume, followed every tick. */
    static final class Out extends AbstractSoundInstance implements TickableSoundInstance {
        final TheaterAudio.Tap tap;
        private final Playback owner;
        volatile boolean stopped;

        Out(Playback owner, TheaterAudio.Tap tap, Vec3 at, int reach) {
            super(streamEvent(reach), SoundSource.RECORDS, RandomSource.create());
            this.owner = owner;
            this.tap = tap;
            this.x = at.x;
            this.y = at.y;
            this.z = at.z;
            this.volume = owner.be.volume / 100f;
            this.pitch = 1f;
            this.attenuation = SoundInstance.Attenuation.LINEAR;
        }

        @Override
        public boolean isStopped() {
            return stopped;
        }

        @Override
        public void tick() {
            this.volume = owner.be.volume / 100f;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary loader, Identifier id, boolean repeatInstantly) {
            return CompletableFuture.completedFuture(tap);
        }
    }
}
