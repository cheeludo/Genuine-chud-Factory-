package net.gallerytheater.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.gallerytheater.GalleryTheater;

import java.nio.file.Files;
import java.nio.file.Path;

/** Settings (config/gallerytheater.json). */
@Environment(EnvType.CLIENT)
public final class Config {
    public String galleryFolder = "";
    public String videoFolder = "";
    /** ffmpeg.exe to use ("" = the one in config/gallerytheater, else the one on PATH). */
    public String ffmpegPath = "";
    /** Video picture height: 480, 720, 1080 (wider videos keep their shape). */
    public int videoQuality = 720;
    public int maxFps = 30;
    /** Longest side of a big picture in a frame, in pixels. */
    public int pictureQuality = 1024;
    /** Pause the movie while the game is paused (single player). */
    public boolean pauseWithGame = true;
    /** Pictures in frames glow (always bright); off: they're lit like the room. */
    public boolean glowingPictures = true;
    /** How far the theater's speakers carry (blocks). */
    public int speakerRange = 48;
    /** How far a TV's own sound carries (blocks). */
    public int tvSoundRange = 16;
    /** The most TVs that play (decode) at once: the nearest ones in view; the rest hold their picture. */
    public int maxTvs = 16;
    /** A TV's picture: 0 = by its size (small TVs need few pixels), else 240, 360, 480 or 720. */
    public int tvQuality = 0;
    /** Let the graphics card decode videos (lighter on the processor with lots of screens; off if a video looks wrong). */
    public boolean gpuDecoding = false;
    /** Gallery: newest first, else by name. */
    public boolean sortNewest = true;
    /** Each frame you place shows the next picture after the one you picked (a whole folder, frame after frame). */
    public boolean autoNext = true;
    /** The gallery's thumbnails: 0 small, 1 medium, 2 large. */
    public int thumbSize = 1;
    /** The frame size, style and slideshow the gallery remembers for the next frame. */
    public int frameSize = 2, frameStyle, frameSlide;

    private static Config current;

    public static Config get() {
        if (current == null) current = load();
        return current;
    }

    public static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("gallerytheater.json");
    }

    /** config/gallerytheater/: thumbnails, ffmpeg. */
    public static Path dataDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("gallerytheater");
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Config load() {
        Config c = null;
        try {
            if (Files.exists(file())) c = GSON.fromJson(Files.readString(file()), Config.class);
        } catch (Exception e) {
            GalleryTheater.LOGGER.warn("[gallerytheater] settings unreadable, using defaults: {}", e.toString());
        }
        if (c == null) c = new Config();
        c.fix();
        return c;
    }

    private void fix() {
        if (galleryFolder == null) galleryFolder = "";
        if (videoFolder == null) videoFolder = "";
        if (ffmpegPath == null) ffmpegPath = "";
        if (videoQuality != 480 && videoQuality != 720 && videoQuality != 1080) videoQuality = 720;
        if (maxFps != 24 && maxFps != 30 && maxFps != 60) maxFps = 30;
        if (pictureQuality != 512 && pictureQuality != 1024 && pictureQuality != 2048) pictureQuality = 1024;
        speakerRange = Math.clamp(speakerRange, 16, 128);
        tvSoundRange = Math.clamp(tvSoundRange, 8, 48);
        maxTvs = Math.clamp(maxTvs, 1, 64);
        if (tvQuality != 0 && tvQuality != 240 && tvQuality != 360 && tvQuality != 480 && tvQuality != 720) tvQuality = 0;
        frameSize = Math.clamp(frameSize, 1, 48);
        thumbSize = Math.clamp(thumbSize, 0, 2);
    }

    public void save() {
        fix();
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(this));
        } catch (Exception e) {
            GalleryTheater.LOGGER.warn("[gallerytheater] could not save settings: {}", e.toString());
        }
    }
}
