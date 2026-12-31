package net.gallerytheater.client.theater;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.DoubleSupplier;

/**
 * Reads a video's pictures from ffmpeg (raw RGBA, one after another, at a steady frame rate from {@code startSec}) and
 * hands over each one when the video's clock gets to it. Late pictures are skipped while ffmpeg is catching up (they
 * come quickly then); if they come slowly, the computer can't read this video any faster and they're shown late
 * rather than not at all. If it falls far behind it asks to be restarted at the clock.
 */
public final class VideoDecoder {
    public final int width, height;
    public final double fps, startSec;
    private final DoubleSupplier clock;
    private final Process process;
    private final Thread thread;
    /** Just one picture (a paused video, or a still for a screen that isn't playing for you). */
    public final boolean single;
    private volatile boolean closed;
    private final ConcurrentLinkedQueue<Frame> free = new ConcurrentLinkedQueue<>();
    private final AtomicReference<Frame> ready = new AtomicReference<>();
    /** Ran out of pictures (the video is over); fell too far behind. */
    public volatile boolean ended, behind;
    /** This far behind the clock (seconds), it asks for a restart. */
    public static final double BEHIND = 2.5;
    /** Tests: pictures read, shown (handed over), skipped, and shown late (a computer too slow for this video). */
    public volatile int read, handed, skipped, late;
    /** When its ffmpeg was asked for, and when its first picture had arrived (System.nanoTime; 0 = not yet). */
    public final long startedNanos;
    public volatile long firstFrameNanos;
    /** Tests / sync: the newest picture's time and when it was handed over. */
    public volatile double lastFrameTime = -1;

    public static final class Frame {
        public final ByteBuffer pixels;
        public double time;
        /** Average brightness of the picture's middle (0..255), measured as it's read (tests: flash timing). */
        public int midBrightness;

        Frame(int bytes) {
            pixels = ByteBuffer.allocateDirect(bytes);
        }
    }

    /**
     * @param single just one picture (a paused video), then stop
     */
    public VideoDecoder(Process process, InputStream rgba, int width, int height, double fps, double startSec, DoubleSupplier clock, boolean single) {
        this(process, rgba, width, height, fps, startSec, clock, single, System.nanoTime());
    }

    /** @param startedNanos when the start began (before ffmpeg was launched): {@link #startTook} counts from there */
    public VideoDecoder(Process process, InputStream rgba, int width, int height, double fps, double startSec, DoubleSupplier clock, boolean single, long startedNanos) {
        this.startedNanos = startedNanos;
        this.process = process;
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.startSec = startSec;
        this.clock = clock;
        this.single = single;
        for (int i = 0; i < 3; i++) free.add(new Frame(width * height * 4));
        thread = new Thread(() -> run(rgba), "gallerytheater-video");
        thread.setDaemon(true);
        thread.start();
    }

    /** The newest picture that's due, or null if there's none new. Give it back with {@link #recycle} after uploading. */
    public Frame take() {
        Frame f = ready.getAndSet(null);
        if (f != null) handed++;
        return f;
    }

    public void recycle(Frame f) {
        if (f != null && f.pixels.capacity() == width * height * 4) free.add(f);
    }

    /** Seconds from the start being asked for to the first picture having arrived (-1: none yet). */
    public double startTook() {
        long first = firstFrameNanos;
        return first == 0 ? -1 : (first - startedNanos) / 1e9;
    }

    private void run(InputStream in) {
        try (in) {
            byte[] chunk = new byte[64 * 1024]; // (big reads: few trips to the pipe for each picture)
            long index = 0;
            while (!closed) {
                Frame f = free.poll();
                if (f == null) {
                    // the newest one hasn't been taken yet: wait for the game to draw
                    Thread.sleep(2);
                    continue;
                }
                long asked = System.nanoTime();
                f.pixels.clear();
                while (f.pixels.hasRemaining()) {
                    int n = in.read(chunk, 0, Math.min(chunk.length, f.pixels.remaining()));
                    if (n < 0) {
                        free.add(f);
                        ended = true;
                        return;
                    }
                    f.pixels.put(chunk, 0, n);
                }
                f.pixels.flip();
                long arrived = System.nanoTime();
                if (firstFrameNanos == 0) firstFrameNanos = arrived;
                f.time = startSec + index / fps;
                f.midBrightness = brightness(f.pixels);
                boolean first = index == 0;
                index++;
                read++;
                if (single) {
                    publish(f);
                    ended = true;
                    return;
                }
                double now = clock.getAsDouble();
                if (f.time < now - 1.5 / fps) {
                    // late
                    if (f.time < now - BEHIND) {
                        // hopeless: ask for a restart at the clock
                        skipped++;
                        free.add(f);
                        behind = true;
                        return;
                    }
                    // Did it take about a picture's time to come? Then this is as fast as the computer reads this video:
                    // show it late rather than nothing. If it came quickly, ffmpeg is catching up: skip to the newer ones.
                    boolean slow = !first && (arrived - asked) / 1e9 >= 0.7 / fps;
                    if (slow) {
                        late++;
                        publish(f);
                    } else {
                        skipped++;
                        free.add(f);
                    }
                    continue;
                }
                // wait until it's due (half a frame early: it shows on the next drawn frame)
                while (!closed) {
                    double wait = f.time - 0.5 / fps - clock.getAsDouble();
                    if (wait <= 0) break;
                    Thread.sleep(Math.max(1, Math.min(20, (long) (wait * 1000))));
                }
                publish(f);
            }
        } catch (Exception ignored) {
            // closed under it, or ffmpeg stopped
        } finally {
            if (!closed && !behind) ended = true;
        }
    }

    private void publish(Frame f) {
        lastFrameTime = f.time;
        Frame old = ready.getAndSet(f);
        if (old != null) {
            skipped++;
            free.add(old);
        }
    }

    private int brightness(ByteBuffer px) {
        // a 16 x 16 grid of samples around the middle
        long sum = 0;
        int n = 0;
        for (int gy = 0; gy < 16; gy++) {
            int y = height / 4 + gy * (height / 2) / 16;
            for (int gx = 0; gx < 16; gx++) {
                int x = width / 4 + gx * (width / 2) / 16;
                int i = (y * width + x) * 4;
                sum += (px.get(i) & 0xFF) + (px.get(i + 1) & 0xFF) + (px.get(i + 2) & 0xFF);
                n += 3;
            }
        }
        return (int) (sum / Math.max(1, n));
    }

    public boolean alive() {
        return thread.isAlive();
    }

    public void close() {
        closed = true;
        if (process != null) process.destroyForcibly();
        thread.interrupt();
    }
}
