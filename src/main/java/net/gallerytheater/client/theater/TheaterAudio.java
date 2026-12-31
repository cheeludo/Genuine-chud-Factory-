package net.gallerytheater.client.theater;

import net.minecraft.client.sounds.AudioStream;

import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * A video's sound, decoded once (stereo, 48 kHz) and shared by every speaker, so they all play the same moment. Each
 * speaker gets its own "tap" (mono: both channels mixed, or just the left or right one) that sounds from where the
 * speaker stands. A tap starts at the moment the video is at when it starts playing, and keeps itself in step with the
 * video's clock: if the sound card runs a little fast or slow, it stretches or squeezes the sound by a hair (at most
 * 0.4%, you can't hear it) until it's back in step.
 */
public final class TheaterAudio {
    public static final int RATE = 48000;

    private TheaterAudio() {
    }

    /** One stretch of the video's sound (from {@code startSec} on), as ffmpeg decodes it. */
    public static final class Song {
        private static final int CHUNK = 4096;
        private static final long AHEAD = RATE * 30L, KEEP_BEHIND = RATE * 8L;
        public final double startSec;
        private final DoubleSupplier clock;
        private final ArrayDeque<short[][]> chunks = new ArrayDeque<>();
        private long firstFrame, endFrame;
        private boolean eof;
        private volatile boolean closed;
        private final List<Tap> taps = new ArrayList<>();
        private final Thread reader;
        private final Process process;

        /** @param pcm 16-bit little-endian stereo at {@link #RATE} (ffmpeg's output); @param clock the video's time now, in seconds */
        public Song(double startSec, InputStream pcm, Process process, DoubleSupplier clock) {
            this.startSec = startSec;
            this.clock = clock;
            this.process = process;
            reader = new Thread(() -> readAll(pcm), "gallerytheater-sound");
            reader.setDaemon(true);
            reader.start();
        }

        private long expectedNow() {
            return Math.round((clock.getAsDouble() - startSec) * RATE);
        }

        private void readAll(InputStream in) {
            byte[] buf = new byte[CHUNK * 4];
            try (in) {
                while (!closed) {
                    synchronized (this) {
                        while (!closed && endFrame - Math.max(slowest(), expectedNow()) > AHEAD) wait(50);
                    }
                    if (closed) break;
                    int got = in.readNBytes(buf, 0, buf.length);
                    int frames = got / 4;
                    if (frames <= 0) break;
                    short[] l = new short[frames], r = new short[frames];
                    for (int i = 0, j = 0; i < frames; i++, j += 4) {
                        l[i] = (short) ((buf[j] & 0xFF) | buf[j + 1] << 8);
                        r[i] = (short) ((buf[j + 2] & 0xFF) | buf[j + 3] << 8);
                    }
                    synchronized (this) {
                        chunks.add(new short[][]{l, r});
                        endFrame += frames;
                        trim();
                    }
                    if (got < buf.length) break;
                }
            } catch (Exception ignored) {
            } finally {
                synchronized (this) {
                    eof = true;
                }
            }
        }

        private long slowest() {
            long m = Long.MAX_VALUE;
            for (Tap t : taps) if (!t.closed && t.started) m = Math.min(m, t.pos);
            return m == Long.MAX_VALUE ? Long.MIN_VALUE : m;
        }

        /** Frames decoded so far (from {@link #startSec}). */
        public synchronized long decoded() {
            return endFrame;
        }

        public synchronized boolean ended() {
            return eof;
        }

        public synchronized Tap tap(int channel) {
            Tap t = new Tap(this, channel);
            taps.add(t);
            return t;
        }

        public synchronized void drop(Tap t) {
            t.closed = true;
            taps.remove(t);
        }

        public void close() {
            closed = true;
            synchronized (this) {
                for (Tap t : taps) t.closed = true;
                chunks.clear();
                notifyAll();
            }
            if (process != null) process.destroyForcibly();
            reader.interrupt();
        }

        /**
         * Copies frames [from, from+n) into l/r; what isn't decoded (yet), or is before the start, is silence. Returns n,
         * or -1 once the sound is over.
         */
        synchronized int copy(long from, short[] l, short[] r, int n) {
            if (eof && from >= endFrame) return -1;
            Arrays.fill(l, 0, n, (short) 0);
            Arrays.fill(r, 0, n, (short) 0);
            long at = firstFrame;
            for (short[][] c : chunks) {
                int len = c[0].length;
                long cEnd = at + len;
                if (cEnd > from && at < from + n) {
                    long s = Math.max(at, from), e = Math.min(cEnd, from + n);
                    System.arraycopy(c[0], (int) (s - at), l, (int) (s - from), (int) (e - s));
                    System.arraycopy(c[1], (int) (s - at), r, (int) (s - from), (int) (e - s));
                }
                at = cEnd;
                if (at >= from + n) break;
            }
            notifyAll();
            return n;
        }

        /** Drops what every speaker has played (keeping a few seconds for a speaker that starts late). */
        private void trim() {
            long keep = Math.min(slowest() == Long.MIN_VALUE ? Long.MAX_VALUE : slowest(), expectedNow() - KEEP_BEHIND);
            long lead = 0;
            for (Tap t : taps) if (!t.closed && t.started) lead = Math.max(lead, t.pos);
            keep = Math.min(keep, lead - KEEP_BEHIND);
            while (!chunks.isEmpty() && firstFrame + chunks.peekFirst()[0].length <= keep) firstFrame += chunks.pollFirst()[0].length;
        }
    }

    /** One speaker's sound (mono, so the game plays it from the speaker's spot). */
    public static final class Tap implements AudioStream {
        private final Song song;
        /** 0 both channels mixed, 1 left, 2 right. */
        public final int channel;
        private static final int RAMP = RATE / 100;
        private final AudioFormat format = new AudioFormat(RATE, 16, 1, true, false);
        /** The song frame it hands to the sound card next (before the song's start: silence first). */
        volatile long pos;
        volatile boolean started;
        volatile boolean closed;
        private short[] l = new short[0], r = new short[0];
        // keeping in step
        private int steadyReads;
        private final long[] recent = new long[5];
        private long baseline = Long.MIN_VALUE;
        private double lastReadClock = Double.NaN;
        /** Tests: how far off the clock this tap is (seconds, + = ahead), how much it corrected in all (frames), jumps made. */
        public volatile double offsetSec;
        public volatile long corrected;
        public volatile int jumps;
        /** Loudness of what it just played (0..1). */
        public volatile float level;
        // what the sound card says it has played (when the game lets us ask it): {out start, out frames, song start, song frames}
        private final ArrayDeque<long[]> segments = new ArrayDeque<>();
        private long totalOut, lastReadNanos;
        private double deviceErr = Double.NaN, rawErr;
        private long deviceAt;
        /** Tests: how far off the clock what you hear is, measured from the sound card (seconds, + = ahead). */
        public volatile double heardOffsetSec = Double.NaN;

        Tap(Song song, int channel) {
            this.song = song;
            this.channel = channel;
        }

        @Override
        public AudioFormat getFormat() {
            return format;
        }

        @Override
        public synchronized ByteBuffer read(int size) throws IOException {
            if (closed) return null;
            int n = Math.max(1, size / 2);
            double now = song.clock.getAsDouble();
            long expected = song.expectedNow();
            if (!started) {
                pos = expected; // starts at the moment the video is at
                started = true;
            }
            // how much is queued up ahead of the clock; when the game asks after a buffer ran out (not in the first
            // quick fill), that's the sound card's queue: its change over time is the drift
            long lead = pos - expected;
            boolean steady = !Double.isNaN(lastReadClock) && now - lastReadClock > n * 0.25 / RATE;
            lastReadClock = now;
            int corr = 0;
            boolean device = !Double.isNaN(deviceErr) && System.nanoTime() - deviceAt < 2_000_000_000L;
            if (device) {
                // the sound card told us what it's playing: keep that on the clock (gently; small differences stay)
                double e = deviceErr;
                if (Math.abs(e) > RATE * 0.25) {
                    // far off (the game held the sound back a while, say): jump straight to the right moment
                    pos -= Math.round(rawErr);
                    jumps++;
                    deviceErr = Double.NaN;
                } else if (Math.abs(e) > RATE * 0.010) corr = (int) Math.clamp(e * 0.5, -n * 0.003, n * 0.003);
            } else if (steady) {
                // (the game asks a little late now and then, which only ever makes the queue look shorter: the
                // longest of the last few is the true one)
                recent[steadyReads % recent.length] = lead;
                steadyReads++;
                if (steadyReads == 4) {
                    long b = Long.MIN_VALUE;
                    for (int i = 0; i < 4; i++) b = Math.max(b, recent[i]);
                    baseline = b;
                } else if (steadyReads > 4) {
                    long now5 = Long.MIN_VALUE;
                    for (int i = 0; i < Math.min(steadyReads, recent.length); i++) now5 = Math.max(now5, recent[i]);
                    double err = now5 - baseline;
                    offsetSec = err / RATE;
                    // (the game asks once per tick, so this is only known to about 50 ms: a gentle hand, and leave
                    // small differences alone)
                    if (Math.abs(err) > RATE * 0.02) corr = (int) Math.clamp(err * 0.3, -n * 0.004, n * 0.004);
                    // (the older measurements, as they'd read after this correction)
                    for (int i = 0; i < recent.length; i++) recent[i] -= corr;
                }
            }
            int m = n - corr; // source frames for n frames out (fewer: the sound plays a hair slower and falls back in step)
            if (l.length < m) {
                l = new short[m];
                r = new short[m];
            }
            int got = song.copy(pos, l, r, m);
            if (got < 0) return null;
            segments.addLast(new long[]{totalOut, n, pos, m});
            while (segments.size() > 16) segments.removeFirst();
            totalOut += n;
            lastReadNanos = System.nanoTime();
            pos += m;
            corrected += corr;
            ByteBuffer out = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.LITTLE_ENDIAN);
            long outAt = totalOut - n; // (how loud is the speaker's own volume, set on the sound itself: it follows at once)
            double sum = 0;
            for (int i = 0; i < n; i++) {
                double x;
                if (m == n) x = sample(i);
                else {
                    double s = i * (double) (m - 1) / Math.max(1, n - 1);
                    int a = (int) s;
                    int b = Math.min(m - 1, a + 1);
                    double t = s - a;
                    x = sample(a) * (1 - t) + sample(b) * t;
                }
                double y = x;
                if (outAt + i < RAMP) y *= (outAt + i) / (double) RAMP; // (a speaker joining mid-sound fades in over 10 ms: no click)
                sum += y * y;
                out.putShort((short) Math.round(Math.clamp(y, -1, 1) * 32767));
            }
            level = (float) Math.min(1, Math.sqrt(sum / n) * 3);
            out.flip();
            return out;
        }

        /**
         * What the sound card has played: {@code queued} buffers still in its queue (the oldest may be played already) and
         * {@code offset} frames played into that queue. False if it can't tell right now (the game was just handing it
         * a buffer).
         */
        public synchronized boolean observeQueue(int queued, long offset, double clockNow) {
            if (queued <= 0 || queued > segments.size() || System.nanoTime() - lastReadNanos < 30_000_000L) return false;
            long inQueue = 0;
            int k = 0;
            for (var it = segments.descendingIterator(); it.hasNext() && k < queued; k++) inQueue += it.next()[1];
            return observe(totalOut - inQueue + offset, clockNow);
        }

        /** The sound card has played this many of the frames handed to it; the video's clock says clockNow. */
        public synchronized boolean observe(long playedOut, double clockNow) {
            if (!started || playedOut < 0 || playedOut > totalOut) return false;
            double expected = (clockNow - song.startSec) * RATE;
            // where the next frames handed over will be heard, against where the clock will be then: this is what a
            // correction now can still change (what's already queued plays as it is)
            double eff = pos - (expected + (totalOut - playedOut));
            rawErr = eff;
            deviceErr = Double.isNaN(deviceErr) || System.nanoTime() - deviceAt > 2_000_000_000L ? eff : deviceErr * 0.85 + eff * 0.15;
            deviceAt = System.nanoTime();
            offsetSec = deviceErr / RATE;
            // what's heard right now against the clock (for tests)
            for (long[] sgm : segments) {
                if (playedOut >= sgm[0] && playedOut < sgm[0] + sgm[1]) {
                    double src = sgm[2] + (playedOut - sgm[0]) * (double) sgm[3] / sgm[1];
                    heardOffsetSec = (src - expected) / RATE;
                    break;
                }
            }
            return true;
        }

        private double sample(int i) {
            return switch (channel) {
                case 1 -> l[i];
                case 2 -> r[i];
                default -> (l[i] + r[i]) * 0.5;
            } / 32768.0;
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
