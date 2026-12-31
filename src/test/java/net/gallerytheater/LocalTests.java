package net.gallerytheater;

import net.gallerytheater.client.Folders;
import net.gallerytheater.client.Importer;
import net.gallerytheater.client.gallery.Exif;
import net.gallerytheater.block.ScreenShape;
import net.gallerytheater.client.WindowsFolderWindow;
import net.gallerytheater.client.theater.Decoding;
import net.gallerytheater.client.theater.Limits;
import net.gallerytheater.client.theater.MediaInfo;
import net.gallerytheater.client.theater.TheaterAudio;
import net.gallerytheater.client.theater.VideoDecoder;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Checks of the mod's plain-Java parts, with the real ffmpeg (run by LogicTest on every build; also runnable on its own). */
public class LocalTests {
    static int pass, fail;
    static Path MEDIA;

    static void check(String name, boolean ok, Object detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + name + "  " + detail);
        if (ok) pass++; else fail++;
    }

    static String probeText(Path f) throws Exception {
        Process p = new ProcessBuilder("ffmpeg", "-hide_banner", "-nostdin", "-i", f.toString()).redirectErrorStream(true).start();
        String s = new String(p.getInputStream().readAllBytes());
        p.waitFor();
        return s;
    }

    static Process ff(String... args) throws IOException {
        List<String> a = new ArrayList<>(List.of("ffmpeg"));
        a.addAll(List.of(args));
        Process p = new ProcessBuilder(a).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        p.getOutputStream().close();
        return p;
    }

    static Process ff(List<String> args) throws IOException {
        return ff(args.toArray(new String[0]));
    }

    public static void main(String[] args) throws Exception {
        System.exit(run(args.length > 0 ? args[0] : "") == 0 ? 0 : 1);
    }

    /** Makes the test files (with ffmpeg). */
    static void prepare() throws Exception {
        if (MEDIA != null) return;
        MEDIA = Files.createTempDirectory("gt-media");
        ff("-y", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30:duration=12", "-f", "lavfi", "-i", "sine=frequency=1000:sample_rate=48000:duration=12",
            "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", MEDIA.resolve("a_bars.mp4").toString()).waitFor();
        ff("-y", "-f", "lavfi", "-i", "color=c=black:size=640x360:rate=30:duration=10", "-f", "lavfi", "-i", "aevalsrc='if(lt(mod(t\\,1)\\,0.05)\\,0.8*sin(2*PI*1000*t)\\,0)|0':s=48000:d=10",
            "-vf", "geq=lum='if(lt(mod(T\\,1)\\,0.0667)\\,235\\,16)':cb=128:cr=128", "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-c:a", "pcm_s16le", MEDIA.resolve("flash.mkv").toString()).waitFor();
        ff("-y", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30:duration=3", "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", MEDIA.resolve("land.mp4").toString()).waitFor();
        ff("-y", "-display_rotation:v:0", "90", "-i", MEDIA.resolve("land.mp4").toString(), "-c", "copy", MEDIA.resolve("rotated.mp4").toString()).waitFor();
        ff("-y", "-f", "lavfi", "-i", "testsrc2=size=720x576:rate=25:duration=2", "-vf", "setsar=16/15", "-c:v", "libx264", "-preset", "veryfast", MEDIA.resolve("anamorphic.mp4").toString()).waitFor();
        ff("-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=5", MEDIA.resolve("song.mp3").toString()).waitFor();
        // pictures
        Path g = MEDIA.resolve("gallery");
        Files.createDirectories(g.resolve("Specials"));
        Files.createDirectories(g.resolve("Bulk"));
        java.awt.image.BufferedImage side = new java.awt.image.BufferedImage(1200, 800, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D gr = side.createGraphics();
        gr.setColor(java.awt.Color.YELLOW); gr.fillRect(0, 0, 600, 800);
        gr.setColor(java.awt.Color.MAGENTA); gr.fillRect(600, 0, 600, 800);
        gr.dispose();
        Path tmp = g.resolve("Specials/plain.jpg");
        javax.imageio.ImageIO.write(side, "jpg", tmp.toFile());
        byte[] jpg = Files.readAllBytes(tmp);
        byte[] tiff = {'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] head = {'E', 'x', 'i', 'f', 0, 0};
        int len = 2 + head.length + tiff.length;
        byte[] out = new byte[jpg.length + 4 + head.length + tiff.length];
        out[0] = jpg[0]; out[1] = jpg[1];
        out[2] = (byte) 0xFF; out[3] = (byte) 0xE1; out[4] = (byte) (len >> 8); out[5] = (byte) len;
        System.arraycopy(head, 0, out, 6, head.length);
        System.arraycopy(tiff, 0, out, 6 + head.length, tiff.length);
        System.arraycopy(jpg, 2, out, 6 + head.length + tiff.length, jpg.length - 2);
        Files.write(g.resolve("Specials/phone.jpg"), out);
        java.awt.image.BufferedImage blue = new java.awt.image.BufferedImage(1000, 1000, java.awt.image.BufferedImage.TYPE_INT_RGB);
        gr = blue.createGraphics(); gr.setColor(java.awt.Color.BLUE); gr.fillRect(0, 0, 1000, 1000); gr.dispose();
        javax.imageio.ImageIO.write(blue, "png", g.resolve("Specials/blue.png").toFile());
        ff("-y", "-i", g.resolve("Specials/blue.png").toString(), g.resolve("Specials/blue.webp").toString()).waitFor();
        String[] fmts = {"jpg", "png", "bmp", "gif"};
        for (int i = 0; i < 40; i++) {
            java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(200 + i * 41 % 1800, 200 + i * 53 % 1400, java.awt.image.BufferedImage.TYPE_INT_RGB);
            gr = b.createGraphics(); gr.setColor(java.awt.Color.getHSBColor(i * 0.618f % 1f, 0.6f, 0.8f)); gr.fillRect(0, 0, b.getWidth(), b.getHeight()); gr.dispose();
            javax.imageio.ImageIO.write(b, fmts[i % 4], g.resolve("Bulk/p" + i + "." + fmts[i % 4]).toFile());
        }
    }

    /** Runs the checks (all, or one group); returns how many failed. */
    public static int run(String only) throws Exception {
        pass = 0;
        fail = 0;
        prepare();
        if (only.isEmpty() || only.equals("sort")) sorting();
        if (only.isEmpty() || only.equals("probe")) probe();
        if (only.isEmpty() || only.equals("exif")) exif();
        if (only.isEmpty() || only.equals("shapes")) shapes();
        if (only.isEmpty() || only.equals("limits")) limits();
        if (only.isEmpty() || only.equals("import")) importing();
        if (only.isEmpty() || only.equals("getffmpeg")) gettingFfmpeg();
        if (only.isEmpty() || only.equals("decode")) decoding();
        if (only.isEmpty() || only.equals("video")) video();
        if (only.isEmpty() || only.equals("audio")) audio();
        System.out.println("\n" + pass + " passed, " + fail + " failed");
        return fail;
    }

    // ------------------------------------------------------------ natural sorting
    static void sorting() {
        List<String> l = new ArrayList<>(List.of("Ep 10.mp4", "ep 2.mp4", "Ep 1.mp4", "b.mp4", "A.mp4", "x01.mp4", "x1.mp4", "Movies/z.mp4", "Ep 1.mp4"));
        l.sort(Folders::natural);
        check("natural order", l.toString().equals("[A.mp4, b.mp4, Ep 1.mp4, Ep 1.mp4, ep 2.mp4, Ep 10.mp4, Movies/z.mp4, x01.mp4, x1.mp4]")
            || l.toString().equals("[A.mp4, b.mp4, Ep 1.mp4, Ep 1.mp4, ep 2.mp4, Ep 10.mp4, Movies/z.mp4, x1.mp4, x01.mp4]"), l);
        // the comparator's contract on lots of random names (a broken one throws in sort or gives wrong orders)
        Random r = new Random(1);
        String alpha = "aA0123 9._-xX";
        List<String> rnd = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            StringBuilder sb = new StringBuilder();
            int n = r.nextInt(8);
            for (int k = 0; k < n; k++) sb.append(alpha.charAt(r.nextInt(alpha.length())));
            rnd.add(sb.toString());
        }
        boolean ok = true;
        String bad = "";
        for (String a : rnd) for (String b : rnd) {
            int x = Integer.signum(Folders.natural(a, b)), y = Integer.signum(Folders.natural(b, a));
            if (x != -y || (x == 0 && !a.equals(b))) { ok = false; bad = a + " | " + b; }
        }
        for (int i = 0; i < 4000 && ok; i++) {
            String a = rnd.get(r.nextInt(400)), b = rnd.get(r.nextInt(400)), c = rnd.get(r.nextInt(400));
            if (Folders.natural(a, b) < 0 && Folders.natural(b, c) < 0 && Folders.natural(a, c) >= 0) { ok = false; bad = a + " < " + b + " < " + c; }
        }
        check("natural order is a proper order", ok, bad);
        check("title", Folders.title("Movies/Big Trip.final.mp4").equals("Big Trip.final"), Folders.title("Movies/Big Trip.final.mp4"));
    }

    // ------------------------------------------------------------ reading ffmpeg's description
    static void probe() throws Exception {
        MediaInfo a = MediaInfo.parse(probeText(MEDIA.resolve("a_bars.mp4")));
        check("probe mp4", a.video() && a.audio() && a.width() == 1280 && a.height() == 720 && Math.abs(a.fps() - 30) < 0.01 && Math.abs(a.duration() - 12) < 0.05, a);
        MediaInfo r = MediaInfo.parse(probeText(MEDIA.resolve("rotated.mp4")));
        check("probe rotated phone video", r.width() == 720 && r.height() == 1280 && !r.audio(), r);
        MediaInfo an = MediaInfo.parse(probeText(MEDIA.resolve("anamorphic.mp4")));
        check("probe anamorphic (shown 4:3)", Math.abs(an.aspect() - 4 / 3.0) < 0.01 && an.fps() == 25, an + " aspect " + an.aspect());
        MediaInfo s = MediaInfo.parse(probeText(MEDIA.resolve("song.mp3")));
        check("probe song", !s.video() && s.audio() && Math.abs(s.duration() - 5.04) < 0.05, s);
        MediaInfo cover = MediaInfo.parse("  Duration: 00:03:00.00, start: 0\n  Stream #0:0: Audio: mp3, 44100 Hz, stereo\n  Stream #0:1: Video: mjpeg (Baseline), yuvj420p(pc), 500x500 [SAR 1:1 DAR 1:1], 90k tbr, 90k tbn (attached pic)\n");
        check("probe song with album cover", !cover.video() && cover.audio() && cover.duration() == 180, cover);
        MediaInfo none = MediaInfo.parse("garbage");
        check("probe garbage", !none.video() && !none.audio() && none.duration() == 0, none);
        MediaInfo h = MediaInfo.parse("  Duration: 01:45:10.50, start: 0\n  Stream #0:0(eng): Video: hevc (Main 10), yuv420p10le(tv, bt2020nc/bt2020/smpte2084), 3840x2160 [SAR 1:1 DAR 16:9], 23.98 fps, 23.98 tbr, 1k tbn (default)\n  Stream #0:1(eng): Audio: eac3, 48000 Hz, 5.1(side), fltp, 640 kb/s\n");
        check("probe 4k movie", h.width() == 3840 && h.height() == 2160 && Math.abs(h.fps() - 24000 / 1001.0) < 1e-9 && Math.abs(h.duration() - 6310.5) < 0.01, h);
        MediaInfo hex = MediaInfo.parse("  Duration: 00:00:05.00\n  Stream #0:0: Video: h264 (avc1 / 0x31637661), yuv420p, 1920x1080, 25 fps\n");
        check("probe ignores codec tags like 0x3163", hex.width() == 1920 && hex.height() == 1080, hex);
    }

    // ------------------------------------------------------------ EXIF orientation
    static void exif() throws Exception {
        Path dir = Files.createTempDirectory("exif");
        // PIL writes JPEGs with each orientation; PIL's own exif_transpose is the reference
        String py = String.join("\n",
            "import sys; from PIL import Image, ImageOps",
            "d=sys.argv[1]",
            "im=Image.new('RGB',(64,48))",
            "cols=[(255,0,0),(0,255,0),(0,0,255),(255,255,0),(0,255,255),(255,0,255),(255,255,255),(0,0,0),(128,64,0),(0,128,64),(64,0,128),(200,200,50)]",
            "for i in range(12):",
            "  x=(i%4)*16; y=(i//4)*16",
            "  im.paste(cols[i],(x,y,x+16,y+16))",
            "for o in range(1,9):",
            "  ex=Image.Exif(); ex[0x0112]=o",
            "  im.save(f'{d}/o{o}.jpg',quality=100,subsampling=0,exif=ex.tobytes())",
            "  r=ImageOps.exif_transpose(Image.open(f'{d}/o{o}.jpg'))",
            "  r.save(f'{d}/o{o}_ref.png')");
        Files.writeString(dir.resolve("mk.py"), py);
        Process p = new ProcessBuilder("python3", dir.resolve("mk.py").toString(), dir.toString()).inheritIO().start();
        p.waitFor();
        for (int o = 1; o <= 8; o++) {
            byte[] jpg = Files.readAllBytes(dir.resolve("o" + o + ".jpg"));
            int got = Exif.orientation(jpg);
            java.awt.image.BufferedImage b = javax.imageio.ImageIO.read(dir.resolve("o" + o + ".jpg").toFile());
            int[] px = b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth());
            Object[] up = Exif.apply(px, b.getWidth(), b.getHeight(), got);
            java.awt.image.BufferedImage ref = javax.imageio.ImageIO.read(dir.resolve("o" + o + "_ref.png").toFile());
            int w = (int) up[1], h = (int) up[2];
            boolean same = w == ref.getWidth() && h == ref.getHeight();
            double diff = 0;
            if (same) {
                int[] q = (int[]) up[0];
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int c1 = q[y * w + x], c2 = ref.getRGB(x, y);
                    diff += Math.abs((c1 >> 16 & 255) - (c2 >> 16 & 255)) + Math.abs((c1 >> 8 & 255) - (c2 >> 8 & 255)) + Math.abs((c1 & 255) - (c2 & 255));
                }
                diff /= w * h * 3.0;
            }
            check("exif orientation " + o, got == o && same && diff < 4, "read=" + got + " size=" + w + "x" + h + " diff=" + String.format("%.2f", diff));
        }
        check("exif none", Exif.orientation(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9}) == 1, "");
        check("exif not a jpeg", Exif.orientation("hello world".getBytes()) == 1, "");
        // a truncated / corrupt header never throws
        Random r = new Random(5);
        boolean ok = true;
        byte[] good = Files.readAllBytes(dir.resolve("o6.jpg"));
        for (int i = 0; i < 2000; i++) {
            byte[] b = Arrays.copyOf(good, r.nextInt(Math.min(400, good.length)));
            if (b.length > 4) b[2 + r.nextInt(b.length - 2)] = (byte) r.nextInt(256);
            try {
                int v = Exif.orientation(b);
                if (v < 1 || v > 8) ok = false;
            } catch (Throwable t) {
                ok = false;
            }
        }
        check("exif never throws on broken files", ok, "");
        // shrinking: an even 4x4 of one colour stays that colour; size kept in proportion
        int[] red = new int[400 * 300];
        Arrays.fill(red, 0xFFFF0000);
        Object[] f = Exif.fit(red, 400, 300, 100);
        int[] fp = (int[]) f[0];
        check("fit keeps shape and colour", (int) f[1] == 100 && (int) f[2] == 75 && fp[0] == 0xFFFF0000 && fp[fp.length - 1] == 0xFFFF0000, f[1] + "x" + f[2]);
        Object[] same = Exif.fit(red, 400, 300, 1000);
        check("fit never enlarges", (int) same[1] == 400, same[1]);
    }

    // ------------------------------------------------------------ screen shapes and decode sizes
    static MediaInfo info(int w, int h, double fps) {
        return new MediaInfo(60, w, h, fps, true, true);
    }

    static String wh(int[] s) {
        return s[0] + "x" + s[1];
    }

    static void shapes() {
        float[] wide = ScreenShape.dims(4, ScreenShape.aspect(ScreenShape.AUTO, 16f / 9f));
        float[] tall = ScreenShape.dims(4, ScreenShape.aspect(ScreenShape.AUTO, 9f / 16f));
        check("a TV on Auto is wide for a wide video", Math.abs(wide[0] - 4) < 1e-4 && Math.abs(wide[1] - 2.25) < 1e-4, wide[0] + " x " + wide[1]);
        check("a TV on Auto is tall for a tall video", Math.abs(tall[0] - 2.25) < 1e-4 && Math.abs(tall[1] - 4) < 1e-4, tall[0] + " x " + tall[1]);
        float[] lockedWide = ScreenShape.dims(4, ScreenShape.aspect(ScreenShape.LOCK_WIDE, 9f / 16f));
        float[] lockedTall = ScreenShape.dims(4, ScreenShape.aspect(ScreenShape.LOCK_TALL, 16f / 9f));
        check("a TV locked wide stays wide", Math.abs(lockedWide[0] - 4) < 1e-4 && Math.abs(lockedWide[1] - 2.25) < 1e-4, lockedWide[0] + " x " + lockedWide[1]);
        check("a TV locked tall stays tall", Math.abs(lockedTall[0] - 2.25) < 1e-4 && Math.abs(lockedTall[1] - 4) < 1e-4, lockedTall[0] + " x " + lockedTall[1]);
        check("odd shapes are kept sensible", ScreenShape.clampAspect(0) == ScreenShape.WIDE && ScreenShape.clampAspect(Float.NaN) == ScreenShape.WIDE
            && ScreenShape.clampAspect(100) == 2.5f && ScreenShape.clampAspect(0.01f) == 0.4f, "");
        check("a square video gives a square TV", ScreenShape.dims(3, 1)[0] == 3 && ScreenShape.dims(3, 1)[1] == 3, "");
        check("small TVs need few pixels", ScreenShape.tvPixels(1, 0) == 240 && ScreenShape.tvPixels(2, 0) == 240 && ScreenShape.tvPixels(4, 0) == 360
            && ScreenShape.tvPixels(8, 0) == 480 && ScreenShape.tvPixels(20, 0) == 720 && ScreenShape.tvPixels(2, 480) == 480, "");
        // decode sizes
        check("TV, 1080p video, 2 blocks", wh(Decoding.size(info(1920, 1080, 30), true, 2, 0, 720)).equals("426x240"), wh(Decoding.size(info(1920, 1080, 30), true, 2, 0, 720)));
        check("TV, phone video (tall), 2 blocks", wh(Decoding.size(info(1080, 1920, 30), true, 2, 0, 720)).equals("240x426"), wh(Decoding.size(info(1080, 1920, 30), true, 2, 0, 720)));
        check("TV, 4K video, 12 blocks", wh(Decoding.size(info(3840, 2160, 60), true, 12, 0, 720)).equals("1280x720"), wh(Decoding.size(info(3840, 2160, 60), true, 12, 0, 720)));
        check("TV picture setting wins over size", wh(Decoding.size(info(1920, 1080, 30), true, 2, 480, 720)).equals("852x480"), wh(Decoding.size(info(1920, 1080, 30), true, 2, 480, 720)));
        check("theater, 1080p video at 720p", wh(Decoding.size(info(1920, 1080, 30), false, 24, 0, 720)).equals("1280x720"), wh(Decoding.size(info(1920, 1080, 30), false, 24, 0, 720)));
        check("theater, phone video at 720p", wh(Decoding.size(info(1080, 1920, 30), false, 24, 0, 720)).equals("404x720"), wh(Decoding.size(info(1080, 1920, 30), false, 24, 0, 720)));
        check("theater, 4K at 1080p", wh(Decoding.size(info(3840, 2160, 30), false, 24, 0, 1080)).equals("1920x1080"), wh(Decoding.size(info(3840, 2160, 30), false, 24, 0, 1080)));
        check("never bigger than the video", wh(Decoding.size(info(320, 240, 30), false, 24, 0, 1080)).equals("320x240") && wh(Decoding.size(info(200, 300, 30), true, 30, 0, 720)).equals("200x300"),
            wh(Decoding.size(info(320, 240, 30), false, 24, 0, 1080)) + " " + wh(Decoding.size(info(200, 300, 30), true, 30, 0, 720)));
        check("a very wide video stays within 1920", wh(Decoding.size(info(7680, 1080, 30), false, 24, 0, 1080)).equals("1920x270"), wh(Decoding.size(info(7680, 1080, 30), false, 24, 0, 1080)));
        check("TVs decode light", Decoding.threads(info(1920, 1080, 30), true) == 1 && Decoding.threads(info(3840, 2160, 30), true) == 2 && Decoding.threads(info(3840, 2160, 60), true) == 4
            && Decoding.threads(info(1920, 1080, 30), false) == 0, "");
        List<String> gpu = Decoding.videoArgs(Path.of("x.mp4"), 1.5, 426, 240, 24, 1, true, false);
        check("GPU decoding and threads come before the file", gpu.indexOf("-hwaccel") >= 0 && gpu.indexOf("-hwaccel") < gpu.indexOf("-i") && gpu.indexOf("-threads") < gpu.indexOf("-i")
            && gpu.get(gpu.indexOf("-ss") + 1).equals("1.500"), gpu);
        check("Windows folder window: quotes are safe", WindowsFolderWindow.quote("O'Brien's").equals("O''Brien''s") && WindowsFolderWindow.quote("a\nb").equals("a b")
            && WindowsFolderWindow.quote(null).isEmpty(), WindowsFolderWindow.quote("O'Brien's"));
        String cmd = String.join(" ", WindowsFolderWindow.command("Choose it's folder", "C:\\Users\\Me\\It's here"));
        check("Windows folder window: the command", cmd.contains("'Choose it''s folder'") && cmd.contains("'C:\\Users\\Me\\It''s here'") && cmd.startsWith("powershell.exe -NoProfile -STA -Command"), cmd);
    }

    // ------------------------------------------------------------ what keeps lots of screens light
    static void limits() {
        List<Limits.Candidate<String>> c = new ArrayList<>();
        for (int i = 0; i < 10; i++) c.add(new Limits.Candidate<>("tv" + i, 5 + i * 4, false));
        Collections.shuffle(c, new Random(3));
        check("the nearest ones get the slots", Limits.nearest(c, 3, 3).equals(List.of("tv0", "tv1", "tv2")), Limits.nearest(c, 3, 3));
        check("fewer than the limit: all of them", Limits.nearest(c.subList(0, 2), 5, 3).size() == 2, "");
        // one that has a slot keeps it against a newcomer that's only a little nearer
        List<Limits.Candidate<String>> edge = List.of(new Limits.Candidate<>("holder", 20, true), new Limits.Candidate<>("newcomer", 18, false), new Limits.Candidate<>("near", 5, false));
        check("no swapping back and forth at the edge", Limits.nearest(edge, 2, 3).equals(List.of("near", "holder")), Limits.nearest(edge, 2, 3));
        List<Limits.Candidate<String>> clear = List.of(new Limits.Candidate<>("holder", 20, true), new Limits.Candidate<>("newcomer", 12, false), new Limits.Candidate<>("near", 5, false));
        check("a clearly nearer one takes the slot", Limits.nearest(clear, 2, 3).equals(List.of("near", "newcomer")), Limits.nearest(clear, 2, 3));
        check("nothing to pick from", Limits.nearest(new ArrayList<Limits.Candidate<String>>(), 4, 3).isEmpty(), "");
        // in view
        double[] eye = {0, 0, 0}, look = {0, 0, 1};
        check("in front of you: in view", Limits.inView(eye, look, new double[]{0, 0, 30}, 1), "");
        check("behind you: not in view", !Limits.inView(eye, look, new double[]{0, 0, -30}, 1), "");
        check("right beside you, even behind: in view", Limits.inView(eye, look, new double[]{0, 0, -3}, 1), "");
        check("far to the side: not in view", !Limits.inView(eye, look, new double[]{30, 0, -3}, 1), "");
        check("at the edge of your view: in view", Limits.inView(eye, look, new double[]{30, 0, 12}, 1), "");
        check("a big one at your side: in view", Limits.inView(eye, look, new double[]{20, 0, -6}, 12), "");
        // how near a screen plays
        check("TVs play from where you can make them out", Limits.range(true, 1) == 24 && Limits.range(true, 4) == 48 && Limits.range(true, 32) == 96, Limits.range(true, 1) + " " + Limits.range(true, 4) + " " + Limits.range(true, 32));
        check("the theater plays from far off", Limits.range(false, 24) == 112 && Limits.range(false, 96) == 272, Limits.range(false, 24) + " " + Limits.range(false, 96));
        // a folder's order
        List<String> names = List.of("a.mp4", "b.mp4", "c.mp4");
        check("next and previous wrap round", Limits.neighbor(names, "c.mp4", 1).equals("a.mp4") && Limits.neighbor(names, "a.mp4", -1).equals("c.mp4") && Limits.neighbor(names, "a.mp4", 1).equals("b.mp4"), "");
        check("a video that's gone: start of the folder", Limits.neighbor(names, "x.mp4", 1).equals("a.mp4") && Limits.neighbor(names, "", -1).equals("c.mp4"), "");
        check("an empty folder: nothing", Limits.neighbor(List.of(), "a.mp4", 1).isEmpty(), "");
        check("one video: itself again", Limits.neighbor(List.of("only.mp4"), "only.mp4", 1).equals("only.mp4"), "");
    }

    // ------------------------------------------------------------ getting the Windows ffmpeg
    static void zip(Path zip, String[] names, byte[][] contents) throws Exception {
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            for (int i = 0; i < names.length; i++) {
                z.putNextEntry(new java.util.zip.ZipEntry(names[i]));
                z.write(contents[i]);
                z.closeEntry();
            }
        }
    }

    static void gettingFfmpeg() throws Exception {
        Path dir = Files.createTempDirectory("getff");
        byte[] exe = new byte[5000];
        exe[0] = 'M';
        exe[1] = 'Z';
        exe[4999] = 42;
        Path good = dir.resolve("good.zip");
        zip(good, new String[]{"ffmpeg-master-latest-win64-gpl/bin/ffprobe.exe", "ffmpeg-master-latest-win64-gpl/doc/ffmpeg.exe.html", "ffmpeg-master-latest-win64-gpl/bin/ffmpeg.exe"},
            new byte[][]{"MZprobe".getBytes(), "<html>".getBytes(), exe});
        Path out = net.gallerytheater.client.theater.FfmpegDownload.unpack(good, dir);
        check("unpack takes bin/ffmpeg.exe", out.getFileName().toString().equals("ffmpeg.exe") && Arrays.equals(Files.readAllBytes(out), exe) && !Files.exists(dir.resolve("ffmpeg.exe.part")), out);
        Files.delete(out);
        Path none = dir.resolve("none.zip");
        zip(none, new String[]{"x/bin/ffprobe.exe"}, new byte[][]{"MZ".getBytes()});
        String err = "";
        try {
            net.gallerytheater.client.theater.FfmpegDownload.unpack(none, dir);
        } catch (IOException e) {
            err = e.getMessage();
        }
        check("unpack: no ffmpeg.exe is an error", err.contains("no ffmpeg.exe") && !Files.exists(dir.resolve("ffmpeg.exe")), err);
        Path bad = dir.resolve("bad.zip");
        zip(bad, new String[]{"x/bin/ffmpeg.exe"}, new byte[][]{"<html>not a program</html>".getBytes()});
        err = "";
        try {
            net.gallerytheater.client.theater.FfmpegDownload.unpack(bad, dir);
        } catch (IOException e) {
            err = e.getMessage();
        }
        check("unpack: something that isn't a program is refused", err.contains("isn't a Windows program") && !Files.exists(dir.resolve("ffmpeg.exe")) && !Files.exists(dir.resolve("ffmpeg.exe.part")), err);
        // the real download (CI sets GT_NET=1; the build machine has the internet)
        if ("1".equals(System.getenv("GT_NET"))) {
            Path real = Files.createTempDirectory("realff");
            List<String> said = new ArrayList<>();
            long t = System.currentTimeMillis();
            Path got = null;
            String why = "";
            try {
                got = net.gallerytheater.client.theater.FfmpegDownload.fetch(net.gallerytheater.client.theater.FfmpegDownload.URL, real, said::add);
            } catch (Exception e) {
                why = e.toString();
            }
            long size = got == null ? 0 : Files.size(got);
            check("the real Windows ffmpeg downloads and unpacks", got != null && size > 40L << 20 && !Files.exists(real.resolve("ffmpeg-download.zip")) && said.contains("Unpacking…"),
                (size >> 20) + " MB in " + (System.currentTimeMillis() - t) / 1000 + " s " + why);
        } else {
            System.out.println("SKIP the real Windows ffmpeg download (GT_NET isn't 1)");
        }
    }

    // ------------------------------------------------------------ reading pictures of every kind
    static void decoding() throws Exception {
        Path g = MEDIA.resolve("gallery");
        net.gallerytheater.client.gallery.Decode.Starter ff = a -> {
            List<String> c = new ArrayList<>(List.of("ffmpeg"));
            c.addAll(a);
            Process p = new ProcessBuilder(c).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            p.getOutputStream().close();
            return p;
        };
        Object[] phone = net.gallerytheater.client.gallery.Decode.decode(g.resolve("Specials/phone.jpg"), 256, ff);
        int pw = (int) phone[1], ph = (int) phone[2];
        int top = ((int[]) phone[0])[(ph / 4) * pw + pw / 2], bottom = ((int[]) phone[0])[(ph * 3 / 4) * pw + pw / 2];
        check("phone photo turned upright", pw < ph && Math.abs(pw / (double) ph - 2 / 3.0) < 0.02 && (top & 0xFFFF00) > 0xE0E000 && (top & 0xFF) < 0x40 && (bottom & 0xFF00) < 0x4000,
            pw + "x" + ph + " top=" + Integer.toHexString(top) + " bottom=" + Integer.toHexString(bottom));
        Object[] webp = net.gallerytheater.client.gallery.Decode.decode(g.resolve("Specials/blue.webp"), 256, ff);
        int c = ((int[]) webp[0])[128 * 256 + 128];
        check("webp through ffmpeg", (int) webp[1] == 256 && (c & 0xFF) > 0xE0 && (c >> 16 & 0xFF) < 0x20, webp[1] + " " + Integer.toHexString(c));
        int[] flat = net.gallerytheater.client.gallery.Decode.flatten(new int[]{0xFFFF0000, 0x00FFFFFF, 0x80FFFFFF, 0xFF010203}, 0x202020);
        check("see-through parts laid over a colour", flat[0] == 0xFFFF0000 && flat[1] == 0xFF202020 && flat[2] == 0xFF909090 && flat[3] == 0xFF010203,
            Integer.toHexString(flat[1]) + " " + Integer.toHexString(flat[2]));
        long t = System.nanoTime();
        int ok = 0, bad = 0, bigOk = 0;
        try (var s = Files.list(g.resolve("Bulk"))) {
            for (Path f : s.toList()) {
                Object[] d = net.gallerytheater.client.gallery.Decode.decode(f, 256, ff);
                if (d != null && Math.max((int) d[1], (int) d[2]) <= 256) ok++;
                else bad++;
            }
        }
        double ms = (System.nanoTime() - t) / 1e6 / Math.max(1, ok + bad);
        check("every bulk picture reads (jpg png bmp gif)", bad == 0 && ok == 40, ok + " ok, " + bad + " bad, " + String.format("%.1f", ms) + " ms each");
        Object[] none = null;
        Path junk = Files.createTempFile("junk", ".jpg");
        Files.writeString(junk, "this is not a picture");
        try {
            none = net.gallerytheater.client.gallery.Decode.decode(junk, 256, ff);
        } catch (Exception e) {
            none = null;
        }
        check("a broken picture gives nothing (no crash)", none == null, "");
    }

    // ------------------------------------------------------------ drag and drop copying
    static void importing() throws Exception {
        Path src = Files.createTempDirectory("drop"), gal = Files.createTempDirectory("gal"), vid = Files.createTempDirectory("vid");
        Files.writeString(src.resolve("cat.jpg"), "x");
        Files.writeString(src.resolve("Clip.MP4"), "x");
        Files.writeString(src.resolve("notes.txt"), "x");
        Path album = src.resolve("Trip");
        Files.createDirectories(album.resolve("Day 2"));
        Files.writeString(album.resolve("a.png"), "x");
        Files.writeString(album.resolve("Day 2").resolve("b.heic"), "x");
        Files.writeString(album.resolve("movie.mkv"), "x");
        Files.writeString(gal.resolve("cat.jpg"), "old");
        List<String> progress = new ArrayList<>();
        Importer.Result r = Importer.copy(List.of(src.resolve("cat.jpg"), src.resolve("Clip.MP4"), src.resolve("notes.txt"), album), gal, vid, progress::add);
        check("import counts", r.pictures() == 3 && r.videos() == 2 && r.skipped() == 1 && r.failed() == 0, r);
        check("import keeps the old file and adds (2)", Files.readString(gal.resolve("cat.jpg")).equals("old") && Files.exists(gal.resolve("cat (2).jpg")), "");
        check("import albums keep their folders", Files.exists(gal.resolve("Trip/a.png")) && Files.exists(gal.resolve("Trip/Day 2/b.heic")) && Files.exists(vid.resolve("Trip/movie.mkv")), "");
        check("import videos to the videos folder", Files.exists(vid.resolve("Clip.MP4")) && !Files.exists(gal.resolve("Clip.MP4")), "");
        check("import leaves no part files", Files.walk(gal).noneMatch(p -> p.toString().endsWith(".part")), "");
        check("import progress", progress.size() == 6 && progress.get(5).equals("Adding 6 of 6…"), progress);
        Importer.Result again = Importer.copy(List.of(gal.resolve("Trip/a.png")), gal, vid, m -> {});
        check("import of a file already in the gallery does nothing", again.pictures() == 0 && again.skipped() == 1, again);
        List<Folders.Entry> listed = Folders.list(gal, true);
        check("list finds pictures in subfolders, by name", listed.size() == 4 && listed.get(0).name().equals("cat (2).jpg"), listed.stream().map(Folders.Entry::name).toList());
        Files.writeString(gal.resolve(".hidden.jpg"), "x");
        Files.createDirectories(gal.resolve(".thumbs"));
        Files.writeString(gal.resolve(".thumbs/z.jpg"), "x");
        check("list skips hidden files and folders", Folders.list(gal, true).size() == 4, Folders.list(gal, true).size());
    }

    // ------------------------------------------------------------ the picture
    static void video() throws Exception {
        // flash.mkv: white for the first 2 frames of every second, else black
        long t0 = System.nanoTime();
        double start = 3.0;
        java.util.function.DoubleSupplier clock = () -> start + (System.nanoTime() - t0) / 1e9 - 0.3; // (0.3 s to start up)
        Process p = ff(Decoding.videoArgs(MEDIA.resolve("flash.mkv"), 3.0, 320, 180, 30, 0, false, false));
        VideoDecoder vd = new VideoDecoder(p, p.getInputStream(), 320, 180, 30, start, clock, false);
        List<double[]> shown = new ArrayList<>();
        long end = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < end && !vd.ended) {
            VideoDecoder.Frame f = vd.take();
            if (f != null) {
                shown.add(new double[]{f.time, f.midBrightness, clock.getAsDouble()});
                vd.recycle(f);
            }
            Thread.sleep(8); // a 120 fps game
        }
        vd.close();
        boolean firstOk = !shown.isEmpty() && Math.abs(shown.get(0)[0] - 3.0) < 1e-9;
        int flashes = 0, wrong = 0;
        double worstLate = 0;
        for (double[] s : shown) {
            double frac = s[0] - Math.floor(s[0] + 1e-9);
            boolean white = s[1] > 128;
            boolean shouldBe = frac < 0.0667 - 1e-6;
            if (white) flashes++;
            if (white != shouldBe) wrong++;
            worstLate = Math.max(worstLate, s[2] - s[0]);
        }
        check("video starts at the asked moment", firstOk, shown.isEmpty() ? "none" : shown.get(0)[0]);
        check("video pictures match their time (seek is exact)", wrong == 0 && flashes >= 6, "flash frames=" + flashes + " wrong=" + wrong + " of " + shown.size());
        check("video pictures are on time", worstLate < 0.06 && shown.size() > 100, "worst late " + String.format("%.3f", worstLate) + "s, shown " + shown.size() + " skipped " + vd.skipped);
        // one still picture (paused)
        Process p2 = ff(Decoding.videoArgs(MEDIA.resolve("flash.mkv"), 5.0, 320, 180, 30, 0, false, true));
        VideoDecoder still = new VideoDecoder(p2, p2.getInputStream(), 320, 180, 30, 5.0, () -> 999, true);
        VideoDecoder.Frame sf = null;
        for (int i = 0; i < 300 && sf == null; i++) {
            sf = still.take();
            Thread.sleep(10);
        }
        check("paused: one picture at the spot", sf != null && sf.time == 5.0 && sf.midBrightness > 128 && still.ended, sf == null ? "none" : sf.midBrightness);
        still.close();
        // falling far behind asks for a restart
        long t1 = System.nanoTime();
        Process p3 = ff(Decoding.videoArgs(MEDIA.resolve("a_bars.mp4"), 0, 640, 360, 30, 0, false, false));
        VideoDecoder late = new VideoDecoder(p3, p3.getInputStream(), 640, 360, 30, 0, () -> 8 + (System.nanoTime() - t1) / 1e9, false);
        for (int i = 0; i < 300 && !late.behind; i++) Thread.sleep(10);
        check("hopelessly late: asks to restart", late.behind, "skipped " + late.skipped);
        late.close();
        // closing kills ffmpeg
        check("closing stops ffmpeg", waitDead(p) && waitDead(p2) && waitDead(p3), "");
        // a TV's light way of reading: one thread, small picture, and it starts quickly; with "GPU decoding" on, a machine
        // without one still plays (ffmpeg looks for a graphics card first, which can take a moment: the start may be
        // slower, never broken)
        for (boolean gpu : new boolean[]{false, true}) {
            MediaInfo info = MediaInfo.parse(probeText(MEDIA.resolve("rotated.mp4")));
            int[] size = Decoding.size(info, true, 2, 0, 720);
            double fps = Math.min(info.fps(), 24);
            long t2 = System.nanoTime();
            // (the video's clock stands still until the first picture has come, as a start asked for early enough would have it)
            long[] firstAt = {0};
            java.util.function.DoubleSupplier tvClock = () -> firstAt[0] == 0 ? 0.5 : 0.5 + (System.nanoTime() - firstAt[0]) / 1e9;
            Process p4 = ff(Decoding.videoArgs(MEDIA.resolve("rotated.mp4"), 0.5, size[0], size[1], fps, Decoding.threads(info, true), gpu, false));
            VideoDecoder tvd = new VideoDecoder(p4, p4.getInputStream(), size[0], size[1], fps, 0.5, tvClock, false, t2);
            int got = 0;
            long until = System.nanoTime() + 12_000_000_000L;
            while (System.nanoTime() < until && !tvd.ended) {
                if (firstAt[0] == 0 && tvd.firstFrameNanos != 0) {
                    firstAt[0] = System.nanoTime();
                    until = firstAt[0] + 2_000_000_000L;
                }
                VideoDecoder.Frame f = tvd.take();
                if (f != null) {
                    got++;
                    tvd.recycle(f);
                }
                Thread.sleep(8);
            }
            double took = tvd.startTook();
            tvd.close();
            // 2 s at the video's rate (24 a second), give or take the first and last moments
            check("a TV reads a phone video upright and small" + (gpu ? " (GPU decoding on, no GPU here)" : ""),
                size[0] == 240 && size[1] == 426 && Decoding.threads(info, true) == 1 && got >= 40 && got <= 50 && took > 0 && took < (gpu ? 10 : 1.5),
                size[0] + "x" + size[1] + ", " + got + " pictures in 2 s, the first after " + String.format(Locale.ROOT, "%.2f", took) + " s");
            waitDead(p4);
        }
        // a start is asked for on one of the video's own pictures, so every picture is shown at its own time
        check("starts are asked for on the video's pictures", Decoding.snap(3.01, 30) == Math.ceil(3.01 * 30 - 1e-3) / 30 && Math.abs(Decoding.snap(3.01, 30) - 3.0333333) < 1e-6
            && Decoding.snap(3.0, 30) == 3.0 && Decoding.snap(0, 30) == 0 && Decoding.snap(-2, 30) == 0 && Decoding.snap(2.5, 0) == 2.5
            && Math.abs(Decoding.snap(600.0, MediaInfo.exact(29.97)) - 17983 * 1001 / 30000.0) < 1e-9, Decoding.snap(3.01, 30) + " " + Decoding.snap(600.0, MediaInfo.exact(29.97)));
        check("TV frame rates are the exact ones", Math.abs(MediaInfo.exact(29.97) - 30000 / 1001.0) < 1e-12 && Math.abs(MediaInfo.exact(23.98) - 24000 / 1001.0) < 1e-12
            && Math.abs(MediaInfo.exact(59.94) - 60000 / 1001.0) < 1e-12 && MediaInfo.exact(30) == 30 && MediaInfo.exact(25) == 25 && MediaInfo.exact(24) == 24 && MediaInfo.exact(29.5) == 29.5,
            MediaInfo.exact(29.97) + " " + MediaInfo.exact(23.98));
        {
            // asked for a moment between two pictures: the first picture is the next one of the video, at its own time
            double from = Decoding.snap(3.01, 30);
            long t6 = System.nanoTime();
            java.util.function.DoubleSupplier c6 = () -> from + (System.nanoTime() - t6) / 1e9 - 0.5;
            Process p6 = ff(Decoding.videoArgs(MEDIA.resolve("flash.mkv"), from, 320, 180, 30, 0, false, false));
            VideoDecoder d6 = new VideoDecoder(p6, p6.getInputStream(), 320, 180, 30, from, c6, false);
            List<double[]> got6 = new ArrayList<>();
            long until = System.nanoTime() + 3_000_000_000L;
            while (System.nanoTime() < until && got6.size() < 40) {
                VideoDecoder.Frame f = d6.take();
                if (f != null) {
                    got6.add(new double[]{f.time, f.midBrightness});
                    d6.recycle(f);
                }
                Thread.sleep(4);
            }
            d6.close();
            int wrong6 = 0;
            for (double[] g : got6) {
                double frac = g[0] - Math.floor(g[0] + 1e-9);
                if ((g[1] > 128) != (frac < 0.0667 - 1e-6) || Math.abs(g[0] * 30 - Math.round(g[0] * 30)) > 1e-6) wrong6++;
            }
            // (the first three pictures of each second are white: 3.0333 and 3.0667 still are, 3.1 is black)
            check("a start between two pictures begins with the next one, at its own time", got6.size() >= 30 && wrong6 == 0 && Math.abs(got6.get(0)[0] - 3.0333333) < 1e-6 && got6.get(0)[1] > 128
                && got6.get(1)[1] > 128 && got6.get(2)[1] < 128, got6.size() + " pictures, wrong " + wrong6 + ", first " + (got6.isEmpty() ? "none" : got6.get(0)[0] + " brightness " + got6.get(0)[1]));
            waitDead(p6);
        }
        // how far ahead a start is asked for: what the last one took, and a little more
        check("a start is asked for a little ahead", Decoding.lead(-1) == 0.2 && Decoding.lead(0) == 0.2 && Decoding.lead(0.05) == 0.2 && Math.abs(Decoding.lead(0.4) - 0.6) < 1e-9
            && Math.abs(Decoding.lead(3.3) - 4.225) < 1e-9 && Decoding.lead(60) == 8 && Decoding.lead(Double.NaN) == 0.2, Decoding.lead(0.4) + " " + Decoding.lead(3.3) + " " + Decoding.lead(60));
        // ... and it's enough: a computer that takes 3.3 s to start is late by more than a restart's limit the first time
        // (0.2 s ahead), and in time the second time
        check("a slow start is in time the second time", 3.3 - Decoding.lead(-1) > VideoDecoder.BEHIND && Decoding.lead(3.3) > 3.3 + 0.5, Decoding.lead(3.3));
        // ffmpeg starting late but reading fast: the late pictures are skipped (not shown one after another), then it's on time
        {
            long t3 = System.nanoTime();
            java.util.function.DoubleSupplier ahead = () -> 1.0 + (System.nanoTime() - t3) / 1e9 + 1.2; // (the clock is 1.2 s ahead of the first picture)
            Process p5 = ff(Decoding.videoArgs(MEDIA.resolve("a_bars.mp4"), 1.0, 320, 180, 30, 0, false, false));
            VideoDecoder cu = new VideoDecoder(p5, p5.getInputStream(), 320, 180, 30, 1.0, ahead, false);
            int shownLate = 0, shownOnTime = 0;
            double worst = 0;
            long until = System.nanoTime() + 4_000_000_000L;
            while (System.nanoTime() < until && !cu.ended) {
                VideoDecoder.Frame f = cu.take();
                if (f != null) {
                    double lateBy = ahead.getAsDouble() - f.time;
                    if (lateBy > 0.1) shownLate++; else shownOnTime++;
                    worst = Math.max(worst, lateBy);
                    cu.recycle(f);
                }
                Thread.sleep(8);
            }
            cu.close();
            check("a late start catches up: late pictures skipped, then on time", cu.skipped >= 25 && shownLate <= 2 && shownOnTime > 40 && !cu.behind,
                "skipped " + cu.skipped + ", shown late " + shownLate + ", on time " + shownOnTime + String.format(Locale.ROOT, ", worst %.2f s", worst));
            waitDead(p5);
        }
        // a computer too slow for a video (its pictures come at half the speed): they're shown late, not dropped, and
        // when it's far behind it asks to start again at the clock
        {
            int w = 64, h = 36;
            java.io.PipedOutputStream feed = new java.io.PipedOutputStream();
            java.io.PipedInputStream slowIn = new java.io.PipedInputStream(feed, w * h * 4 * 4);
            Thread feeder = new Thread(() -> {
                byte[] frame = new byte[w * h * 4];
                try {
                    for (int k = 0; k < 400; k++) {
                        feed.write(frame);
                        feed.flush();
                        Thread.sleep(83); // 12 a second, for a 24 a second video
                    }
                } catch (Exception ignored) {
                }
            }, "slow-ffmpeg");
            feeder.setDaemon(true);
            long t4 = System.nanoTime();
            java.util.function.DoubleSupplier c4 = () -> (System.nanoTime() - t4) / 1e9;
            feeder.start();
            VideoDecoder slowDec = new VideoDecoder(null, slowIn, w, h, 24, 0, c4, false);
            int shownIn3s = 0;
            double behindAfter = -1;
            long until = System.nanoTime() + 9_000_000_000L;
            while (System.nanoTime() < until) {
                VideoDecoder.Frame f = slowDec.take();
                if (f != null) {
                    if (c4.getAsDouble() < 3) shownIn3s++;
                    slowDec.recycle(f);
                }
                if (slowDec.behind) {
                    behindAfter = c4.getAsDouble();
                    break;
                }
                Thread.sleep(8);
            }
            slowDec.close();
            feeder.interrupt();
            // (12 a second for 3 s; half as fast as the clock, it's 2.5 s behind after 5 s)
            check("too slow for a video: pictures shown late, not dropped", shownIn3s >= 28 && shownIn3s <= 38 && slowDec.late >= 25, "shown in 3 s: " + shownIn3s + ", late: " + slowDec.late + ", skipped: " + slowDec.skipped);
            check("too slow for a video: starts again when far behind", behindAfter > 4.2 && behindAfter < 6.5, String.format(Locale.ROOT, "asked after %.1f s", behindAfter));
        }
    }

    static boolean waitDead(Process p) throws InterruptedException {
        return p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
    }

    // ------------------------------------------------------------ the sound, and keeping it in step
    /**
     * Plays a song through taps the way the game does (4 buffers of 1 s queued; when one has played, the next tick asks
     * for another), on a simulated sound card running a bit fast or slow, and checks what you'd hear lines up with the
     * video's clock: the beeps of flash.mkv (every whole second) are heard when the clock says a whole second.
     */
    static void audio() throws Exception {
        // real sound cards are within about 0.01-0.02% of the clock: over 10 minutes that's 60-120 ms if nothing fixed it
        for (double drift : new double[]{0, 0.0002, -0.0002}) audioRun(drift, 600, 0.045);
        // a very bad one (0.25%)
        for (double drift : new double[]{0.0025, -0.0025}) audioRun(drift, 120, 0.045);
        // without asking the sound card (if the game ever hides it): only the timing of the game's asks; looser
        useDevice = false;
        for (double drift : new double[]{0.0002, -0.0002}) audioRun(drift, 600, 0.09);
        useDevice = true;
        observeQueueMaths();
        audioLateJoin();
        audioStartsAhead();
        audioHeldBack();
        audioFadesIn();
    }

    /**
     * The game holds the sound back for a while (its menu is open) while the video's clock runs on: when the sound goes
     * on, what's already queued plays late, and then it jumps back in step.
     */
    static void audioHeldBack() throws Exception {
        Path f = MEDIA.resolve("beeps.flac");
        double startSec = 30.0;
        sim = 0;
        java.util.function.DoubleSupplier clock = () -> startSec + sim;
        Process p = ff(Decoding.audioArgs(f, startSec));
        TheaterAudio.Song song = new TheaterAudio.Song(startSec, p.getInputStream(), p, clock);
        TheaterAudio.Tap tap = song.tap(0);
        int n = RATE;
        List<short[]> played = new ArrayList<>();
        List<double[]> when = new ArrayList<>(); // {frames the card has played, wall time}
        double cardPos = 0, tick = 0.05;
        long given = 0;
        for (int i = 0; i < 4; i++) given += feed(song, tap, n, played);
        int buffersDone = 0;
        while (sim < 24) {
            sim += tick;
            if (sim < 5 || sim >= 7.5) cardPos += tick * RATE; // held back from 5 s to 7.5 s
            when.add(new double[]{cardPos, sim});
            tap.observe((long) Math.min(cardPos, given - 1), clock.getAsDouble());
            int done = (int) (cardPos / n);
            while (buffersDone < done) {
                buffersDone++;
                given += feed(song, tap, n, played);
            }
        }
        song.close();
        short[] all = concat(played);
        double worstLater = 0, worstStale = 0;
        int later = 0;
        for (int k = 1; k < all.length; k++) {
            if (Math.abs(all[k]) > 3000 && Math.abs(all[k - 1]) < 3000 && quietBefore(all, k, 2400)) {
                // when the card played frame k (between two ticks: by how far along it was)
                double wall = -1;
                for (int i = 1; i < when.size(); i++) {
                    double[] w0 = when.get(i - 1), w1 = when.get(i);
                    if (w1[0] >= k && w1[0] > w0[0]) {
                        wall = w0[1] + (k - w0[0]) / (w1[0] - w0[0]) * (w1[1] - w0[1]);
                        break;
                    }
                }
                if (wall < 0) continue;
                double videoAt = startSec + wall;
                double err = Math.abs(videoAt - Math.round(videoAt));
                if (wall > 14) {
                    worstLater = Math.max(worstLater, err);
                    later++;
                } else if (wall > 8 && wall < 11) worstStale = Math.max(worstStale, err);
            }
        }
        check("sound held back by the game jumps back in step", tap.jumps >= 1 && later >= 6 && worstLater < 0.03 && worstStale > 0.3,
            String.format("jumps=%d; beeps after: %d, worst %.0f ms (while the old queue played: %.0f ms off)", tap.jumps, later, worstLater * 1000, worstStale * 1000));
    }

    /** A speaker that joins in the middle of a sound fades in over a few ms (no click). */
    static void audioFadesIn() throws Exception {
        sim = 0;
        java.util.function.DoubleSupplier clock = () -> 2.0 + sim;
        Process p = ff(Decoding.audioArgs(MEDIA.resolve("a_bars.mp4"), 2.0)); // (a steady tone)
        TheaterAudio.Song song = new TheaterAudio.Song(2.0, p.getInputStream(), p, clock);
        TheaterAudio.Tap tap = song.tap(0);
        List<short[]> played = new ArrayList<>();
        feed(song, tap, RATE, played);
        short[] s = played.get(0);
        long start = 0, steady = 0;
        for (int i = 0; i < 48; i++) {
            start += Math.abs(s[i]);
            steady += Math.abs(s[4800 + i]);
        }
        check("a joining speaker fades in", steady > 48 * 500 && start < steady * 0.15, "first ms " + start / 48 + ", later " + steady / 48);
        song.close();
    }

    static final int RATE = TheaterAudio.RATE;

    /** Sim time, in seconds of the wall. */
    static double sim;

    static boolean useDevice = true;

    static void audioRun(double drift, double seconds, double limit) throws Exception {
        // a long test file: 60 s of a beep each whole second (left), quiet right
        Path f = MEDIA.resolve("beeps.flac");
        if (!Files.exists(f)) ff("-y", "-f", "lavfi", "-i", "aevalsrc='if(lt(mod(t\\,1)\\,0.02)\\,0.8*sin(2*PI*2000*t)\\,0)|0':s=48000:d=720", f.toString()).waitFor();
        double startSec = 4.0;
        sim = 0;
        java.util.function.DoubleSupplier clock = () -> startSec + sim; // the video's clock: starts at 4.0 s
        Process p = ff(Decoding.audioArgs(f, startSec));
        TheaterAudio.Song song = new TheaterAudio.Song(startSec, p.getInputStream(), p, clock);
        TheaterAudio.Tap tap = song.tap(0);
        // the game's sound card: plays out buffers in order at (1 + drift) x real speed
        int n = RATE; // one second per buffer (the game asks for that much)
        List<short[]> played = new ArrayList<>();
        double cardPos = 0; // frames the card has played out of what it was given
        long given = 0;
        double tick = 0.05;
        // the first fill: 4 buffers right away
        for (int i = 0; i < 4; i++) given += feed(song, tap, n, played);
        int buffersDone = 0;
        while (sim < seconds) {
            sim += tick;
            cardPos += tick * RATE * (1 + drift);
            // the game asks the sound card where it is (OpenAL), every tick
            if (useDevice) tap.observe((long) Math.min(cardPos, given - 1), clock.getAsDouble());
            int done = (int) (cardPos / n);
            while (buffersDone < done) {
                buffersDone++;
                given += feed(song, tap, n, played);
            }
        }
        song.close();
        // what was heard when: output frame k plays at wall time k / (RATE (1+drift)); find each beep's start in the output
        short[] all = concat(played);
        List<Double> errs = new ArrayList<>();
        for (int k = 1; k < all.length; k++) {
            if (Math.abs(all[k]) > 3000 && Math.abs(all[k - 1]) < 3000 && quietBefore(all, k, 2400)) {
                double heardAt = k / (RATE * (1 + drift));       // wall time it reached your ears
                double videoAt = clock(startSec, heardAt);        // the video's clock then
                double nearest = Math.round(videoAt);             // beeps are on whole seconds of the video
                errs.add(videoAt - nearest);
            }
        }
        // after the first ~10 s (settling), every beep within 40 ms of its moment
        double worstLate = 0, worstAll = 0;
        for (int i = 0; i < errs.size(); i++) {
            if (i >= 20) worstLate = Math.max(worstLate, Math.abs(errs.get(i)));
            worstAll = Math.max(worstAll, Math.abs(errs.get(i)));
        }
        if (System.getenv("DBG") != null) {
            StringBuilder sb = new StringBuilder();
            for (double e : errs) sb.append(String.format("%.0f ", e * 1000));
            System.out.println("errs(ms): " + sb);
        }
        check(String.format("sound in step (card %+.2f%%)", drift * 100), errs.size() >= (int) seconds - 3 && worstLate < limit,
            String.format("beeps=%d worst after settling=%.1fms worst=%.1fms corrected=%d frames offset=%.1fms", errs.size(), worstLate * 1000, worstAll * 1000, tap.corrected, tap.offsetSec * 1000));
    }

    static double clock(double startSec, double wall) {
        return startSec + wall;
    }

    static boolean quietBefore(short[] a, int k, int len) {
        for (int i = Math.max(0, k - len); i < k - 1; i++) if (Math.abs(a[i]) > 3000) return false;
        return true;
    }

    static long feed(TheaterAudio.Song song, TheaterAudio.Tap tap, int n, List<short[]> played) throws Exception {
        // wait for the decoder to have it (in the game it runs ahead on its own; here the clock is simulated)
        long needUpTo = Math.round(sim * RATE) + 3L * n;
        for (int i = 0; i < 400 && song.decoded() < needUpTo && !song.ended(); i++) Thread.sleep(5);
        // (the reader keeps 30 s ahead of the clock at most, so wait for enough)
        Thread.sleep(1);
        ByteBuffer b = tap.read(n * 2);
        if (System.getenv("DBG2") != null) System.out.printf("t=%.2f offset=%.1fms corrected=%d%n", sim, tap.offsetSec * 1000, tap.corrected);
        if (b == null) return 0;
        b.order(ByteOrder.LITTLE_ENDIAN);
        short[] s = new short[b.remaining() / 2];
        b.asShortBuffer().get(s);
        played.add(s);
        // (the tap measures time between asks with the real clock: make the gaps real-ish)
        return s.length;
    }

    static short[] concat(List<short[]> l) {
        int t = 0;
        for (short[] s : l) t += s.length;
        short[] o = new short[t];
        int at = 0;
        for (short[] s : l) {
            System.arraycopy(s, 0, o, at, s.length);
            at += s.length;
        }
        return o;
    }

    /** The sound card's queue (OpenAL: buffers queued, offset into them) turns into frames played. */
    static void observeQueueMaths() throws Exception {
        sim = 0;
        java.util.function.DoubleSupplier clock = () -> 20.0 + sim;
        Process p = ff(Decoding.audioArgs(MEDIA.resolve("beeps.flac"), 20));
        TheaterAudio.Song song = new TheaterAudio.Song(20.0, p.getInputStream(), p, clock);
        TheaterAudio.Tap a = song.tap(0);
        List<short[]> pa = new ArrayList<>();
        for (int i = 0; i < 4; i++) feed(song, a, RATE, pa);
        Thread.sleep(40);
        // 1.5 s in: 1 buffer played and taken out, 3 queued, 0.5 s into them; the clock says 1.5 s
        sim = 1.5;
        boolean ok = a.observeQueue(3, RATE / 2, clock.getAsDouble());
        check("sound card queue -> what's heard (in step)", ok && Math.abs(a.heardOffsetSec) < 0.001, "heard offset " + a.heardOffsetSec);
        sim = 1.45; // the card is 50 ms ahead of the clock
        a.observeQueue(3, RATE / 2, clock.getAsDouble());
        check("sound card queue -> what's heard (50 ms ahead)", Math.abs(a.heardOffsetSec - 0.05) < 0.001, "heard offset " + a.heardOffsetSec);
        check("sound card queue: impossible counts are ignored", !a.observeQueue(9, 0, clock.getAsDouble()) && !a.observeQueue(0, 0, clock.getAsDouble()), "");
        song.close();
    }

    static void audioLateJoin() throws Exception {
        // a speaker that starts later (you walked over to it) plays the same moment as the clock, not the start
        Path f = MEDIA.resolve("beeps.flac");
        sim = 0;
        java.util.function.DoubleSupplier clock = () -> 10.0 + sim;
        Process p = ff(Decoding.audioArgs(f, 10));
        TheaterAudio.Song song = new TheaterAudio.Song(10.0, p.getInputStream(), p, clock);
        TheaterAudio.Tap a = song.tap(0);
        List<short[]> pa = new ArrayList<>();
        for (int i = 0; i < 4; i++) feed(song, a, RATE, pa);
        sim = 2.5;
        TheaterAudio.Tap b = song.tap(1);
        List<short[]> pb = new ArrayList<>();
        feed(song, b, RATE, pb);
        short[] s = pb.get(0);
        int first = -1;
        for (int k = 0; k < s.length; k++) if (Math.abs(s[k]) > 3000) { first = k; break; }
        // clock 12.5 at its start: the next beep (13.0) is 0.5 s in
        check("a speaker joining late plays the clock's moment", Math.abs(first - RATE / 2) < 200, "first beep at " + first + " frames (want " + RATE / 2 + ")");
        song.close();
    }

    static void audioStartsAhead() throws Exception {
        // the sound was started 0.2 s ahead of the clock (ffmpeg needs a moment): silence first, then exactly in step
        Path f = MEDIA.resolve("beeps.flac");
        sim = 0;
        java.util.function.DoubleSupplier clock = () -> 4.8 + sim;
        Process p = ff(Decoding.audioArgs(f, 5));
        TheaterAudio.Song song = new TheaterAudio.Song(5.0, p.getInputStream(), p, clock);
        TheaterAudio.Tap a = song.tap(0);
        List<short[]> pa = new ArrayList<>();
        feed(song, a, RATE, pa);
        short[] s = pa.get(0);
        int first = -1;
        for (int k = 0; k < s.length; k++) if (Math.abs(s[k]) > 3000) { first = k; break; }
        check("sound started ahead of the clock waits for it", Math.abs(first - RATE / 5) < 200, "first beep at " + first + " (want " + RATE / 5 + ")");
        song.close();
        check("closing the sound stops ffmpeg", waitDead(p), "");
    }
}
