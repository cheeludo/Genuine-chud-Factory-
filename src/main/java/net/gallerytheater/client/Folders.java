package net.gallerytheater.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/** Your gallery and videos folders, and what's in them. */
@Environment(EnvType.CLIENT)
public final class Folders {
    public static final Set<String> IMAGES = Set.of("png", "jpg", "jpeg", "jfif", "bmp", "gif", "webp", "heic", "heif", "avif", "tif", "tiff");
    public static final Set<String> VIDEOS = Set.of("mp4", "m4v", "mkv", "webm", "mov", "avi", "wmv", "flv", "mpg", "mpeg", "ts", "m2ts", "mts", "3gp", "ogv",
        "mp3", "m4a", "wav", "flac", "ogg", "opus", "aac", "wma");

    private Folders() {
    }

    private static Path home() {
        return Path.of(System.getProperty("user.home"));
    }

    /** Pictures (or OneDrive\Pictures when that's where Windows keeps them). */
    private static Path known(String name) {
        Path p = home().resolve(name), od = home().resolve("OneDrive").resolve(name);
        return !Files.isDirectory(p) && Files.isDirectory(od) ? od : p;
    }

    public static Path gallery() {
        Path d = known("Pictures").resolve("Minecraft Gallery");
        String s = Config.get().galleryFolder;
        return s.isBlank() ? d : path(s, d);
    }

    public static Path videos() {
        Path d = known("Videos").resolve("Minecraft Theater");
        String s = Config.get().videoFolder;
        return s.isBlank() ? d : path(s, d);
    }

    /** A TV's folder: a full path as it is, a plain name inside the main videos folder. Null if none is set. */
    public static Path tvFolder(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            Path p = Path.of(s.replace("\"", "").trim());
            return p.isAbsolute() ? p : videos().resolve(p);
        } catch (Exception e) {
            return null;
        }
    }

    /** A typed path, or the fallback if it isn't one. */
    public static Path path(String s, Path fallback) {
        try {
            return Path.of(s.replace("\"", ""));
        } catch (Exception e) {
            return fallback;
        }
    }

    public static Path ensure(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (Exception ignored) {
        }
        return dir;
    }

    public static String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    public static boolean isImage(Path p) {
        return IMAGES.contains(ext(p.getFileName().toString()));
    }

    public static boolean isVideo(Path p) {
        return VIDEOS.contains(ext(p.getFileName().toString()));
    }

    public record Entry(String name, Path path, long size, long modified) {
    }

    /** Every picture / video under the folder (subfolders too), as "sub/name.jpg". Hidden and thumbnail folders are skipped. */
    public static List<Entry> list(Path dir, boolean images) {
        List<Entry> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> s = Files.walk(dir, 6)) {
            s.filter(Files::isRegularFile).filter(p -> images ? isImage(p) : isVideo(p)).forEach(p -> {
                Path rel = dir.relativize(p);
                for (Path part : rel) if (part.toString().startsWith(".")) return;
                try {
                    out.add(new Entry(rel.toString().replace('\\', '/'), p, Files.size(p), Files.getLastModifiedTime(p).toMillis()));
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
        out.sort(Comparator.comparing(Entry::name, Folders::natural));
        return out;
    }

    /** "Episode 2" before "Episode 10"; case doesn't matter. */
    public static int natural(String a, String b) {
        int i = 0, j = 0, na = a.length(), nb = b.length();
        while (i < na && j < nb) {
            char ca = a.charAt(i), cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int si = i, sj = j;
                while (si < na && a.charAt(si) == '0') si++;
                while (sj < nb && b.charAt(sj) == '0') sj++;
                int ei = si, ej = sj;
                while (ei < na && Character.isDigit(a.charAt(ei))) ei++;
                while (ej < nb && Character.isDigit(b.charAt(ej))) ej++;
                int la = ei - si, lb = ej - sj;
                if (la != lb) return la - lb;
                int c = a.substring(si, ei).compareTo(b.substring(sj, ej));
                if (c != 0) return c;
                i = ei;
                j = ej;
                // (same number: fewer leading zeros first, so the order is total)
                while (i < na && Character.isDigit(a.charAt(i))) i++;
                while (j < nb && Character.isDigit(b.charAt(j))) j++;
                continue;
            }
            int c = Character.compare(Character.toLowerCase(ca), Character.toLowerCase(cb));
            if (c != 0) return c;
            i++;
            j++;
        }
        if (na - i != nb - j) return (na - i) - (nb - j);
        return a.compareTo(b);
    }

    /** "Movies/Big Trip.mp4" -> "Big Trip". */
    public static String title(String name) {
        String n = name.substring(name.lastIndexOf('/') + 1);
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    /** Opens the folder in Explorer (or the file manager). */
    public static void open(Path dir) {
        ensure(dir);
        new Thread(() -> {
            try {
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                if (os.contains("win")) new ProcessBuilder("explorer.exe", dir.toAbsolutePath().toString()).start();
                else if (os.contains("mac")) new ProcessBuilder("open", dir.toAbsolutePath().toString()).start();
                else new ProcessBuilder("xdg-open", dir.toAbsolutePath().toString()).start();
            } catch (Exception ignored) {
            }
        }, "gallerytheater-open-folder").start();
    }
}
