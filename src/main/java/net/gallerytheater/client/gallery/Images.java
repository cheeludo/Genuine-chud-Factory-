package net.gallerytheater.client.gallery;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.Folders;
import net.gallerytheater.client.Pixels;
import net.gallerytheater.client.theater.Ffmpeg;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Your pictures as game textures: small thumbnails for the gallery (saved on disk after the first time, so even
 * thousands open quickly) and bigger versions for frames. Everything is read on helper threads; the game only uploads
 * a few finished pictures per frame, and forgets ones it hasn't shown for a while.
 */
@Environment(EnvType.CLIENT)
public final class Images {
    public static final int THUMB = 256;
    /** What shows through the see-through parts of a picture in the gallery (the cells' own colour). */
    public static final int THUMB_BACKGROUND = 0x23262C;
    private static final int MAX_THUMBS = 900, UPLOADS_PER_FRAME = 6;
    private static final long FRAME_BUDGET = 640L << 20; // bytes of frame pictures kept
    private static int counter;

    public enum State { LOADING, READY, FAILED }

    public static final class Pic {
        public volatile State state = State.LOADING;
        public Identifier id;
        public volatile int width, height;
        long lastUsed = System.currentTimeMillis(), bytes;
        volatile NativeImage pending;
        volatile long requestedAt = System.currentTimeMillis();
    }

    private static final Map<String, Pic> THUMBS = new LinkedHashMap<>(256, 0.75f, true);
    private static final Map<String, Pic> FRAMES = new LinkedHashMap<>(64, 0.75f, true);
    private static final ConcurrentLinkedQueue<Pic> TO_UPLOAD = new ConcurrentLinkedQueue<>();
    /** Newest asks first: what you're looking at now loads before what you scrolled past. */
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(3, 3, 30, TimeUnit.SECONDS, new LinkedBlockingDeque<>() {
        @Override
        public boolean offer(Runnable r) {
            return offerFirst(r);
        }
    }, r -> {
        Thread t = new Thread(r, "gallerytheater-pictures");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    /** Tests: thumbnails read from the disk cache / made fresh / failed, frame pictures loaded. */
    public static volatile int cacheHits, made, failed, frameLoads;

    private Images() {
    }

    // ---------------------------------------------------------------- asking for pictures (render thread)

    /** The gallery thumbnail (at most 256 px), or a Pic still loading. */
    public static Pic thumb(Folders.Entry e) {
        String key = e.name() + "|" + e.size() + "|" + e.modified();
        Pic p = THUMBS.get(key);
        if (p != null && p.state == State.FAILED && p.width == -1) p = null; // (skipped while you scrolled past: now it's wanted)
        if (p == null) {
            p = new Pic();
            THUMBS.put(key, p);
            Pic pic = p;
            POOL.execute(() -> loadThumb(pic, e));
        }
        p.lastUsed = System.currentTimeMillis();
        p.requestedAt = p.lastUsed;
        return p;
    }

    /** A frame's picture, at least {@code px} on its longest side when the file has that many (null name: none). */
    public static Pic frame(String name, int px) {
        if (name == null || name.isEmpty()) return null;
        Path f = Folders.gallery().resolve(name).normalize();
        if (!f.startsWith(Folders.gallery().normalize())) return null;
        String key = name + "@" + px;
        Pic p = FRAMES.get(key);
        if (p == null) {
            // a smaller one already in memory shows meanwhile
            p = new Pic();
            FRAMES.put(key, p);
            Pic pic = p;
            POOL.execute(() -> loadFrame(pic, f, px));
        }
        p.lastUsed = System.currentTimeMillis();
        return p;
    }

    /** The best already-loaded version of a frame picture (any size), for showing while a bigger one loads. */
    public static Pic anyReady(String name) {
        Pic best = null;
        for (Map.Entry<String, Pic> e : FRAMES.entrySet()) {
            if (e.getValue().state == State.READY && e.getKey().startsWith(name + "@") && (best == null || e.getValue().width > best.width)) best = e.getValue();
        }
        return best;
    }

    /** The pixel size a frame of this many blocks should use. */
    public static int pixelsFor(int blocks) {
        int q = Config.get().pictureQuality;
        int px = blocks <= 1 ? 256 : blocks <= 3 ? 512 : blocks <= 8 ? 1024 : 2048;
        return Math.min(px, Math.max(256, q));
    }

    /** Tests: pictures that were read stay "loading" while this is on (a slow disk). */
    public static volatile boolean holdForTest;

    /** Render thread, every frame: uploads a few finished pictures; forgets old ones. */
    public static void pump() {
        Minecraft mc = Minecraft.getInstance();
        for (int i = 0; i < UPLOADS_PER_FRAME && !holdForTest; i++) {
            Pic p = TO_UPLOAD.poll();
            if (p == null) break;
            NativeImage img = p.pending;
            p.pending = null;
            if (img == null) continue;
            p.id = Identifier.fromNamespaceAndPath(GalleryTheater.MOD_ID, "dynamic/picture_" + (counter++));
            mc.getTextureManager().register(p.id, new DynamicTexture(() -> "gallery picture", img));
            p.bytes = (long) img.getWidth() * img.getHeight() * 4;
            p.state = State.READY;
        }
        evict(mc);
    }

    private static long lastEvict;

    private static void evict(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (now - lastEvict < 1000) return;
        lastEvict = now;
        // thumbnails: the least recently shown beyond the limit, and any not shown for 2 minutes
        Iterator<Map.Entry<String, Pic>> it = THUMBS.entrySet().iterator();
        int over = THUMBS.size() - MAX_THUMBS;
        while (it.hasNext()) {
            Pic p = it.next().getValue();
            if (p.state == State.LOADING) continue;
            if (over > 0 || now - p.lastUsed > 120_000) {
                release(mc, p);
                it.remove();
                over--;
            }
        }
        long total = 0;
        for (Pic p : FRAMES.values()) total += p.bytes;
        it = FRAMES.entrySet().iterator();
        while (it.hasNext()) {
            Pic p = it.next().getValue();
            if (p.state == State.LOADING) continue;
            boolean stale = now - p.lastUsed > 30_000;
            if (stale && (total > FRAME_BUDGET || now - p.lastUsed > 300_000)) {
                total -= p.bytes;
                release(mc, p);
                it.remove();
            }
        }
    }

    private static void release(Minecraft mc, Pic p) {
        if (p.id != null) mc.getTextureManager().release(p.id);
        p.id = null;
        NativeImage img = p.pending;
        if (img != null) img.close();
    }

    /** Frame pictures in memory now, and their bytes (tests). */
    public static long frameBytes() {
        long t = 0;
        for (Pic p : FRAMES.values()) t += p.bytes;
        return t;
    }

    public static int frameCount() {
        return FRAMES.size();
    }

    public static int thumbCount() {
        return THUMBS.size();
    }

    /** Pictures waiting to be read (tests). */
    public static int queued() {
        return POOL.getQueue().size() + POOL.getActiveCount() + TO_UPLOAD.size();
    }

    /** Forget everything (the folder changed). */
    public static void clear() {
        Minecraft mc = Minecraft.getInstance();
        for (Pic p : THUMBS.values()) release(mc, p);
        for (Pic p : FRAMES.values()) release(mc, p);
        THUMBS.clear();
        FRAMES.clear();
        LISTINGS.clear();
    }

    // ---------------------------------------------------------------- reading (helper threads)

    private static void loadThumb(Pic p, Folders.Entry e) {
        // (scrolled far past it before its turn: skip it; asked again, it comes back)
        if (System.currentTimeMillis() - p.requestedAt > 4000) {
            p.state = State.FAILED;
            p.width = -1;
            return;
        }
        try {
            // (kept as small JPEGs: ten thousand photos' thumbnails are about 100 MB, not 1 GB)
            Path cache = Config.dataDir().resolve("thumbs").resolve(hash(e.name() + "|" + e.size() + "|" + e.modified()) + ".jpg");
            int[][] dims = new int[1][];
            int[] px = null;
            if (Files.isRegularFile(cache)) {
                BufferedImage b = ImageIO.read(cache.toFile());
                if (b != null) {
                    px = argb(b);
                    dims[0] = new int[]{b.getWidth(), b.getHeight()};
                    cacheHits++;
                }
            }
            if (px == null) {
                Object[] d = decode(e.path(), THUMB);
                if (d == null) throw new java.io.IOException("unreadable");
                px = (int[]) d[0];
                dims[0] = new int[]{(int) d[1], (int) d[2]};
                try {
                    Files.createDirectories(cache.getParent());
                    BufferedImage b = new BufferedImage(dims[0][0], dims[0][1], BufferedImage.TYPE_INT_RGB);
                    b.setRGB(0, 0, dims[0][0], dims[0][1], Decode.flatten(px, THUMB_BACKGROUND), 0, dims[0][0]);
                    Path tmp = cache.resolveSibling(cache.getFileName() + ".tmp");
                    if (ImageIO.write(b, "jpg", tmp.toFile())) Files.move(tmp, cache, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    else Files.deleteIfExists(tmp);
                } catch (Exception ignored) {
                }
                made++;
            }
            finish(p, px, dims[0][0], dims[0][1]);
        } catch (Throwable t) {
            failed++;
            p.state = State.FAILED;
            GalleryTheater.LOGGER.debug("[gallerytheater] thumbnail failed for {}: {}", e.name(), t.toString());
        }
    }

    private static void loadFrame(Pic p, Path f, int px) {
        try {
            Object[] d = decode(f, px);
            if (d == null) throw new java.io.IOException("unreadable");
            finish(p, (int[]) d[0], (int) d[1], (int) d[2]);
            frameLoads++;
        } catch (Throwable t) {
            p.state = State.FAILED;
            GalleryTheater.LOGGER.warn("[gallerytheater] could not show {}: {}", f.getFileName(), t.toString());
        }
    }

    private static void finish(Pic p, int[] px, int w, int h) {
        NativeImage img = new NativeImage(w, h, false);
        Pixels.copy(px, img, w, h);
        p.width = w;
        p.height = h;
        p.pending = img;
        TO_UPLOAD.add(p);
    }

    /** Reads a picture, upright, at most maxSide on its longest side. Returns {argb[], w, h} or null. */
    public static Object[] decode(Path file, int maxSide) throws Exception {
        return Decode.decode(file, maxSide, args -> Ffmpeg.find() == null ? null : Ffmpeg.start(args));
    }

    static int[] argb(BufferedImage b) {
        return Decode.argb(b);
    }

    private static String hash(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    // ---------------------------------------------------------------- folder listings (cached, refreshed in the background)

    private static final Map<String, Listing> LISTINGS = new ConcurrentHashMap<>();

    private static final class Listing {
        volatile List<Folders.Entry> entries = List.of();
        volatile long at;
        volatile boolean loading, loaded;
    }

    /** The pictures in a folder (and its subfolders), from the cache; refreshed every few seconds on a helper thread. */
    public static List<Folders.Entry> listing(Path dir) {
        Listing l = LISTINGS.computeIfAbsent(dir.toAbsolutePath().toString(), k -> new Listing());
        long now = System.currentTimeMillis();
        if (!l.loading && now - l.at > 4000) {
            l.loading = true;
            Thread t = new Thread(() -> {
                try {
                    l.entries = Folders.list(dir, true);
                } finally {
                    l.at = System.currentTimeMillis();
                    l.loading = false;
                    l.loaded = true;
                }
            }, "gallerytheater-list");
            t.setDaemon(true);
            t.start();
        }
        return l.entries;
    }

    /** Has the folder been read at least once? */
    public static boolean listed(Path dir) {
        Listing l = LISTINGS.get(dir.toAbsolutePath().toString());
        return l != null && l.loaded;
    }

    /** Read the folder again now (after pictures were added). */
    public static void relist(Path dir) {
        Listing l = LISTINGS.get(dir.toAbsolutePath().toString());
        if (l != null) l.at = 0;
    }

    /** Pictures in the same folder as this one (for a slideshow), sorted by name. */
    public static List<Folders.Entry> album(String name) {
        int slash = name.lastIndexOf('/');
        String folder = slash < 0 ? "" : name.substring(0, slash + 1);
        List<Folders.Entry> out = new ArrayList<>();
        for (Folders.Entry e : listing(Folders.gallery())) {
            if (e.name().startsWith(folder) && e.name().indexOf('/', folder.length()) < 0) out.add(e);
        }
        return out;
    }
}
