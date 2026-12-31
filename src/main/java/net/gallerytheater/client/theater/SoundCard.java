package net.gallerytheater.client.theater;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.gallerytheater.GalleryTheater;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;

/**
 * Asks the sound card (OpenAL) how far it has played one of our sounds, so the speakers can stay exactly on the
 * video's clock. The game doesn't offer this, so it's found by looking inside its sound engine; if that ever fails the
 * speakers fall back to timing the game's requests (a little less exact).
 */
@Environment(EnvType.CLIENT)
public final class SoundCard {
    private static boolean looked, broken;
    private static Field engineField, mapField, channelField, sourceField;
    /** Tests: does it work in this game? */
    public static volatile String state = "unknown";

    private SoundCard() {
    }

    private static Field find(Class<?> in, java.util.function.Predicate<Field> p, String prefer) {
        Field best = null;
        for (Class<?> c = in; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !p.test(f)) continue;
                if (best == null || f.getName().equals(prefer)) best = f;
            }
        }
        if (best != null) best.setAccessible(true);
        return best;
    }

    /** {buffers queued, frames played into them}, or null if it can't tell. */
    static long[] where(Minecraft mc, SoundInstance sound) {
        if (broken) return null;
        try {
            Object manager = mc.getSoundManager();
            if (!looked) {
                looked = true;
                engineField = find(manager.getClass(), f -> f.getType().getSimpleName().equals("SoundEngine"), "soundEngine");
                if (engineField == null) throw new IllegalStateException("no sound engine");
            }
            Object engine = engineField.get(manager);
            if (mapField == null) {
                mapField = find(engine.getClass(), f -> Map.class.isAssignableFrom(f.getType()) && f.getName().equals("instanceToChannel"), "instanceToChannel");
                if (mapField == null) {
                    // (by what's in it: our sound, with a channel handle)
                    for (Class<?> c = engine.getClass(); c != null && mapField == null; c = c.getSuperclass()) {
                        for (Field f : c.getDeclaredFields()) {
                            if (Modifier.isStatic(f.getModifiers()) || !Map.class.isAssignableFrom(f.getType())) continue;
                            f.setAccessible(true);
                            Object m = f.get(engine);
                            if (m instanceof Map<?, ?> map && map.get(sound) != null && map.get(sound).getClass().getSimpleName().contains("Handle")) {
                                mapField = f;
                                break;
                            }
                        }
                    }
                }
                if (mapField == null) return null; // (not playing yet: try again later)
            }
            Object handle = ((Map<?, ?>) mapField.get(engine)).get(sound);
            if (handle == null) return null;
            if (channelField == null) {
                channelField = find(handle.getClass(), f -> f.getType().getSimpleName().equals("Channel"), "channel");
                if (channelField == null) throw new IllegalStateException("no channel in " + handle.getClass().getName());
            }
            Object channel = channelField.get(handle);
            if (channel == null) return null;
            if (sourceField == null) {
                sourceField = find(channel.getClass(), f -> f.getType() == int.class, "source");
                if (sourceField == null) throw new IllegalStateException("no source in " + channel.getClass().getName());
            }
            int source = sourceField.getInt(channel);
            if (source == 0) return null;
            int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
            int offset = AL10.alGetSourcei(source, AL11.AL_SAMPLE_OFFSET);
            if (AL10.alGetError() != AL10.AL_NO_ERROR) return null;
            if (!state.equals("working")) {
                state = "working";
                GalleryTheater.LOGGER.info("[gallerytheater] speakers follow the sound card's own clock");
            }
            return new long[]{queued, offset};
        } catch (Throwable t) {
            broken = true;
            state = "off: " + t;
            GalleryTheater.LOGGER.info("[gallerytheater] can't ask the sound card where it is ({}); speakers time themselves", t.toString());
            return null;
        }
    }
}
