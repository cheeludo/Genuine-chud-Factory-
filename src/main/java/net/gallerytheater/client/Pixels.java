package net.gallerytheater.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import org.lwjgl.system.MemoryUtil;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/** Fast copies of RGBA pixels into a game picture (straight into its memory when the game lets us find it). */
@Environment(EnvType.CLIENT)
public final class Pixels {
    private static Method getPointer;
    private static Field pointerField;
    private static boolean looked;
    /** Tests: which way the pixels went in. */
    public static volatile String path = "none";

    private Pixels() {
    }

    private static long pointer(NativeImage img) {
        if (!looked) {
            looked = true;
            try {
                getPointer = NativeImage.class.getMethod("getPointer");
            } catch (Exception e) {
                for (Field f : NativeImage.class.getDeclaredFields()) {
                    if (f.getType() == long.class && (f.getName().equals("pixels") || f.getName().equals("pointer"))) {
                        try {
                            f.setAccessible(true);
                            pointerField = f;
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
            GalleryTheater.LOGGER.info("[gallerytheater] fast picture copy: {}", getPointer != null ? "method" : pointerField != null ? "field " + pointerField.getName() : "off");
        }
        try {
            if (getPointer != null) return (long) getPointer.invoke(img);
            if (pointerField != null) return pointerField.getLong(img);
        } catch (Exception ignored) {
        }
        return 0;
    }

    /** RGBA bytes (row by row, w x h) into the image, which must be w x h. */
    public static void copy(ByteBuffer rgba, NativeImage img, int w, int h) {
        long bytes = (long) w * h * 4;
        long ptr = img.getWidth() == w && img.getHeight() == h ? pointer(img) : 0;
        if (ptr != 0 && rgba.isDirect() && rgba.capacity() >= bytes) {
            MemoryUtil.memCopy(MemoryUtil.memAddress(rgba, 0), ptr, bytes);
            path = "direct";
            return;
        }
        path = "pixel";
        for (int y = 0; y < h; y++) {
            int row = y * w * 4;
            for (int x = 0; x < w; x++) {
                int i = row + x * 4;
                int r = rgba.get(i) & 0xFF, g = rgba.get(i + 1) & 0xFF, b = rgba.get(i + 2) & 0xFF, a = rgba.get(i + 3) & 0xFF;
                img.setPixel(x, y, a << 24 | r << 16 | g << 8 | b);
            }
        }
    }

    /** ARGB ints into the image. */
    public static void copy(int[] argb, NativeImage img, int w, int h) {
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setPixel(x, y, argb[y * w + x]);
    }
}
