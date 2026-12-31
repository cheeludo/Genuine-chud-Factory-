package net.gallerytheater.client.gallery;

import net.gallerytheater.client.Folders;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Reading a picture file: Java's own readers (jpg, png, bmp, gif), else ffmpeg (webp, heic, avif, odd JPEGs); upright. */
public final class Decode {
    /** Starts ffmpeg with these arguments (null if there's none). */
    public interface Starter {
        Process start(List<String> args) throws Exception;
    }

    private Decode() {
    }

    /** Reads a picture, upright, at most maxSide on its longest side. Returns {argb[], w, h} or null. */
    public static Object[] decode(Path file, int maxSide, Starter ffmpeg) throws Exception {
        String ext = Folders.ext(file.getFileName().toString());
        Object[] d = null;
        if (!ext.equals("heic") && !ext.equals("heif") && !ext.equals("avif") && !ext.equals("webp")) {
            try {
                d = imageIO(file, maxSide);
            } catch (Exception | OutOfMemoryError e) {
                d = null;
            }
        }
        if (d == null) d = viaFfmpeg(file, maxSide, ffmpeg); // (webp, heic, odd JPEGs)
        if (d == null) return null;
        if (ext.equals("jpg") || ext.equals("jpeg") || ext.equals("jfif")) {
            byte[] head;
            try (InputStream in = Files.newInputStream(file)) {
                head = in.readNBytes(256 * 1024);
            }
            int o = Exif.orientation(head);
            if (o > 1 && !Boolean.TRUE.equals(d.length > 3 ? d[3] : null)) d = Exif.apply((int[]) d[0], (int) d[1], (int) d[2], o);
        }
        return Exif.fit((int[]) d[0], (int) d[1], (int) d[2], maxSide);
    }

    private static Object[] imageIO(Path file, int maxSide) throws Exception {
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            if (in == null) return null;
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return null;
            ImageReader r = readers.next();
            try {
                r.setInput(in, true, true);
                int w = r.getWidth(0), h = r.getHeight(0);
                ImageReadParam param = r.getDefaultReadParam();
                int sub = Math.max(1, Math.max(w, h) / (maxSide * 2));
                if (sub > 1) param.setSourceSubsampling(sub, sub, 0, 0);
                BufferedImage b = r.read(0, param);
                if (b == null) return null;
                return new Object[]{argb(b), b.getWidth(), b.getHeight()};
            } finally {
                r.dispose();
            }
        }
    }

    private static Object[] viaFfmpeg(Path file, int maxSide, Starter ffmpeg) throws Exception {
        Process p = ffmpeg.start(List.of("-hide_banner", "-loglevel", "error", "-nostdin", "-i", file.toString(), "-frames:v", "1",
            "-vf", "scale=w='min(iw," + maxSide + ")':h='min(ih," + maxSide + ")':force_original_aspect_ratio=decrease",
            "-f", "image2pipe", "-vcodec", "png", "pipe:1"));
        if (p == null) return null;
        byte[] png;
        try (InputStream in = p.getInputStream()) {
            png = in.readNBytes(64 << 20);
        } finally {
            if (!p.waitFor(20, TimeUnit.SECONDS)) p.destroyForcibly();
        }
        if (png.length == 0) return null;
        BufferedImage b = ImageIO.read(new ByteArrayInputStream(png));
        if (b == null) return null;
        // (ffmpeg already turned it upright)
        return new Object[]{argb(b), b.getWidth(), b.getHeight(), Boolean.TRUE};
    }

    /** The pixels with their see-through parts laid over a plain colour (0xRRGGBB): what a format without transparency keeps. */
    public static int[] flatten(int[] argb, int background) {
        int br = background >> 16 & 255, bg = background >> 8 & 255, bb = background & 255;
        int[] out = new int[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int p = argb[i], a = p >>> 24;
            if (a == 255) out[i] = p;
            else {
                int r = ((p >> 16 & 255) * a + br * (255 - a) + 127) / 255, g = ((p >> 8 & 255) * a + bg * (255 - a) + 127) / 255, bl = ((p & 255) * a + bb * (255 - a) + 127) / 255;
                out[i] = 0xFF000000 | r << 16 | g << 8 | bl;
            }
        }
        return out;
    }

    public static int[] argb(BufferedImage b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = b.getRGB(0, 0, w, h, null, 0, w);
        if (!b.getColorModel().hasAlpha()) for (int i = 0; i < px.length; i++) px[i] |= 0xFF000000;
        return px;
    }
}
