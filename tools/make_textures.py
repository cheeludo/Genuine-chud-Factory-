"""Draws the mod's textures (block faces, the remote, the screen's idle pictures, the icon)."""
import os, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter

A = sys.argv[1] if len(sys.argv) > 1 else "src/main/resources/assets/gallerytheater"
T = os.path.join(A, "textures")
for d in ("block", "item", "misc", "screen"):
    os.makedirs(os.path.join(T, d), exist_ok=True)

def save(img, path):
    img.save(os.path.join(T, path))

def font(size, bold=False):
    for f in ("/usr/share/fonts/opentype/inter/Inter-SemiBold.otf" if bold else "/usr/share/fonts/opentype/inter/Inter-Regular.otf",
              "/usr/share/fonts/truetype/google-fonts/ofl/opensans/OpenSans[wdth,wght].ttf"):
        if os.path.exists(f):
            return ImageFont.truetype(f, size)
    return ImageFont.load_default()

# white (tinted in code for frames and bezels)
save(Image.new("RGBA", (16, 16), (255, 255, 255, 255)), "misc/white.png")

# ---- picture frame: wood border, a tiny landscape inside
im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
d = ImageDraw.Draw(im)
wood = [(92, 58, 34), (110, 70, 40), (80, 50, 29)]
for y in range(16):
    for x in range(16):
        d.point((x, y), wood[(x * 3 + y * 7) % 3] + (255,))
d.rectangle([2, 2, 13, 13], fill=(140, 196, 235, 255))           # sky
d.polygon([(2, 13), (6, 7), (9, 11), (11, 9), (13, 12), (13, 13)], fill=(76, 140, 84, 255))  # hills
d.rectangle([10, 3, 11, 4], fill=(250, 226, 120, 255))           # sun
save(im, "block/picture_frame.png")
im = Image.new("RGBA", (16, 16), (70, 44, 26, 255))
save(im, "block/picture_frame_back.png")

# ---- theater screen: its wall mount (the block itself), and a little cinema for the inventory
save(Image.new("RGBA", (16, 16), (30, 30, 34, 255)), "block/theater_screen_side.png")
im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
d = ImageDraw.Draw(im)
d.rectangle([2, 2, 13, 12], fill=(16, 16, 20, 255))                       # the dark of the hall
d.rectangle([3, 3, 12, 10], fill=(232, 236, 244, 255))                    # the lit screen
d.polygon([(6, 4), (6, 9), (10, 6.5)], fill=(60, 150, 215, 255))          # play
for x in (0, 1, 2, 13, 14, 15):                                            # curtains
    d.line([(x, 1), (x, 13)], fill=(150, 30, 42, 255) if x % 2 == 0 else (112, 20, 32, 255))
d.rectangle([0, 0, 15, 1], fill=(172, 40, 52, 255))                        # the valance
d.line([(0, 2), (15, 2)], fill=(120, 24, 36, 255))
for x in range(1, 15, 3):                                                  # a row of seats
    d.rectangle([x, 13, x + 1, 15], fill=(58, 60, 72, 255))
save(im, "item/theater_screen.png")

# ---- TV: its small wall mount (the block itself), and its picture for the inventory
save(Image.new("RGBA", (16, 16), (26, 26, 30, 255)), "block/tv_mount.png")
im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
d = ImageDraw.Draw(im)
d.rectangle([1, 3, 14, 11], fill=(16, 16, 20, 255), outline=(52, 54, 62, 255))
d.rectangle([2, 4, 13, 10], fill=(28, 44, 66, 255))
d.polygon([(6, 5), (6, 9), (10, 7)], fill=(90, 180, 230, 255))
d.rectangle([7, 12, 8, 12], fill=(52, 54, 62, 255))
d.rectangle([4, 13, 11, 13], fill=(52, 54, 62, 255))
save(im, "item/tv.png")

# ---- speaker: dark cabinet, a cone and a tweeter
def cabinet():
    im = Image.new("RGBA", (16, 16), (34, 34, 38, 255))
    d = ImageDraw.Draw(im)
    for y in range(16):
        for x in range(16):
            if (x + y) % 5 == 0:
                d.point((x, y), (40, 40, 45, 255))
    return im, d
im, d = cabinet()
d.ellipse([3, 6, 12, 15], fill=(18, 18, 20, 255), outline=(70, 72, 80, 255))
d.ellipse([6, 9, 9, 12], fill=(90, 92, 100, 255))
d.ellipse([6, 1, 9, 4], fill=(18, 18, 20, 255), outline=(70, 72, 80, 255))
d.point((7, 2), (150, 180, 210, 255))
save(im, "block/speaker_front.png")
im, d = cabinet()
save(im, "block/speaker_side.png")

# ---- remote
im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
d = ImageDraw.Draw(im)
d.rounded_rectangle([5, 1, 10, 14], radius=2, fill=(42, 44, 50, 255), outline=(20, 20, 24, 255))
d.rectangle([7, 2, 8, 3], fill=(230, 80, 80, 255))
for y in (5, 7, 9):
    d.point((6, y), (180, 186, 196, 255)); d.point((9, y), (180, 186, 196, 255))
d.polygon([(7, 11), (7, 13), (9, 12)], fill=(90, 180, 230, 255))
save(im, "item/remote.png")

# ---- the screen's own pictures (16:9)
W, H = 1024, 576
def base():
    im = Image.new("RGB", (W, H))
    px = im.load()
    for y in range(H):
        for x in range(W):
            t = ((x - W / 2) ** 2 + (y - H / 2) ** 2) ** 0.5 / (W * 0.6)
            v = int(26 - 16 * min(1, t))
            px[x, y] = (v, v, v + 3)
    return im
def centered(d, y, text, f, fill):
    w = d.textlength(text, font=f)
    d.text(((W - w) / 2, y), text, font=f, fill=fill)

im = base(); d = ImageDraw.Draw(im)
d.ellipse([W/2 - 70, H/2 - 120, W/2 + 70, H/2 + 20], outline=(90, 180, 230), width=6)
d.polygon([(W/2 - 22, H/2 - 92), (W/2 - 22, H/2 - 8), (W/2 + 44, H/2 - 50)], fill=(90, 180, 230))
centered(d, H/2 + 50, "Theater Screen", font(44, True), (236, 238, 242))
centered(d, H/2 + 110, "Right-click the screen, or press V, to pick a video", font(26), (155, 163, 174))
save(im, "screen/idle.png")

im = base(); d = ImageDraw.Draw(im)
d.rounded_rectangle([W/2 - 110, H/2 - 150, W/2 + 110, H/2 - 20], radius=12, outline=(90, 180, 230), width=6)
d.polygon([(W/2 - 20, H/2 - 118), (W/2 - 20, H/2 - 52), (W/2 + 34, H/2 - 85)], fill=(90, 180, 230))
centered(d, H/2 + 30, "TV", font(64, True), (236, 238, 242))
centered(d, H/2 + 120, "Right-click to choose its folder of videos", font(30), (155, 163, 174))
save(im, "screen/idle_tv.png")

im = base(); d = ImageDraw.Draw(im)
d.ellipse([W/2 - 60, H/2 - 120, W/2 + 60, H/2], outline=(242, 196, 109), width=6)
d.rectangle([W/2 - 5, H/2 - 98, W/2 + 5, H/2 - 40], fill=(242, 196, 109))
d.rectangle([W/2 - 5, H/2 - 28, W/2 + 5, H/2 - 18], fill=(242, 196, 109))
centered(d, H/2 + 40, "Can't play this video", font(44, True), (236, 238, 242))
centered(d, H/2 + 100, "Open the controls (V) to see why", font(26), (155, 163, 174))
save(im, "screen/missing.png")

im = base(); d = ImageDraw.Draw(im)
d.ellipse([W/2 - 60, H/2 - 40, W/2 - 10, H/2], fill=(90, 180, 230))
d.ellipse([W/2 + 20, H/2 - 60, W/2 + 70, H/2 - 20], fill=(90, 180, 230))
d.rectangle([W/2 - 16, H/2 - 140, W/2 - 8, H/2 - 20], fill=(90, 180, 230))
d.rectangle([W/2 + 62, H/2 - 160, W/2 + 70, H/2 - 40], fill=(90, 180, 230))
d.polygon([(W/2 - 16, H/2 - 140), (W/2 + 70, H/2 - 160), (W/2 + 70, H/2 - 136), (W/2 - 16, H/2 - 116)], fill=(90, 180, 230))
centered(d, H/2 + 50, "Playing sound", font(44, True), (236, 238, 242))
save(im, "screen/audio.png")

im = base(); d = ImageDraw.Draw(im)
for i in range(3):
    cx = W/2 + (i - 1) * 60
    d.ellipse([cx - 14, H/2 - 14, cx + 14, H/2 + 14], fill=(90, 180, 230) if i == 1 else (60, 110, 140))
save(im, "screen/loading.png")

# ---- the mod's icon
im = Image.new("RGBA", (128, 128), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
d.rounded_rectangle([6, 14, 122, 90], radius=10, fill=(22, 24, 28, 255), outline=(60, 64, 72, 255), width=3)
d.polygon([(52, 36), (52, 70), (82, 53)], fill=(90, 180, 230, 255))
d.rounded_rectangle([14, 96, 50, 122], radius=4, fill=(92, 58, 34, 255))
d.rectangle([19, 101, 45, 117], fill=(140, 196, 235, 255))
d.polygon([(19, 117), (28, 106), (36, 113), (45, 108), (45, 117)], fill=(76, 140, 84, 255))
d.rounded_rectangle([84, 96, 110, 124], radius=4, fill=(40, 40, 46, 255))
d.ellipse([89, 106, 105, 122], fill=(18, 18, 20, 255), outline=(90, 92, 100, 255), width=2)
im.save(os.path.join(A, "icon.png"))
print("textures written")
