package net.gallerytheater.client.theater;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The rules that keep lots of screens light (plain maths, shared by the game and the tests). */
public final class Limits {
    private Limits() {
    }

    /** Something that wants a slot: how far it is (smaller = first), and whether it has a slot now. */
    public record Candidate<T>(T what, double distance, boolean has) {
    }

    /**
     * The {@code max} nearest. One that already has a slot keeps it unless a newcomer is nearer by more than
     * {@code slack}, so things at about the same distance don't swap back and forth as you move.
     */
    public static <T> List<T> nearest(List<Candidate<T>> all, int max, double slack) {
        List<Candidate<T>> sorted = new ArrayList<>(all);
        sorted.sort(Comparator.comparingDouble(c -> c.distance() - (c.has() ? slack : 0)));
        List<T> out = new ArrayList<>();
        for (int i = 0; i < Math.min(max, sorted.size()); i++) out.add(sorted.get(i).what());
        return out;
    }

    /** How near you must be for a screen to play at all: the theater from far off, a TV from where you can make it out. */
    public static double range(boolean tv, int size) {
        return tv ? Math.clamp(size * 12.0, 24, 96) : Math.max(112, size * 2.5 + 32);
    }

    /**
     * Could you be seeing something of this radius at {@code center}? (Right by it: yes. Else: within about 80
     * degrees of where you look, widened by how big it looks from here.) Points are {x, y, z}; look is a unit vector.
     */
    public static boolean inView(double[] eye, double[] look, double[] center, double radius) {
        double x = center[0] - eye[0], y = center[1] - eye[1], z = center[2] - eye[2];
        double d = Math.sqrt(x * x + y * y + z * z);
        if (d < radius + 4) return true;
        double cos = (x * look[0] + y * look[1] + z * look[2]) / d;
        double half = Math.toRadians(80) + Math.asin(Math.min(1, radius / d));
        return cos >= Math.cos(Math.min(Math.PI, half));
    }

    /** The name before / after {@code current} in a list (wrapping round); the first / last if it isn't in it; "" if empty. */
    public static String neighbor(List<String> names, String current, int dir) {
        if (names.isEmpty()) return "";
        int i = names.indexOf(current);
        if (i < 0) return names.get(dir >= 0 ? 0 : names.size() - 1);
        return names.get(Math.floorMod(i + dir, names.size()));
    }
}
