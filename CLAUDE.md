# Notes for Claude (Gallery & Theater mod)

Fabric mod for Minecraft 26.3 (mod id `gallerytheater`, package `net.gallerytheater`).

Rules: every change ships with tests that would catch it breaking; a full in-game test passes and its pictures are
looked at before a jar is released; make the tests stricter whenever something slips through.

## Tests
- `src/test` LogicTest -> LocalTests (also runnable as a plain main): natural sort, ffmpeg's descriptions (rotation,
  anamorphic, album covers), EXIF orientation against Pillow, drag-drop copying, picture decoding (webp via ffmpeg),
  the video decoder's timing/seek/pause, the sound's sync on a simulated sound card (+-0.02% and +-0.25% drift, with
  and without the OpenAL position), late-joining speakers, ffmpeg cleanup. Needs ffmpeg + python3 Pillow.
- `src/gametest` GalleryTheaterTests: the real game under Xvfb with OpenGL (glxshim) and OpenAL's wave writer
  recording the sound (GT_WAV). Logs "GT CHECK name detail PASS/FAIL" and "GT NOTE SUMMARY". GT_SECTIONS runs only the
  named sections. Pictures to look at: gallery_*, frames_*, frame_*, theater_*, speakers_room, ui_*.
- CI: `.github/workflows/test.yml` (started by hand: stage=build|full, mods=''|sodium|sodium+iris, sections, label,
  publish). Results (logs, pictures, verdicts.txt) go to the `results-<label>` branch. `probe.yml` prints javap
  signatures of game classes to `results-probe`.
