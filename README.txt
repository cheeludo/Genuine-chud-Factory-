GALLERY & THEATER (a Fabric mod for Minecraft 26.3)
====================================================

WHAT'S IN IT
- Picture Frame: shows any picture from your gallery folder, 1 to 48 blocks wide, with a wood, gold,
  black, white or no frame, or as a slideshow of a whole folder.
- Theater Screen: a giant screen (4 to 96 blocks wide) that plays the videos in your videos folder,
  with sound.
- Speaker: for the theater. Place as many as you like; each one plays the theater's sound from where
  it stands, in sync with the picture. Sneak + right-click a speaker to make it play the left
  channel, the right channel or both.
- TV: a small screen (1 to 32 blocks) with its own folder of videos and its own built-in speakers.
  Place as many as you like; they all play at the same time, round and round through their folders.
  A TV takes the shape of its video: wide for wide videos, tall for phone videos.
- Theater Remote: right-click anywhere to get the controls of the nearest screen or TV.
They are in the creative menu (Functional Blocks) and can be crafted.

THE FOLDERS
- Pictures: Pictures\Minecraft Gallery        (change it in Settings)
- Theater:  Videos\Minecraft Theater          (change it in Settings)
- Each TV:  right-click the TV, press "Folder…" and choose any folder. Or drag a folder from
  Explorer onto the game window while the TV's controls are open.
EASIEST WAY TO ADD THINGS: drag pictures or videos from Explorer onto the Minecraft window.
Pictures go to the gallery, videos go to the theater's folder (or the TV's, if its controls are
open). A dropped folder becomes an album.

KEYS (change them in Options > Controls > Key Binds > Gallery & Theater)
- I: open the gallery (click a picture, then place a Picture Frame to hang it)
- V: the controls of the nearest theater screen or TV
- Right-click a frame, a screen or a TV (or anywhere on a big picture) to change it.

CONTROLS (theater and TVs)
⏮ previous   ⏪ 10s back   ⏸ pause / ▶ play   10s ⏩ forward   ⏭ next
Click the bar to jump anywhere. Space pauses, the arrow keys go back / forward 10 seconds.
"Videos" shows the list, "Size" changes the screen, "End" picks what happens when a video ends
(next / repeat / stop). The theater has "Link speakers" (every speaker within 48 blocks plays for
it); a TV has "Shape" (Auto / Wide / Tall) and "Folder…".
Videos pause while the game's menu is open (you can turn that off in Settings).

LOTS OF TVs
TVs are made to be light: small ones use small pictures, only the nearest TVs in view are actually
playing (the rest hold their picture and pick up when you look), and only the nearest few make sound.
In Settings: "TVs at once" (how many play at the same time, 16 to start with), "TV sound" (how far
a TV is heard), "TV picture", and "GPU decoding" (lets your graphics card read the videos, which is
much lighter on the processor; turn it off again if a video looks wrong).

VIDEOS NEED THE VIDEO PLAYER (ffmpeg, a free video tool)
One time only: open Settings (the gear in the controls, or the Settings button in the gallery) and
press "Get video player". It downloads ffmpeg into the game's config\gallerytheater folder.
Pictures work without it (except webp / heic / avif pictures, which also use it).
Plays mp4, mkv, mov, webm, avi and more; songs (mp3, m4a, flac...) play with a music note on the
screen. Pictures: jpg, png, webp, heic (iPhone), gif, bmp and more. Phone photos and phone videos
come out the right way up.

NEEDS: Minecraft 26.3, Fabric Loader, Fabric API. Works with Sodium and Iris.
