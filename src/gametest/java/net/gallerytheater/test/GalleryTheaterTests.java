package net.gallerytheater.test;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.gallerytheater.GalleryTheater;
import net.gallerytheater.ModContent;
import net.gallerytheater.Tracked;
import net.gallerytheater.block.PictureFrameBlockEntity;
import net.gallerytheater.block.SpeakerBlock;
import net.gallerytheater.block.SpeakerBlockEntity;
import net.gallerytheater.block.TheaterScreenBlockEntity;
import net.gallerytheater.block.TvBlockEntity;
import net.gallerytheater.block.VideoScreenBlockEntity;
import net.gallerytheater.block.WallPanelBlock;
import net.gallerytheater.client.Config;
import net.gallerytheater.client.DropImport;
import net.gallerytheater.client.FolderPicker;
import net.gallerytheater.client.Folders;
import net.gallerytheater.client.GalleryTheaterClient;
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
import net.gallerytheater.net.Network;
import net.gallerytheater.net.TheaterPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

import static net.gallerytheater.test.Checks.check;
import static net.gallerytheater.test.Checks.note;
import static net.gallerytheater.test.Checks.shot;
import static net.gallerytheater.test.Checks.uiShot;

/**
 * The real game, with the mod: builds a gallery, a theater and a wall of TVs, drops files in, plays videos with
 * speakers, presses every control, and checks pictures (pixel colours), timing, sound (recorded by OpenAL's wave
 * writer), saving, and that nothing is left running. Verdicts are logged as "GT CHECK name detail PASS/FAIL".
 * GT_SECTIONS (comma separated) runs only those sections.
 */
@SuppressWarnings("UnstableApiUsage")
public class GalleryTheaterTests implements FabricClientGameTest {
    private Path media, gallery, videos, drop;
    private int pictures;
    private int base;
    private TestSingleplayerContext sp;
    private static final BlockPos SCREEN = new BlockPos(0, 0, 60);
    /** The TV wall: TVs at z = 150 facing north (you stand to their north, looking south). */
    private static final int TV_Z = 150;
    private final Set<BlockPos> speakerSpots = new HashSet<>();
    private boolean tvsBuilt;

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
            c.tvSoundRange = 16;
            c.maxTvs = 16;
            c.tvQuality = 0;
            c.gpuDecoding = false;
            c.pauseWithGame = true;
            c.glowingPictures = true;
            c.sortNewest = true;
            c.autoNext = true;
            c.thumbSize = 1;
            c.frameSize = 2;
            c.frameStyle = 0;
            c.frameSlide = 0;
            c.save();
        });
        startChecks(ctx);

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
            section(ctx, "slow_computer", this::slowComputer);
            section(ctx, "tvs", this::tvs);
            section(ctx, "tvs_light", this::tvsLight);
            section(ctx, "tv_controls", this::tvControls);
            section(ctx, "ui_pictures", this::uiPictures);
            section(ctx, "no_ffmpeg", this::noFfmpeg);
            section(ctx, "random_actions", this::randomActions);
            section(ctx, "range", this::range);
            section(ctx, "save_reload", this::saveReload);
            section(ctx, "folder_window", this::folderWindow);
            section(ctx, "debug_keys", this::debugKeys);
            section(ctx, "recipes", this::recipes);
        } finally {
            if (sp != null) sp.close();
        }
        ctx.waitTicks(40);
        int left = ctx.computeOnClient(mc -> Ffmpeg.running());
        check("quit_stops_everything", left == 0 && Checks.threads("gallerytheater-video") == 0 && Checks.threads("gallerytheater-sound") == 0,
            "ffmpeg=" + left + " video threads=" + Checks.threads("gallerytheater-video") + " sound threads=" + Checks.threads("gallerytheater-sound"));
        logIsClean(ctx);
        note("SUMMARY passed={} failed={} {}", Checks.passed, Checks.failed, Checks.FAILED);
    }

    private void section(ClientGameTestContext ctx, String name, Consumer<ClientGameTestContext> body) {
        String only = System.getenv("GT_SECTIONS");
        if (only != null && !only.isBlank() && !List.of(only.replace(" ", "").split(",")).contains(name)) return;
        note("---- {}", name);
        try {
            body.accept(ctx);
        } catch (Throwable t) {
            check(name + "_ran", false, t.toString());
            GalleryTheater.LOGGER.error("GT section " + name + " threw", t);
            ctx.runOnClient(mc -> mc.gui.setScreen(null));
        }
    }

    /** Before any world: the video player is found, the test runs the way players' games do, and the keys are free. */
    private void startChecks(ClientGameTestContext ctx) {
        check("ffmpeg_found", ctx.computeOnClient(mc -> Ffmpeg.find() != null), ctx.computeOnClient(mc -> String.valueOf(Ffmpeg.find())));
        // the drawing backend players' PCs use (OpenGL; without the test machine's stand-in the game falls back to Vulkan)
        String want = System.getenv("GT_BACKEND");
        if (want != null && !want.isBlank()) {
            String got = "unknown";
            try {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("Using graphics backend (\\w+)")
                    .matcher(Files.readString(ctx.computeOnClient(mc -> mc.gameDirectory.toPath().resolve("logs").resolve("latest.log"))));
                if (m.find()) got = m.group(1);
            } catch (Exception e) {
                got = "log unreadable: " + e.getMessage();
            }
            check("backend", got.equalsIgnoreCase(want), "asked=" + want + " got=" + got);
        }
        String mods = System.getenv("GT_MODS");
        if (mods != null && !mods.isBlank()) {
            boolean sodium = FabricLoader.getInstance().isModLoaded("sodium"), iris = FabricLoader.getInstance().isModLoaded("iris");
            check("extra_mods_loaded", sodium && (iris || !mods.contains("iris")), "asked=" + mods + " sodium=" + sodium + " iris=" + iris);
        }
        // the mod's keys: nothing else in the game uses them by default, nor the mods it's usually played with
        String clash = ctx.computeOnClient(mc -> {
            StringBuilder sb = new StringBuilder();
            Set<String> taken = Set.of("key.keyboard.g", "key.keyboard.h", "key.keyboard.j", "key.keyboard.k", "key.keyboard.m", "key.keyboard.b", "key.keyboard.n",
                "key.keyboard.r", "key.keyboard.o", "key.keyboard.i");
            for (KeyMapping mine : List.of(GalleryTheaterClient.GALLERY, GalleryTheaterClient.THEATER)) {
                if (taken.contains(mine.getDefaultKey().getName())) sb.append(mine.getName()).append(" uses a key another mod has; ");
                for (KeyMapping other : mc.options.keyMappings) {
                    if (other == mine || other.getCategory().equals(KeyMapping.Category.DEBUG)) continue; // (F3 + a letter: see debug_keys)
                    if (other.getDefaultKey().equals(mine.getDefaultKey())) sb.append(mine.getName()).append(" = ").append(other.getName()).append("; ");
                }
            }
            return sb.toString();
        });
        // (for the record: the keys the other mods in this run take)
        if (mods != null && !mods.isBlank()) {
            String others = ctx.computeOnClient(mc -> {
                StringBuilder sb = new StringBuilder();
                for (KeyMapping k : mc.options.keyMappings) if (!k.getName().startsWith("key.")) sb.append(k.getName()).append('=').append(k.getDefaultKey().getName()).append(' ');
                return sb.toString();
            });
            note("other mods' keys: {}", others);
        }
        check("keys_free", clash.isEmpty(), clash.isEmpty() ? ctx.computeOnClient(mc -> GalleryTheaterClient.GALLERY.getDefaultKey().getName() + " " + GalleryTheaterClient.THEATER.getDefaultKey().getName()) : clash);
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

    /**
     * A picture of the world with nothing of yours in the way (no hand, no hotbar, no crosshair): what pixel checks need.
     * (Taken as a spectator, then back to creative.)
     */
    private BufferedImage cleanShot(ClientGameTestContext ctx, String name) {
        server(s -> player(s).setGameMode(GameType.SPECTATOR));
        ctx.waitTicks(5);
        BufferedImage img = shot(ctx, name);
        server(s -> {
            ServerPlayer p = player(s);
            p.setGameMode(GameType.CREATIVE);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
        });
        ctx.waitTicks(3);
        return img;
    }

    /**
     * How long 100 ticks of the game take (5 s when it keeps up): the fastest of three goes, so a moment when the test
     * machine itself stalls (it does, now and then, with nothing of the mod in sight) doesn't count against the mod,
     * while anything the mod makes slow shows in all three.
     */
    private double fastest100Ticks(ClientGameTestContext ctx) {
        double best = Double.MAX_VALUE;
        for (int go = 0; go < 3; go++) {
            long t = System.nanoTime();
            ctx.waitTicks(100);
            best = Math.min(best, (System.nanoTime() - t) / 1e9);
        }
        return best;
    }

    /** Puts an item in your hand (null: nothing). */
    private void hold(ClientGameTestContext ctx, Item item) {
        server(s -> player(s).setItemInHand(InteractionHand.MAIN_HAND, item == null ? ItemStack.EMPTY : new ItemStack(item)));
        ctx.waitTicks(4);
    }

    /** Looks at a block and right-clicks, like a player. */
    private void use(ClientGameTestContext ctx, BlockPos at) {
        ctx.getInput().lookAt(at);
        ctx.waitTicks(4);
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(6);
    }

    /** Closes whatever screen is open. */
    private void closeScreen(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(2);
    }

    private void setup(ClientGameTestContext ctx) {
        base = sp.getServer().computeOnServer(s -> player(s).blockPosition().getY());
        server(s -> {
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(), "gamemode creative @a");
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(), "time set 6000");
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(), "gamerule advance_time false");
            ServerLevel l = s.overworld();
            // the gallery wall (z = 10) and the many-frames wall (z = -40)
            fill(l, -40, base, 10, 40, base + 24, 10, Blocks.SMOOTH_STONE.defaultBlockState());
            fill(l, -40, base, -40, 40, base + 24, -40, Blocks.SMOOTH_STONE.defaultBlockState());
            // the theater: a black wall at z = 61, the screen at its foot
            fill(l, -50, base, 61, 50, base + 40, 61, Blocks.COAL_BLOCK.defaultBlockState());
            // the TV wall at z = 151
            fill(l, -16, base, TV_Z + 1, 16, base + 14, TV_Z + 1, Blocks.SMOOTH_STONE.defaultBlockState());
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
        check("gallery_first_screen_loads", st[1] == 0 && st[2] == 0 && st[0] > 5, "ready=" + st[0] + " loading=" + st[1] + " failed=" + st[2] + " in " + (System.currentTimeMillis() - t0) + " ms");
        BufferedImage img = uiShot(ctx, "gallery_top");
        if (img != null) check("gallery_picture_not_empty", Checks.variety(img, 0, 60, img.getWidth(), img.getHeight() - 60) > 40, "colours=" + Checks.variety(img, 0, 60, img.getWidth(), img.getHeight() - 60));
        // scroll through all of it (lots of photos): every one shows, none fails
        int max = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).maxScrollForTest());
        int stuck = 0;
        for (int row = 0; row <= max; row += 2) {
            int r = row;
            ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollForTest(r));
            int waited = Checks.until(ctx, mc -> mc.gui.screen() instanceof GalleryScreen g && g.visibleStatesForTest()[1] == 0, 600);
            if (waited >= 600) stuck++;
        }
        ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollForTest(max));
        ctx.waitTicks(20);
        uiShot(ctx, "gallery_scrolled_to_end");
        int failedPics = ctx.computeOnClient(mc -> Images.failed);
        check("gallery_every_picture_loads", failedPics == 0 && stuck == 0 && Images.made >= pictures - 10,
            "made=" + Images.made + " fromCache=" + Images.cacheHits + " failed=" + failedPics + " stuckScreens=" + stuck + " rows=" + max);
        // the mouse wheel scrolls
        ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollForTest(0));
        ctx.getInput().setCursorPos(640, 360);
        ctx.getInput().scroll(-3);
        ctx.waitTicks(3);
        int afterWheel = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollRowForTest());
        check("gallery_mouse_wheel", afterWheel > 0, "row " + afterWheel);
        // dragging the scroll bar with the mouse goes to the end, and back
        ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollForTest(0));
        int[] bar = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollBarForTest());
        Checks.drag(ctx, bar[0], bar[1] + 3, bar[0], bar[2] - 1);
        int atEnd = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollRowForTest());
        Checks.drag(ctx, bar[0], bar[2] - 3, bar[0], bar[1]);
        int atStart = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).scrollRowForTest());
        check("gallery_scroll_bar_drags", atEnd == max && atStart == 0, "to row " + atEnd + " of " + max + ", back to " + atStart);
        // "View": small pictures show the most at once, large ones the fewest; every size loads
        int medium = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).perScreenForTest());
        Checks.click(ctx, "View: Medium");
        ctx.waitTicks(3);
        int large = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).perScreenForTest());
        Checks.until(ctx, mc -> mc.gui.screen() instanceof GalleryScreen g && g.visibleStatesForTest()[1] == 0, 400);
        uiShot(ctx, "gallery_view_large");
        Checks.click(ctx, "View: Large");
        ctx.waitTicks(3);
        int small = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).perScreenForTest());
        Checks.until(ctx, mc -> mc.gui.screen() instanceof GalleryScreen g && g.visibleStatesForTest()[1] == 0, 400);
        int[] smallStates = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).visibleStatesForTest());
        uiShot(ctx, "gallery_view_small");
        check("gallery_view_sizes", ctx.computeOnClient(mc -> Checks.buttons(mc).contains("View: Small") && Config.get().thumbSize == 0) && small >= 28 && medium >= 15 && medium < small && large >= 6 && large < medium
            && smallStates[0] == Math.min(small, pictures) && smallStates[2] == 0, "pictures on a screen: small " + small + ", medium " + medium + ", large " + large + "; small view ready=" + smallStates[0] + " failed=" + smallStates[2]);
        check("gallery_view_layout", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        Checks.click(ctx, "View: Small");
        ctx.waitTicks(3);
        check("gallery_view_back_to_medium", ctx.computeOnClient(mc -> Config.get().thumbSize) == 1, "");
        // typing searches
        ctx.getInput().typeChars("Trip");
        ctx.waitTicks(5);
        int shown = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).shownForTest());
        check("gallery_search", shown == 5, shown + " shown for \"Trip\"");
        ctx.waitTicks(20);
        // a click on a picture, with the real mouse, chooses it (for the next frame you place)
        int[] cell = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).cellForTest(1));
        if (cell != null) Checks.clickAt(ctx, cell[0], cell[1]);
        ctx.waitTicks(5);
        String chosen = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).selectedForTest());
        check("gallery_click_chooses", cell != null && chosen.startsWith("Trip/day"), "clicked the second picture: chose \"" + chosen + "\"");
        uiShot(ctx, "gallery_search_trip");
        // close, open again: thumbnails now come from the disk cache (fast)
        ctx.runOnClient(mc -> {
            mc.gui.setScreen(null);
            Images.clear();
        });
        int hitsBefore = Images.cacheHits;
        long t1 = System.currentTimeMillis();
        ctx.setScreen(() -> new GalleryScreen(null));
        Checks.until(ctx, mc -> mc.gui.screen() instanceof GalleryScreen g && Images.listed(Folders.gallery()) && g.visibleStatesForTest()[1] == 0 && g.visibleStatesForTest()[0] > 0, 600);
        check("gallery_cache_reopens_fast", Images.cacheHits - hitsBefore > 5 && System.currentTimeMillis() - t1 < 8000, (Images.cacheHits - hitsBefore) + " from cache in " + (System.currentTimeMillis() - t1) + " ms");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
    }

    /** Files dropped on the game window, the way the game is told about them. */
    private static void dropOnWindow(Minecraft mc, List<Path> paths) {
        List<String> names = new ArrayList<>();
        for (Path p : paths) names.add(p.toAbsolutePath().toString());
        mc.mouseHandler.onDrop(mc.getWindow().handle(), names);
    }

    /** A screen of some other part of the game: it must keep getting its own drops. */
    private static final class OtherScreen extends Screen {
        static int drops;

        OtherScreen() {
            super(Component.literal("Some other screen"));
        }

        @Override
        public void onFilesDrop(List<Path> paths) {
            drops += paths.size();
        }
    }

    private void dragAndDrop(ClientGameTestContext ctx) {
        // with the gallery open
        ctx.setScreen(() -> new GalleryScreen(null));
        ctx.waitTicks(5);
        Checks.until(ctx, mc -> Images.listed(Folders.gallery()), 200);
        int before = ctx.computeOnClient(mc -> Images.listing(Folders.gallery()).size());
        List<Path> files = List.of(drop.resolve("dropped_one.jpg"), drop.resolve("dropped two.png"), drop.resolve("notes.txt"), drop.resolve("dropped_clip.mp4"), drop.resolve("Album"));
        DropImport.last = null;
        ctx.runOnClient(mc -> dropOnWindow(mc, files));
        Checks.until(ctx, mc -> DropImport.last != null && !DropImport.busy, 400);
        var r = DropImport.last;
        check("drop_copies", r != null && r.pictures() == 3 && r.videos() == 1 && r.skipped() == 1 && r.failed() == 0, r);
        check("drop_files_in_place", Files.exists(gallery.resolve("dropped_one.jpg")) && Files.exists(gallery.resolve("dropped two.png"))
            && Files.exists(gallery.resolve("Album/inside.jpg")) && Files.exists(videos.resolve("dropped_clip.mp4")), "");
        Checks.until(ctx, mc -> Images.listing(Folders.gallery()).size() == before + 3, 300);
        int now = ctx.computeOnClient(mc -> Images.listing(Folders.gallery()).size());
        check("drop_shows_in_gallery", now == before + 3, now + " (was " + before + ")");
        ctx.waitTicks(20);
        uiShot(ctx, "gallery_after_drop");
        // the same again: copies get " (2)"
        DropImport.last = null;
        ctx.runOnClient(mc -> dropOnWindow(mc, List.of(drop.resolve("dropped_one.jpg"))));
        Checks.until(ctx, mc -> DropImport.last != null && !DropImport.busy, 200);
        check("drop_twice_keeps_both", Files.exists(gallery.resolve("dropped_one (2).jpg")), "");
        // on the pause menu (where the game lands when you switch to your files): taken too
        ctx.runOnClient(mc -> mc.gui.setScreen(new PauseScreen(true)));
        ctx.waitTicks(3);
        DropImport.last = null;
        ctx.runOnClient(mc -> dropOnWindow(mc, List.of(drop.resolve("dropped two.png"))));
        Checks.until(ctx, mc -> DropImport.last != null && !DropImport.busy, 200);
        check("drop_on_pause_menu", Files.exists(gallery.resolve("dropped two (2).png")), String.valueOf(DropImport.last));
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // while just playing (no screen)
        DropImport.last = null;
        ctx.runOnClient(mc -> dropOnWindow(mc, List.of(drop.resolve("dropped two.png"))));
        Checks.until(ctx, mc -> DropImport.last != null && !DropImport.busy, 200);
        check("drop_while_playing", Files.exists(gallery.resolve("dropped two (3).png")), String.valueOf(DropImport.last));
        // any other screen of the game keeps its own drops
        OtherScreen.drops = 0;
        DropImport.last = null;
        ctx.setScreen(OtherScreen::new);
        ctx.waitTicks(3);
        ctx.runOnClient(mc -> dropOnWindow(mc, List.of(drop.resolve("dropped two.png"))));
        ctx.waitTicks(20);
        check("drop_left_to_other_screens", OtherScreen.drops == 1 && DropImport.last == null && !Files.exists(gallery.resolve("dropped two (4).png")), "other screen got " + OtherScreen.drops);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.runOnClient(mc -> Images.relist(Folders.gallery()));
        ctx.waitTicks(20);
        pictures = ctx.computeOnClient(mc -> Images.listing(Folders.gallery()).size());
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

    private String frameState(BlockPos p) {
        return sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(p) instanceof PictureFrameBlockEntity f
            ? f.image + " size=" + f.size + " style=" + f.style + " aspect=" + String.format(Locale.ROOT, "%.3f", f.aspect) : "no frame");
    }

    private float frameAspect(BlockPos p) {
        return sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(p) instanceof PictureFrameBlockEntity f ? f.aspect : -1f);
    }

    /** Opens the gallery with its key, finds a picture by typing, and clicks it with the mouse (the n-th of what's found). */
    private boolean pickInGallery(ClientGameTestContext ctx, String search, int n) {
        ctx.getInput().pressKey(GalleryTheaterClient.GALLERY);
        ctx.waitTicks(5);
        if (!ctx.computeOnClient(mc -> mc.gui.screen() instanceof GalleryScreen)) return false;
        ctx.getInput().typeChars(search);
        Checks.until(ctx, mc -> Images.listed(Folders.gallery()) && mc.gui.screen() instanceof GalleryScreen g && g.cellForTest(n) != null, 200);
        ctx.waitTicks(3);
        int[] cell = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).cellForTest(n));
        if (cell == null) return false;
        Checks.clickAt(ctx, cell[0], cell[1]);
        ctx.waitTicks(4);
        return true;
    }

    /** Stands in front of a spot of the gallery wall and right-clicks the wall there (with whatever is in your hand). */
    private void useOnGalleryWall(ClientGameTestContext ctx, int x, int y) {
        stand(ctx, x + 0.5, y - 1, 6.5, 0, 0);
        use(ctx, new BlockPos(x, y, 10));
    }

    private void frames(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Config.get().sortNewest = false; // (by name: day1, day2, ...)
            Config.get().autoNext = true;
        });
        // ---- hanging pictures the way a player does: pick one in the gallery (its key), then place frames on a wall
        boolean picked = pickInGallery(ctx, "Trip", 0);
        String sel = picked ? ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).selectedForTest()) : "";
        uiShot(ctx, "gallery_picked_for_next_frame");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(5);
        check("gallery_pick_then_escape", picked && sel.equals("Trip/day1.jpg") && ctx.computeOnClient(mc -> mc.gui.screen() == null), "picked \"" + sel + "\"");
        String choice = sp.getServer().computeOnServer(s -> {
            Network.Choice c = Network.CHOICES.get(player(s).getUUID());
            return c == null ? "none" : c.image() + " then " + c.next();
        });
        check("pick_remembers_the_pictures_after_it", choice.equals("Trip/day1.jpg then [Trip/day2.jpg, Trip/day3.jpg, Trip/day4.jpg, Trip/day5.jpg]"), choice);
        hold(ctx, ModContent.PICTURE_FRAME_ITEM);
        // three frames in a row: the picked picture, then the ones after it
        BlockPos[] row = {new BlockPos(-36, base + 2, 9), new BlockPos(-33, base + 2, 9), new BlockPos(-30, base + 2, 9)};
        for (BlockPos f : row) useOnGalleryWall(ctx, f.getX(), f.getY());
        ctx.waitTicks(10);
        String hung = frameState(row[0]) + " | " + frameState(row[1]) + " | " + frameState(row[2]);
        check("placed_frames_take_the_pick_and_the_next_ones", frameState(row[0]).startsWith("Trip/day1.jpg size=2 ") && frameState(row[1]).startsWith("Trip/day2.jpg size=2 ")
            && frameState(row[2]).startsWith("Trip/day3.jpg size=2 "), hung);
        boolean facing = sp.getServer().computeOnServer(s -> s.overworld().getBlockState(row[0]).getValue(WallPanelBlock.FACING) == Direction.NORTH);
        check("placed_frame_faces_you", facing, "");
        // each frame learns its picture's shape (the first from the gallery, the others when their picture has been read)
        stand(ctx, -32.5, base + 2, 0, 0, 0);
        int learned = Checks.until(ctx, mc -> {
            for (BlockPos f : row) if (!(mc.level.getBlockEntity(f) instanceof PictureFrameBlockEntity fe) || Math.abs(fe.aspect - 16 / 9f) > 0.02f) return false;
            return true;
        }, 300);
        check("frames_learn_their_pictures_shape", learned < 300 && Math.abs(frameAspect(row[1]) - 16 / 9f) < 0.02f && Math.abs(frameAspect(row[2]) - 16 / 9f) < 0.02f,
            "after " + learned + " ticks: " + frameState(row[0]) + " | " + frameState(row[1]) + " | " + frameState(row[2]));
        ctx.waitTicks(20);
        cleanShot(ctx, "frames_hung_in_a_row");
        // "Auto-next" off: every frame shows the picture you clicked
        boolean picked2 = pickInGallery(ctx, "Trip", 3);
        Checks.click(ctx, "Auto-next: On");
        ctx.waitTicks(4);
        boolean off = ctx.computeOnClient(mc -> Checks.buttons(mc).contains("Auto-next: Off") && !Config.get().autoNext);
        check("gallery_layout_choosing", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        Checks.click(ctx, "Done");
        ctx.waitTicks(5);
        BlockPos[] same = {new BlockPos(-27, base + 2, 9), new BlockPos(-24, base + 2, 9)};
        for (BlockPos f : same) useOnGalleryWall(ctx, f.getX(), f.getY());
        ctx.waitTicks(10);
        check("auto_next_off_repeats_the_pick", picked2 && off && frameState(same[0]).startsWith("Trip/day4.jpg ") && frameState(same[1]).startsWith("Trip/day4.jpg "),
            frameState(same[0]) + " | " + frameState(same[1]));
        ctx.runOnClient(mc -> {
            Config.get().autoNext = true;
            Config.get().save();
        });
        // ---- a right-click on a frame (still holding frames) opens the gallery for that frame, and doesn't place another
        stand(ctx, -35.5, base + 1, 6.5, 0, 0);
        use(ctx, row[0]);
        boolean forFrame = ctx.computeOnClient(mc -> mc.gui.screen() instanceof GalleryScreen g && row[0].equals(g.frameForTest()));
        check("right_click_frame_opens_its_gallery", forFrame && sp.getServer().computeOnServer(s -> s.overworld().getBlockState(row[0].north()).isAir()), ctx.computeOnClient(Checks::buttons));
        if (!forFrame) ctx.setScreen(() -> new GalleryScreen(row[0]));
        ctx.waitTicks(5);
        // a click on a picture whose thumbnail hasn't been read yet still works: the frame gets the picture at once, and
        // its shape as soon as the picture has been read
        ctx.runOnClient(mc -> {
            Images.holdForTest = true;
            Images.clear();
        });
        ctx.getInput().typeChars("red.png");
        Checks.until(ctx, mc -> mc.gui.screen() instanceof GalleryScreen g && g.shownForTest() == 1 && g.cellForTest(0) != null, 200);
        ctx.waitTicks(3);
        int[] cell = ctx.computeOnClient(mc -> ((GalleryScreen) mc.gui.screen()).cellForTest(0));
        Checks.clickAt(ctx, cell[0], cell[1]);
        ctx.waitTicks(10);
        String early = frameState(row[0]);
        ctx.runOnClient(mc -> Images.holdForTest = false);
        int shaped = Checks.until(ctx, mc -> mc.level.getBlockEntity(row[0]) instanceof PictureFrameBlockEntity fe && Math.abs(fe.aspect - 16 / 9f) < 0.02f, 300);
        check("frame_set_from_gallery", early.startsWith("Specials/red.png ") && early.endsWith("aspect=0.000") && shaped < 300, "at once: " + early + "; then: " + frameState(row[0]));
        // "Empty frame" takes the picture out
        Checks.click(ctx, "Empty frame");
        ctx.waitTicks(8);
        check("empty_frame_button", frameState(row[0]).startsWith(" size="), frameState(row[0]));
        closeScreen(ctx);
        hold(ctx, null);

        // ---- four pictures of known colours (set directly), to check what's drawn
        BlockPos red = placeFrame(-14, base + 2, 9, Direction.NORTH);
        BlockPos green = placeFrame(-7, base + 1, 9, Direction.NORTH);
        BlockPos phone = placeFrame(1, base + 1, 9, Direction.NORTH);
        BlockPos blue = placeFrame(13, base + 1, 9, Direction.NORTH);
        ctx.waitTicks(5);
        setFrame(red, "Specials/red.png", 4, 0, 0, 16 / 9f);
        setFrame(green, "Specials/green.jpg", 3, 1, 0, 9 / 16f);
        setFrame(phone, "Specials/phone.jpg", 5, 2, 0, 2 / 3f);
        setFrame(blue, "Specials/blue.webp", 9, 3, 0, 1f);
        stand(ctx, 0, base + 4, -14, 0, 0);
        Checks.until(ctx, mc -> {
            for (String n : List.of("Specials/red.png", "Specials/green.jpg", "Specials/phone.jpg", "Specials/blue.webp")) {
                if (Images.anyReady(n) == null) return false;
            }
            return true;
        }, 600);
        ctx.waitTicks(20);
        BufferedImage img = cleanShot(ctx, "frames_wall");
        if (img == null) return;
        // the middle of each picture is its own colour (they glow: no shading); the phone photo is upright (yellow on top)
        check("frame_red", isColour(ctx, img, frameMid(red, 4, 16 / 9f, 0.5f), 255, 0, 0), "");
        check("frame_green_portrait", isColour(ctx, img, frameMid(green, 3, 9 / 16f, 0.5f), 0, 200, 0), "");
        check("frame_webp_blue", isColour(ctx, img, frameMid(blue, 9, 1, 0.5f), 0, 0, 255), "");
        check("frame_phone_photo_upright", isColour(ctx, img, frameMid(phone, 5, 2 / 3f, 0.8f), 255, 255, 0) && isColour(ctx, img, frameMid(phone, 5, 2 / 3f, 0.2f), 255, 0, 255), "");
        Images.Pic ph = ctx.computeOnClient(mc -> Images.anyReady("Specials/phone.jpg"));
        check("frame_phone_texture_portrait", ph != null && ph.width < ph.height, ph == null ? "none" : ph.width + "x" + ph.height);
        // nothing of the frame's own block shows through or round the picture: just under the picture is the frame's
        // border (white for the blue one), and just under that the wall
        int[] under = Checks.project(ctx, frameMid(blue, 9, 1, -0.012f), img), wall = Checks.project(ctx, frameMid(blue, 9, 1, -0.06f), img);
        int[] uc = under == null ? new int[]{-1, -1, -1} : Checks.rgb(img, under, 1), wc = wall == null ? new int[]{-1, -1, -1} : Checks.rgb(img, wall, 1);
        check("frame_border_is_whole", uc[0] > 150 && Math.abs(uc[0] - uc[1]) < 25 && Math.abs(uc[1] - uc[2]) < 25 && Math.abs(wc[0] - wc[1]) < 25 && wc[0] < uc[0],
            "under the picture's middle: " + Checks.hex(uc) + " (the white border), below it: " + Checks.hex(wc) + " (the wall)");
        // "Pictures glow" off: lit like the room (in daylight still clearly the picture)
        ctx.runOnClient(mc -> Config.get().glowingPictures = false);
        ctx.waitTicks(10);
        BufferedImage dim = cleanShot(ctx, "frames_wall_not_glowing");
        ctx.runOnClient(mc -> Config.get().glowingPictures = true);
        if (dim != null) {
            int[] px = Checks.project(ctx, frameMid(red, 4, 16 / 9f, 0.5f), dim);
            int[] c = px == null ? new int[]{-1, -1, -1} : Checks.rgb(dim, px, 2);
            check("frame_not_glowing_is_lit_by_the_room", c[0] > 110 && c[0] < 250 && c[1] < 60 && c[2] < 60, Checks.hex(c));
        }
        // a right-click on the big blue picture (the wall behind it, well away from its own block) opens that frame's
        // gallery: with frames in your hand too, and without hanging one on top of it
        hold(ctx, ModContent.PICTURE_FRAME_ITEM);
        useOnGalleryWall(ctx, 16, base + 5);
        boolean opened = ctx.computeOnClient(mc -> mc.gui.screen() instanceof GalleryScreen g && blue.equals(g.frameForTest()));
        check("click_big_picture_opens_its_frame", opened && sp.getServer().computeOnServer(s -> s.overworld().getBlockState(new BlockPos(16, base + 5, 9)).isAir()), ctx.computeOnClient(Checks::buttons));
        ctx.waitTicks(10);
        uiShot(ctx, "frame_gallery_for_a_frame");
        closeScreen(ctx);
        hold(ctx, null);
        // the frame styles, and an empty frame
        for (int i = 0; i < 5; i++) {
            BlockPos p = placeFrame(-20 + i * 5, base + 12, 9, Direction.NORTH);
            setFrame(p, "Trip/day" + (i + 1) + ".jpg", 3, i, 0, 16 / 9f);
        }
        placeFrame(8, base + 12, 9, Direction.NORTH);
        stand(ctx, -6, base + 12, -3, 0, 0);
        ctx.waitTicks(60);
        cleanShot(ctx, "frame_styles");
        // a slideshow goes through its album
        BlockPos slide = placeFrame(20, base + 12, 9, Direction.NORTH);
        setFrame(slide, "Trip/day1.jpg", 3, 0, 5, 16 / 9f);
        stand(ctx, 18, base + 14, -2, 0, 0);
        ctx.waitTicks(20);
        String first = FrameRenderer.SHOWING.get(slide);
        ctx.waitTicks(20 * 6);
        String second = FrameRenderer.SHOWING.get(slide);
        check("slideshow_moves_on", first != null && second != null && !first.equals(second) && second.startsWith("Trip/"), first + " -> " + second);
        ctx.runOnClient(mc -> Config.get().sortNewest = true);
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
        boolean ok = Math.abs(c[0] - r) < 40 && Math.abs(c[1] - g) < 40 && Math.abs(c[2] - b) < 40;
        note("colour at {} (pixel {},{}): {} want #{}", at, px[0], px[1], Checks.hex(c), String.format("%02X%02X%02X", r, g, b));
        return ok;
    }

    private void manyFrames(ClientGameTestContext ctx) {
        // 240 frames on the north wall (z = -40, facing south), each its own picture
        Checks.until(ctx, mc -> Images.listed(Folders.gallery()) && Images.listing(Folders.gallery()).size() > 100, 300);
        List<String> names = ctx.computeOnClient(mc -> {
            List<String> l = new ArrayList<>();
            for (var e : Images.listing(Folders.gallery())) if (e.name().startsWith("Bulk/")) l.add(e.name());
            return l;
        });
        int n = Math.min(240, names.size());
        // (how fast the game runs here with the bare wall in view: the test machine draws slowly whatever it draws)
        stand(ctx, 0, base + 9, -6, 180, 0);
        ctx.waitTicks(40);
        double bareSecs = fastest100Ticks(ctx);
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
        BufferedImage img = cleanShot(ctx, "frames_many");
        long ready = ctx.computeOnClient(mc -> FrameRenderer.SHOWING.keySet().stream().filter(p -> p.getZ() == -39).count());
        check("many_frames_all_show", n >= 200 && ready >= n && waited < 1200, ready + " of " + n + " in " + String.format(Locale.ROOT, "%.1f", secs) + " s");
        // the game keeps running smoothly: 100 ticks take about 5 seconds
        double tickSecs = fastest100Ticks(ctx);
        long bytes = ctx.computeOnClient(mc -> Images.frameBytes());
        check("many_frames_smooth", tickSecs < Math.max(5.6, bareSecs * 1.25 + 0.3), String.format(Locale.ROOT, "100 ticks in %.2f s with %d framed pictures in view (%.2f s with the bare wall); pictures use %d MB",
            tickSecs, n, bareSecs, bytes >> 20));
        if (img != null) check("many_frames_picture", Checks.variety(img, 0, 0, img.getWidth(), img.getHeight()) > 60, "colours=" + Checks.variety(img, 0, 0, img.getWidth(), img.getHeight()));
    }

    // ---------------------------------------------------------------- the theater

    private BlockPos screen() {
        return SCREEN.offset(0, base, 0);
    }

    /** The theater screen is there (placed the first time it's needed) and you're in front of it. */
    private void ensureTheater(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        boolean there = sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(sc) instanceof TheaterScreenBlockEntity);
        if (!there) server(s -> s.overworld().setBlock(sc, ModContent.THEATER_SCREEN.defaultBlockState().setValue(WallPanelBlock.FACING, Direction.NORTH), 3));
        stand(ctx, 0, base + 6, 30, 0, 0);
        ctx.waitTicks(there ? 5 : 20);
    }

    private TheaterScreenBlockEntity serverScreen(MinecraftServer s) {
        return s.overworld().getBlockEntity(screen()) instanceof TheaterScreenBlockEntity t ? t : null;
    }

    private void send(ClientGameTestContext ctx, BlockPos pos, String action, String text, long value) {
        ctx.runOnClient(mc -> ClientPlayNetworking.send(new TheaterPayload(pos, action, text, value)));
        ctx.waitTicks(3);
    }

    private void send(ClientGameTestContext ctx, String action, String text, long value) {
        send(ctx, screen(), action, text, value);
    }

    private double serverPos() {
        return sp.getServer().computeOnServer(s -> serverScreen(s).positionNow() / 1000.0);
    }

    private String serverVideo() {
        return sp.getServer().computeOnServer(s -> serverScreen(s).video);
    }

    private boolean serverPlaying() {
        return sp.getServer().computeOnServer(s -> serverScreen(s).playing);
    }

    private Playback playback(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> TheaterClient.get(screen()));
    }

    private void theater(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        ensureTheater(ctx);
        check("screen_tracked", ctx.computeOnClient(mc -> TheaterClient.get(sc) != null), "");
        cleanShot(ctx, "theater_idle");
        // a right-click on the screen (anywhere on its picture) opens its controls: with something in your hand too
        hold(ctx, ModContent.PICTURE_FRAME_ITEM);
        stand(ctx, 5.5, base + 2, 57.5, 0, 0);
        use(ctx, new BlockPos(5, base + 3, 61));
        check("right_click_screen_opens_controls", ctx.computeOnClient(mc -> mc.gui.screen() instanceof ControlsScreen && Checks.buttons(mc).contains("Link speakers"))
            && sp.getServer().computeOnServer(s -> s.overworld().getBlockState(new BlockPos(5, base + 3, 60)).isAir()), ctx.computeOnClient(Checks::buttons));
        closeScreen(ctx);
        // the Remote: a right-click anywhere (here: at the sky)
        hold(ctx, ModContent.REMOTE);
        ctx.getInput().lookAt(0f, -70f);
        ctx.waitTicks(4);
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(6);
        check("remote_opens_controls", ctx.computeOnClient(mc -> mc.gui.screen() instanceof ControlsScreen), ctx.computeOnClient(Checks::buttons));
        closeScreen(ctx);
        hold(ctx, null);
        stand(ctx, 0, base + 6, 30, 0, 0);
        // its key opens the nearest screen's controls
        ctx.getInput().pressKey(GalleryTheaterClient.THEATER);
        ctx.waitTicks(5);
        check("theater_key_opens_controls", ctx.computeOnClient(mc -> mc.gui.screen() instanceof ControlsScreen), ctx.computeOnClient(Checks::buttons));
        if (!ctx.computeOnClient(mc -> mc.gui.screen() instanceof ControlsScreen)) ctx.setScreen(() -> new ControlsScreen(sc));
        // pressing ▶ with nothing playing starts the first video
        Checks.click(ctx, "▶ Play");
        Checks.until(ctx, mc -> TheaterClient.get(sc) != null && TheaterClient.get(sc).uploads > 10, 200);
        check("play_button_starts_first_video", "a_bars.mp4".equals(serverVideo()), serverVideo());
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // pictures come at the video's rate
        Playback p = playback(ctx);
        int u0 = p.uploads;
        ctx.waitTicks(40);
        int u1 = p.uploads;
        check("video_pictures_flow", u1 - u0 >= 40 && u1 - u0 <= 64, (u1 - u0) + " pictures in 2 s (30 fps video)");
        check("theater_picture_size", p.textureWidth() == 1280 && p.textureHeight() == 720, p.textureWidth() + "x" + p.textureHeight());
        BufferedImage img = cleanShot(ctx, "theater_playing");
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
        check("pause_stops", !serverPlaying() && Math.abs(pp1 - pp0) < 0.01 && p.uploads - pu0 <= 1, "pos " + pp0 + " -> " + pp1 + ", pictures +" + (p.uploads - pu0));
        check("pause_shows_that_moment", Math.abs(p.shownTime - pp1) < 0.2 && ctx.computeOnClient(mc -> Ffmpeg.running()) == 0, "shows " + p.shownTime + " at " + pp1 + ", ffmpeg running " + ctx.computeOnClient(mc -> Ffmpeg.running()));
        uiShot(ctx, "theater_paused_controls");
        Checks.click(ctx, "▶ Play");
        ctx.waitTicks(20);
        check("resume_plays", serverPlaying() && serverPos() > pp1, serverPos());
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
        ctx.getInput().pressKey(InputConstants.KEY_RIGHT);
        ctx.waitTicks(4);
        check("right_arrow_skips", Math.abs(serverPos() - k0 - 10) < 0.6, String.format(Locale.ROOT, "%.2f -> %.2f", k0, serverPos()));
        ctx.getInput().pressKey(InputConstants.KEY_SPACE);
        ctx.waitTicks(4);
        check("space_pauses", !serverPlaying(), "");
        ctx.getInput().pressKey(InputConstants.KEY_SPACE);
        ctx.waitTicks(4);
        check("space_plays", serverPlaying(), "");
        // a click on the bar jumps there (the video is 24 s long: three quarters along is 18 s); dragging along it too
        Checks.until(ctx, mc -> TheaterClient.get(sc) != null && TheaterClient.get(sc).info.duration() > 20, 100);
        int[] bar = ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).seekBarForTest());
        Checks.clickAt(ctx, bar[0] + (bar[1] - bar[0]) * 0.75, bar[2]);
        ctx.waitTicks(4);
        double clicked = serverPos();
        Checks.drag(ctx, bar[0] + (bar[1] - bar[0]) * 0.75, bar[2], bar[0] + (bar[1] - bar[0]) * 0.25, bar[2]);
        ctx.waitTicks(2);
        double dragged = serverPos();
        check("seek_bar_click_and_drag", Math.abs(clicked - 18.2) < 0.8 && Math.abs(dragged - 6.2) < 0.8, String.format(Locale.ROOT, "click at 3/4: %.2f s; dragged back to 1/4: %.2f s", clicked, dragged));
        // a jump to 15 s
        send(ctx, "seek", "", 15_000);
        ctx.waitTicks(30);
        check("seek", Math.abs(serverPos() - 16.65) < 0.6 && Math.abs(playback(ctx).shownTime - serverPos()) < 0.4,
            String.format(Locale.ROOT, "at %.2f, shows %.2f", serverPos(), playback(ctx).shownTime));
        // the list of videos: all of it on the screen, the one playing in it; a click on another plays that one
        Checks.click(ctx, "Videos ▴");
        ctx.waitTicks(30);
        int[] box = ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).listBoxForTest());
        int[] nowRow = ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).listRowForTest("b_flash.mkv"));
        int[] firstRow = ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).listRowForTest("a_bars.mp4"));
        int[] sh = ctx.computeOnClient(mc -> new int[]{mc.gui.screen().width, mc.gui.screen().height});
        check("video_list_fits_the_screen", box != null && box[0] >= 0 && box[1] >= 12 && box[2] <= sh[0] && box[3] <= sh[1] && nowRow != null && firstRow != null && firstRow[1] > box[1],
            box == null ? "closed" : "box " + box[0] + "," + box[1] + " - " + box[2] + "," + box[3] + " on " + sh[0] + "x" + sh[1] + "; the playing video's row: " + (nowRow == null ? "not shown" : "y=" + nowRow[1]));
        uiShot(ctx, "theater_video_list");
        int[] rowC = ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).listRowForTest("c_short.mp4"));
        if (rowC != null) Checks.clickAt(ctx, rowC[0], rowC[1]);
        ctx.waitTicks(6);
        check("video_list_click_plays", rowC != null && "c_short.mp4".equals(serverVideo()), serverVideo());
        Checks.click(ctx, "Videos ▾");
        ctx.waitTicks(3);
        send(ctx, "play", "b_flash.mkv", 16_000);
        ctx.waitTicks(20);
        // next / previous (by name: a_bars, b_flash, c_short, d_portrait, dropped_clip, e_silent, f_song)
        Checks.click(ctx, "⏭");
        ctx.waitTicks(10);
        check("next_video", "c_short.mp4".equals(serverVideo()), serverVideo());
        Checks.click(ctx, "⏮");
        ctx.waitTicks(10);
        check("previous_video", "b_flash.mkv".equals(serverVideo()), serverVideo());
        ctx.waitTicks(20 * 5);
        Checks.click(ctx, "⏮");
        ctx.waitTicks(10);
        check("previous_restarts_after_4s", "b_flash.mkv".equals(serverVideo()) && serverPos() < 2, serverPos());
        // what happens at the end, set with its button
        Checks.click(ctx, "End: Next");
        ctx.waitTicks(5);
        check("end_button_cycles", sp.getServer().computeOnServer(s -> serverScreen(s).mode) == 1 && ctx.computeOnClient(Checks::buttons).contains("End: Repeat"), ctx.computeOnClient(Checks::buttons));
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // at the end: the next one plays
        send(ctx, "mode", "", 0);
        send(ctx, "play", "c_short.mp4", 0);
        Checks.until(ctx, mc -> !"c_short.mp4".equals(TheaterClient.get(sc).screen().video), 20 * 8);
        check("end_plays_next", "d_portrait.mp4".equals(serverVideo()), serverVideo());
        // a phone video (stored sideways, shown upright): tall picture, black bars at the sides
        Checks.until(ctx, mc -> TheaterClient.get(sc).screen().video.equals("d_portrait.mp4") && TheaterClient.get(sc).textureHeight() > TheaterClient.get(sc).textureWidth(), 100);
        ctx.waitTicks(10);
        Playback pd = playback(ctx);
        check("portrait_video_upright", pd.textureHeight() > pd.textureWidth(), pd.textureWidth() + "x" + pd.textureHeight());
        cleanShot(ctx, "theater_portrait");
        // repeat
        send(ctx, "mode", "", 1);
        send(ctx, "play", "c_short.mp4", 0);
        long serial0 = sp.getServer().computeOnServer(s -> serverScreen(s).serial);
        ctx.waitTicks(20 * 5);
        check("end_repeats", "c_short.mp4".equals(serverVideo()) && sp.getServer().computeOnServer(s -> serverScreen(s).serial) > serial0 && serverPos() < 3, "pos " + serverPos());
        // stop at the end
        send(ctx, "mode", "", 2);
        send(ctx, "play", "c_short.mp4", 0);
        ctx.waitTicks(20 * 5);
        check("end_stops", !serverPlaying() && serverPos() >= 2.9, "pos " + serverPos());
        send(ctx, "mode", "", 0);
        // a song: sound only
        send(ctx, "play", "f_song.mp3", 0);
        ctx.waitTicks(50);
        Playback ps = playback(ctx);
        check("song_plays_sound_only", "audio".equals(ps.status) && ps.song() != null && ps.decoder() == null && ps.outCount() > 0, "status=" + ps.status + " outs=" + ps.outCount());
        cleanShot(ctx, "theater_song");
        // a video without sound
        send(ctx, "play", "e_silent.webm", 0);
        ctx.waitTicks(50);
        Playback pe = playback(ctx);
        check("silent_video_plays", pe.song() == null && pe.decoder() != null && pe.uploads > 5 && pe.outCount() == 0, "uploads=" + pe.uploads + " outs=" + pe.outCount());
        // a video that isn't there: says so, then moves on to the next one in the folder
        send(ctx, "play", "not_here.mp4", 0);
        ctx.waitTicks(10);
        check("missing_video_says_so", "missing".equals(playback(ctx).status) && playback(ctx).message.contains("not_here.mp4"), playback(ctx).message);
        cleanShot(ctx, "theater_missing");
        Checks.until(ctx, mc -> !"not_here.mp4".equals(TheaterClient.get(sc).screen().video), 100);
        check("missing_video_moves_on", "a_bars.mp4".equals(serverVideo()), serverVideo());
        // screen sizes
        send(ctx, "play", "a_bars.mp4", 0);
        send(ctx, "width", "", 64);
        stand(ctx, 0, base + 17, 13, 0, 0);
        ctx.waitTicks(40);
        BufferedImage big = cleanShot(ctx, "theater_width_64");
        // (64 wide and 36 tall: its corners show the video too)
        boolean cornersLit = big != null;
        StringBuilder corners = new StringBuilder();
        if (big != null) for (double[] at : new double[][]{{-0.9, 0.08}, {0.9, 0.08}, {-0.9, 0.92}, {0.9, 0.92}}) {
            Vec3 pt = sp.getServer().computeOnServer(s -> serverScreen(s).screenPoint(at[0], at[1]));
            int[] px = Checks.project(ctx, pt, big);
            int[] c = px == null ? new int[]{-1, -1, -1} : Checks.rgb(big, px, 3);
            corners.append(Checks.hex(c)).append(px == null ? " (not in the picture) " : " ");
            if (px == null || px[0] < 0 || px[1] < 0 || px[0] >= big.getWidth() || px[1] >= big.getHeight() || c[0] + c[1] + c[2] < 150) cornersLit = false;
        }
        check("width_64", ctx.computeOnClient(mc -> mc.level.getBlockEntity(sc) instanceof TheaterScreenBlockEntity t && t.width == 64) && cornersLit, "near its corners: " + corners);
        send(ctx, "width", "", 1000);
        check("width_clamped", sp.getServer().computeOnServer(s -> serverScreen(s).width) == TheaterScreenBlockEntity.MAX_WIDTH, "");
        send(ctx, "width", "", 24);
        stand(ctx, 0, base + 6, 30, 0, 0);
        // volume: the sounds follow it at once
        ctx.waitTicks(40);
        send(ctx, "volume", "", 35);
        ctx.waitTicks(5);
        List<Float> vols = ctx.computeOnClient(mc -> TheaterClient.get(sc).outVolumes());
        check("volume_follows_at_once", !vols.isEmpty() && vols.stream().allMatch(v -> Math.abs(v - 0.35f) < 0.01), vols);
        send(ctx, "volume", "", 0);
        ctx.waitTicks(15);
        check("volume_zero_is_silent", playback(ctx).outCount() == 0, "outs=" + playback(ctx).outCount());
        send(ctx, "volume", "", 90);
    }

    // ---------------------------------------------------------------- picture and sound together

    private void placeSpeaker(BlockPos p, int channel) {
        BlockPos sc = screen();
        speakerSpots.add(p);
        server(s -> {
            s.overworld().setBlock(p, ModContent.SPEAKER.defaultBlockState().setValue(SpeakerBlock.FACING, Direction.NORTH), 3);
            if (s.overworld().getBlockEntity(p) instanceof SpeakerBlockEntity sb) {
                sb.link(sc);
                sb.setChannel(channel);
            }
        });
    }

    private void removeSpeaker(BlockPos p) {
        speakerSpots.remove(p);
        server(s -> s.overworld().setBlock(p, Blocks.AIR.defaultBlockState(), 3));
    }

    private void avSync(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        ensureTheater(ctx);
        // you stand at x = 0 facing south: the left-channel speaker on your left (east, +x), the right one on your right
        placeSpeaker(new BlockPos(10, base + 4, 34), 1);
        placeSpeaker(new BlockPos(-10, base + 4, 34), 2);
        stand(ctx, 0, base + 4, 30, 0, 0);
        ctx.waitTicks(10);
        check("speakers_linked", ctx.computeOnClient(mc -> Tracked.speakersOf(mc.level, sc).size()) == speakerSpots.size(), "");
        String wavPath = System.getenv("GT_WAV");
        Wav wav = wavPath == null || wavPath.isBlank() ? null : new Wav(Path.of(wavPath));
        TheaterClient.recordFlashes = true;
        ctx.runOnClient(mc -> TheaterClient.get(sc).flashLog.clear());
        send(ctx, "volume", "", 100);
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
            check("sound_recorded", false, "no wave recording (GT_WAV not set, or nothing written)");
            return;
        }
        check("sound_recorded_in_real_time", Math.abs(wav.measuredRate() - wav.rate) < wav.rate * 0.02, String.format(Locale.ROOT, "%.0f frames/s", wav.measuredRate()));
        try {
            List<double[]> beeps = wav.beeps(); // {nanoTime, left energy, right energy}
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
        ensureTheater(ctx);
        // as many as you like: 24 more around the room
        for (int i = 0; i < 24; i++) placeSpeaker(new BlockPos(-24 + (i % 12) * 4, base + 1, 20 + (i / 12) * 12), 0);
        send(ctx, "volume", "", 90);
        send(ctx, "play", "a_bars.mp4", 0);
        stand(ctx, -20, base + 3, 22, 0, 0);
        ctx.waitTicks(60);
        Playback p = playback(ctx);
        int linked = ctx.computeOnClient(mc -> Tracked.speakersOf(mc.level, sc).size());
        List<String> near = p.outKeys();
        check("many_speakers_nearest_play", linked == speakerSpots.size() && linked >= 24 && p.outCount() == TheaterClient.MAX_SOUNDS && near.stream().allMatch(k -> Integer.parseInt(k.split(",")[0]) <= -8),
            linked + " linked, playing " + near);
        shot(ctx, "speakers_room");
        stand(ctx, 20, base + 3, 22, 0, 0);
        ctx.waitTicks(40);
        List<String> after = playback(ctx).outKeys();
        check("speakers_follow_you", after.size() == TheaterClient.MAX_SOUNDS && after.stream().allMatch(k -> Integer.parseInt(k.split(",")[0]) >= 4), after);
        // "Link speakers" from the controls: a speaker that wasn't linked joins
        BlockPos stray = new BlockPos(30, base + 1, 45);
        server(s -> {
            s.overworld().setBlock(stray, ModContent.SPEAKER.defaultBlockState(), 3);
            if (s.overworld().getBlockEntity(stray) instanceof SpeakerBlockEntity sb) sb.link(null);
        });
        ctx.setScreen(() -> new ControlsScreen(sc));
        ctx.waitTicks(3);
        Checks.click(ctx, "Link speakers");
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        check("link_nearby_speakers", sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(stray) instanceof SpeakerBlockEntity sb && sb.linkedTo(sc)), "");
        // breaking one: it stops counting
        server(s -> s.overworld().setBlock(stray, Blocks.AIR.defaultBlockState(), 3));
        ctx.waitTicks(10);
        check("broken_speaker_gone", ctx.computeOnClient(mc -> Tracked.speakersOf(mc.level, sc).size()) == speakerSpots.size(), "");
        // a speaker placed by hand joins the screen by itself; right-clicks (still holding speakers) go through its channels
        hold(ctx, ModContent.SPEAKER_ITEM);
        stand(ctx, 2.5, base + 1, 40.5, 0, 60);
        BlockPos byHand = new BlockPos(2, base, 43);
        use(ctx, byHand.below());
        speakerSpots.add(byHand);
        String placed = sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(byHand) instanceof SpeakerBlockEntity sb ? "linked=" + sb.linkedTo(sc) + " channel=" + sb.channel : "no speaker");
        List<Integer> channels = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            use(ctx, byHand);
            channels.add(sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(byHand) instanceof SpeakerBlockEntity sb ? sb.channel : -1));
        }
        boolean nothingOnTop = sp.getServer().computeOnServer(s -> s.overworld().getBlockState(byHand.above()).isAir() && s.overworld().getBlockState(byHand.north()).isAir());
        check("speaker_placed_by_hand_joins_and_switches_channels", placed.equals("linked=true channel=0") && channels.equals(List.of(1, 2, 0)) && nothingOnTop,
            "placed: " + placed + "; channel after each right-click: " + channels + "; no speaker placed against it: " + nothingOnTop);
        hold(ctx, null);
        // no speakers linked: the screen plays its own sound (from its two ends)
        server(s -> {
            for (SpeakerBlockEntity sb : Tracked.all(s.overworld(), SpeakerBlockEntity.class)) sb.link(null);
        });
        stand(ctx, 0, base + 6, 30, 0, 0);
        ctx.waitTicks(40);
        List<String> own = playback(ctx).outKeys();
        check("screen_plays_its_own_sound", own.contains("screen-left") && own.contains("screen-right"), own);
        server(s -> {
            for (SpeakerBlockEntity sb : Tracked.all(s.overworld(), SpeakerBlockEntity.class)) sb.link(screen());
        });
    }

    private void pauseWithGame(ClientGameTestContext ctx) {
        ensureTheater(ctx);
        send(ctx, "play", "b_flash.mkv", 0);
        ctx.waitTicks(60);
        double before = serverPos();
        ctx.runOnClient(mc -> mc.gui.setScreen(new PauseScreen(true)));
        ctx.waitTicks(10);
        check("game_pause_stops_sound", playback(ctx).outCount() == 0 && playback(ctx).decoder() == null && ctx.computeOnClient(mc -> Ffmpeg.running()) == 0,
            "outs=" + playback(ctx).outCount() + " ffmpeg=" + ctx.computeOnClient(mc -> Ffmpeg.running()));
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(20);
        double after = serverPos();
        check("movie_waits_for_you", after - before < 1.8 && after >= before, String.format(Locale.ROOT, "%.2f before the menu, %.2f after 3 s in it + 1 s", before, after));
        ctx.waitTicks(40);
        check("movie_goes_on_after_menu", playback(ctx).outCount() > 0 && playback(ctx).uploads > 0 && Math.abs(playback(ctx).shownTime - serverPos()) < 0.4,
            "outs=" + playback(ctx).outCount() + " shows " + playback(ctx).shownTime + " at " + serverPos());
    }

    /** A computer where the video player takes seconds to start (a busy processor, a slow disk): the picture still comes. */
    private void slowComputer(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        ensureTheater(ctx);
        send(ctx, "volume", "", 90);
        send(ctx, "play", "b_flash.mkv", 0);
        ctx.waitTicks(60);
        Playback p = playback(ctx);
        check("start_lead_small_when_fast", p.videoLead() < 1.5, "asks " + p.videoLead() + " s ahead");
        int r0 = p.restarts;
        String wavPath = System.getenv("GT_WAV");
        Wav wav = wavPath == null || wavPath.isBlank() ? null : new Wav(Path.of(wavPath));
        Ffmpeg.slowStartForTest = 5000;
        try {
            send(ctx, "seek", "", 5000);
            int u0 = p.uploads;
            // the first try comes too late (asked for a moment ahead, there after 5 s) and starts over once, asked for early enough
            int waited = Checks.until(ctx, mc -> {
                Playback q = TheaterClient.get(sc);
                return q.decoder() != null && q.uploads > u0 + 20 && Math.abs(q.shownTime - q.screen().positionNow() / 1000.0) < 0.4;
            }, 600);
            check("slow_start_still_plays", waited < 600 && p.restarts - r0 == 1 && p.videoLead() > 5,
                "picture after " + waited + " ticks, started over " + (p.restarts - r0) + " time(s), now asks " + String.format(Locale.ROOT, "%.1f", p.videoLead()) + " s ahead");
            // from then on it's in time the first time, and the sound is there when the picture comes
            send(ctx, "seek", "", 12_000);
            int u1 = p.uploads;
            long pictureAt = 0;
            int waited2 = -1;
            for (int t = 0; t < 20 * 16; t++) {
                ctx.waitTick();
                if (wav != null && t % 5 == 0) wav.mark();
                if (pictureAt == 0 && ctx.computeOnClient(mc -> {
                    Playback q = TheaterClient.get(sc);
                    return q.decoder() != null && q.uploads > u1 + 2 && Math.abs(q.shownTime - q.screen().positionNow() / 1000.0) < 0.4;
                })) {
                    pictureAt = System.nanoTime();
                    waited2 = t;
                }
                if (pictureAt != 0 && System.nanoTime() - pictureAt > 3_500_000_000L) break;
            }
            check("slow_start_learned", pictureAt != 0 && p.restarts - r0 == 1, "picture after " + waited2 + " ticks, started over " + (p.restarts - r0) + " time(s) in all");
            if (wav != null && wav.marks.size() > 10 && pictureAt != 0) {
                // (the video beeps every second: the first one after the picture came is at most a second away)
                double first = Double.NaN;
                try {
                    for (double[] b : wav.beeps()) {
                        double after = (b[0] - pictureAt) / 1e9;
                        if (after > -0.15 && Double.isNaN(first)) first = after;
                    }
                } catch (Exception e) {
                    note("beeps unreadable: {}", e.toString());
                }
                check("slow_start_sound_is_there_with_the_picture", first < 1.4, String.format(Locale.ROOT, "first beep %.2f s after the picture came", first));
            } else check("slow_start_sound_is_there_with_the_picture", false, "no wave recording");
        } finally {
            Ffmpeg.slowStartForTest = 0;
        }
        // a fast start again: it stops asking so far ahead
        send(ctx, "seek", "", 3000);
        ctx.waitTicks(20 * 9);
        send(ctx, "seek", "", 6000);
        ctx.waitTicks(40);
        check("start_lead_shrinks_again", playback(ctx).videoLead() < 1.5 && Math.abs(playback(ctx).shownTime - serverPos()) < 0.4, "asks " + playback(ctx).videoLead() + " s ahead");
    }

    // ---------------------------------------------------------------- TVs

    private BlockPos tvPos(int i) {
        return new BlockPos(-10 + (i % 6) * 4, base + 2 + (i / 6) * 5, TV_Z);
    }

    private TvBlockEntity serverTv(MinecraftServer s, int i) {
        return s.overworld().getBlockEntity(tvPos(i)) instanceof TvBlockEntity t ? t : null;
    }

    private Playback tvPlayback(ClientGameTestContext ctx, int i) {
        return ctx.computeOnClient(mc -> TheaterClient.get(tvPos(i)));
    }

    /** The middle of TV i's picture (it's 3 blocks on its longer side). */
    private Vec3 tvMid(int i, boolean tall) {
        BlockPos p = tvPos(i);
        float h = tall ? 3 : 3 * 9f / 16f;
        return new Vec3(p.getX() + 0.5, p.getY() + h / 2, p.getZ() + 1 - 2.06 / 16);
    }

    private static int[] rgb(int c) {
        return new int[]{c >> 16 & 255, c >> 8 & 255, c & 255};
    }

    /** Twelve TVs on their wall, each with its own folder, all playing; you stand in front of them. */
    private void ensureTvs(ClientGameTestContext ctx) {
        stand(ctx, 0, base + 6, TV_Z - 14, 0, 0);
        if (tvsBuilt) {
            ctx.waitTicks(20);
            return;
        }
        tvsBuilt = true;
        server(s -> {
            for (int i = 0; i < Media.TV_COUNT; i++) {
                s.overworld().setBlock(tvPos(i), ModContent.TV.defaultBlockState().setValue(WallPanelBlock.FACING, Direction.NORTH), 3);
                if (s.overworld().getBlockEntity(tvPos(i)) instanceof TvBlockEntity t) t.setWidth(3);
            }
        });
        ctx.waitTicks(20);
        // a new TV: nothing chosen yet
        Playback fresh = tvPlayback(ctx, 0);
        check("tv_new_is_idle", fresh != null && "idle".equals(fresh.status) && fresh.decoder() == null && fresh.song() == null, fresh == null ? "no playback" : fresh.status);
        cleanShot(ctx, "tvs_new");
        // a right-click on a TV opens its controls
        stand(ctx, tvPos(0).getX() + 0.5, base + 1, TV_Z - 3, 0, 0);
        use(ctx, tvPos(0));
        check("right_click_tv_opens_its_controls", ctx.computeOnClient(mc -> mc.gui.screen() instanceof ControlsScreen && Checks.buttons(mc).contains("Folder…")), ctx.computeOnClient(Checks::buttons));
        closeScreen(ctx);
        stand(ctx, 0, base + 6, TV_Z - 14, 0, 0);
        // TV 0: its folder chosen through its controls (what the folder window hands back)
        ctx.setScreen(() -> new ControlsScreen(tvPos(0)));
        ctx.waitTicks(3);
        List<String> tvButtons = ctx.computeOnClient(Checks::buttons);
        check("tv_controls_buttons", tvButtons.contains("Folder…") && tvButtons.contains("Shape: Auto") && tvButtons.stream().noneMatch(b -> b.startsWith("Link")), tvButtons);
        ctx.runOnClient(mc -> ((ControlsScreen) mc.gui.screen()).setFolder(Media.tvFolder(media, 0)));
        ctx.waitTicks(30);
        check("tv_folder_from_controls", sp.getServer().computeOnServer(s -> serverTv(s, 0).folder.equals(Media.tvFolder(media, 0).toString()) && serverTv(s, 0).video.equals("clip.mp4") && serverTv(s, 0).playing),
            sp.getServer().computeOnServer(s -> serverTv(s, 0).folder + " | " + serverTv(s, 0).video));
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // TV 1: a folder dragged from the computer onto the window while its controls are open (nothing is copied)
        ctx.setScreen(() -> new ControlsScreen(tvPos(1)));
        ctx.waitTicks(3);
        DropImport.last = null;
        ctx.runOnClient(mc -> dropOnWindow(mc, List.of(Media.tvFolder(media, 1))));
        ctx.waitTicks(30);
        check("tv_folder_by_drop", sp.getServer().computeOnServer(s -> serverTv(s, 1).folder.equals(Media.tvFolder(media, 1).toString()) && serverTv(s, 1).playing) && DropImport.last == null,
            sp.getServer().computeOnServer(s -> serverTv(s, 1).folder + " | " + serverTv(s, 1).video));
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // the rest: folder, then its first video (what the controls send)
        for (int i = 2; i < Media.TV_COUNT; i++) {
            Path folder = Media.tvFolder(media, i);
            String first = Folders.list(folder, false).get(0).name();
            int n = i;
            ctx.runOnClient(mc -> {
                ClientPlayNetworking.send(new TheaterPayload(tvPos(n), "folder", folder.toString(), 0));
                ClientPlayNetworking.send(new TheaterPayload(tvPos(n), "play", first, 0));
            });
        }
        Checks.until(ctx, mc -> {
            for (int i = 0; i < Media.TV_COUNT; i++) {
                Playback p = TheaterClient.get(tvPos(i));
                if (p == null || !p.hasPicture || p.uploads < 5) return false;
            }
            return true;
        }, 400);
        ctx.waitTicks(40);
    }

    private void tvs(ClientGameTestContext ctx) {
        ensureTvs(ctx);
        // all twelve play at once, each from its own folder
        int[] u0 = new int[Media.TV_COUNT];
        for (int i = 0; i < Media.TV_COUNT; i++) u0[i] = tvPlayback(ctx, i) == null ? -1 : tvPlayback(ctx, i).uploads;
        long t0 = System.nanoTime();
        ctx.waitTicks(60);
        double secs = (System.nanoTime() - t0) / 1e9;
        StringBuilder flow = new StringBuilder();
        boolean allFlow = true;
        for (int i = 0; i < Media.TV_COUNT; i++) {
            Playback p = tvPlayback(ctx, i);
            int got = p == null ? -1 : p.uploads - u0[i];
            flow.append(got).append(' ');
            if (p == null || got < 30) allFlow = false;
        }
        check("tvs_all_play_at_once", allFlow, "pictures per TV in " + String.format(Locale.ROOT, "%.1f", secs) + " s: " + flow);
        // each from its own folder
        String own = sp.getServer().computeOnServer(s -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Media.TV_COUNT; i++) {
                TvBlockEntity t = serverTv(s, i);
                if (t == null || !t.folder.equals(Media.tvFolder(media, i).toString()) || !Files.isRegularFile(Media.tvFolder(media, i).resolve(t.video))) sb.append("tv").append(i).append(": ").append(t == null ? "gone" : t.folder + "|" + t.video).append("; ");
            }
            return sb.toString();
        });
        check("tvs_own_folders", own.isEmpty(), own);
        // wide videos make wide TVs, tall ones tall TVs (TV 3's is a phone video stored on its side); no black bars
        String shapes = sp.getServer().computeOnServer(s -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Media.TV_COUNT; i++) {
                if (i == 4) continue; // (its folder has one of each: checked below)
                TvBlockEntity t = serverTv(s, i);
                boolean tall = t.screenHeight() > t.screenWidth();
                if (tall != Media.tvTall(i) || Math.abs(Math.max(t.screenWidth(), t.screenHeight()) - 3) > 0.01) sb.append("tv").append(i).append(" is ").append(t.screenWidth()).append("x").append(t.screenHeight()).append("; ");
            }
            return sb.toString();
        });
        check("tvs_take_their_videos_shape", shapes.isEmpty(), shapes);
        String tex = ctx.computeOnClient(mc -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Media.TV_COUNT; i++) {
                if (i == 4) continue;
                Playback p = TheaterClient.get(tvPos(i));
                boolean tall = Media.tvTall(i);
                // 3 blocks: 360 pixels on the shorter side (light), the video's own shape
                if (p.textureWidth() != (tall ? 360 : 640) || p.textureHeight() != (tall ? 640 : 360)) sb.append("tv").append(i).append(" decodes ").append(p.textureWidth()).append("x").append(p.textureHeight()).append("; ");
            }
            return sb.toString();
        });
        check("tvs_decode_small", tex.isEmpty(), tex);
        BufferedImage img = cleanShot(ctx, "tvs_wall");
        if (img != null) {
            StringBuilder wrong = new StringBuilder();
            for (int i = 0; i < Media.TV_COUNT; i++) {
                if (i == 4) continue;
                int[] want = rgb(Media.TV_COLORS[i]);
                boolean tall = Media.tvTall(i);
                // the middle, and near two opposite corners (no black bars: the picture fills its TV)
                for (double[] at : new double[][]{{0, 0}, {0.42, 0.42}, {-0.42, -0.42}}) {
                    Vec3 mid = tvMid(i, tall);
                    float w = tall ? 3 * 9f / 16f : 3, h = tall ? 3 : 3 * 9f / 16f;
                    Vec3 pt = new Vec3(mid.x - at[0] * w, mid.y + at[1] * h, mid.z);
                    int[] px = Checks.project(ctx, pt, img);
                    int[] c = px == null ? new int[]{-1, -1, -1} : Checks.rgb(img, px, 1);
                    // (a screen glows: its video's own colours, give or take what the video's encoding does to them)
                    if (Math.abs(c[0] - want[0]) > 45 || Math.abs(c[1] - want[1]) > 45 || Math.abs(c[2] - want[2]) > 45)
                        wrong.append("tv").append(i).append(" at ").append(at[0]).append(",").append(at[1]).append(" is ").append(Checks.hex(c)).append(" not ").append(Checks.hex(want)).append("; ");
                }
            }
            check("tvs_show_their_own_videos", wrong.isEmpty(), wrong);
        }
        // TV 4's folder has a wide video, then a tall one: it plays one after the other, round and round, changing shape
        send(ctx, tvPos(4), "play", "1_wide.mp4", 0);
        ctx.waitTicks(30);
        boolean wideFirst = sp.getServer().computeOnServer(s -> serverTv(s, 4).screenWidth() > serverTv(s, 4).screenHeight());
        Checks.until(ctx, mc -> mc.level.getBlockEntity(tvPos(4)) instanceof TvBlockEntity t && t.video.equals("2_tall.mp4"), 140);
        ctx.waitTicks(30);
        boolean tallNext = sp.getServer().computeOnServer(s -> serverTv(s, 4).video.equals("2_tall.mp4") && serverTv(s, 4).screenHeight() > serverTv(s, 4).screenWidth());
        cleanShot(ctx, "tvs_wall_tv4_tall");
        Checks.until(ctx, mc -> mc.level.getBlockEntity(tvPos(4)) instanceof TvBlockEntity t && t.video.equals("1_wide.mp4"), 140);
        boolean wrapped = sp.getServer().computeOnServer(s -> serverTv(s, 4).video.equals("1_wide.mp4") && serverTv(s, 4).playing);
        check("tv_plays_its_folder_round_and_round", wideFirst && tallNext && wrapped, "wide first=" + wideFirst + " then tall=" + tallNext + " back to the first=" + wrapped);
        // a folder with one video: at its end it starts again; "next" stays inside the folder
        long serial5 = sp.getServer().computeOnServer(s -> serverTv(s, 5).serial);
        ctx.setScreen(() -> new ControlsScreen(tvPos(5)));
        ctx.waitTicks(50);
        List<String> listed5 = ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).listedForTest());
        Checks.click(ctx, "⏭");
        ctx.waitTicks(10);
        check("tv_next_stays_in_its_folder", listed5.equals(List.of("clip.mp4")) && sp.getServer().computeOnServer(s -> serverTv(s, 5).video.equals("clip.mp4") && serverTv(s, 5).serial > serial5 && serverTv(s, 5).positionNow() < 3000),
            "listed " + listed5);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // a folder with a subfolder and other files: the video inside is found
        check("tv_folder_with_subfolder", sp.getServer().computeOnServer(s -> serverTv(s, 7).video.equals("Album/clip.mp4")) && tvPlayback(ctx, 7).uploads > 5,
            sp.getServer().computeOnServer(s -> serverTv(s, 7).video));
        // the game stays smooth with all of them playing
        double tickSecs = fastest100Ticks(ctx);
        check("tvs_game_stays_smooth", tickSecs < 6.0, String.format(Locale.ROOT, "100 ticks in %.2f s with %d TVs playing", tickSecs, Media.TV_COUNT));
    }

    /** How lots of TVs are kept light: a limit on how many decode, none you aren't looking at, few sounds, little processor. */
    private void tvsLight(ClientGameTestContext ctx) {
        ensureTvs(ctx);
        // built-in speakers: the nearest TVs sound, never more than the limit, none that are out of earshot
        stand(ctx, tvPos(0).getX() + 0.5, base + 3, TV_Z - 3, 0, 0);
        ctx.waitTicks(60);
        int total = ctx.computeOnClient(mc -> TheaterClient.all().stream().mapToInt(Playback::outCount).sum());
        boolean nearSounds = tvPlayback(ctx, 0).outCount() == 1 && tvPlayback(ctx, 0).outKeys().contains("tv");
        boolean farSilent = tvPlayback(ctx, 5).outCount() == 0 && tvPlayback(ctx, 5).song() == null; // (20 blocks along the wall: out of earshot, not even decoding sound)
        check("tv_built_in_speakers", nearSounds && farSilent && total >= 2 && total <= TheaterClient.MAX_SOUNDS, "nearest TV sounds=" + nearSounds + " far TV silent=" + farSilent + " sounds in all=" + total);
        // the theater's Speakers don't take TVs: here (no theater near) a new speaker would find nothing to link to
        boolean theaterOnly = sp.getServer().computeOnServer(s -> Tracked.nearestScreen(s.overworld(), Vec3.atCenterOf(tvPos(0)), SpeakerBlockEntity.LINK_RANGE) == null
            && Tracked.nearestVideoScreen(s.overworld(), Vec3.atCenterOf(tvPos(0)), 64) instanceof TvBlockEntity);
        check("speakers_are_for_the_theater_only", theaterOnly, "");
        // a TV turned all the way down doesn't decode sound at all
        send(ctx, tvPos(0), "volume", "", 0);
        ctx.waitTicks(100);
        check("tv_silent_decodes_no_sound", tvPlayback(ctx, 0).outCount() == 0 && tvPlayback(ctx, 0).song() == null && tvPlayback(ctx, 0).decoder() != null, "outs=" + tvPlayback(ctx, 0).outCount());
        send(ctx, tvPos(0), "volume", "", 80);
        // a limit on how many TVs decode at once: the nearest ones; the others hold their picture
        stand(ctx, tvPos(0).getX() + 0.5, base + 6, TV_Z - 14, 0, 0);
        ctx.runOnClient(mc -> Config.get().maxTvs = 5);
        ctx.waitTicks(100);
        List<Integer> decoding = ctx.computeOnClient(mc -> {
            List<Integer> l = new ArrayList<>();
            for (int i = 0; i < Media.TV_COUNT; i++) if (TheaterClient.get(tvPos(i)).decoder() != null) l.add(i);
            return l;
        });
        boolean holdPictures = ctx.computeOnClient(mc -> {
            for (int i = 0; i < Media.TV_COUNT; i++) if (!TheaterClient.get(tvPos(i)).hasPicture) return false;
            return true;
        });
        // (you stand in front of TV 0's column: columns 0-2 of both rows are the nearest six; five of those decode)
        check("tvs_limit_nearest_decode", decoding.size() == 5 && decoding.stream().allMatch(i -> i % 6 <= 2) && holdPictures, "decoding " + decoding + ", all keep a picture=" + holdPictures);
        cleanShot(ctx, "tvs_limit_5");
        ctx.runOnClient(mc -> Config.get().maxTvs = 16);
        stand(ctx, 0, base + 6, TV_Z - 14, 0, 0);
        ctx.waitTicks(60);
        int all = ctx.computeOnClient(mc -> (int) TheaterClient.all().stream().filter(p -> p.screen().isTv() && p.decoder() != null).count());
        check("tvs_limit_lifted_all_decode", all == Media.TV_COUNT, all + " decoding");
        // how much processor they take: all twelve together, measured over 5 seconds
        double cpu0 = ffmpegCpuSeconds();
        long tc = System.nanoTime();
        ctx.waitTicks(100);
        double cores = (ffmpegCpuSeconds() - cpu0) / ((System.nanoTime() - tc) / 1e9);
        int procs = ctx.computeOnClient(mc -> Ffmpeg.running());
        check("tvs_are_light", cores < 2.0 && procs <= Media.TV_COUNT + TheaterClient.MAX_SOUNDS, String.format(Locale.ROOT, "%d TVs: %.2f processor cores, %d ffmpeg programs", Media.TV_COUNT, cores, procs));
        // TVs you turn your back on stop decoding after a moment (their sound, if near, goes on); they pick up when you look again
        stand(ctx, 0, base + 6, TV_Z - 14, 180, 0);
        ctx.waitTicks(100);
        int behind = ctx.computeOnClient(mc -> (int) TheaterClient.all().stream().filter(p -> p.screen().isTv() && p.decoder() != null).count());
        int soundsBehind = ctx.computeOnClient(mc -> TheaterClient.all().stream().mapToInt(Playback::outCount).sum());
        check("tvs_behind_you_stop_decoding", behind == 0, behind + " still decoding; sounds still playing: " + soundsBehind);
        stand(ctx, 0, base + 6, TV_Z - 14, 0, 0);
        Checks.until(ctx, mc -> TheaterClient.all().stream().filter(p -> p.screen().isTv() && p.decoder() != null).count() == Media.TV_COUNT, 100);
        ctx.waitTicks(30);
        String late = ctx.computeOnClient(mc -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Media.TV_COUNT; i++) {
                Playback p = TheaterClient.get(tvPos(i));
                double at = p.screen().positionNow() / 1000.0;
                if (p.decoder() == null || (Math.abs(p.shownTime - at) > 0.5 && at < p.info.duration() - 0.5 && at > 0.8)) sb.append("tv").append(i).append(" shows ").append(p.shownTime).append(" at ").append(at).append("; ");
            }
            return sb.toString();
        });
        check("tvs_pick_up_where_the_video_is", late.isEmpty(), late);
        // walking away from the wall: they all stop (and nothing is left running)
        stand(ctx, 0, base + 6, TV_Z - 80, 0, 0);
        ctx.waitTicks(100);
        int farDecoding = ctx.computeOnClient(mc -> (int) TheaterClient.all().stream().filter(p -> p.screen().isTv() && (p.decoder() != null || p.song() != null)).count());
        check("tvs_far_away_stop", farDecoding == 0, farDecoding + " still decoding");
        stand(ctx, 0, base + 6, TV_Z - 14, 0, 0);
        ctx.waitTicks(40);
    }

    /** The processor time (seconds) every ffmpeg the mod runs has used so far. */
    private static double ffmpegCpuSeconds() {
        double t = 0;
        for (Process p : Ffmpeg.LIVE) {
            if (p.isAlive()) t += p.toHandle().info().totalCpuDuration().map(d -> d.toNanos() / 1e9).orElse(0.0);
        }
        return t;
    }

    private void tvControls(ClientGameTestContext ctx) {
        ensureTvs(ctx);
        // its key (and the Remote) find the nearest screen: here a TV
        stand(ctx, tvPos(1).getX() + 0.5, base + 4, TV_Z - 6, 0, 0);
        ctx.waitTicks(10);
        ctx.getInput().pressKey(GalleryTheaterClient.THEATER);
        ctx.waitTicks(5);
        boolean tvOpen = ctx.computeOnClient(mc -> mc.gui.screen() instanceof ControlsScreen && Checks.buttons(mc).contains("Folder…"));
        check("key_opens_nearest_tv", tvOpen, ctx.computeOnClient(Checks::buttons));
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        // TV 1 plays a tall video; locking its shape to Wide (with its button) keeps the TV wide, the video upright inside
        ctx.setScreen(() -> new ControlsScreen(tvPos(1)));
        ctx.waitTicks(5);
        Checks.click(ctx, "Shape: Auto");
        ctx.waitTicks(10);
        boolean lockedWide = sp.getServer().computeOnServer(s -> serverTv(s, 1).shape == 1 && serverTv(s, 1).screenWidth() > serverTv(s, 1).screenHeight());
        Playback p1 = tvPlayback(ctx, 1);
        check("tv_shape_locked_wide", lockedWide && p1.textureHeight() > p1.textureWidth() && ctx.computeOnClient(Checks::buttons).contains("Shape: Wide"), "texture " + p1.textureWidth() + "x" + p1.textureHeight());
        uiShot(ctx, "tv_controls_locked_wide");
        check("tv_controls_layout", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        Checks.click(ctx, "Shape: Wide");
        ctx.waitTicks(5);
        Checks.click(ctx, "Shape: Tall");
        ctx.waitTicks(10);
        check("tv_shape_back_to_auto", sp.getServer().computeOnServer(s -> serverTv(s, 1).shape == 0 && serverTv(s, 1).screenHeight() > serverTv(s, 1).screenWidth()), "");
        // the usual controls work on a TV too: pause with its button, skip, a size change
        Checks.click(ctx, "⏸ Pause");
        ctx.waitTicks(10);
        check("tv_pause", sp.getServer().computeOnServer(s -> !serverTv(s, 1).playing), "");
        Checks.click(ctx, "▶ Play");
        ctx.waitTicks(10);
        check("tv_play", sp.getServer().computeOnServer(s -> serverTv(s, 1).playing), "");
        send(ctx, tvPos(1), "width", "", 99);
        check("tv_size_clamped", sp.getServer().computeOnServer(s -> serverTv(s, 1).width) == TvBlockEntity.MAX_SIZE, "");
        send(ctx, tvPos(1), "width", "", 3);
        // a video dropped on the window while a TV's controls are open goes into that TV's folder, not the theater's
        DropImport.last = null;
        ctx.runOnClient(mc -> dropOnWindow(mc, List.of(drop.resolve("for_tv.mp4"))));
        Checks.until(ctx, mc -> DropImport.last != null && !DropImport.busy, 200);
        check("tv_dropped_video_goes_to_its_folder", Files.exists(Media.tvFolder(media, 1).resolve("for_tv.mp4")) && !Files.exists(videos.resolve("for_tv.mp4")), String.valueOf(DropImport.last));
        ctx.waitTicks(70);
        List<String> listed = ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).listedForTest());
        check("tv_list_shows_its_folder", listed.equals(List.of("clip.mp4", "for_tv.mp4")), listed);
        ctx.runOnClient(mc -> ((ControlsScreen) mc.gui.screen()).openListForTest());
        ctx.waitTicks(10);
        int[] tvBox = ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).listBoxForTest());
        check("tv_list_fits_the_screen", tvBox != null && tvBox[1] >= 12 && ctx.computeOnClient(mc -> ((ControlsScreen) mc.gui.screen()).listRowForTest("clip.mp4")) != null, tvBox == null ? "closed" : "top at y=" + tvBox[1]);
        uiShot(ctx, "tv_controls_list");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        try {
            Files.deleteIfExists(Media.tvFolder(media, 1).resolve("for_tv.mp4"));
        } catch (Exception ignored) {
        }
        // a TV with no folder: a dropped file isn't copied anywhere it shouldn't be; it says what to do
        BlockPos lone = new BlockPos(14, base + 2, TV_Z);
        server(s -> s.overworld().setBlock(lone, ModContent.TV.defaultBlockState().setValue(WallPanelBlock.FACING, Direction.NORTH), 3));
        ctx.waitTicks(10);
        ctx.setScreen(() -> new ControlsScreen(lone));
        ctx.waitTicks(5);
        DropImport.last = null;
        ctx.runOnClient(mc -> dropOnWindow(mc, List.of(drop.resolve("for_tv.mp4"))));
        ctx.waitTicks(20);
        check("tv_without_folder_takes_no_files", DropImport.last == null && !Files.exists(videos.resolve("for_tv.mp4")) && DropImport.status.contains("no folder yet")
            && ctx.computeOnClient(mc -> mc.font.width(DropImport.status) < mc.gui.screen().width - 8), DropImport.status);
        Checks.click(ctx, "▶ Play");
        ctx.waitTicks(10);
        uiShot(ctx, "tv_controls_no_folder");
        // a folder that doesn't exist: nothing plays, nothing breaks
        send(ctx, lone, "folder", media.resolve("no such folder").toString(), 0);
        Checks.click(ctx, "▶ Play");
        ctx.waitTicks(20);
        Playback pl = ctx.computeOnClient(mc -> TheaterClient.get(lone));
        check("tv_folder_that_isnt_there", pl != null && "idle".equals(pl.status) && sp.getServer().computeOnServer(s -> s.overworld().getBlockEntity(lone) instanceof TvBlockEntity t && !t.playing), pl == null ? "no playback" : pl.status);
        // a folder name inside the main videos folder works too
        Path sub = videos.resolve("Clips");
        try {
            Files.createDirectories(sub);
            Files.copy(videos.resolve("c_short.mp4"), sub.resolve("inside.mp4"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            note("could not make the Clips folder: {}", e.toString());
        }
        send(ctx, lone, "folder", "Clips", 0);
        send(ctx, lone, "play", "inside.mp4", 0);
        ctx.waitTicks(50);
        check("tv_folder_by_name_in_videos", ctx.computeOnClient(mc -> TheaterClient.get(lone).uploads > 5), "");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        server(s -> s.overworld().setBlock(lone, Blocks.AIR.defaultBlockState(), 3));
        ctx.waitTicks(10);
        check("broken_tv_stops", ctx.computeOnClient(mc -> TheaterClient.get(lone) == null), "");
        try {
            Files.deleteIfExists(sub.resolve("inside.mp4"));
            Files.deleteIfExists(sub);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- the screens' looks

    private void uiPictures(ClientGameTestContext ctx) {
        BlockPos sc = screen();
        ensureTheater(ctx);
        send(ctx, "play", "a_bars.mp4", 0);
        ctx.setScreen(() -> new ControlsScreen(sc));
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> ((ControlsScreen) mc.gui.screen()).openListForTest());
        ctx.waitTicks(70);
        uiShot(ctx, "ui_controls");
        List<String> b = ctx.computeOnClient(Checks::buttons);
        check("controls_have_every_button", b.containsAll(List.of("⏮", "⏪ 10s", "10s ⏩", "⏭", "Done", "Link speakers", "Videos ▾", "⚙")) && (b.contains("⏸ Pause") || b.contains("▶ Play"))
            && b.stream().anyMatch(x -> x.startsWith("Volume: ")) && b.stream().anyMatch(x -> x.startsWith("Size: ")) && b.stream().anyMatch(x -> x.startsWith("End: ")), b);
        // every button is on the screen and none overlap
        check("controls_layout", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        // the gear opens the settings; Done comes back
        Checks.click(ctx, "⚙");
        ctx.waitTicks(10);
        check("gear_opens_settings", ctx.computeOnClient(mc -> mc.gui.screen() instanceof SettingsScreen), "");
        uiShot(ctx, "ui_settings");
        check("settings_layout", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        // a setting changed with its button is kept
        Checks.click(ctx, "Theater: 720p");
        ctx.waitTicks(3);
        Checks.click(ctx, "Done");
        ctx.waitTicks(5);
        check("settings_done_goes_back_and_saves", ctx.computeOnClient(mc -> mc.gui.screen() instanceof ControlsScreen && Config.get().videoQuality == 1080
            && Config.get().videoFolder.equals(videos.toString())) && readConfig(ctx).contains("\"videoQuality\": 1080"), "quality " + ctx.computeOnClient(mc -> Config.get().videoQuality));
        ctx.runOnClient(mc -> {
            Config.get().videoQuality = 720;
            Config.get().save();
            mc.gui.setScreen(null);
        });
        ctx.setScreen(() -> new GalleryScreen(null));
        ctx.waitTicks(40);
        check("gallery_layout", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        // the gallery opened for a frame has one more button
        BlockPos aFrame = new BlockPos(0, base + 2, 59);
        server(s -> s.overworld().setBlock(aFrame, ModContent.PICTURE_FRAME.defaultBlockState().setValue(WallPanelBlock.FACING, Direction.NORTH), 3));
        ctx.waitTicks(10);
        ctx.setScreen(() -> new GalleryScreen(aFrame));
        ctx.waitTicks(40);
        uiShot(ctx, "ui_gallery_for_frame");
        check("gallery_for_frame_layout", ctx.computeOnClient(mc -> Checks.buttons(mc).contains("Empty frame")) && ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(),
            ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        // a smaller window too
        ctx.getInput().resizeWindow(854, 480);
        ctx.waitTicks(20);
        uiShot(ctx, "ui_gallery_small_window");
        check("gallery_layout_small", ctx.computeOnClient(mc -> mc.gui.screen() instanceof GalleryScreen) && ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(),
            ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        server(s -> s.overworld().setBlock(aFrame, Blocks.AIR.defaultBlockState(), 3));
        ctx.setScreen(() -> new ControlsScreen(sc));
        ctx.waitTicks(10);
        uiShot(ctx, "ui_controls_small_window");
        check("controls_layout_small", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        ctx.setScreen(() -> new SettingsScreen(null));
        ctx.waitTicks(10);
        uiShot(ctx, "ui_settings_small_window");
        check("settings_layout_small", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        ctx.getInput().resizeWindow(1280, 720);
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
        ctx.waitTicks(10);
    }

    private static String readConfig(ClientGameTestContext ctx) {
        try {
            return Files.readString(ctx.computeOnClient(mc -> Config.file()));
        } catch (Exception e) {
            return "";
        }
    }

    /** Buttons off the screen or on top of each other ("" if none). */
    private static String layoutProblems(Minecraft mc) {
        Screen s = mc.gui.screen();
        if (s == null) return "no screen";
        List<AbstractWidget> ws = new ArrayList<>();
        for (var c : s.children()) if (c instanceof AbstractWidget w) ws.add(w);
        StringBuilder sb = new StringBuilder();
        if (ws.isEmpty()) sb.append("no buttons at all; ");
        for (AbstractWidget w : ws) {
            if (w.getX() < 0 || w.getY() < 0 || w.getX() + w.getWidth() > s.width || w.getY() + w.getHeight() > s.height)
                sb.append("off screen: ").append(w.getMessage().getString()).append("; ");
            if (w.getWidth() < mc.font.width(w.getMessage().getString()) + 4 && !(w instanceof net.minecraft.client.gui.components.EditBox))
                sb.append("text doesn't fit: ").append(w.getMessage().getString()).append("; ");
        }
        for (int i = 0; i < ws.size(); i++) for (int j = i + 1; j < ws.size(); j++) {
            AbstractWidget a = ws.get(i), b = ws.get(j);
            if (a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth() && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight())
                sb.append("overlap: ").append(a.getMessage().getString()).append(" / ").append(b.getMessage().getString()).append("; ");
        }
        return sb.toString();
    }

    private void noFfmpeg(ClientGameTestContext ctx) {
        ensureTheater(ctx);
        ctx.runOnClient(mc -> {
            Ffmpeg.hiddenForTest = true;
            Ffmpeg.forget();
        });
        send(ctx, "play", "a_bars.mp4", 0);
        ctx.waitTicks(10);
        Playback p = playback(ctx);
        check("no_ffmpeg_explains", "noffmpeg".equals(p.status) && p.message.contains("Get video player"), p.message);
        ctx.setScreen(() -> new ControlsScreen(screen()));
        ctx.waitTicks(10);
        uiShot(ctx, "theater_no_ffmpeg");
        ctx.runOnClient(mc -> mc.gui.setScreen(new SettingsScreen(null)));
        ctx.waitTicks(10);
        uiShot(ctx, "ui_settings_no_ffmpeg");
        check("settings_say_the_player_is_missing", ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty(), ctx.computeOnClient(GalleryTheaterTests::layoutProblems));
        // On Windows the button is "Get video player": one click downloads ffmpeg into the game's own folder. (Tried here
        // as if this were Windows: the real download, the real unpacking; only running an .exe isn't possible here.)
        ctx.runOnClient(mc -> {
            Ffmpeg.windowsForTest = true;
            Ffmpeg.downloadStatus = "";
            mc.gui.setScreen(new SettingsScreen(null));
        });
        ctx.waitTicks(10);
        Path exe = ctx.computeOnClient(mc -> Config.dataDir().resolve("ffmpeg.exe"));
        boolean button = ctx.computeOnClient(mc -> Checks.buttons(mc).contains("Get video player"));
        check("windows_get_video_player_button", button && ctx.computeOnClient(GalleryTheaterTests::layoutProblems).isEmpty() && !Files.exists(exe), ctx.computeOnClient(Checks::buttons));
        if ("1".equals(System.getenv("GT_NET"))) {
            Checks.click(ctx, "Get video player");
            ctx.waitTicks(10);
            uiShot(ctx, "ui_settings_getting_player");
            int waited = Checks.until(ctx, mc -> Ffmpeg.downloadStatus.startsWith("Done") || Ffmpeg.downloadStatus.startsWith("Failed"), 20 * 240);
            long size = 0;
            try {
                size = Files.exists(exe) ? Files.size(exe) : 0;
            } catch (Exception ignored) {
            }
            check("windows_get_video_player_downloads", Ffmpeg.downloadStatus.startsWith("Done") && size > 40L << 20 && Ffmpeg.bundled().equals(exe),
                Ffmpeg.downloadStatus + " after " + waited / 20 + " s: ffmpeg.exe " + (size >> 20) + " MB in " + exe.getParent().getFileName());
            uiShot(ctx, "ui_settings_got_player");
            try {
                Files.deleteIfExists(exe);
            } catch (Exception e) {
                note("could not remove {}: {}", exe, e.toString());
            }
        } else note("the real \"Get video player\" download is skipped (GT_NET isn't 1)");
        ctx.runOnClient(mc -> {
            mc.gui.setScreen(null);
            Ffmpeg.windowsForTest = null;
            Ffmpeg.downloadStatus = "";
            Ffmpeg.hiddenForTest = false;
            Ffmpeg.forget();
        });
        send(ctx, "play", "a_bars.mp4", 0);
        ctx.waitTicks(40);
        check("ffmpeg_back_plays", playback(ctx).uploads > 0 && "".equals(playback(ctx).status), playback(ctx).status);
    }

    private void randomActions(ClientGameTestContext ctx) {
        ensureTheater(ctx);
        // a player pressing everything in any order, fast: nothing breaks, nothing piles up
        Random r = new Random(7);
        String[] vids = {"a_bars.mp4", "b_flash.mkv", "c_short.mp4", "d_portrait.mp4", "e_silent.webm", "f_song.mp3", "dropped_clip.mp4", "gone.mp4"};
        int worstFfmpeg = 0, worstThreads = 0;
        StringBuilder trail = new StringBuilder();
        for (int step = 0; step < 160; step++) {
            int k = r.nextInt(16);
            // (some of it on a TV, when the TV wall is built)
            BlockPos target = tvsBuilt && r.nextInt(3) == 0 ? tvPos(r.nextInt(Media.TV_COUNT)) : screen();
            boolean tv = !target.equals(screen());
            String what;
            switch (k) {
                case 0, 1 -> {
                    what = "play";
                    if (tv) send(ctx, target, "play", r.nextBoolean() ? "clip.mp4" : "nope.mp4", r.nextInt(6000));
                    else send(ctx, "play", vids[r.nextInt(vids.length)], r.nextInt(8000));
                }
                case 2 -> { what = "pause"; send(ctx, target, "pause", "", 0); }
                case 3 -> { what = "resume"; send(ctx, target, "resume", "", 0); }
                case 4 -> { what = "skip"; send(ctx, target, "skip", "", r.nextBoolean() ? 10_000 : -10_000); }
                case 5 -> { what = "seek"; send(ctx, target, "seek", "", r.nextInt(30_000)); }
                case 6 -> { what = "width"; send(ctx, target, "width", "", tv ? 1 + r.nextInt(6) : 4 + r.nextInt(80)); }
                case 7 -> { what = "volume"; send(ctx, target, "volume", "", r.nextInt(101)); }
                case 8 -> { what = "mode"; send(ctx, target, "mode", "", r.nextInt(3)); }
                case 9 -> { what = "stop"; send(ctx, target, "stop", "", 0); }
                case 10 -> {
                    what = "controls";
                    ctx.setScreen(() -> new ControlsScreen(target));
                    ctx.waitTicks(2);
                    String[] bs = {"⏮", "⏪ 10s", "⏸ Pause", "▶ Play", "10s ⏩", "⏭"};
                    Checks.click(ctx, bs[r.nextInt(bs.length)]);
                    ctx.runOnClient(mc -> mc.gui.setScreen(null));
                }
                case 11 -> {
                    what = "move";
                    if (tvsBuilt && r.nextBoolean()) stand(ctx, r.nextInt(24) - 12, base + 2 + r.nextInt(8), TV_Z - 4 - r.nextInt(30), r.nextInt(360), 0);
                    else stand(ctx, r.nextInt(60) - 30, base + 2 + r.nextInt(10), 10 + r.nextInt(45), r.nextInt(360), 0);
                }
                case 12 -> {
                    what = "speaker";
                    BlockPos q = new BlockPos(r.nextInt(40) - 20, base + 1, 15 + r.nextInt(30));
                    if (r.nextBoolean()) placeSpeaker(q, r.nextInt(3));
                    else removeSpeaker(q);
                }
                case 13 -> {
                    what = "shape";
                    if (tv) send(ctx, target, "shape", "", r.nextInt(3));
                }
                case 14 -> {
                    what = "folder";
                    if (tv) {
                        int f = r.nextInt(Media.TV_COUNT);
                        send(ctx, target, "folder", r.nextInt(4) == 0 ? "" : Media.tvFolder(media, f).toString(), 0);
                        send(ctx, target, "play", f == 4 ? "1_wide.mp4" : f == 3 ? "phone.mp4" : f == 7 ? "Album/clip.mp4" : "clip.mp4", 0);
                    }
                }
                default -> {
                    what = "menu";
                    ctx.runOnClient(mc -> mc.gui.setScreen(new PauseScreen(true)));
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
        ctx.waitTicks(100);
        int screens = ctx.computeOnClient(mc -> TheaterClient.all().size());
        int ffNow = ctx.computeOnClient(mc -> Ffmpeg.running());
        // (each screen near you has at most one picture and one sound program; a moment more while one is being swapped)
        int limit = 2 * (Media.TV_COUNT + 1) + 6;
        check("random_actions_nothing_piles_up", worstFfmpeg <= limit && worstThreads <= limit && ffNow <= 2 * screens,
            "most ffmpegs at once=" + worstFfmpeg + " most threads=" + worstThreads + " now=" + ffNow + " for " + screens + " screens | " + trail);
        // and it still plays right afterwards
        send(ctx, "mode", "", 0);
        send(ctx, "width", "", 24);
        send(ctx, "volume", "", 80);
        stand(ctx, 0, base + 6, 30, 0, 0);
        send(ctx, "play", "b_flash.mkv", 3000);
        ctx.waitTicks(60);
        Playback p = playback(ctx);
        check("random_actions_then_plays", p != null && "".equals(p.status) && Math.abs(p.shownTime - serverPos()) < 0.4, p == null ? "none" : p.status + " shows " + p.shownTime + " at " + serverPos());
        if (tvsBuilt) {
            // the TVs back the way they were, and they play
            for (int i = 0; i < Media.TV_COUNT; i++) {
                send(ctx, tvPos(i), "folder", Media.tvFolder(media, i).toString(), 0);
                send(ctx, tvPos(i), "shape", "", 0);
                send(ctx, tvPos(i), "width", "", 3);
                send(ctx, tvPos(i), "mode", "", 0);
                send(ctx, tvPos(i), "volume", "", 80);
                send(ctx, tvPos(i), "play", i == 4 ? "1_wide.mp4" : i == 3 ? "phone.mp4" : i == 7 ? "Album/clip.mp4" : "clip.mp4", 0);
            }
            stand(ctx, 0, base + 6, TV_Z - 14, 0, 0);
            int waited = Checks.until(ctx, mc -> TheaterClient.all().stream().filter(q -> q.screen().isTv() && q.decoder() != null && q.hasPicture && q.status.isEmpty()).count() == Media.TV_COUNT, 200);
            check("random_actions_then_tvs_play", waited < 200, "after " + waited + " ticks");
        }
    }

    private void range(ClientGameTestContext ctx) {
        ensureTheater(ctx);
        send(ctx, "play", "b_flash.mkv", 0);
        ctx.waitTicks(40);
        stand(ctx, 0, base + 6, -600, 0, 0);
        ctx.waitTicks(60);
        check("far_away_stops", ctx.computeOnClient(mc -> TheaterClient.all().isEmpty() && Ffmpeg.running() == 0), "screens=" + ctx.computeOnClient(mc -> TheaterClient.all().size()) + " ffmpeg=" + ctx.computeOnClient(mc -> Ffmpeg.running()));
        stand(ctx, 0, base + 6, 30, 0, 0);
        ctx.waitTicks(60);
        Playback p = playback(ctx);
        check("coming_back_plays_where_it_is", p != null && p.uploads > 0 && Math.abs(p.shownTime - serverPos()) < 0.4, p == null ? "none" : p.shownTime + " at " + serverPos());
    }

    private void saveReload(ClientGameTestContext ctx) {
        ensureTheater(ctx);
        send(ctx, "width", "", 40);
        send(ctx, "volume", "", 66);
        send(ctx, "mode", "", 1);
        send(ctx, "play", "a_bars.mp4", 2000);
        if (tvsBuilt) {
            send(ctx, tvPos(2), "shape", "", 2);
            send(ctx, tvPos(2), "width", "", 5);
        }
        ctx.waitTicks(20);
        String before = sp.getServer().computeOnServer(this::state);
        double posBefore = serverPos();
        var save = sp.getWorldSave();
        sp.close();
        sp = null;
        sp = save.open();
        ctx.waitTicks(60);
        String after = sp.getServer().computeOnServer(this::state);
        check("save_reload_keeps_everything", before.equals(after) && before.contains("screen a_bars.mp4 w40 v66 m1") && before.contains("frames") && before.contains("speakers") && (!tvsBuilt || before.contains(Media.TV_COUNT + " tvs")),
            "before=[" + before + "] after=[" + after + "]");
        double posAfter = serverPos();
        // (mode 1: the video repeats, so where it is wraps round; what matters is that it's playing)
        check("save_reload_movie_goes_on", serverPlaying() && "a_bars.mp4".equals(serverVideo()), String.format(Locale.ROOT, "%.1f -> %.1f, playing=%s", posBefore, posAfter, serverPlaying()));
        stand(ctx, 0, base + 6, 30, 0, 0);
        ctx.waitTicks(60);
        Playback p = playback(ctx);
        BufferedImage after40 = cleanShot(ctx, "theater_after_reload");
        int[] mid = after40 == null ? null : Checks.project(ctx, sp.getServer().computeOnServer(s -> serverScreen(s).screenCenter()), after40);
        int colours = mid == null ? 0 : Checks.variety(after40, mid[0] - 250, mid[1] - 140, mid[0] + 250, mid[1] + 140);
        check("save_reload_plays", p != null && p.uploads > 0 && colours > 25, "colours on the screen: " + colours);
        if (tvsBuilt) {
            stand(ctx, 0, base + 6, TV_Z - 14, 0, 0);
            int waited = Checks.until(ctx, mc -> TheaterClient.all().stream().filter(q -> q.screen().isTv() && q.decoder() != null && q.hasPicture).count() == Media.TV_COUNT, 300);
            check("save_reload_tvs_play", waited < 300, "after " + waited + " ticks");
            ctx.waitTicks(20);
            cleanShot(ctx, "tvs_after_reload");
        }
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
        sb.append(sps.size()).append(" speakers ").append(sps.hashCode()).append("; ");
        List<String> tvs = new ArrayList<>();
        for (int i = 0; i < Media.TV_COUNT; i++) {
            TvBlockEntity tv = serverTv(s, i);
            if (tv != null) tvs.add(i + "=" + tv.folder + "|" + tv.video + "|" + tv.width + "|" + tv.shape + "|" + tv.volume + "|" + tv.mode + "|" + tv.playing);
        }
        sb.append(tvs.size()).append(" tvs ").append(tvs);
        return sb.toString();
    }

    /** With F3 held, letters are the game's own debug keys (F3 + V shows the version, say): the mod leaves its own alone then. */
    private void debugKeys(ClientGameTestContext ctx) {
        ensureTheater(ctx);
        closeScreen(ctx);
        ctx.getInput().holdKey(InputConstants.KEY_F3);
        ctx.waitTicks(2);
        ctx.getInput().pressKey(GalleryTheaterClient.GALLERY);
        ctx.waitTicks(4);
        boolean gallery = ctx.computeOnClient(mc -> mc.gui.screen() != null);
        closeScreen(ctx);
        ctx.getInput().pressKey(GalleryTheaterClient.THEATER);
        ctx.waitTicks(4);
        boolean controls = ctx.computeOnClient(mc -> mc.gui.screen() != null);
        closeScreen(ctx);
        ctx.getInput().releaseKey(InputConstants.KEY_F3);
        ctx.waitTicks(3);
        // (and without F3 they work, as checked all along; once more, right after)
        ctx.getInput().pressKey(GalleryTheaterClient.GALLERY);
        ctx.waitTicks(4);
        boolean after = ctx.computeOnClient(mc -> mc.gui.screen() instanceof GalleryScreen);
        closeScreen(ctx);
        check("debug_keys_left_alone", !gallery && !controls && after, "with F3 held: gallery opened=" + gallery + " controls opened=" + controls + "; without: gallery opened=" + after);
    }

    /** Everything can be crafted: the recipes were read by the game. */
    private void recipes(ClientGameTestContext ctx) {
        String all = sp.getServer().computeOnServer(s -> {
            StringBuilder sb = new StringBuilder();
            for (var r : s.getRecipeManager().getRecipes()) {
                String id = r.id().toString();
                if (id.contains("gallerytheater:")) sb.append(id).append(' ');
            }
            return sb.toString();
        });
        boolean ok = true;
        for (String item : List.of("picture_frame", "theater_screen", "tv", "speaker", "remote")) ok &= all.contains("gallerytheater:" + item);
        check("recipes_loaded", ok, all);
        // and they have their names (in your hand, in the inventory), not the game's fallback for a missing one
        List<String> names = ctx.computeOnClient(mc -> {
            List<String> l = new ArrayList<>();
            for (Item i : List.of(ModContent.PICTURE_FRAME_ITEM, ModContent.THEATER_SCREEN_ITEM, ModContent.TV_ITEM, ModContent.SPEAKER_ITEM, ModContent.REMOTE)) l.add(new ItemStack(i).getHoverName().getString());
            for (var b : List.of(ModContent.PICTURE_FRAME, ModContent.THEATER_SCREEN, ModContent.TV, ModContent.SPEAKER)) l.add(b.getName().getString());
            return l;
        });
        check("items_have_their_names", names.equals(List.of("Picture Frame", "Theater Screen", "TV", "Speaker", "Theater Remote", "Picture Frame", "Theater Screen", "TV", "Speaker")), names);
    }

    /** Nothing of the mod's went wrong quietly: no warning or error in the game's log names it (a recipe, a model, a texture, a sound...). */
    private void logIsClean(ClientGameTestContext ctx) {
        List<String> bad = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(ctx.computeOnClient(mc -> mc.gameDirectory.toPath().resolve("logs").resolve("latest.log")))) {
                if (line.contains("GT CHECK") || line.contains("GT NOTE")) continue;
                boolean loud = line.contains("/WARN]") || line.contains("/ERROR]") || line.contains("/FATAL]");
                String low = line.toLowerCase(Locale.ROOT);
                // (such messages name what they're about: "gallerytheater:block/tv", "gallerytheater.mixins.json", the mod's own log)
                if (loud && (low.contains("gallerytheater") || low.contains("gallery & theater"))) bad.add(line.length() > 220 ? line.substring(0, 220) : line);
            }
        } catch (Exception e) {
            bad.add("log unreadable: " + e);
        }
        check("log_is_clean", bad.isEmpty(), bad.size() + " lines" + (bad.isEmpty() ? "" : ": " + bad.subList(0, Math.min(4, bad.size()))));
    }

    /** The system's "choose a folder" window: on the test machine there's none to show, and it must say so, not hang or crash. */
    private void folderWindow(ClientGameTestContext ctx) {
        boolean[] answered = {false};
        Path[] picked = {null};
        ctx.runOnClient(mc -> FolderPicker.pick(mc, "Choose a folder", videos, p -> {
            answered[0] = true;
            picked[0] = p;
        }));
        int waited = 0;
        while (!answered[0] && waited < 200) {
            ctx.waitTick();
            waited++;
        }
        check("folder_window_answers", answered[0] && (picked[0] != null || !FolderPicker.problem.isEmpty()), "after " + waited + " ticks: picked=" + picked[0] + " problem=" + FolderPicker.problem + " answers=" + FolderPicker.answers);
    }
}
