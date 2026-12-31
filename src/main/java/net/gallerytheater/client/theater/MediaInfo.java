package net.gallerytheater.client.theater;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What's in a video file: its length, picture size (as shown), frame rate, and whether it has a picture and sound. */
public record MediaInfo(double duration, int width, int height, double fps, boolean video, boolean audio) {
    public static final MediaInfo NONE = new MediaInfo(0, 0, 0, 0, false, false);

    public double aspect() {
        return width > 0 && height > 0 ? width / (double) height : 16 / 9.0;
    }

    private static final Pattern DURATION = Pattern.compile("Duration: (\\d+):(\\d+):(\\d+(?:\\.\\d+)?)");
    private static final Pattern VIDEO = Pattern.compile("Stream #\\d+:\\d+[^\\n]*?: Video: ([^\\n]*)");
    private static final Pattern SIZE = Pattern.compile("(?<![0-9x])(\\d{2,5})x(\\d{2,5})(?![0-9])");
    private static final Pattern SAR = Pattern.compile("SAR (\\d+):(\\d+)");
    private static final Pattern FPS = Pattern.compile("([\\d.]+) fps");
    private static final Pattern TBR = Pattern.compile("([\\d.]+)k? tbr");
    private static final Pattern ROTATION = Pattern.compile("rotation of (-?[\\d.]+) degrees");

    /** Reads ffmpeg's description of a file (what it prints for "ffmpeg -i file"). */
    public static MediaInfo parse(String text) {
        double dur = 0;
        Matcher m = DURATION.matcher(text);
        if (m.find()) dur = Integer.parseInt(m.group(1)) * 3600 + Integer.parseInt(m.group(2)) * 60 + Double.parseDouble(m.group(3));
        boolean audio = Pattern.compile("Stream #\\d+:\\d+[^\\n]*?: Audio:").matcher(text).find();
        Matcher v = VIDEO.matcher(text);
        int w = 0, h = 0;
        double fps = 0;
        boolean video = false;
        while (v.find()) {
            String line = v.group(1);
            if (line.contains("attached pic")) continue; // (an album cover in a song isn't a video)
            Matcher s = SIZE.matcher(line);
            if (!s.find()) continue;
            w = Integer.parseInt(s.group(1));
            h = Integer.parseInt(s.group(2));
            Matcher sar = SAR.matcher(line);
            if (sar.find()) {
                int a = Integer.parseInt(sar.group(1)), b = Integer.parseInt(sar.group(2));
                if (a > 0 && b > 0 && a != b) w = (int) Math.round(w * (double) a / b);
            }
            Matcher f = FPS.matcher(line);
            if (f.find()) fps = Double.parseDouble(f.group(1));
            else {
                Matcher t = TBR.matcher(line);
                if (t.find()) fps = Double.parseDouble(t.group(1));
            }
            video = true;
            // phone videos filmed upright are stored sideways with a note to turn them; ffmpeg turns them when it reads them
            int at = text.indexOf(v.group(0));
            String after = text.substring(at, Math.min(text.length(), at + 800));
            int nextStream = after.indexOf("Stream #", 10);
            if (nextStream > 0) after = after.substring(0, nextStream);
            Matcher r = ROTATION.matcher(after);
            if (r.find()) {
                double deg = Math.abs(Double.parseDouble(r.group(1))) % 180;
                if (Math.abs(deg - 90) < 1) {
                    int t = w;
                    w = h;
                    h = t;
                }
            }
            break;
        }
        if (fps <= 0 || fps > 240) fps = 30;
        return new MediaInfo(dur, w, h, exact(fps), video, audio);
    }

    /** ffmpeg prints TV rates rounded ("29.97 fps"): the real ones are 30000/1001 and its family. */
    public static double exact(double fps) {
        for (int base : new int[]{15, 24, 25, 30, 48, 50, 60, 120}) {
            double ntsc = base * 1000 / 1001.0;
            if (Math.abs(fps - ntsc) < 0.006 && Math.abs(fps - base) > 0.006) return ntsc;
        }
        return fps;
    }
}
