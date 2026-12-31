package net.gallerytheater.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.gallerytheater.ModContent;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.PictureFrameBlockEntity;
import net.gallerytheater.block.SpeakerBlock;
import net.gallerytheater.block.SpeakerBlockEntity;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.block.WallPanelBlock;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.DropImport;
import net.gallerytheater.client.Folders;
import net.gallerytheater.client.GalleryTheaterClient;
import net.gallerytheater.client.Pixels;
import net.gallerytheater.client.SettingsScreen;
import net.gallerytheater.client.gallery.FrameRenderer;
import net.gallerytheater.client.gallery.GalleryScreen;
import net.gallerytheater.client.gallery.Images;
import net.gallerytheater.client.theater.ControlsScreen;
import net.gallerytheater.client.theater.Ffmpeg;
import net.gallerytheater.client.theater.Playback;
import net.gallerytheater.client.theater.SoundCard;
import net.gallerytheater.client.theater.TheaterAudio;
import net.gallerytheater.client.theater.TheaterClient;
import net.gallerytheater.net.TheaterPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

import static net.gallerytheater.test.Checks.check;
import static net.gallerytheater.test.Checks.note;
import static net.gallerytheater.test.Checks.shot;

/**
 * The real game, with the mod: builds a gallery and a theater, drops files in, plays videos with speakers, presses
 * every control, and checks pictures (pixel colours), timing, sound (recorded by OpenAL's wave writer), saving, and that
 * nothing is left running. Verdicts are logged as "GT CHECK name detail PASS/FAIL".
 */
@SuppressWarnings("UnstableApiUsage")
public class GalleryTheaterTests implements FabricClientGameTest {
    private Path media, gallery, videos, drop;
    private int pictures;
    private int base;
    private TestSingleplayerContext sp;
    private static final BlockPos SCREEN = new BlockPos(0, 0, 60);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        ctx.getInput().resizeWindow(1280, 720);
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(12);
            mc.options.fovEffectScale().set(0.0);
        });
        Path game = ctx.computeOnClient(mc -> mc.gameDirectory.toPath());
        media = game.resolve("gt-media");
        gallery = media.resolve("gallery");
        videos = media.resolve("videos");
        drop = media.resolve("drop");
        try {
            long t = System.currentTimeMillis();
            pictures = Media.make(gallery, videos, drop);
            note("test media made in {} ms: {} pictures", System.currentTimeMillis() - t, pictures);
        } catch (Exception e) {
            check("media", false, e.toString());
            return;
        }
        ctx.runOnClient(mc -> {
            Config c = Config.get();
            c.galleryFolder = gallery.toString();
            c.videoFolder = videos.toString();
            c.ffmpegPath = "";
            c.videoQuality = 720;
            c.maxFps = 30;
            c.pictureQuality = 1024;
            c.speakerRange = 48;
            c.save();
        });
        check("ffmpeg_found", ctx.computeOnClient(mc -> Ffmpeg.find() != null), ctx.computeOnClient(mc -> String.valueOf(Ffmpeg.find())));
        check("drop_hook_installed", ctx.computeOnClient(mc -> DropImport.installed()), "");
        check("keys_registered", ctx.computeOnClient(mc -> GalleryTheaterClient.GALLERY != null && GalleryTheaterClient.THEATER != null), "");

        sp = ctx.worldBuilder().create();
        try {
            setup(ctx);
            section(ctx, "gallery_screen", this::galleryScreen);
            section(ctx, "drag_and_drop", this::dragAndDrop);
            section(ctx, "frames", this::frames);
            section(ctx, "many_frames", this::manyFrames);
            section(ctx, "theater", this::theater);
            section(ctx, "av_sync", this::avSync);
            section(ctx, "speakers", this::speakers);
            section(ctx, "pause_with_game", this::pauseWithGame);
            section(ctx, "ui_pictures", this::uiPictures);
            section(ctx, "no_ffmpeg", this::noFfmpeg);
            section(ctx, "random_actions", this::randomActions);
            section(ctx, "range", this::range);
            section(ctx, "save_reload", this::saveReload);
        } finally {
            if (sp != null) sp.close();
        }
        ctx.waitTicks(40);
        int left = ctx.computeOnClient(mc -> Ffmpeg.running());
        check("quit_stops_everything", left == 0 && Checks.threads("gallerytheater-video") == 0 && Checks.threads("gallerytheater-sound") == 0,
            "ffmpeg=" + left + " video threads=" + Checks.threads("gallerytheater-video") + " sound threads=" + Checks.threads("gallerytheater-sound"));
        note("SUMMARY passed={} failed={} {}", Checks.passed, Checks.failed, Checks.FAILED);
    }

    private void section(ClientGameTestContext ctx, String name, Consumer<ClientGameTestContext> body) {
        note("---- {}", name);
        try {
            body.accept(ctx);
        } catch (Throwable t) {
            check(name + "_ran", false, t.toString());
            net.gallerytheater.GalleryTheater.LOGGER.error("GT section " + name + " threw", t);
            ctx.runOnClient(mc -> mc.gui.setScreen(null));
        }
    }

    // ---------------------------------------------------------------- the stage

    private void server(Consumer<MinecraftServer> r) {
        sp.getServer().runOnServer(r::accept);
    }

    private static ServerPlayer player(MinecraftServer s) {
        return s.getPlayerList().getPlayers().get(0);
    }

    private static void fill(ServerLevel l, int x0, int y0, int z0, int x1, int y1, int z1, BlockState st) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) l.setBlock(new BlockPos(x, y, z), st, 2);
    }

    /** Stand (hovering) at a spot looking a given way. */
    private void stand(ClientGameTestContext ctx, double x, double y, double z, float yaw, float pitch) {
        server(s -> {
            ServerPlayer p = player(s);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(s.overworld(), x, y, z, Set.of(), yaw, pitch, true);
        });
        ctx.waitTicks(10);
    }

    private void setup(ClientGameTestContext ctx) {
        base = sp.getServer().computeOnServer(s -> player(s).blockPosition().getY());
        server(s -> {
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(), "gamemode creative @a");
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(), "time set 6000");
            ServerLevel l = s.overworld();
            // the gallery wall (z = 10) and the many-frames wall (z = -40)
            fill(l, -40, base, 10, 40, base + 24, 10, Blocks.SMOOTH_STONE.defaultBlockState());
            fill(l, -40, base, -40, 40, base + 24, -40, Blocks.SMOOTH_STONE.defaultBlockState());
            // the theater: a black wall at z = 61, the screen at its foot
            fill(l, -50, base, 61, 50, base + 40, 61, Blocks.BLACK_CONCRETE.defaultBlockState());
        });
        stand(ctx, 0, base + 5, -14, 0, 0);
        ctx.waitTicks(40);
        note("stage at y={}", base);
    }

    // ---------------------------------------------------------------- the gallery

    private void galleryScreen(ClientGameTestContext ctx) {
        // every picture found (subfolders too)
        ctx.runOnClient(mc -> Images.listing(Folders.gallery()));
        Checks.until(ctx, mc -> Images.listed(Folders.gallery()) && Images.listing(Folders.gallery()).size() == pictures, 400);
        int listed = ctx.computeOnClient(mc -> Images.listing(Folders.gallery()).size());
        check("gallery_lists_everything", listed == pictures, listed + " of " + pictures);
        // open it with its key, like a player
        ctx.getInput().pressKey(GalleryTheaterClient.GALLERY);
        ctx.waitTicks(5);
        boolean open = ctx.computeOnClient(mc -> mc.gui.screen() instanceof GalleryScreen);
        check("gallery_key_opens", open, "");
        if (!open) ctx.setScreen(() -> new GalleryScreen(null));
        // the first screenful loads (thumbnails made the first time)
        long t0 = System.currentTimeMillis();
        Checks.until(ctx, mc -> mc.gui.screen() instanceof GalleryScreen g && g.visibleStatesForTest()[1] == 0, 1200);
        int[] st = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).visibleStatesForTest());
        check("gallery_first_screen_loads", st[1] == 0 && st[2] == 0 && st[0] > 20, "ready=" + st[0] + " loading=" + st[1] + " failed=" + st[2] + " in " + (System.currentTimeMillis() - t0) + " ms");
        BufferedImage img = shot(ctx, "gallery_top");
        if (img != null) check("gallery_picture_not_empty", Checks.variety(img, 0, 60, img.getWidth(), img.getHeight() - 60) > 40, "colours=" + Checks.variety(img, 0, 60, img.getWidth(), img.getHeight() - 60));
        // scroll through all of it (lots of photos): every one shows, none fails
        int max = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).maxScrollForTest());
        int stuck = 0;
        for (int row = 0; row <= max; row += 3) {
            int r = row;
            ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollForTest(r));
            int waited = Checks.until(ctx, mc -> mc.gui.screen() instanceof GalleryScreen g && g.visibleStatesForTest()[1] == 0, 600);
            if (waited >= 600) stuck++;
        }
        ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollForTest(max));
        ctx.waitTicks(20);
        shot(ctx, "gallery_scrolled_to_end");
        int failedPics = ctx.computeOnClient(mc -> Images.failed);
        check("gallery_every_picture_loads", failedPics == 0 && stuck == 0, "made=" + Images.made + " fromCache=" + Images.cacheHits + " failed=" + failedPics + " stuckScreens=" + stuck + " rows=" + max);
        // the mouse wheel scrolls
        ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollForTest(0));
        ctx.getInput().setCursorPos(640, 360);
        ctx.getInput().scroll(-3);
        ctx.waitTicks(3);
        check("gallery_mouse_wheel", ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).maxScrollForTest() > 0), "");
        // typing searches
        ctx.getInput().typeChars("Trip");
        ctx.waitTicks(5);
        int shown = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).shownForTest());
        check("gallery_search", shown == 5, shown + " shown for \"Trip\"");
        ctx.waitTicks(20);
        shot(ctx, "gallery_search_trip");
        // close, open again: thumbnails now come from the disk cache (fast)
        ctx.runOnClient(mc -> {
            mc.gui.setScreen(null);
            Images.clear();
        });
        int hitsBefore = Images.cacheHits;
        long t1 = System.currentTimeMillis();
        ctx.setScreen(() -> new GalleryScreen(null));
        Checks.until(ctx, mc -> mc.gui.screen() instanceof GalleryScreen g && Images.listed(Folders.gallery()) && g.visibleStatesForTest()[1] == 0 && g.visibleStatesForTest()[0] > 0, 600);
        check("gallery_cache_reopens_fast", Images.cacheHits - hitsBefore > 20 && System.currentTimeMillis() - t1 < 8000, (Images.cacheHits - hitsBefore) + " from cache in " + (System.currentTimeMillis() - t1) + " ms");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
    }

    private void dragAndDrop(ClientGameTestContext ctx) {
        // through the window's own drop handler (as Explorer would call it), with the gallery open
        ctx.setScreen(() -> new GalleryScreen(null));
        ctx.waitTicks(5);
        List<Path> files = List.of(drop.resolve("dropped_one.jpg"), drop.resolve("dropped two.png"), drop.resolve("notes.txt"), drop.resolve("dropped_clip.mp4"), drop.resolve("Album"));
        DropImport.last = null;
        ctx.runOnClient(mc -> invokeDrop(mc, files));
        Checks.until(ctx, mc -> DropImport.last != null && !DropImport.busy, 400);
        var r = DropImport.last;
        check("drop_copies", r != null && r.pictures() == 3 && r.videos() == 1 && r.skipped() == 1 && r.failed() == 0, r);
        check("drop_files_in_place", Files.exists(gallery.resolve("dropped_one.jpg")) && Files.exists(gallery.resolve("dropped two.png"))
            && Files.exists(gallery.resolve("Album/inside.jpg")) && Files.exists(videos.resolve("dropped_clip.mp4")), "");
        Checks.until(ctx, mc -> Images.listing(Folders.gallery()).size() == pictures + 3, 300);
        int now = ctx.computeOnClient(mc -> Images.listing(Folders.gallery()).size());
        check("drop_shows_in_gallery", now == pictures + 3, now + " (was " + pictures + ")");
        pictures = now;
        ctx.waitTicks(10);
        shot(ctx, "gallery_after_drop");
        // the same again: copies get " (2)"
        DropImport.last = null;
        ctx.runOnClient(mc -> invokeDrop(mc, List.of(drop.resolve("dropped_one.jpg"))));
        Checks.until(ctx, mc -> DropImport.last != null && !DropImport.busy, 200);
        check("drop_twice_keeps_both", Files.exists(gallery.resolve("dropped_one (2).jpg")), "");
        pictures++;
        // on another game screen (here: the pause menu) the game's own drop is used, not ours
        ctx.runOnClient(mc -> mc.gui.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true)));
        ctx.waitTicks(3);
        DropImport.last = null;
        ctx.runOnClient(mc -> invokeDrop(mc, List.of(drop.resolve("dropped two.png"))));
        ctx.waitTicks(20);
        check("drop_left_to_other_screens", DropImport.last == null && !Files.exists(gallery.resolve("dropped two (2).png")), "");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // while just playing (no screen): it's ours
        DropImport.last = null;
        ctx.runOnClient(mc -> invokeDrop(mc, List.of(drop.resolve("dropped two.png"))));
        Checks.until(ctx, mc -> DropImport.last != null && !DropImport.busy, 200);
        check("drop_while_playing", Files.exists(gallery.resolve("dropped two (2).png")), "");
        pictures++;
        Images.relist(Folders.gallery());
    }

    /** Calls the window's drop callback with these paths, as GLFW does when files are dropped on the window. */
    private static void invokeDrop(net.minecraft.client.Minecraft mc, List<Path> paths) {
        long window = mc.getWindow().handle();
        var cb = org.lwjgl.glfw.GLFW.glfwSetDropCallback(window, null);
        org.lwjgl.glfw.GLFW.glfwSetDropCallback(window, cb);
        long names = org.lwjgl.system.MemoryUtil.nmemAlloc((long) paths.size() * org.lwjgl.system.Pointer.POINTER_SIZE);
        List<java.nio.ByteBuffer> keep = new ArrayList<>();
        for (int i = 0; i < paths.size(); i++) {
            java.nio.ByteBuffer s = org.lwjgl.system.MemoryUtil.memUTF8(paths.get(i).toAbsolutePath().toString());
            keep.add(s);
            org.lwjgl.system.MemoryUtil.memPutAddress(names + (long) i * org.lwjgl.system.Pointer.POINTER_SIZE, org.lwjgl.system.MemoryUtil.memAddress(s));
        }
        cb.invoke(window, paths.size(), names);
        for (var s : keep) org.lwjgl.system.MemoryUtil.memFree(s);
        org.lwjgl.system.MemoryUtil.nmemFree(names);
    }

    // ---------------------------------------------------------------- frames

    private BlockPos placeFrame(int x, int y, int z, Direction facing) {
        BlockPos p = new BlockPos(x, y, z);
        server(s -> s.overworld().setBlock(p, ModContent.PICTURE_FRAME.defaultBlockState().setValue(WallPanelBlock.FACING, facing), 3));
        return p;
    }

    private void setFrame(BlockPos p, String image, int size, int style, int slide, float aspect) {
        server(s -> {
            if (s.overworld().getBlockEntity(p) instanceof PictureFrameBlockEntity f) f.set(image, size, style, slide, aspect);
        });
    }

    private void frames(ClientGameTestContext ctx) {
        // on the wall at z = 10, facing you (north); you stand at z = -14 looking south
        BlockPos red = placeFrame(-14, base + 2, 9, Direction.NORTH);
        BlockPos green = placeFrame(-7, base + 1, 9, Direction.NORTH);
        BlockPos phone = placeFrame(1, base + 1, 9, Direction.NORTH);
        BlockPos blue = placeFrame(13, base + 1, 9, Direction.NORTH);
        ctx.waitTicks(5);
        // the red one through the gallery, as a player would: open it on the frame, click the picture
        ctx.setScreen(() -> new GalleryScreen(red));
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).pickForTest("Specials/red.png"));
        ctx.waitTicks(20);
        boolean redSet = sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(red) instanceof PictureFrameBlockEntity f && f.image.equals("Specials/red.png")
            && Math.abs(f.aspect - 16 / 9f) < 0.02);
        check("frame_set_from_gallery", redSet, "");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        setFrame(red, "Specials/red.png", 4, 0, 0, 16 / 9f);
        setFrame(green, "Specials/green.jpg", 3, 1, 0, 9 / 16f);
        setFrame(phone, "Specials/phone.jpg", 5, 2, 0, 2 / 3f);
        setFrame(blue, "Specials/blue.webp", 9, 3, 0, 1f);
        stand(ctx, 0, base + 4, -14, 0, 0);
        Checks.until(ctx, mc -> {
            for (String n : List.of("Specials/red.png", "Specials/green.jpg", "Specials/phone.jpg", "Specials/blue.webp")) {
                Images.Pic p = Images.anyReady(n);
                if (p == null) return false;
            }
            return true;
        }, 600);
        ctx.waitTicks(20);
        BufferedImage img = shot(ctx, "frames_wall");
        if (img == null) return;
        // the middle of each picture is its colour; the phone photo is upright (yellow on top, magenta below)
        check("frame_red", isColour(ctx, img, frameMid(red, 4, 16 / 9f, 0.5f), 200, 40, 40), "");
        check("frame_green_portrait", isColour(ctx, img, frameMid(green, 3, 9 / 16f, 0.5f), 40, 180, 40), "");
        check("frame_webp_blue", isColour(ctx, img, frameMid(blue, 9, 1, 0.5f), 40, 40, 200), "");
        check("frame_phone_photo_upright", isColour(ctx, img, frameMid(phone, 5, 2 / 3f, 0.8f), 200, 200, 40) && isColour(ctx, img, frameMid(phone, 5, 2 / 3f, 0.2f), 200, 40, 200), "");
        Images.Pic ph = ctx.computeOnClient(mc -> Images.anyReady("Specials/phone.jpg"));
        check("frame_phone_texture_portrait", ph != null && ph.width < ph.height, ph == null ? "none" : ph.width + "x" + ph.height);
        // right-click on the big blue picture (the wall behind it) opens that frame's gallery
        boolean opened = ctx.computeOnClient(mc -> {
            Vec3 hitAt = new Vec3(13.5 + 2, base + 1 + 4.5, 10.0); // on the wall's face, inside the picture
            var res = Tracked.useOnBigThing(mc.player, mc.level, InteractionHand.MAIN_HAND, new BlockHitResult(hitAt, Direction.NORTH, new BlockPos(15, base + 5, 10), false));
            return res.consumesAction() && mc.gui.screen() instanceof GalleryScreen g && blue.equals(g.frameForTest());
        });
        check("click_big_picture_opens_its_frame", opened, "");
        ctx.waitTicks(10);
        shot(ctx, "frame_gallery_for_a_frame");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // the frame styles, and an empty frame
        for (int i = 0; i < 5; i++) {
            BlockPos p = placeFrame(-20 + i * 5, base + 12, 9, Direction.NORTH);
            setFrame(p, "Trip/day" + (i + 1) + ".jpg", 3, i, 0, 16 / 9f);
        }
        placeFrame(8, base + 12, 9, Direction.NORTH);
        stand(ctx, -10, base + 14, -6, 0, 0);
        ctx.waitTicks(60);
        shot(ctx, "frame_styles");
        // a slideshow goes through its album
        BlockPos slide = placeFrame(20, base + 12, 9, Direction.NORTH);
        setFrame(slide, "Trip/day1.jpg", 3, 0, 5, 16 / 9f);
        stand(ctx, 18, base + 14, -2, 0, 0);
        ctx.waitTicks(20);
        String first = FrameRenderer.SHOWING.get(slide);
        ctx.waitTicks(20 * 6);
        String second = FrameRenderer.SHOWING.get(slide);
        check("slideshow_moves_on", first != null && second != null && !first.equals(second) && second.startsWith("Trip/"), first + " -> " + second);
    }

    /** A point on a frame's picture: across its middle, {@code up} of the way from its bottom (0..1). */
    private Vec3 frameMid(BlockPos p, int size, float aspect, float up) {
        float h = size / aspect;
        float border = Math.min(0.5f, 0.05f + 0.025f * size);
        float total = h + 2 * border;
        double bottom = total >= 1 ? p.getY() : p.getY() + 0.5 - total / 2;
        double y = bottom + border + h * up;
        return new Vec3(p.getX() + 0.5, y, p.getZ() + 1 - 1.06 / 16);
    }

    private boolean isColour(ClientGameTestContext ctx, BufferedImage img, Vec3 at, int r, int g, int b) {
        int[] px = Checks.project(ctx, at, img);
        if (px == null) return false;
        int[] c = Checks.rgb(img, px, 2);
        boolean ok = Math.abs(c[0] - r) < 70 && Math.abs(c[1] - g) < 70 && Math.abs(c[2] - b) < 70;
        note("colour at {} (pixel {},{}): {} want ~#{}", at, px[0], px[1], Checks.hex(c), String.format("%02X%02X%02X", r, g, b));
        return ok;
    }

    private void manyFrames(ClientGameTestContext ctx) {
        // 240 frames on the north wall (z = -40, facing south), each its own picture
        List<String> names = ctx.computeOnClient(mc -> {
            List<String> l = new ArrayList<>();
            for (var e : Images.listing(Folders.gallery())) if (e.name().startsWith("Bulk/")) l.add(e.name());
            return l;
        });
        int n = Math.min(240, names.size());
        server(s -> {
            ServerLevel l = s.overworld();
            for (int i = 0; i < n; i++) {
                BlockPos p = new BlockPos(-30 + (i % 30) * 2, base + 1 + (i / 30) * 2, -39);
                l.setBlock(p, ModContent.PICTURE_FRAME.defaultBlockState().setValue(WallPanelBlock.FACING, Direction.SOUTH), 3);
                if (l.getBlockEntity(p) instanceof PictureFrameBlockEntity f) f.set(names.get(i), 1, i % 4, 0, 1f);
            }
        });
        stand(ctx, 0, base + 9, -6, 180, 0);
        long t0 = System.nanoTime();
        int waited = Checks.until(ctx, mc -> FrameRenderer.SHOWING.keySet().stream().filter(p -> p.getZ() == -39).count() >= n
            && Images.frameCount() >= n && Images.queued() == 0, 1200);
        double secs = (System.nanoTime() - t0) / 1e9;
        ctx.waitTicks(20);
        BufferedImage img = shot(ctx, "frames_many");
        long ready = ctx.computeOnClient(mc -> FrameRenderer.SHOWING.keySet().stream().filter(p -> p.getZ() == -39).count());
        check("many_frames_all_show", ready >= n && waited < 1200, ready + " of " + n + " in " + String.format(Locale.ROOT, "%.1f", secs) + " s");
        // the game keeps running smoothly: 100 ticks take about 5 seconds
        long t1 = System.nanoTime();
        ctx.waitTicks(100);
        double tickSecs = (System.nanoTime() - t1) / 1e9;
        long bytes = ctx.computeOnClient(mc -> Images.frameBytes());
        check("many_frames_smooth", tickSecs < 6.5, String.format(Locale.ROOT, "100 ticks in %.2f s; pictures use %d MB", tickSecs, bytes >> 20));
        if (img != null) check("many_frames_picture", Checks.variety(img, 0, 0, img.getWidth(), img.getHeight()) > 60, "colours=" + Checks.variety(img, 0, 0, img.getWidth(), img.getHeight()));
    }

    // ---------------------------------------------------------------- the theater

    private BlockPos screen() {
        return SCREEN.offset(0, base, 0);
    }

    private TheaterScreenBlockEntity serverScreen(MinecraftServer s) {
        return s.overworld().getBlockEntity(screen()) instanceof TheaterScreenBlockEntity t ? t : null;
    }

    private void send(ClientGameTestContext ctx, String action, String text, long value) {
        ctx.runOnClient(mc -> ClientPlayNetworking.send(new TheaterPayload(screen(), action, text, value)));
        ctx.waitTicks(3);
    }

    private double serverPos() {
        return sp.getServer().computeOnServer(s -> serverScreen(s).positionNow() / 1000.0);
    }

    private Playback playback(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> TheaterClient.get(screen()));
    }

    private void theater(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        server(s -> s.overworld().setBlock(sc, ModContent.THEATER_SCREEN.defaultBlockState().setValue(WallPanelBlock.FACING, Direction.NORTH), 3));
        stand(ctx, 0, base + 6, 30, 0, 0);
        ctx.waitTicks(20);
        check("screen_tracked", ctx.computeOnClient(mc -> TheaterClient.get(sc) != null), "");
        shot(ctx, "theater_idle");
        // its key (V) opens the nearest screen's controls
        ctx.getInput().pressKey(GalleryTheaterClient.THEATER);
        ctx.waitTicks(5);
        check("theater_key_opens_controls", ctx.computeOnClient(mc -> mc.gui.screen() instanceof ControlsScreen), ctx.computeOnClient(Checks::buttons));
        // pressing ▶ with nothing playing starts the first video
        Checks.click(ctx, "▶ Play");
        Checks.until(ctx, mc -> TheaterClient.get(sc) != null && TheaterClient.get(sc).uploads > 10, 200);
        String v = sp.getServer().computeOnServer(s -> serverScreen(s).video);
        check("play_button_starts_first_video", "a_bars.mp4".equals(v), v);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // pictures come at the video's rate
        Playback p = playback(ctx);
        int u0 = p.uploads;
        ctx.waitTicks(40);
        int u1 = p.uploads;
        check("video_pictures_flow", u1 - u0 >= 45 && u1 - u0 <= 64, (u1 - u0) + " pictures in 2 s (30 fps video); copy path " + Pixels.path);
        BufferedImage img = shot(ctx, "theater_playing");
        if (img != null) {
            int[] c = Checks.project(ctx, Vec3.atBottomCenterOf(sc).add(0, 13.5 / 2, -0.2), img);
            check("theater_shows_the_video", c != null && Checks.variety(img, c[0] - 300, c[1] - 160, c[0] + 300, c[1] + 160) > 30,
                c == null ? "off screen" : "colours=" + Checks.variety(img, c[0] - 300, c[1] - 160, c[0] + 300, c[1] + 160));
        }
        // pause: the picture stops, the clock stops
        ctx.setScreen(() -> new ControlsScreen(sc));
        ctx.waitTicks(3);
        Checks.click(ctx, "⏸ Pause");
        ctx.waitTicks(20);
        double pp0 = serverPos();
        int pu0 = p.uploads;
        ctx.waitTicks(30);
        double pp1 = serverPos();
        check("pause_stops", !sp.getServer().computeOnServer(s -> serverScreen(s).playing) && Math.abs(pp1 - pp0) < 0.01 && p.uploads - pu0 <= 1,
            "pos " + pp0 + " -> " + pp1 + ", pictures +" + (p.uploads - pu0));
        shot(ctx, "theater_paused_controls");
        Checks.click(ctx, "▶ Play");
        ctx.waitTicks(20);
        check("resume_plays", sp.getServer().computeOnServer(s -> serverScreen(s).playing) && serverPos() > pp1, serverPos());
        // the long video for skipping about
        send(ctx, "play", "b_flash.mkv", 0);
        ctx.waitTicks(40);
        double a0 = serverPos();
        Checks.click(ctx, "10s ⏩");
        ctx.waitTicks(4);
        double a1 = serverPos();
        check("skip_forward_10s", Math.abs(a1 - a0 - 10) < 0.6, String.format(Locale.ROOT, "%.2f -> %.2f", a0, a1));
        ctx.waitTicks(30);
        double shownAfterSkip = playback(ctx).shownTime;
        check("picture_follows_skip", Math.abs(shownAfterSkip - serverPos()) < 0.4, String.format(Locale.ROOT, "shows %.2f at %.2f", shownAfterSkip, serverPos()));
        double b0 = serverPos();
        Checks.click(ctx, "⏪ 10s");
        ctx.waitTicks(4);
        double b1 = serverPos();
        check("back_10s", Math.abs(b0 - b1 - 10) < 0.6, String.format(Locale.ROOT, "%.2f -> %.2f", b0, b1));
        // the arrow keys and space work in the controls
        double k0 = serverPos();
        ctx.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT);
        ctx.waitTicks(4);
        check("right_arrow_skips", Math.abs(serverPos() - k0 - 10) < 0.6, String.format(Locale.ROOT, "%.2f -> %.2f", k0, serverPos()));
        ctx.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE);
        ctx.waitTicks(4);
        check("space_pauses", !sp.getServer().computeOnServer(s -> serverScreen(s).playing), "");
        ctx.getInput().pressKey(org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE);
        ctx.waitTicks(4);
        check("space_plays", sp.getServer().computeOnServer(s -> serverScreen(s).playing), "");
        // the seek bar: jump to 15 s
        send(ctx, "seek", "", 15_000);
        ctx.waitTicks(30);
        check("seek", Math.abs(serverPos() - 16.5) < 0.6 && Math.abs(playback(ctx).shownTime - serverPos()) < 0.4,
            String.format(Locale.ROOT, "at %.2f, shows %.2f", serverPos(), playback(ctx).shownTime));
        // next / previous (by name: a_bars, b_flash, c_short, d_portrait, dropped_clip, e_silent, f_song)
        Checks.click(ctx, "⏭");
        ctx.waitTicks(10);
        check("next_video", "c_short.mp4".equals(sp.getServer().computeOnServer(s -> serverScreen(s).video)), sp.getServer().computeOnServer(s -> serverScreen(s).video));
        Checks.click(ctx, "⏮");
        ctx.waitTicks(10);
        check("previous_video", "b_flash.mkv".equals(sp.getServer().computeOnServer(s -> serverScreen(s).video)), sp.getServer().computeOnServer(s -> serverScreen(s).video));
        ctx.waitTicks(20 * 5);
        Checks.click(ctx, "⏮");
        ctx.waitTicks(10);
        check("previous_restarts_after_4s", "b_flash.mkv".equals(sp.getServer().computeOnServer(s -> serverScreen(s).video)) && serverPos() < 2, serverPos());
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // at the end: the next one plays
        send(ctx, "mode", "", 0);
        send(ctx, "play", "c_short.mp4", 0);
        Checks.until(ctx, mc -> !"c_short.mp4".equals(TheaterClient.get(sc).screen().video), 20 * 8);
        check("end_plays_next", "d_portrait.mp4".equals(sp.getServer().computeOnServer(s -> serverScreen(s).video)), sp.getServer().computeOnServer(s -> serverScreen(s).video));
        // a phone video (stored sideways, shown upright): tall picture, black bars at the sides
        Checks.until(ctx, mc -> TheaterClient.get(sc).textureHeight() > 0 && TheaterClient.get(sc).screen().video.equals("d_portrait.mp4") && TheaterClient.get(sc).uploads > 0, 100);
        ctx.waitTicks(10);
        Playback pd = playback(ctx);
        check("portrait_video_upright", pd.textureHeight() > pd.textureWidth(), pd.textureWidth() + "x" + pd.textureHeight());
        shot(ctx, "theater_portrait");
        // repeat
        send(ctx, "mode", "", 1);
        send(ctx, "play", "c_short.mp4", 0);
        long serial0 = sp.getServer().computeOnServer(s -> serverScreen(s).serial);
        ctx.waitTicks(20 * 5);
        check("end_repeats", "c_short.mp4".equals(sp.getServer().computeOnServer(s -> serverScreen(s).video)) && sp.getServer().computeOnServer(s -> serverScreen(s).serial) > serial0 && serverPos() < 3,
            "pos " + serverPos());
        // stop at the end
        send(ctx, "mode", "", 2);
        send(ctx, "play", "c_short.mp4", 0);
        ctx.waitTicks(20 * 5);
        check("end_stops", !sp.getServer().computeOnServer(s -> serverScreen(s).playing) && serverPos() >= 2.9, "pos " + serverPos());
        send(ctx, "mode", "", 0);
        // a song: sound only
        send(ctx, "play", "f_song.mp3", 0);
        ctx.waitTicks(40);
        Playback ps = playback(ctx);
        check("song_plays_sound_only", "audio".equals(ps.status) && ps.song() != null && ps.decoder() == null, "status=" + ps.status + " outs=" + ps.outCount());
        shot(ctx, "theater_song");
        // a video without sound
        send(ctx, "play", "e_silent.webm", 0);
        ctx.waitTicks(40);
        Playback pe = playback(ctx);
        check("silent_video_plays", pe.song() == null && pe.decoder() != null && pe.uploads > 5 && pe.outCount() == 0, "uploads=" + pe.uploads);
        // a video that isn't there
        send(ctx, "play", "not_here.mp4", 0);
        ctx.waitTicks(10);
        check("missing_video_says_so", "missing".equals(playback(ctx).status) && playback(ctx).message.contains("not_here.mp4"), playback(ctx).message);
        shot(ctx, "theater_missing");
        // screen sizes
        send(ctx, "play", "a_bars.mp4", 0);
        send(ctx, "width", "", 64);
        stand(ctx, 0, base + 18, -10, 0, 0);
        ctx.waitTicks(30);
        check("width_64", ctx.computeOnClient(mc -> mc.level.getBlockEntity(sc) instanceof TheaterScreenBlockEntity t && t.width == 64), "");
        shot(ctx, "theater_width_64");
        send(ctx, "width", "", 1000);
        check("width_clamped", sp.getServer().computeOnServer(s -> serverScreen(s).width) == TheaterScreenBlockEntity.MAX_WIDTH, "");
        send(ctx, "width", "", 24);
        stand(ctx, 0, base + 6, 30, 0, 0);
        // volume
        send(ctx, "volume", "", 35);
        ctx.waitTicks(10);
        check("volume_set", ctx.computeOnClient(mc -> TheaterClient.get(sc).taps().stream().allMatch(t -> Math.abs(t.volume - 0.35f) < 0.01)), "");
        send(ctx, "volume", "", 90);
    }

    // ---------------------------------------------------------------- picture and sound together

    private void placeSpeaker(BlockPos p, int channel) {
        BlockPos sc = screen();
        server(s -> {
            s.overworld().setBlock(p, ModContent.SPEAKER.defaultBlockState().setValue(SpeakerBlock.FACING, Direction.NORTH), 3);
            if (s.overworld().getBlockEntity(p) instanceof SpeakerBlockEntity sb) {
                sb.link(sc);
                sb.setChannel(channel);
            }
        });
    }

    private void avSync(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        // you stand at x = 0 facing south: the left-channel speaker on your left (east, +x), the right one on your right
        placeSpeaker(new BlockPos(10, base + 4, 34), 1);
        placeSpeaker(new BlockPos(-10, base + 4, 34), 2);
        stand(ctx, 0, base + 4, 30, 0, 0);
        ctx.waitTicks(10);
        check("speakers_linked", ctx.computeOnClient(mc -> Tracked.speakersOf(mc.level, sc).size()) == 2, "");
        String wavPath = System.getenv("GT_WAV");
        Wav wav = wavPath == null || wavPath.isBlank() ? null : new Wav(Path.of(wavPath));
        TheaterClient.recordFlashes = true;
        ctx.runOnClient(mc -> TheaterClient.get(sc).flashLog.clear());
        send(ctx, "play", "b_flash.mkv", 0);
        List<Double> heard = new ArrayList<>();
        for (int i = 0; i < 20 * 16; i++) {
            ctx.waitTick();
            if (wav != null && i % 5 == 0) wav.mark();
            if (i % 20 == 0) {
                double h = ctx.computeOnClient(mc -> {
                    double worst = 0;
                    for (TheaterAudio.Tap t : TheaterClient.get(sc).taps()) if (!Double.isNaN(t.heardOffsetSec)) worst = Math.abs(t.heardOffsetSec) > Math.abs(worst) ? t.heardOffsetSec : worst;
                    return worst;
                });
                if (i > 20 * 4) heard.add(h);
            }
        }
        TheaterClient.recordFlashes = false;
        Playback p = playback(ctx);
        check("sound_card_clock", "working".equals(SoundCard.state), SoundCard.state);
        double worstHeard = heard.stream().mapToDouble(Math::abs).max().orElse(99);
        check("speakers_report_in_step", worstHeard < 0.04, String.format(Locale.ROOT, "worst %.1f ms", worstHeard * 1000));
        check("speakers_playing", p.outCount() == 2, p.outKeys());
        // flashes: when each white picture was put on the screen (the video time of a whole second)
        List<long[]> log = new ArrayList<>(p.flashLog);
        List<double[]> flashes = new ArrayList<>(); // {video second, nanoTime}
        int prev = 0;
        for (long[] e : log) {
            if (e[2] > 128 && prev <= 128) flashes.add(new double[]{Math.round(e[1] / 1000.0), e[0]});
            prev = (int) e[2];
        }
        boolean onWhole = true;
        for (long[] e : log) if (e[2] > 128 && (e[1] % 1000) > 70) onWhole = false;
        check("flashes_on_their_second", flashes.size() >= 12 && onWhole, flashes.size() + " flashes");
        if (wav == null || wav.marks.size() < 10) {
            check("sound_recorded", false, "no wave recording (GT_WAV not set or empty)");
            return;
        }
        check("sound_recorded_in_real_time", Math.abs(wav.measuredRate() - wav.rate) < wav.rate * 0.02, String.format(Locale.ROOT, "%.0f frames/s", wav.measuredRate()));
        try {
            long from = wav.marks.get(0)[1], to = wav.marks.get(wav.marks.size() - 1)[1];
            short[][] s = wav.read(from, to);
            List<double[]> beeps = new ArrayList<>(); // {nanoTime, left energy, right energy}
            int quiet = 0;
            for (int k = 0; k < s[0].length; k++) {
                int a = Math.max(Math.abs(s[0][k]), Math.abs(s[1][k]));
                if (a > 1500 && quiet > wav.rate / 2) {
                    double el = 0, er = 0;
                    for (int j = k; j < Math.min(s[0].length, k + wav.rate / 25); j++) {
                        el += s[0][j] * (double) s[0][j];
                        er += s[1][j] * (double) s[1][j];
                    }
                    beeps.add(new double[]{wav.nanosAt(from + k), el, er});
                    quiet = 0;
                }
                quiet = a > 1500 ? 0 : quiet + 1;
            }
            List<Double> offsets = new ArrayList<>();
            int leftLouder = 0;
            for (double[] b : beeps) {
                double best = Double.MAX_VALUE;
                for (double[] f : flashes) if (Math.abs(b[0] - f[1]) < Math.abs(best)) best = b[0] - f[1];
                if (Math.abs(best) < 5e8) offsets.add(best / 1e6);
                if (b[1] > b[2] * 1.5) leftLouder++;
            }
            offsets.sort(Double::compare);
            double median = offsets.isEmpty() ? 999 : offsets.get(offsets.size() / 2);
            double spread = offsets.isEmpty() ? 999 : offsets.get((int) (offsets.size() * 0.9)) - offsets.get((int) (offsets.size() * 0.1));
            check("sound_and_picture_together", offsets.size() >= 10 && Math.abs(median) < 80 && spread < 60,
                String.format(Locale.ROOT, "beeps=%d median %.0f ms (sound after picture: +), spread %.0f ms; all %s", offsets.size(), median, spread, offsets));
            check("left_speaker_on_your_left", beeps.size() >= 10 && leftLouder >= beeps.size() * 0.8, leftLouder + " of " + beeps.size() + " beeps louder on the left");
        } catch (Exception e) {
            check("sound_analysis", false, e.toString());
        }
    }

    private void speakers(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        // as many as you like: 24 more around the room
        for (int i = 0; i < 24; i++) placeSpeaker(new BlockPos(-24 + (i % 12) * 4, base + 1, 20 + (i / 12) * 12), 0);
        send(ctx, "play", "a_bars.mp4", 0);
        stand(ctx, -20, base + 3, 22, 0, 0);
        ctx.waitTicks(40);
        Playback p = playback(ctx);
        int linked = ctx.computeOnClient(mc -> Tracked.speakersOf(mc.level, sc).size());
        List<String> near = p.outKeys();
        check("many_speakers_nearest_play", linked == 26 && p.outCount() == Playback.MAX_OUTS && near.stream().allMatch(k -> Integer.parseInt(k.split(",")[0]) <= -8),
            linked + " linked, playing " + near);
        shot(ctx, "speakers_room");
        stand(ctx, 20, base + 3, 22, 0, 0);
        ctx.waitTicks(30);
        List<String> after = playback(ctx).outKeys();
        check("speakers_follow_you", after.stream().allMatch(k -> Integer.parseInt(k.split(",")[0]) >= 4), after);
        // "Link speakers" from the controls: a speaker that was linked elsewhere joins
        BlockPos stray = new BlockPos(30, base + 1, 45);
        server(s -> {
            s.overworld().setBlock(stray, ModContent.SPEAKER.defaultBlockState(), 3);
            if (s.overworld().getBlockEntity(stray) instanceof SpeakerBlockEntity sb) sb.link(null);
        });
        send(ctx, "link", "", 48);
        ctx.waitTicks(5);
        check("link_nearby_speakers", sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(stray) instanceof SpeakerBlockEntity sb && sb.linkedTo(sc)), "");
        // breaking one: it stops counting
        server(s -> s.overworld().setBlock(stray, Blocks.AIR.defaultBlockState(), 3));
        ctx.waitTicks(10);
        check("broken_speaker_gone", ctx.computeOnClient(mc -> Tracked.speakersOf(mc.level, sc).size()) == 26, "");
        // no speakers linked: the screen plays its own sound (from its two ends)
        server(s -> {
            for (SpeakerBlockEntity sb : Tracked.all(s.overworld(), SpeakerBlockEntity.class)) sb.link(null);
        });
        ctx.waitTicks(30);
        List<String> own = playback(ctx).outKeys();
        check("screen_plays_its_own_sound", own.contains("screen-left") && own.contains("screen-right"), own);
        server(s -> {
            for (SpeakerBlockEntity sb : Tracked.all(s.overworld(), SpeakerBlockEntity.class)) sb.link(screen());
        });
    }

    private void pauseWithGame(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        send(ctx, "play", "b_flash.mkv", 0);
        stand(ctx, 0, base + 6, 30, 0, 0);
        ctx.waitTicks(60);
        double before = serverPos();
        ctx.runOnClient(mc -> mc.gui.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true)));
        ctx.waitTicks(10);
        check("game_pause_stops_sound", playback(ctx).outCount() == 0 && playback(ctx).decoder() == null, "outs=" + playback(ctx).outCount());
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(20);
        double after = serverPos();
        check("movie_waits_for_you", after - before < 1.8 && after >= before, String.format(Locale.ROOT, "%.2f before the menu, %.2f after 3 s in it + 1 s", before, after));
        ctx.waitTicks(30);
        check("movie_goes_on_after_menu", playback(ctx).outCount() > 0 && playback(ctx).uploads > 0 && Math.abs(playback(ctx).shownTime - serverPos()) < 0.4, "");
    }

    private void uiPictures(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        ctx.setScreen(() -> new ControlsScreen(sc));
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> ((ControlsScreen) mc.gui.screen()).openListForTest());
        ctx.waitTicks(40);
        BufferedImage img = shot(ctx, "ui_controls");
        List<String> b = ctx.computeOnClient(Checks::buttons);
        check("controls_have_every_button", b.containsAll(List.of("⏮", "⏪ 10s", "10s ⏩", "⏭", "Done", "Link speakers")) && (b.contains("⏸ Pause") || b.contains("▶ Play")), b);
        // every button is on the screen and none overlap
        String layout = ctx.computeOnClient(mc -> layoutProblems(mc));
        check("controls_layout", layout.isEmpty(), layout);
        ctx.setScreen(() -> new SettingsScreen(null));
        ctx.waitTicks(10);
        shot(ctx, "ui_settings");
        check("settings_layout", ctx.computeOnClient(mc -> layoutProblems(mc)).isEmpty(), ctx.computeOnClient(mc -> layoutProblems(mc)));
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.setScreen(() -> new GalleryScreen(null));
        ctx.waitTicks(30);
        check("gallery_layout", ctx.computeOnClient(mc -> layoutProblems(mc)).isEmpty(), ctx.computeOnClient(mc -> layoutProblems(mc)));
        // a smaller window too (gui scale changes layouts)
        ctx.getInput().resizeWindow(854, 480);
        ctx.waitTicks(10);
        shot(ctx, "ui_gallery_small_window");
        check("gallery_layout_small", ctx.computeOnClient(mc -> layoutProblems(mc)).isEmpty(), ctx.computeOnClient(mc -> layoutProblems(mc)));
        ctx.setScreen(() -> new ControlsScreen(sc));
        ctx.waitTicks(10);
        shot(ctx, "ui_controls_small_window");
        check("controls_layout_small", ctx.computeOnClient(mc -> layoutProblems(mc)).isEmpty(), ctx.computeOnClient(mc -> layoutProblems(mc)));
        ctx.getInput().resizeWindow(1280, 720);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(5);
    }

    /** Buttons off the screen or on top of each other ("" if none). */
    private static String layoutProblems(net.minecraft.client.Minecraft mc) {
        var s = mc.gui.screen();
        if (s == null) return "no screen";
        List<net.minecraft.client.gui.components.AbstractWidget> ws = new ArrayList<>();
        for (var c : s.children()) if (c instanceof net.minecraft.client.gui.components.AbstractWidget w) ws.add(w);
        StringBuilder sb = new StringBuilder();
        for (var w : ws) {
            if (w.getX() < 0 || w.getY() < 0 || w.getX() + w.getWidth() > s.width || w.getY() + w.getHeight() > s.height)
                sb.append("off screen: ").append(w.getMessage().getString()).append("; ");
        }
        for (int i = 0; i < ws.size(); i++) for (int j = i + 1; j < ws.size(); j++) {
            var a = ws.get(i);
            var b = ws.get(j);
            if (a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth() && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight())
                sb.append("overlap: ").append(a.getMessage().getString()).append(" / ").append(b.getMessage().getString()).append("; ");
        }
        return sb.toString();
    }

    private void noFfmpeg(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> Ffmpeg.hiddenForTest = true);
        send(ctx, "play", "a_bars.mp4", 0);
        ctx.waitTicks(10);
        Playback p = playback(ctx);
        check("no_ffmpeg_explains", "noffmpeg".equals(p.status) && p.message.contains("ffmpeg"), p.message);
        ctx.setScreen(() -> new ControlsScreen(screen()));
        ctx.waitTicks(10);
        shot(ctx, "theater_no_ffmpeg");
        ctx.runOnClient(mc -> {
            mc.gui.setScreen(null);
            Ffmpeg.hiddenForTest = false;
            Ffmpeg.forget();
        });
        send(ctx, "play", "a_bars.mp4", 0);
        ctx.waitTicks(40);
        check("ffmpeg_back_plays", playback(ctx).uploads > 0 && "".equals(playback(ctx).status), playback(ctx).status);
    }

    private void randomActions(ClientGameTestContext ctx) {
        // a player pressing everything in any order, fast: nothing breaks, nothing piles up
        Random r = new Random(7);
        String[] vids = {"a_bars.mp4", "b_flash.mkv", "c_short.mp4", "d_portrait.mp4", "e_silent.webm", "f_song.mp3", "dropped_clip.mp4"};
        int worstFfmpeg = 0, worstThreads = 0;
        StringBuilder trail = new StringBuilder();
        for (int step = 0; step < 160; step++) {
            int k = r.nextInt(14);
            String what;
            switch (k) {
                case 0, 1 -> { what = "play"; send(ctx, "play", vids[r.nextInt(vids.length)], r.nextInt(8000)); }
                case 2 -> { what = "pause"; send(ctx, "pause", "", 0); }
                case 3 -> { what = "resume"; send(ctx, "resume", "", 0); }
                case 4 -> { what = "skip"; send(ctx, "skip", "", r.nextBoolean() ? 10_000 : -10_000); }
                case 5 -> { what = "seek"; send(ctx, "seek", "", r.nextInt(30_000)); }
                case 6 -> { what = "width"; send(ctx, "width", "", 4 + r.nextInt(80)); }
                case 7 -> { what = "volume"; send(ctx, "volume", "", r.nextInt(101)); }
                case 8 -> { what = "mode"; send(ctx, "mode", "", r.nextInt(3)); }
                case 9 -> { what = "stop"; send(ctx, "stop", "", 0); }
                case 10 -> {
                    what = "controls";
                    ctx.setScreen(() -> new ControlsScreen(screen()));
                    ctx.waitTicks(2);
                    String[] bs = {"⏮", "⏪ 10s", "⏸ Pause", "▶ Play", "10s ⏩", "⏭"};
                    Checks.click(ctx, bs[r.nextInt(bs.length)]);
                    ctx.runOnClient(mc -> mc.gui.setScreen(null));
                }
                case 11 -> { what = "move"; stand(ctx, r.nextInt(60) - 30, base + 2 + r.nextInt(10), 10 + r.nextInt(45), r.nextInt(360), 0); }
                case 12 -> {
                    what = "speaker";
                    BlockPos q = new BlockPos(r.nextInt(40) - 20, base + 1, 15 + r.nextInt(30));
                    if (r.nextBoolean()) placeSpeaker(q, r.nextInt(3));
                    else server(s -> s.overworld().setBlock(q, Blocks.AIR.defaultBlockState(), 3));
                }
                default -> {
                    what = "menu";
                    ctx.runOnClient(mc -> mc.gui.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true)));
                    ctx.waitTicks(1 + r.nextInt(19));
                    ctx.runOnClient(mc -> mc.gui.setScreen(null));
                }
            }
            trail.append(what).append(' ');
            ctx.waitTicks(1 + r.nextInt(24));
            int ff = ctx.computeOnClient(mc -> Ffmpeg.running());
            int th = Checks.threads("gallerytheater-video") + Checks.threads("gallerytheater-sound");
            worstFfmpeg = Math.max(worstFfmpeg, ff);
            worstThreads = Math.max(worstThreads, th);
        }
        ctx.waitTicks(40);
        int ffNow = ctx.computeOnClient(mc -> Ffmpeg.running());
        check("random_actions_nothing_piles_up", worstFfmpeg <= 6 && worstThreads <= 6 && ffNow <= 2,
            "most ffmpegs at once=" + worstFfmpeg + " most threads=" + worstThreads + " now=" + ffNow + " | " + trail);
        // and it still plays right afterwards
        send(ctx, "mode", "", 0);
        send(ctx, "width", "", 24);
        stand(ctx, 0, base + 6, 30, 0, 0);
        send(ctx, "play", "b_flash.mkv", 3000);
        ctx.waitTicks(60);
        Playback p = playback(ctx);
        check("random_actions_then_plays", p != null && "".equals(p.status) && Math.abs(p.shownTime - serverPos()) < 0.4, p == null ? "none" : p.status + " shows " + p.shownTime + " at " + serverPos());
    }

    private void range(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        stand(ctx, 0, base + 6, 600, 0, 0);
        ctx.waitTicks(40);
        check("far_away_stops", ctx.computeOnClient(mc -> TheaterClient.get(sc) == null && Ffmpeg.running() == 0), "ffmpeg=" + ctx.computeOnClient(mc -> Ffmpeg.running()));
        stand(ctx, 0, base + 6, 30, 0, 0);
        ctx.waitTicks(60);
        Playback p = playback(ctx);
        check("coming_back_plays_where_it_is", p != null && p.uploads > 0 && Math.abs(p.shownTime - serverPos()) < 0.4, p == null ? "none" : p.shownTime + " at " + serverPos());
    }

    private void saveReload(ClientGameTestContext ctx) {
        send(ctx, "width", "", 40);
        send(ctx, "volume", "", 66);
        send(ctx, "mode", "", 1);
        send(ctx, "play", "b_flash.mkv", 5000);
        ctx.waitTicks(20);
        String before = sp.getServer().computeOnServer(this::state);
        double posBefore = serverPos();
        var save = sp.getWorldSave();
        sp.close();
        sp = null;
        sp = save.open();
        ctx.waitTicks(60);
        String after = sp.getServer().computeOnServer(this::state);
        check("save_reload_keeps_everything", before.equals(after), "before=[" + before + "] after=[" + after + "]");
        double posAfter = serverPos();
        check("save_reload_movie_goes_on", posAfter >= posBefore && posAfter < posBefore + 6, String.format(Locale.ROOT, "%.1f -> %.1f", posBefore, posAfter));
        stand(ctx, 0, base + 6, 30, 0, 0);
        ctx.waitTicks(60);
        Playback p = playback(ctx);
        check("save_reload_plays", p != null && p.uploads > 0, "");
        shot(ctx, "theater_after_reload");
    }

    private String state(MinecraftServer s) {
        StringBuilder sb = new StringBuilder();
        TheaterScreenBlockEntity t = serverScreen(s);
        if (t != null) sb.append("screen ").append(t.video).append(" w").append(t.width).append(" v").append(t.volume).append(" m").append(t.mode).append(" playing=").append(t.playing).append("; ");
        List<String> frames = new ArrayList<>();
        for (PictureFrameBlockEntity f : Tracked.all(s.overworld(), PictureFrameBlockEntity.class))
            frames.add(f.getBlockPos().toShortString() + "=" + f.image + "/" + f.size + "/" + f.style + "/" + f.slideSec);
        frames.sort(String::compareTo);
        sb.append(frames.size()).append(" frames ").append(frames.hashCode()).append("; ");
        List<String> sps = new ArrayList<>();
        for (SpeakerBlockEntity sb2 : Tracked.all(s.overworld(), SpeakerBlockEntity.class))
            sps.add(sb2.getBlockPos().toShortString() + "->" + (sb2.linked ? sb2.screen.toShortString() : "-") + "/" + sb2.channel);
        sps.sort(String::compareTo);
        sb.append(sps.size()).append(" speakers ").append(sps.hashCode());
        return sb.toString();
    }
}
