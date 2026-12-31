package net.gallerytheater.client.gallery;

/**
 * Phone photos are often stored sideways with a note saying which way is up (EXIF "orientation"). This finds that note
 * in a JPEG and turns the pixels the right way.
 */
public final class Exif {
    private Exif() {
    }

    /** The orientation (1 = upright .. 8) from the start of a JPEG file, or 1 if there's none. */
    public static int orientation(byte[] b) {
        if (b.length < 4 || (b[0] & 0xFF) != 0xFF || (b[1] & 0xFF) != 0xD8) return 1;
        int i = 2;
        while (i + 4 <= b.length) {
            if ((b[i] & 0xFF) != 0xFF) return 1;
            int marker = b[i + 1] & 0xFF;
            if (marker == 0xD9 || marker == 0xDA) return 1; // end / image data: no EXIF before it
            int len = (b[i + 2] & 0xFF) << 8 | (b[i + 3] & 0xFF);
            if (len < 2) return 1;
            int start = i + 4, end = Math.min(b.length, i + 2 + len);
            if (marker == 0xE1 && end - start > 14 && b[start] == 'E' && b[start + 1] == 'x' && b[start + 2] == 'i' && b[start + 3] == 'f') {
                int o = tiff(b, start + 6, end);
                if (o > 0) return o;
            }
            i += 2 + len;
        }
        return 1;
    }

    private static int tiff(byte[] b, int t, int end) {
        if (t + 8 > end) return -1;
        boolean le;
        if (b[t] == 'I' && b[t + 1] == 'I') le = true;
        else if (b[t] == 'M' && b[t + 1] == 'M') le = false;
        else return -1;
        int ifd = u32(b, t + 4, le);
        int p = t + ifd;
        if (ifd < 8 || p + 2 > end) return -1;
        int n = u16(b, p, le);
        for (int k = 0; k < n; k++) {
            int e = p + 2 + k * 12;
            if (e + 12 > end) return -1;
            if (u16(b, e, le) == 0x0112) {
                int v = u16(b, e + 8, le);
                return v >= 1 && v <= 8 ? v : -1;
            }
        }
        return -1;
    }

    private static int u16(byte[] b, int i, boolean le) {
        return le ? (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 : (b[i] & 0xFF) << 8 | (b[i + 1] & 0xFF);
    }

    private static int u32(byte[] b, int i, boolean le) {
        return le ? (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24
            : (b[i] & 0xFF) << 24 | (b[i + 1] & 0xFF) << 16 | (b[i + 2] & 0xFF) << 8 | (b[i + 3] & 0xFF);
    }

    /** Pixels (w x h ARGB) turned upright for this orientation. Returns {pixels, width, height} (w/h swap for 5..8). */
    public static Object[] apply(int[] px, int w, int h, int orientation) {
        if (orientation <= 1 || orientation > 8) return new Object[]{px, w, h};
        boolean swap = orientation >= 5;
        int ow = swap ? h : w, oh = swap ? w : h;
        int[] out = new int[px.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int nx, ny;
                switch (orientation) {
                    case 2 -> { nx = w - 1 - x; ny = y; }          // mirrored
                    case 3 -> { nx = w - 1 - x; ny = h - 1 - y; }  // upside down
                    case 4 -> { nx = x; ny = h - 1 - y; }          // mirrored upside down
                    case 5 -> { nx = y; ny = x; }                  // mirrored, turned
                    case 6 -> { nx = h - 1 - y; ny = x; }          // turned right (most phone photos)
                    case 7 -> { nx = h - 1 - y; ny = w - 1 - x; }
                    default -> { nx = y; ny = w - 1 - x; }         // 8: turned left
                }
                out[ny * ow + nx] = px[y * w + x];
            }
        }
        return new Object[]{out, ow, oh};
    }

    /** Shrinks (never enlarges) to fit maxSide, averaging the pixels it combines. Returns {pixels, width, height}. */
    public static Object[] fit(int[] px, int w, int h, int maxSide) {
        int big = Math.max(w, h);
        if (big <= maxSide) return new Object[]{px, w, h};
        double s = maxSide / (double) big;
        int nw = Math.max(1, (int) Math.round(w * s)), nh = Math.max(1, (int) Math.round(h * s));
        int[] out = new int[nw * nh];
        for (int y = 0; y < nh; y++) {
            int y0 = (int) ((long) y * h / nh), y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * h / nh));
            for (int x = 0; x < nw; x++) {
                int x0 = (int) ((long) x * w / nw), x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * w / nw));
                long a = 0, r = 0, g = 0, b = 0;
                int n = 0;
                for (int yy = y0; yy < y1; yy++) {
                    int row = yy * w;
                    for (int xx = x0; xx < x1; xx++) {
                        int c = px[row + xx];
                        a += c >>> 24;
                        r += c >> 16 & 0xFF;
                        g += c >> 8 & 0xFF;
                        b += c & 0xFF;
                        n++;
                    }
                }
                out[y * nw + x] = (int) (a / n) << 24 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
            }
        }
        return new Object[]{out, nw, nh};
    }
}
