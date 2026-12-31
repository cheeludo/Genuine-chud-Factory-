package net.gallerytheater.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** Fast copies of pixels into a game picture (straight into its memory). */
@Environment(EnvType.CLIENT)
public final class Pixels {
    private Pixels() {
    }

    /** RGBA bytes (row by row, w x h, in a direct buffer) into the image, which must be w x h. */
    public static void copy(ByteBuffer rgba, NativeImage img, int w, int h) {
        long bytes = (long) w * h * 4;
        if (img.getWidth() != w || img.getHeight() != h || !rgba.isDirect() || rgba.capacity() < bytes) throw new IllegalArgumentException("picture sizes differ");
        MemoryUtil.memCopy(MemoryUtil.memAddress(rgba, 0), img.getPointer(), bytes);
    }

    /** ARGB ints into the image (its memory is R, G, B, A bytes). */
    public static void copy(int[] argb, NativeImage img, int w, int h) {
        if (img.getWidth() != w || img.getHeight() != h || argb.length < w * h) throw new IllegalArgumentException("picture sizes differ");
        long p = img.getPointer();
        for (int i = 0, n = w * h; i < n; i++) {
            int c = argb[i];
            // ARGB -> the int that reads as R, G, B, A in memory (little-endian): A B G R
            MemoryUtil.memPutInt(p + (long) i * 4, (c & 0xFF00FF00) | (c >> 16 & 0xFF) | (c & 0xFF) << 16);
        }
    }
}
