package net.gallerytheater.client.theater;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.DoubleSupplier;

/**
 * Reads a video's pictures from ffmpeg (raw RGBA, one after another, at a steady frame rate from {@code startSec}) and
 * hands over each one when the video's clock gets to it. Late pictures are skipped; if it falls far behind (a slow
 * computer, a pause of the game) it asks to be restarted at the clock.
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
    /** Tests: pictures read, shown (handed over) and skipped. */
    public volatile int read, handed, skipped;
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

    private void run(InputStream in) {
        try (ReadableByteChannel ch = Channels.newChannel(in)) {
            long index = 0;
            while (!closed) {
                Frame f = free.poll();
                if (f == null) {
                    // the newest one hasn't been taken yet: wait for the game to draw
                    Thread.sleep(2);
                    continue;
                }
                f.pixels.clear();
                while (f.pixels.hasRemaining()) {
                    if (ch.read(f.pixels) < 0) {
                        free.add(f);
                        ended = true;
                        return;
                    }
                }
                f.pixels.flip();
                f.time = startSec + index / fps;
                f.midBrightness = brightness(f.pixels);
                index++;
                read++;
                if (single) {
                    publish(f);
                    ended = true;
                    return;
                }
                double now = clock.getAsDouble();
                if (f.time < now - 1.5 / fps) {
                    // late: skip it (and if it's hopeless, ask for a restart at the clock)
                    skipped++;
                    free.add(f);
                    if (f.time < now - 2.5) {
                        behind = true;
                        return;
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
