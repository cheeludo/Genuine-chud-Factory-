"""Writes the mod's JSON assets (block states, models, items, loot tables, recipes, sounds, language)."""
import json, os, sys

R = sys.argv[1] if len(sys.argv) > 1 else "src/main/resources"
A = os.path.join(R, "assets/gallerytheater")
D = os.path.join(R, "data/gallerytheater")

def w(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")

ROT = {"north": 0, "east": 90, "south": 180, "west": 270}
GUI = {"gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.625, 0.625, 0.625]}}

def panel(z0, front, side):
    """A thin panel at the back of the block (facing north)."""
    faces = {f: {"texture": "#side"} for f in ("south", "east", "west", "up", "down")}
    faces["north"] = {"texture": "#front"}
    return {"textures": {"front": front, "side": side, "particle": side},
            "elements": [{"from": [0, 0, z0], "to": [16, 16, 16], "faces": faces}], "display": GUI}

blocks = ["picture_frame", "theater_screen", "tv", "speaker"]
for b in blocks:
    w(f"{A}/blockstates/{b}.json", {"variants": {f"facing={f}": ({"model": f"gallerytheater:block/{b}"} | ({"y": r} if r else {})) for f, r in ROT.items()}})
    w(f"{D}/loot_table/blocks/{b}.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"gallerytheater:{b}"}],
                                                                                 "conditions": [{"condition": "minecraft:survives_explosion"}]}]})

w(f"{A}/models/block/picture_frame.json", panel(15, "gallerytheater:block/picture_frame", "gallerytheater:block/picture_frame_back"))
w(f"{A}/models/block/theater_screen.json", panel(14, "gallerytheater:block/theater_screen", "gallerytheater:block/theater_screen_side"))
# a TV's block is just its small wall mount: the picture (drawn by the mod, any shape) always covers it
w(f"{A}/models/block/tv.json", {"textures": {"all": "gallerytheater:block/tv_mount", "particle": "gallerytheater:block/tv_mount"},
                               "elements": [{"from": [5, 5, 14], "to": [11, 11, 16], "faces": {f: {"texture": "#all"} for f in ("north", "south", "east", "west", "up", "down")}}]})
sp = {f: {"texture": "#side", "uv": [2, 0, 14, 16]} for f in ("south", "east", "west")}
sp["north"] = {"texture": "#front", "uv": [2, 0, 14, 16]}
sp["up"] = {"texture": "#side", "uv": [2, 2, 14, 14]}
sp["down"] = {"texture": "#side", "uv": [2, 2, 14, 14]}
w(f"{A}/models/block/speaker.json", {"textures": {"front": "gallerytheater:block/speaker_front", "side": "gallerytheater:block/speaker_side", "particle": "gallerytheater:block/speaker_side"},
                                    "elements": [{"from": [2, 0, 2], "to": [14, 16, 14], "faces": sp}], "display": GUI})

# items: the blocks as they are, except the TV (a flat picture of one) and the remote
for b in ("picture_frame", "theater_screen", "speaker"):
    w(f"{A}/items/{b}.json", {"model": {"type": "minecraft:model", "model": f"gallerytheater:block/{b}"}})
for i in ("tv", "remote"):
    w(f"{A}/models/item/{i}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"gallerytheater:item/{i}"}})
    w(f"{A}/items/{i}.json", {"model": {"type": "minecraft:model", "model": f"gallerytheater:item/{i}"}})

# one streaming sound event per reach (how far it carries, in blocks): the game takes the reach from the event
w(f"{A}/sounds.json", {f"stream_{r}": {"sounds": [{"name": "fabric-sound-api-v1:empty", "stream": True, "attenuation_distance": r}]} for r in range(8, 161, 4)})

w(f"{A}/lang/en_us.json", {
    "block.gallerytheater.picture_frame": "Picture Frame",
    "block.gallerytheater.theater_screen": "Theater Screen",
    "block.gallerytheater.tv": "TV",
    "block.gallerytheater.speaker": "Speaker",
    "item.gallerytheater.remote": "Theater Remote",
    "key.category.gallerytheater.main": "Gallery & Theater",
    "key.gallerytheater.gallery": "Open the gallery",
    "key.gallerytheater.theater": "Screen controls (nearest theater screen or TV)"})

def shapeless(name, ingredients, count):
    w(f"{D}/recipe/{name}.json", {"type": "minecraft:crafting_shapeless", "category": "misc", "ingredients": ingredients, "result": {"id": f"gallerytheater:{name}", "count": count}})
shapeless("picture_frame", ["minecraft:item_frame", "minecraft:paper"], 2)
shapeless("theater_screen", ["minecraft:black_concrete", "minecraft:black_concrete", "minecraft:glass_pane", "minecraft:redstone"], 1)
shapeless("tv", ["minecraft:glass_pane", "minecraft:redstone", "minecraft:black_dye"], 2)
shapeless("speaker", ["minecraft:note_block", "minecraft:iron_ingot"], 2)
shapeless("remote", ["minecraft:stone_button", "minecraft:redstone", "minecraft:iron_nugget"], 1)
print("assets written")
