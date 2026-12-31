package net.gallerytheater.test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Makes the test's pictures and videos (with ffmpeg). */
final class Media {
    /** Pictures made for the gallery (besides the special ones). */
    static final int BULK = 320;

    private Media() {
    }

    static void ffmpeg(String... args) throws Exception {
        List<String> a = new ArrayList<>(List.of("ffmpeg", "-v", "error", "-y", "-nostdin"));
        a.addAll(List.of(args));
        Process p = new ProcessBuilder(a).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        if (!p.waitFor(180, TimeUnit.SECONDS) || p.exitValue() != 0) throw new IOException("ffmpeg " + String.join(" ", args) + ": " + out);
    }

    static BufferedImage solid(int w, int h, Color c) {
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setColor(c);
        g.fillRect(0, 0, w, h);
        g.dispose();
        return b;
    }

    /** A picture with a number-ish pattern so they're all different. */
    static BufferedImage pattern(int i, int w, int h) {
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        float hue = (i * 0.618034f) % 1f;
        g.setColor(Color.getHSBColor(hue, 0.6f, 0.85f));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.getHSBColor((hue + 0.5f) % 1f, 0.7f, 0.5f));
        for (int k = 0; k < 6; k++) if ((i >> k & 1) == 1) g.fillRect(k * w / 6, h / 3, w / 6 - 4, h / 3);
        g.dispose();
        return b;
    }

    static void png(BufferedImage b, Path f) throws IOException {
        Files.createDirectories(f.getParent());
        ImageIO.write(b, "png", f.toFile());
    }

    static void jpg(BufferedImage b, Path f) throws IOException {
        Files.createDirectories(f.getParent());
        ImageIO.write(b, "jpg", f.toFile());
    }

    /**
     * A JPEG stored sideways (left half yellow, right half magenta, 1200 x 800) with EXIF orientation 6: shown upright
     * it's 800 x 1200 with yellow on top.
     */
    static void exifRotated(Path f) throws IOException {
        BufferedImage b = new BufferedImage(1200, 800, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setColor(Color.YELLOW);
        g.fillRect(0, 0, 600, 800);
        g.setColor(Color.MAGENTA);
        g.fillRect(600, 0, 600, 800);
        g.dispose();
        Path tmp = f.resolveSibling("tmp_noexif.jpg");
        jpg(b, tmp);
        byte[] jpg = Files.readAllBytes(tmp);
        Files.delete(tmp);
        // APP1 Exif, big-endian TIFF, one IFD entry: orientation = 6
        byte[] tiff = {'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] head = {'E', 'x', 'i', 'f', 0, 0};
        int len = 2 + head.length + tiff.length;
        byte[] app1 = new byte[4 + head.length + tiff.length];
        app1[0] = (byte) 0xFF;
        app1[1] = (byte) 0xE1;
        app1[2] = (byte) (len >> 8);
        app1[3] = (byte) len;
        System.arraycopy(head, 0, app1, 4, head.length);
        System.arraycopy(tiff, 0, app1, 4 + head.length, tiff.length);
        byte[] out = new byte[jpg.length + app1.length];
        System.arraycopy(jpg, 0, out, 0, 2);
        System.arraycopy(app1, 0, out, 2, app1.length);
        System.arraycopy(jpg, 2, out, 2 + app1.length, jpg.length - 2);
        Files.write(f, out);
    }

    // ---------------------------------------------------------------- the TVs' folders
    /** TVs in the test, each with its own folder and colour; odd ones play tall (portrait) videos. */
    static final int TV_COUNT = 12;
    static final int[] TV_COLORS = {0xFF0000, 0x00C800, 0x0000FF, 0xFFFF00, 0x00FFFF, 0xFF00FF, 0xFF8000, 0x8000FF, 0xFFFFFF, 0x808080, 0x80FF00, 0xFF80C0};
    /** TV 4's folder has two videos: this (wide, cyan) and then a tall magenta one. */
    static final int TV4_SECOND_COLOR = 0xFF00FF;

    static Path tvFolder(Path root, int i) {
        return root.resolve("tvs").resolve(String.format("tv%02d", i));
    }

    static boolean tvTall(int i) {
        return i % 2 == 1;
    }

    private static void colorVideo(Path f, int rgb, boolean tall, double seconds, int tone) throws Exception {
        Files.createDirectories(f.getParent());
        String size = tall ? "360x640" : "640x360";
        List<String> a = new ArrayList<>(List.of("-f", "lavfi", "-i", String.format("color=c=0x%06X:size=%s:rate=30:duration=%s", rgb, size, seconds)));
        if (tone > 0) a.addAll(List.of("-f", "lavfi", "-i", "sine=frequency=" + tone + ":sample_rate=48000:duration=" + seconds));
        a.addAll(List.of("-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p"));
        if (tone > 0) a.addAll(List.of("-c:a", "aac", "-shortest"));
        a.add(f.toString());
        ffmpeg(a.toArray(new String[0]));
    }

    static void makeTvs(Path root) throws Exception {
        for (int i = 0; i < TV_COUNT; i++) {
            Path dir = tvFolder(root, i);
            if (i == 4) {
                colorVideo(dir.resolve("1_wide.mp4"), TV_COLORS[4], false, 4, 400);
                colorVideo(dir.resolve("2_tall.mp4"), TV4_SECOND_COLOR, true, 4, 600);
            } else if (i == 3) {
                // a phone video: stored on its side with a note to turn it
                Path flat = dir.resolve("flat_tmp.mp4");
                colorVideo(flat, TV_COLORS[3], false, 8, 450);
                ffmpeg("-display_rotation:v:0", "90", "-i", flat.toString(), "-c", "copy", dir.resolve("phone.mp4").toString());
                Files.delete(flat);
            } else if (i == 7) {
                colorVideo(dir.resolve("Album").resolve("clip.mp4"), TV_COLORS[7], tvTall(7), 8, 650);
                Files.writeString(dir.resolve("notes.txt"), "not a video");
            } else {
                colorVideo(dir.resolve("clip.mp4"), TV_COLORS[i], tvTall(i), 8, i == 2 ? 0 : 300 + i * 50);
            }
        }
        // a clip to drop onto a TV
        colorVideo(root.resolve("drop").resolve("for_tv.mp4"), 0x202020, false, 2, 0);
    }

    /** Everything; returns how many pictures the gallery has. */
    static int make(Path gallery, Path videos, Path drop) throws Exception {
        Files.createDirectories(gallery);
        Files.createDirectories(videos);
        Files.createDirectories(drop);
        png(solid(1600, 900, Color.RED), gallery.resolve("Specials/red.png"));
        jpg(solid(900, 1600, new Color(0, 200, 0)), gallery.resolve("Specials/green.jpg"));
        png(solid(1000, 1000, Color.BLUE), gallery.resolve("Specials/blue_src.png"));
        ffmpeg("-i", gallery.resolve("Specials/blue_src.png").toString(), gallery.resolve("Specials/blue.webp").toString());
        Files.delete(gallery.resolve("Specials/blue_src.png"));
        exifRotated(gallery.resolve("Specials/phone.jpg"));
        int n = 4;
        // an album for the slideshow
        for (int i = 1; i <= 5; i++) {
            jpg(pattern(1000 + i, 1280, 720), gallery.resolve("Trip/day" + i + ".jpg"));
            n++;
        }
        // lots of pictures in all kinds of shapes and formats
        String[] fmts = {"jpg", "png", "bmp", "gif", "jpeg"};
        for (int i = 0; i < BULK; i++) {
            int w = 200 + (i * 37) % 1800, h = 200 + (i * 53) % 1400;
            BufferedImage b = pattern(i, w, h);
            String ext = fmts[i % fmts.length];
            Path f = gallery.resolve("Bulk/pic_" + String.format("%03d", i) + "." + ext);
            Files.createDirectories(f.getParent());
            ImageIO.write(b, ext.equals("jpeg") ? "jpg" : ext, f.toFile());
            n++;
        }
        // to drop in
        jpg(pattern(5001, 640, 480), drop.resolve("dropped_one.jpg"));
        png(pattern(5002, 480, 640), drop.resolve("dropped two.png"));
        jpg(pattern(5003, 800, 800), drop.resolve("Album/inside.jpg"));
        Files.writeString(drop.resolve("notes.txt"), "not a picture");
        // videos
        ffmpeg("-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30:duration=12", "-f", "lavfi", "-i", "sine=frequency=500:sample_rate=48000:duration=12",
            "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", videos.resolve("a_bars.mp4").toString());
        // flash: white for the first 2 frames of each second, a 1 kHz beep (left channel only) at the same moments
        ffmpeg("-f", "lavfi", "-i", "color=c=black:size=640x360:rate=30:duration=24", "-f", "lavfi",
            "-i", "aevalsrc='if(lt(mod(t\\,1)\\,0.05)\\,0.8*sin(2*PI*1000*t)\\,0)|0':s=48000:d=24",
            "-vf", "geq=lum='if(lt(mod(T\\,1)\\,0.0667)\\,235\\,16)':cb=128:cr=128", "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p",
            "-c:a", "pcm_s16le", videos.resolve("b_flash.mkv").toString());
        ffmpeg("-f", "lavfi", "-i", "color=c=red:size=640x360:rate=30:duration=3", "-f", "lavfi", "-i", "sine=frequency=300:sample_rate=48000:duration=3",
            "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", videos.resolve("c_short.mp4").toString());
        Path land = videos.resolveSibling("land_tmp.mp4");
        ffmpeg("-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30:duration=4", "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", land.toString());
        ffmpeg("-display_rotation:v:0", "90", "-i", land.toString(), "-c", "copy", videos.resolve("d_portrait.mp4").toString());
        Files.delete(land);
        ffmpeg("-f", "lavfi", "-i", "color=c=blue:size=640x360:rate=25:duration=4", "-c:v", "libvpx-vp9", "-deadline", "realtime", videos.resolve("e_silent.webm").toString());
        ffmpeg("-f", "lavfi", "-i", "sine=frequency=440:duration=5", videos.resolve("f_song.mp3").toString());
        ffmpeg("-f", "lavfi", "-i", "color=c=green:size=640x360:rate=30:duration=2", "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", drop.resolve("dropped_clip.mp4").toString());
        makeTvs(gallery.getParent());
        return n;
    }
}
