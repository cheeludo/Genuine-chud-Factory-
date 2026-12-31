package net.gallerytheater.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** Copies dropped files: pictures into the gallery folder, videos into the videos folder (dropped folders become albums). */
public final class Importer {
    public record Result(int pictures, int videos, int skipped, int failed, List<Path> copied, List<String> errors) {
    }

    private Importer() {
    }

    /** The copying itself: pictures to one folder, videos to the other; a name already there gets " (2)". */
    public static Result copy(List<Path> paths, Path gallery, Path videos, Consumer<String> progress) {
        int pics = 0, vids = 0, skipped = 0, failed = 0;
        List<Path> copied = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        List<Path[]> todo = new ArrayList<>(); // {file, folder it came from (keeps its subfolders) or null}
        for (Path p : paths) {
            if (Files.isDirectory(p)) {
                try (Stream<Path> s = Files.walk(p, 6)) {
                    s.filter(Files::isRegularFile).forEach(f -> todo.add(new Path[]{f, p}));
                } catch (Exception e) {
                    failed++;
                }
            } else todo.add(new Path[]{p, null});
        }
        int done = 0;
        for (Path[] item : todo) {
            Path f = item[0];
            boolean img = Folders.isImage(f), vid = Folders.isVideo(f);
            done++;
            progress.accept("Adding " + done + " of " + todo.size() + "…");
            if (!img && !vid) {
                skipped++;
                continue;
            }
            Path root = img ? gallery : videos;
            // a dropped folder becomes a folder (an album) in yours
            Path rel = item[1] == null ? f.getFileName()
                : item[1].getFileName() == null ? item[1].relativize(f) : item[1].getFileName().resolve(item[1].relativize(f));
            try {
                Path dest = root.resolve(rel.toString());
                if (f.toAbsolutePath().normalize().startsWith(root.toAbsolutePath().normalize())) {
                    skipped++; // (already in there)
                    continue;
                }
                Files.createDirectories(dest.getParent());
                dest = free(dest);
                Path part = dest.resolveSibling("." + dest.getFileName() + ".part");
                Files.copy(f, part, StandardCopyOption.REPLACE_EXISTING);
                Files.move(part, dest, StandardCopyOption.ATOMIC_MOVE);
                copied.add(dest);
                if (img) pics++;
                else vids++;
            } catch (Exception e) {
                failed++;
                errors.add(f + ": " + e);
            }
        }
        return new Result(pics, vids, skipped, failed, copied, errors);
    }

    /** "cat.jpg" -> "cat (2).jpg" if there's a cat.jpg already (and so on). */
    static Path free(Path dest) {
        if (!Files.exists(dest)) return dest;
        String n = dest.getFileName().toString();
        int dot = n.lastIndexOf('.');
        String base = dot > 0 ? n.substring(0, dot) : n, ext = dot > 0 ? n.substring(dot) : "";
        for (int i = 2; ; i++) {
            Path c = dest.resolveSibling(base + " (" + i + ")" + ext);
            if (!Files.exists(c)) return c;
        }
    }
}
