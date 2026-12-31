package net.gallerytheater.test;

import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The sound the game played (OpenAL's "wave writer" records it to a file while the test runs). */
final class Wav {
    final Path file;
    long dataStart = -1;
    int channels = 2, rate = 48000, bits = 16;
    /** (when, frames written then) pairs, to know when each frame was played. */
    final List<long[]> marks = new ArrayList<>();

    Wav(Path file) {
        this.file = file;
    }

    boolean header() {
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            byte[] b = new byte[Math.min(4096, (int) f.length())];
            f.readFully(b);
            ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
            if (b.length < 12 || b[0] != 'R' || b[8] != 'W') return false;
            int at = 12;
            while (at + 8 <= b.length) {
                String id = new String(b, at, 4);
                int len = bb.getInt(at + 4);
                if (id.equals("fmt ")) {
                    channels = bb.getShort(at + 10);
                    rate = bb.getInt(at + 12);
                    bits = bb.getShort(at + 22);
                } else if (id.equals("data")) {
                    dataStart = at + 8;
                    return true;
                }
                at += 8 + len + (len & 1);
                if (len < 0) return false;
            }
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    long framesNow() throws Exception {
        return (Files.size(file) - dataStart) / (channels * (bits / 8));
    }

    void mark() {
        try {
            if (dataStart < 0 && !header()) return;
            marks.add(new long[]{System.nanoTime(), framesNow()});
        } catch (Exception ignored) {
        }
    }

    /** nanoTime when frame k was written (a straight line fitted through the marks). */
    double nanosAt(long frame) {
        int n = marks.size();
        double mt = 0, mf = 0;
        for (long[] m : marks) {
            mt += m[0];
            mf += m[1];
        }
        mt /= n;
        mf /= n;
        double num = 0, den = 0;
        for (long[] m : marks) {
            num += (m[1] - mf) * (m[0] - mt);
            den += (m[1] - mf) * (m[1] - mf);
        }
        double slope = den == 0 ? 1e9 / rate : num / den;
        return mt + (frame - mf) * slope;
    }

    /** Frames per second the file grew at (should be its rate: the writer plays in real time). */
    double measuredRate() {
        long[] a = marks.get(0), b = marks.get(marks.size() - 1);
        return (b[1] - a[1]) / ((b[0] - a[0]) / 1e9);
    }

    /**
     * The beeps between two frames of the recording (a beep: loud after half a second of quiet): for each, when it began
     * (System.nanoTime) and how strong it was on the left and on the right.
     */
    List<double[]> beeps(long from, long to) throws Exception {
        short[][] s = read(from, to);
        List<double[]> beeps = new ArrayList<>();
        int quiet = rate; // (a beep right at the start counts)
        for (int k = 0; k < s[0].length; k++) {
            int a = Math.max(Math.abs(s[0][k]), Math.abs(s[1][k]));
            if (a > 1500 && quiet > rate / 2) {
                double el = 0, er = 0;
                for (int j = k; j < Math.min(s[0].length, k + rate / 25); j++) {
                    el += s[0][j] * (double) s[0][j];
                    er += s[1][j] * (double) s[1][j];
                }
                beeps.add(new double[]{nanosAt(from + k), el, er});
                quiet = 0;
            }
            quiet = a > 1500 ? 0 : quiet + 1;
        }
        return beeps;
    }

    /** Every beep recorded between the first and the last mark. */
    List<double[]> beeps() throws Exception {
        return beeps(marks.get(0)[1], marks.get(marks.size() - 1)[1]);
    }

    /** Reads frames [from, to) as {left[], right[]}. */
    short[][] read(long from, long to) throws Exception {
        int fs = channels * (bits / 8);
        int n = (int) Math.max(0, to - from);
        short[] l = new short[n], r = new short[n];
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            byte[] b = new byte[n * fs];
            f.seek(dataStart + from * fs);
            int got = f.read(b);
            ByteBuffer bb = ByteBuffer.wrap(b, 0, Math.max(0, got)).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < n && (i + 1) * fs <= got; i++) {
                if (bits == 16) {
                    l[i] = bb.getShort(i * fs);
                    r[i] = channels > 1 ? bb.getShort(i * fs + 2) : l[i];
                } else if (bits == 32) {
                    l[i] = (short) Math.max(-32768, Math.min(32767, bb.getFloat(i * fs) * 32767));
                    r[i] = channels > 1 ? (short) Math.max(-32768, Math.min(32767, bb.getFloat(i * fs + 4) * 32767)) : l[i];
                }
            }
        }
        return new short[][]{l, r};
    }
}
