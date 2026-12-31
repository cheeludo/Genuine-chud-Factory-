package net.gallerytheater.client.theater;

import net.gallerytheater.block.ScreenShape;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** How a video is read by ffmpeg: at what size, with how much of the processor, and with which arguments. */
public final class Decoding {
    private Decoding() {
    }

    /**
     * The size (pixels) a video is decoded at: the theater by its quality setting (the picture's height), a TV by its
     * size in blocks (its shorter side: small TVs need few pixels, which keeps lots of them light). Never more than the
     * video has, and at most 1920 on the longer side.
     *
     * @param tvQuality 0 = by the TV's size, else a fixed number
     */
    public static int[] size(MediaInfo i, boolean tv, int blocks, int tvQuality, int theaterQuality) {
        double a = i.aspect();
        int shortSide = tv ? ScreenShape.tvPixels(blocks, tvQuality) : theaterQuality;
        int w, h;
        if (a >= 1 || !tv) {
            // (the theater's screen is wide: what counts is the picture's height)
            h = Math.min(shortSide, Math.max(2, i.height()));
            w = (int) Math.round(h * a);
        } else {
            w = Math.min(shortSide, Math.max(2, i.width()));
            h = (int) Math.round(w / a);
        }
        if (Math.max(w, h) > 1920) {
            double s = 1920.0 / Math.max(w, h);
            w = (int) Math.round(w * s);
            h = (int) Math.round(h * s);
        }
        return new int[]{Math.max(2, w - w % 2), Math.max(2, h - h % 2)};
    }

    /** How many threads ffmpeg decodes with: one is plenty for an ordinary video on a TV (and keeps each TV light). */
    public static int threads(MediaInfo i, boolean tv) {
        if (!tv) return 0; // (the theater: as many as ffmpeg likes)
        double load = (double) i.width() * i.height() * Math.max(1, i.fps());
        return load <= 1920.0 * 1080 * 31 ? 1 : load <= 3840.0 * 2160 * 31 ? 2 : 4;
    }

    /**
     * How far ahead of the clock (seconds) a video's pictures are asked for, so the first one is there when its moment
     * comes: what starting took the last time, and a little more. (A computer that takes seconds to start ffmpeg would
     * otherwise be late every time, and start over and over.)
     */
    public static double lead(double lastStartTook) {
        if (!(lastStartTook > 0)) return MIN_LEAD;
        return Math.clamp(lastStartTook * 1.25 + 0.1, MIN_LEAD, MAX_LEAD);
    }

    public static final double MIN_LEAD = 0.2, MAX_LEAD = 8;

    /**
     * The first picture at or after a moment: videos have their pictures at whole multiples of 1/fps, and ffmpeg starts
     * with the first one that isn't before the moment asked for. Asking for exactly that picture's time means every
     * picture is shown at its own time (not up to a picture early).
     */
    public static double snap(double from, double videoFps) {
        if (!(videoFps > 0) || !(from > 0)) return Math.max(0, from);
        return Math.ceil(from * videoFps - 1e-3) / videoFps;
    }

    /** ffmpeg's arguments for a video's pictures from a moment on: raw RGBA frames of w x h at a steady rate. */
    public static List<String> videoArgs(Path f, double from, int w, int h, double fps, int threads, boolean gpu, boolean single) {
        List<String> a = new ArrayList<>(List.of("-hide_banner", "-loglevel", "error", "-nostdin"));
        if (gpu) a.addAll(List.of("-hwaccel", "auto"));
        if (threads > 0) a.addAll(List.of("-threads", String.valueOf(threads)));
        a.addAll(List.of("-ss", String.format(Locale.ROOT, "%.3f", from), "-i", f.toString(), "-map", "0:v:0", "-an", "-sn", "-dn",
            "-vf", "fps=" + String.format(Locale.ROOT, "%.6f", fps) + ",scale=" + w + ":" + h + ":flags=bilinear,setsar=1,format=rgba",
            "-f", "rawvideo", "-pix_fmt", "rgba"));
        if (single) a.addAll(List.of("-frames:v", "1"));
        a.add("pipe:1");
        return a;
    }

    /** ffmpeg's arguments for a video's sound from a moment on: 16-bit stereo at {@link TheaterAudio#RATE}. */
    public static List<String> audioArgs(Path f, double from) {
        return List.of("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", String.format(Locale.ROOT, "%.3f", from), "-i", f.toString(),
            "-map", "0:a:0", "-vn", "-sn", "-dn", "-ac", "2", "-ar", String.valueOf(TheaterAudio.RATE), "-f", "s16le", "pipe:1");
    }
}
