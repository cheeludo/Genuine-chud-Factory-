# Gallery & Theater

A Fabric mod for Minecraft 26.3.

- **Picture Frames** that show your own pictures (1 to 48 blocks wide, five frame styles, slideshows). Drag pictures
  from your file manager onto the game window to add them; the gallery screen handles thousands of them. Pick one,
  then place frames in a row: each shows the next picture, so a whole folder goes up quickly.
- A **Theater Screen** (4 to 96 blocks wide) that plays the videos in a folder you choose, with previous / back 10 s /
  pause / forward 10 s / next, a seek bar, volume, and next / repeat / stop at the end.
- **Speakers** for the theater: as many as you like, each playing its sound from where it stands, in sync with the
  picture (left, right or both channels).
- **TVs**: small screens, each with its own folder of videos and built-in sound. Lots of them can play at once: they
  decode small, only the nearest ones in view decode at all, and only the nearest few make sound. A TV takes the shape
  of its video (wide or tall).
- A **Theater Remote**.

Videos are read by [ffmpeg](https://ffmpeg.org), which runs as its own program next to the game. The mod looks for
`config/gallerytheater/ffmpeg(.exe)` and then for `ffmpeg` on the PATH; on Windows, Settings has a "Get video player"
button that downloads it.

See [README.txt](README.txt) for the player's guide.

## Building and testing

`./gradlew build` builds the jar and runs the logic tests (they need `ffmpeg` and Python with Pillow on the PATH).
`./gradlew runClientGameTest` runs the in-game test (see `.github/workflows/test.yml` for the display, OpenGL and
sound-recording setup it uses in CI).

## License

MIT
