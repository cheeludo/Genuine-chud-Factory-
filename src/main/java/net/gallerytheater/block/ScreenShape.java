package net.gallerytheater.block;

/** The shape and size of a video screen's picture (plain maths, shared by the game and the tests). */
public final class ScreenShape {
    public static final float WIDE = 16f / 9f, TALL = 9f / 16f;
    /** Shapes a TV can have: follow the video, always wide (16:9), always tall (9:16). */
    public static final int AUTO = 0, LOCK_WIDE = 1, LOCK_TALL = 2;

    private ScreenShape() {
    }

    /** A video's width / height, kept within what a screen can sensibly be (odd values count as wide). */
    public static float clampAspect(float a) {
        return Float.isFinite(a) && a > 0 ? Math.clamp(a, 0.4f, 2.5f) : WIDE;
    }

    /** The picture's width / height for a TV of this shape playing a video of this width / height. */
    public static float aspect(int shape, float videoAspect) {
        return switch (shape) {
            case LOCK_WIDE -> WIDE;
            case LOCK_TALL -> TALL;
            default -> clampAspect(videoAspect);
        };
    }

    /** {width, height} in blocks of a picture whose longer side is {@code size} blocks. */
    public static float[] dims(int size, float aspect) {
        return aspect >= 1 ? new float[]{size, size / aspect} : new float[]{size * aspect, size};
    }

    /**
     * The picture height (pixels, on its shorter side) a TV decodes at: small screens need few pixels, which is what
     * keeps lots of them light. {@code quality} 0 = by size, else a fixed number (240, 360, 480, 720).
     */
    public static int tvPixels(int size, int quality) {
        if (quality > 0) return quality;
        return size <= 2 ? 240 : size <= 5 ? 360 : size <= 10 ? 480 : 720;
    }
}
