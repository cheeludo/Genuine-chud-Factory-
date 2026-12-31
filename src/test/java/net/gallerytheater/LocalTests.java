package net.gallerytheater;

import net.gallerytheater.client.Folders;
import net.gallerytheater.client.Importer;
import net.gallerytheater.client.gallery.Exif;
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
        check("probe 4k movie", h.width() == 3840 && h.height() == 2160 && Math.abs(h.fps() - 23.98) < 0.001 && Math.abs(h.duration() - 6310.5) < 0.01, h);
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
        Process p = ff("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", "3.000", "-i", MEDIA.resolve("flash.mkv").toString(), "-map", "0:v:0", "-an",
            "-vf", "fps=30.000000,scale=320:180:flags=bilinear,setsar=1,format=rgba", "-f", "rawvideo", "-pix_fmt", "rgba", "pipe:1");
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
        Process p2 = ff("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", "5.000", "-i", MEDIA.resolve("flash.mkv").toString(), "-map", "0:v:0", "-an",
            "-vf", "fps=30.000000,scale=320:180,setsar=1,format=rgba", "-f", "rawvideo", "-pix_fmt", "rgba", "-frames:v", "1", "pipe:1");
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
        Process p3 = ff("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", "0", "-i", MEDIA.resolve("a_bars.mp4").toString(), "-map", "0:v:0", "-an",
            "-vf", "fps=30,scale=640:360,setsar=1,format=rgba", "-f", "rawvideo", "-pix_fmt", "rgba", "pipe:1");
        VideoDecoder late = new VideoDecoder(p3, p3.getInputStream(), 640, 360, 30, 0, () -> 8 + (System.nanoTime() - t1) / 1e9, false);
        for (int i = 0; i < 300 && !late.behind; i++) Thread.sleep(10);
        check("hopelessly late: asks to restart", late.behind, "skipped " + late.skipped);
        late.close();
        // closing kills ffmpeg
        check("closing stops ffmpeg", waitDead(p) && waitDead(p2) && waitDead(p3), "");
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
        Process p = ff("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", String.valueOf(startSec), "-i", f.toString(), "-vn", "-ac", "2", "-ar", "48000", "-f", "s16le", "pipe:1");
        TheaterAudio.Song song = new TheaterAudio.Song(startSec, p.getInputStream(), p, clock);
        TheaterAudio.Tap tap = song.tap(0, 1f);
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
        Process p = ff("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", "20", "-i", MEDIA.resolve("beeps.flac").toString(), "-vn", "-ac", "2", "-ar", "48000", "-f", "s16le", "pipe:1");
        TheaterAudio.Song song = new TheaterAudio.Song(20.0, p.getInputStream(), p, clock);
        TheaterAudio.Tap a = song.tap(0, 1f);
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
        Process p = ff("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", "10", "-i", f.toString(), "-vn", "-ac", "2", "-ar", "48000", "-f", "s16le", "pipe:1");
        TheaterAudio.Song song = new TheaterAudio.Song(10.0, p.getInputStream(), p, clock);
        TheaterAudio.Tap a = song.tap(0, 1f);
        List<short[]> pa = new ArrayList<>();
        for (int i = 0; i < 4; i++) feed(song, a, RATE, pa);
        sim = 2.5;
        TheaterAudio.Tap b = song.tap(1, 1f);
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
        Process p = ff("-hide_banner", "-loglevel", "error", "-nostdin", "-ss", "5", "-i", f.toString(), "-vn", "-ac", "2", "-ar", "48000", "-f", "s16le", "pipe:1");
        TheaterAudio.Song song = new TheaterAudio.Song(5.0, p.getInputStream(), p, clock);
        TheaterAudio.Tap a = song.tap(0, 1f);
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
