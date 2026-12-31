# Notes for Claude (Gallery & Theater mod)

Fabric mod for Minecraft 26.3 (mod id `gallerytheater`, package `net.gallerytheater`).

Rules: every change ships with tests that would catch it breaking; a full in-game test passes and its pictures are
looked at before a jar is released; make the tests stricter whenever something slips through.

## Tests
- `src/test` LogicTest -> LocalTests (also runnable as a plain main): natural sort, ffmpeg's descriptions (rotation,
  anamorphic, album covers), EXIF orientation against Pillow, drag-drop copying, picture decoding (webp via ffmpeg),
  screen shapes and decode sizes (TVs: small and one thread), the limits that keep lots of TVs light (nearest N with
  no flapping, in view, range), the video decoder's timing/seek/pause with the game's own ffmpeg arguments, the
  sound's sync on a simulated sound card (+-0.02% and +-0.25% drift, with and without the OpenAL position, held back
  by the game), late-joining speakers, getting the Windows ffmpeg (GT_NET=1: the real download), ffmpeg cleanup.
  Needs ffmpeg + python3 Pillow.
- `src/gametest` GalleryTheaterTests: the real game under Xvfb with OpenGL (glxshim) and OpenAL's wave writer
  recording the sound (GT_WAV). Logs "GT CHECK name detail PASS/FAIL" and "GT NOTE SUMMARY". GT_SECTIONS runs only the
  named sections. Pictures to look at: gallery_*, frames_*, frame_*, theater_*, speakers_room, tvs_*, tv_*, ui_*.
- CI: `.github/workflows/test.yml` (started by hand: stage=build|full, mods=''|sodium|sodium+iris, sections, label,
  publish). Results (logs, pictures, verdicts.txt) go to the `results-<label>` branch. `probe.yml` prints javap
  signatures of game classes to `results-probe`.

## Things learned about Minecraft 26.3 (so they aren't learned twice)
- The game's window library is SDL3 (LWJGL 3.4.3): no GLFW, no tinyfd. Dropped files arrive at
  `MouseHandler.onDrop(long, List<String>)` -> `Screen.onFilesDrop(List<Path>)`; the folder window is
  `SDLDialog.SDL_ShowOpenFolderDialog`.
- A streaming sound takes 4 buffers of 1 s at once when it starts, then one per second: a tap's volume must be the
  sound instance's (a TickableSoundInstance), not baked into the samples, or it lags 3-4 s. The reach (attenuation
  distance) comes from the sound event in sounds.json (stream_8 .. stream_160), not from the volume.
- At most 8 streaming sounds play at once: the mod uses at most 6 (TheaterClient.MAX_SOUNDS).
- GUI screens are about 427x240 at the default scale (also on big monitors): layouts must fit that.
- Mouse buttons are SDL's: left 1, middle 2, right 3 (`InputConstants.MOUSE_BUTTON_LEFT`), not GLFW's 0 / 2 / 1. The
  test API's `pressMouse` takes the same numbers. (The first in-game run had every click handler comparing with 0:
  the tests click with the real mouse now, and place / right-click blocks like a player.)
- `RenderTypes.entityCutout` shades by the way a quad faces (a red picture came out #BC0607): pictures and screens that
  glow are drawn with `RenderTypes.text` (like maps: the texture's own colours); frames and bezels stay entityCutout.
- `Options.hideGui` is gone: test pictures for pixel checks are taken as a spectator (no hand, no hotbar).
- With F3 held, letters are the game's debug keys (they're KeyMappings in the DEBUG category): the mod ignores its own
  keys then.
- Iris 1.11.7 has I (its shader list): the gallery's key is U. Only the run with mods=sodium+iris could tell (the keys
  check compares with every key mapping in the game it runs in): a release needs that run too, not just the plain one.
