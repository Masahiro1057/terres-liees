"""
Generates the provisional blueprints of the trading post (phase 2, step 11a), levels 1 to 5, in the
"Terres Liees" style pack: src/main/resources/blueprints/terresliees/terresliees/.

They are deliberately simple (a platform that grows with each level, with the hut in the middle) and are meant
to be replaced by real blueprints scanned in game with Structurize's scan tool. Run from the project folder:
    python tools/generate_tradingpost_blueprints.py
"""
import gzip
import json
import struct
import zlib
from pathlib import Path

PACK_DIR = Path("src/main/resources/blueprints/terresliees/terresliees")
CATEGORY = "commerce"
HUT = "terresliees:blockhuttradingpost"
BUILDING_TYPE = "terresliees:tradingpost"
SCHEMATIC = "tradingpost"
MC_DATA_VERSION = 3955  # Minecraft 1.21.1

# --- Minimal NBT writer (big endian, gzip-compressed, like Structurize) ---
END, BYTE, SHORT, INT, STRING, LIST, COMPOUND, INT_ARRAY = 0, 1, 2, 3, 8, 9, 10, 11


class Tag:
    def __init__(self, kind, value, element_kind=None):
        self.kind, self.value, self.element_kind = kind, value, element_kind


def byte(v): return Tag(BYTE, v)
def short(v): return Tag(SHORT, v)
def int_(v): return Tag(INT, v)
def string(v): return Tag(STRING, v)
def compound(**entries): return Tag(COMPOUND, entries)
def list_(kind, items): return Tag(LIST, items, kind)
def int_array(values): return Tag(INT_ARRAY, values)


def encode_string(text):
    data = text.encode("utf-8")
    return struct.pack(">H", len(data)) + data


def encode_payload(tag):
    k, v = tag.kind, tag.value
    if k == BYTE: return struct.pack(">b", v)
    if k == SHORT: return struct.pack(">h", v)
    if k == INT: return struct.pack(">i", v)
    if k == STRING: return encode_string(v)
    if k == INT_ARRAY: return struct.pack(">i", len(v)) + b"".join(struct.pack(">i", x) for x in v)
    if k == LIST:
        kind = tag.element_kind if v else END
        return struct.pack(">bi", kind, len(v)) + b"".join(encode_payload(x) for x in v)
    if k == COMPOUND:
        out = b""
        for name, child in v.items():
            out += struct.pack(">b", child.kind) + encode_string(name) + encode_payload(child)
        return out + b"\x00"
    raise ValueError(k)


def write_nbt(path, root):
    data = struct.pack(">b", COMPOUND) + encode_string("") + encode_payload(root)
    path.write_bytes(gzip.compress(data))


def pos(x, y, z): return compound(x=int_(x), y=int_(y), z=int_(z))


# --- Blocks ---
FENCE = ("minecraft:oak_fence", {"east": "false", "north": "false", "south": "false", "west": "false", "waterlogged": "false"})
LANTERN = ("minecraft:lantern", {"hanging": "false", "waterlogged": "false"})
BARREL = ("minecraft:barrel", {"facing": "up", "open": "false"})


def design(level):
    """Returns (size, blocks) where blocks maps (x, y, z) -> (name, properties)."""
    side = 3 + 2 * level  # 5, 7, 9, 11, 13
    size = (side, 3, side)
    center = side // 2
    blocks = {}
    for x in range(side):
        for z in range(side):
            border = x in (0, side - 1) or z in (0, side - 1)
            floor = "minecraft:stone_bricks" if border and level >= 3 else "minecraft:oak_planks"
            blocks[(x, 0, z)] = (floor, {})
    blocks[(center, 1, center)] = (HUT, {"facing": "north"})
    corners = [(0, 0), (0, side - 1), (side - 1, 0), (side - 1, side - 1)]
    if level >= 2:
        for x, z in corners:
            blocks[(x, 1, z)] = FENCE
    if level >= 3:
        for x, z in corners:
            blocks[(x, 2, z)] = LANTERN
    if level >= 4:
        for dx in (-2, 2):
            blocks[(center + dx, 1, center)] = BARREL
    if level >= 5:
        for dz in (-2, 2):
            blocks[(center, 1, center + dz)] = BARREL
    return size, blocks, (center, 1, center)


def blueprint(level):
    (sx, sy, sz), blocks, anchor = design(level)
    palette = [("minecraft:air", {})]
    index = {}
    shorts = []
    for y in range(sy):  # Structurize order: y, then z, then x
        for z in range(sz):
            for x in range(sx):
                state = blocks.get((x, y, z), ("minecraft:air", {}))
                key = (state[0], tuple(sorted(state[1].items())))
                if state[0] == "minecraft:air":
                    shorts.append(0)
                    continue
                if key not in index:
                    index[key] = len(palette)
                    palette.append(state)
                shorts.append(index[key])
    if len(shorts) % 2:
        shorts.append(0)
    packed = [((shorts[i] << 16) | (shorts[i + 1] & 0xFFFF)) - (1 << 32 if shorts[i] >= 0x8000 else 0)
              for i in range(0, len(shorts), 2)]

    name = f"{SCHEMATIC}{level}"
    ax, ay, az = anchor
    hut_data = compound(
        id=string("minecolonies:colonybuilding"),
        x=short(ax), y=short(ay), z=short(az),
        type=string(BUILDING_TYPE),
        colony=int_(0), mirror=byte(0), main=byte(0), inWarehouse=byte(0),
        version=int_(0), tagSIze=int_(0), Item=string(""), style=string(""),
        inventory=list_(COMPOUND, [compound(empty=byte(1)) for _ in range(27)]),
        blueprintDataProvider=compound(
            schematicName=string(name),
            corner1=pos(-ax, -ay, -az),
            corner2=pos(sx - 1 - ax, sy - 1 - ay, sz - 1 - az),
            posTagMap=list_(COMPOUND, [])),
    )
    palette_tags = []
    for block_name, props in palette:
        entry = {"Name": string(block_name)}
        if props:
            entry["Properties"] = compound(**{k: string(v) for k, v in props.items()})
        palette_tags.append(Tag(COMPOUND, entry))
    return compound(
        version=byte(1),
        mcversion=int_(MC_DATA_VERSION),
        name=string(name),
        size_x=short(sx), size_y=short(sy), size_z=short(sz),
        palette=list_(COMPOUND, palette_tags),
        blocks=int_array(packed),
        tile_entities=list_(COMPOUND, [hut_data]),
        entities=list_(COMPOUND, []),
        required_mods=list_(STRING, [string("minecolonies"), string("terresliees")]),
        optional_data=compound(structurize=compound(primary_offset=pos(ax, ay, az))),
    )


def png(width, height, pixel):
    """A tiny PNG, for the pack icon."""
    raw = b"".join(b"\x00" + b"".join(bytes(pixel(x, y)) for x in range(width)) for y in range(height))

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


def main():
    (PACK_DIR / CATEGORY).mkdir(parents=True, exist_ok=True)
    pack = {
        "icon": "icon.png",
        "name": "Terres Li\u00e9es",
        "authors": ["Terres Li\u00e9es"],
        "desc": "B\u00e2timents de l'addon Terres Li\u00e9es (plans provisoires).",
        "mods": ["structurize", "minecolonies", "terresliees"],
        "version": "1",
        "pack-format": "1",
    }
    (PACK_DIR / "pack.json").write_text(json.dumps(pack, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (PACK_DIR / "icon.png").write_bytes(png(16, 16, lambda x, y: (40, 160, 70) if (x + y) % 5 else (230, 200, 60)))
    for level in range(1, 6):
        path = PACK_DIR / CATEGORY / f"{SCHEMATIC}{level}.blueprint"
        write_nbt(path, blueprint(level))
        print("written", path)


if __name__ == "__main__":
    main()
