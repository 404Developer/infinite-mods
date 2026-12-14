"""Hard-edged pixel art from fixed ramps, the mods' palettes and the ways faces are painted.

Kinetic: enamel red and cobalt casings, polished brass for everything that moves, brushed steel and
graphite trim, copper windings, ivory dials and signal teal lamps.

Circuitry: pearl white steel in graphite frames, deep teal panels round the cells, emerald where
there is power, amber where there is danger, violet for small screens.

Signals pairs carbon housings with cool ceramic edges, scarlet cable and warm amber lamp glass.

Every texel is one colour of one ramp: nothing is blended, blurred or graded. Faces carry their own
light: a light line along their upper edges, a dark one along their lower edges and wherever parts
meet, the darkest tone in recesses, and small glints on metal and enamel. Big faces are broken into
tiles a tone apart, and into panels, seams, rivets and vents, so no flat patch is wider than 8x8.

Tones are indices into a ramp, darkest first. `key` is the guide's own swatch, the tone a material
is named for; painters work up and down from it.
"""

from __future__ import annotations

import numpy as np

FLAT_MAX = 8
"""The widest square of one colour a face may show, in texels."""


def rgb(hex_colour: str) -> np.ndarray:
    h = hex_colour.lstrip("#")
    return np.array([int(h[i : i + 2], 16) / 255.0 for i in (0, 2, 4)])


class Ramp:
    """One material's colours, darkest first."""

    def __init__(self, name: str, colours: list[str], key: int):
        self.name = name
        self.hex = tuple(c.upper() for c in colours)
        self.colours = np.array([rgb(c) for c in colours])
        self.key = key
        self.top = len(colours) - 1

    def tone(self, t) -> int:
        return int(min(max(int(t), 0), self.top))

    def __call__(self, t) -> np.ndarray:
        return self.colours[self.tone(t)]

    def map(self, tones) -> np.ndarray:
        """The colour of each tone in an array of them."""
        return self.colours[np.clip(np.asarray(tones).astype(int), 0, self.top)]

    def __repr__(self) -> str:
        return f"Ramp({self.name})"


# --- Kinetic -------------------------------------------------------------------------------------

RED = Ramp("Enamel Red", ["#590005", "#87000D", "#B21E1E", "#CA4D35", "#D57558"], 2)
COBALT = Ramp("Cobalt Blue", ["#051733", "#0B2A63", "#123D8F", "#235CA3", "#4376AC"], 2)
BRASS = Ramp("Polished Brass", ["#4E2F07", "#865715", "#C08922", "#D4AF37", "#EECB6A"], 3)
COPPER = Ramp("Copper", ["#5A2603", "#944804", "#B87333", "#CE9356", "#DCB17F"], 2)
STEEL = Ramp("Brushed Steel", ["#434549", "#66696E", "#8C8F94", "#A7ABB0", "#C0C4C9"], 2)
GRAPHITE = Ramp("Graphite", ["#0F1216", "#1D1F24", "#2B2E33", "#3F4348", "#54595E"], 2)
IVORY = Ramp("Ivory Enamel", ["#A19E8A", "#C9C3AF", "#F2E9D6", "#FFFAEC"], 2)
TEAL = Ramp("Signal Teal", ["#006183", "#008AA4", "#3CB4C4", "#9CE7E9"], 2)

KINETIC = (RED, COBALT, BRASS, COPPER, STEEL, GRAPHITE, IVORY, TEAL)

# --- Circuitry -----------------------------------------------------------------------------------

PEARL = Ramp("Pearl White / Light Steel", ["#8E9298", "#B7BCC2", "#D6D8DA", "#E6E8EA", "#F0F2F4"], 3)
FRAME = Ramp("Charcoal / Graphite", ["#1E2328", "#262B31", "#3A4046", "#4F565C", "#656D72"], 2)
DEEP_TEAL = Ramp("Deep Teal", ["#072B2C", "#0D4A49", "#136765", "#1C8682", "#2FA8A1"], 2)
EMERALD = Ramp("Emerald", ["#007659", "#00A571", "#25D48A", "#8AEEA8", "#DCFFDE"], 2)
AMBER = Ramp("Amber", ["#AB4200", "#D87800", "#FFB02E", "#FFC85B", "#FFDB8A"], 2)
VIOLET = Ramp("Violet", ["#5931D5", "#8B5CF6", "#AE7BFF", "#CA9CFF"], 1)

CIRCUITRY = (PEARL, FRAME, DEEP_TEAL, EMERALD, AMBER, VIOLET)

# --- Signals -------------------------------------------------------------------------------------

CARBON = Ramp("Carbon", ["#070D16", "#111925", "#192433", "#263446", "#3A4B60", "#566B81", "#8297AA"], 2)
CERAMIC = Ramp("Ceramic", ["#5E7188", "#879EB5", "#B9CDDD", "#D9E7F3", "#F2F8FF", "#FFFFFF"], 3)
SCARLET = Ramp("Scarlet", ["#390B19", "#78132D", "#B0112D", "#E91030", "#FF2444", "#FF5364", "#FF9DA7", "#FFF0F2"], 3)
CABLE_RED = Ramp("Red cable", ["#5C0B19", "#871026", "#B0112D", "#DB1124", "#F91421", "#FF3430"], 3)
# First light to crest. The whole conductor stays red and the border never changes.
CABLE_PULSE = (
    Ramp("Low pulse", ["#A41029", "#A9102B", "#B0112D", "#B6122C", "#BC132B", "#C21429", "#C81528", "#CF1627"], 2),
    Ramp("Warm pulse", ["#BA0D20", "#C30E21", "#CC0F22", "#D41023", "#DB1124", "#E41424", "#EB1824", "#F01E24"], 4),
    Ramp("Bright pulse", ["#CD0B19", "#D70C1A", "#E00E1C", "#EA101E", "#F31220", "#F91421", "#FE1D23", "#FF2924"], 5),
)
HONEY = Ramp("Honey glass", ["#24242A", "#37353B", "#514947", "#695849", "#7B6750", "#947C5E",
                             "#F4B753", "#FFD36B", "#FFE296", "#FFEBAF", "#FFF2C8", "#FFFAE4"], 6)
SIGNALS = (CARBON, CERAMIC, SCARLET, CABLE_RED, HONEY, *CABLE_PULSE)

# --- the game's metals ---------------------------------------------------------------------------

# What's made of a metal has the colours of its bars.
METALS = {
    ramp.name: ramp
    for ramp in (
        Ramp("Adamantite", ["#2B0114", "#4A0518", "#700A1A", "#96151F", "#C23A34"], 2),
        Ramp("Bronze", ["#4F371A", "#735C33", "#A28D5C", "#C7BC88", "#E3DCAE"], 2),
        Ramp("Cobalt", ["#141C3A", "#1E2F50", "#284B6D", "#376C90", "#5F8EAE"], 2),
        Ramp("Copper", ["#5A2211", "#833F20", "#B06437", "#D68A4D", "#F0B668"], 2),
        Ramp("Gold", ["#8F4A12", "#BA7916", "#DFAE20", "#F7D52E", "#FDEE68"], 2),
        Ramp("Iron", ["#454545", "#5D5D5C", "#7B7B7A", "#9A9A99", "#BABAB9"], 2),
        Ramp("Mithril", ["#8C9BB1", "#A9B9CB", "#C2D0DD", "#DAE4EC", "#F0F4F7"], 2),
        Ramp("Onyxium", ["#0A0412", "#170C22", "#2B1D3D", "#43315A", "#6A4E8A"], 2),
        Ramp("Prisma", ["#5F658E", "#7A8CB0", "#A3B2D2", "#B9DAE2", "#E2EEEA"], 2),
        Ramp("Silver", ["#7E7680", "#A09AA2", "#C4C0C5", "#E6E4E7", "#FCFCFD"], 2),
        Ramp("Thorium", ["#0E2E30", "#184739", "#286842", "#3F8C4B", "#6AB65C"], 2),
    )
}

ALL = KINETIC + CIRCUITRY + SIGNALS + tuple(METALS.values())


def _code(c: np.ndarray) -> int:
    v = np.round(np.asarray(c) * 255).astype(int)
    return int(v[0]) * 65536 + int(v[1]) * 256 + int(v[2])


_TONE_OF = {_code(r.colours[i]): (r, i) for r in ALL for i in range(len(r.colours))}


def palette(ramps) -> set[int]:
    return {_code(r.colours[i]) for r in ramps for i in range(len(r.colours))}


# --- tone maps -----------------------------------------------------------------------------------


def hash2(ix, iy, seed: int) -> np.ndarray:
    """A stable value in [0, 1) for each pair of whole numbers."""
    ix = np.asarray(ix, dtype=np.int64)
    iy = np.asarray(iy, dtype=np.int64)
    h = (ix * 374761393 + iy * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFF) / 65536.0


def tiles(u, v, seed: int, tw: int = 4, th: int = 2, p: float = 0.35, brick: bool = True, up: float = 0.5) -> np.ndarray:
    """-1, 0 or +1 for each texel: the surface cut into tw x th tiles (rows offset like brickwork),
    a share p of them a tone darker or lighter (`up` of those lighter). u and v are whole texel
    coordinates, on the face or in the model."""
    u = np.floor(np.asarray(u, dtype=float)).astype(np.int64)
    v = np.floor(np.asarray(v, dtype=float)).astype(np.int64)
    ty = np.floor_divide(v, th)
    off = (ty % 2) * (tw // 2) if brick else 0
    tx = np.floor_divide(u + off, tw)
    r = hash2(tx, ty, seed)
    return np.where(r < p * (1 - up), -1, np.where(r < p, 1, 0))


def grid(w: int, h: int) -> tuple[np.ndarray, np.ndarray]:
    """Texel coordinates on a face: x across, y down."""
    yy, xx = np.mgrid[0:h, 0:w]
    return xx, yy


def image(ramp: Ramp, tones) -> np.ndarray:
    tones = np.asarray(tones)
    img = np.ones(tones.shape + (4,))
    img[..., :3] = ramp.map(tones)
    return img


def fill(w: int, h: int, ramp: Ramp, tone: int) -> np.ndarray:
    return image(ramp, np.full((h, w), tone))


# --- details, painted onto an image --------------------------------------------------------------


def put(img: np.ndarray, ramp: Ramp, tone, x, y) -> np.ndarray:
    """Sets one texel, if it is on the face."""
    h, w = img.shape[:2]
    x, y = int(x), int(y)
    if 0 <= x < w and 0 <= y < h:
        img[y, x, :3] = ramp(tone)
    return img


def rect(img: np.ndarray, ramp: Ramp, tone, x0, y0, x1, y1) -> np.ndarray:
    """Fills from (x0, y0) to (x1, y1), inclusive, clipped to the face."""
    h, w = img.shape[:2]
    x0, x1 = max(0, int(x0)), min(w - 1, int(x1))
    y0, y1 = max(0, int(y0)), min(h - 1, int(y1))
    if x0 <= x1 and y0 <= y1:
        img[y0 : y1 + 1, x0 : x1 + 1, :3] = ramp(tone)
    return img


def border(img: np.ndarray, ramp: Ramp, x0, y0, x1, y1, top, left=None, bottom=None, right=None) -> np.ndarray:
    """An outline from (x0, y0) to (x1, y1), each side its own tone (left and bottom default to top)."""
    left = top if left is None else left
    bottom = top if bottom is None else bottom
    right = bottom if right is None else right
    rect(img, ramp, top, x0, y0, x1, y0)
    rect(img, ramp, left, x0, y0, x0, y1)
    rect(img, ramp, bottom, x0, y1, x1, y1)
    rect(img, ramp, right, x1, y0, x1, y1)
    return img


def inset(img: np.ndarray, ramp: Ramp, x0, y0, x1, y1, deep: int = 0, lip: int | None = None) -> np.ndarray:
    """The rim of a recessed panel: shadowed along its top and left, lit along its bottom and right."""
    lip = ramp.key + 1 if lip is None else lip
    return border(img, ramp, x0, y0, x1, y1, top=deep, left=deep, bottom=lip, right=lip)


def raised(img: np.ndarray, ramp: Ramp, x0, y0, x1, y1, light: int | None = None, dark: int | None = None) -> np.ndarray:
    """The rim of a raised plate: lit along its top and left, shadowed along its bottom and right."""
    light = ramp.top if light is None else light
    dark = max(0, ramp.key - 2) if dark is None else dark
    return border(img, ramp, x0, y0, x1, y1, top=light, left=light, bottom=dark, right=dark)


def rivet(img: np.ndarray, x, y, ramp: Ramp = BRASS) -> np.ndarray:
    """A 2x2 domed head with its top left at (x, y): caught by the light at its top left."""
    put(img, ramp, ramp.top, x, y)
    put(img, ramp, ramp.key, x + 1, y)
    put(img, ramp, ramp.key - 1, x, y + 1)
    put(img, ramp, 1, x + 1, y + 1)
    return img


def screw(img: np.ndarray, x, y, ramp: Ramp = PEARL) -> np.ndarray:
    """A 2x2 recessed screw head: dark, with a lit lower lip."""
    put(img, ramp, 0, x, y)
    put(img, ramp, 0, x + 1, y)
    put(img, ramp, 1, x, y + 1)
    put(img, ramp, 0, x + 1, y + 1)
    return img


def bolt(img: np.ndarray, x, y, ramp: Ramp = STEEL) -> np.ndarray:
    """A 3x3 hex head with its top left at (x, y)."""
    pattern = ((1, 3, 2), (3, 4, 2), (1, 2, 0))
    for j, row in enumerate(pattern):
        for i, t in enumerate(row):
            put(img, ramp, min(ramp.top, ramp.key - 2 + t), x + i, y + j)
    return img


def vent(img: np.ndarray, ramp: Ramp, x0, y0, x1, y1, pitch: int = 3) -> np.ndarray:
    """Louvres from (x0, y0) to (x1, y1): each slat lit along its top over a dark gap, in a dark frame."""
    for y in range(int(y0) + 1, int(y1)):
        k = (y - int(y0) - 1) % pitch
        tone = (ramp.key + 1, ramp.key - 1, 0)[k] if pitch == 3 else (ramp.key + 1 if k == 0 else (0 if k == pitch - 1 else ramp.key - 1))
        rect(img, ramp, tone, x0 + 1, y, x1 - 1, y)
    border(img, ramp, x0, y0, x1, y1, top=0, left=0, bottom=ramp.key + 1, right=ramp.key)
    return img


def glints(img: np.ndarray, ramp: Ramp, y, seed: int, every: int = 7, length: int = 2, tone: int | None = None, x0: int = 1, x1: int | None = None) -> np.ndarray:
    """Short bright dashes along a row: light catching a polished upper edge."""
    w = img.shape[1]
    x1 = w - 2 if x1 is None else x1
    tone = ramp.top if tone is None else tone
    x = x0 + int(hash2(seed, 3, seed) * every)
    while x <= x1:
        rect(img, ramp, tone, x, y, min(x + length - 1, x1), y)
        x += every + int(hash2(x, seed, 7) * 3)
    return img


# --- checks --------------------------------------------------------------------------------------


def _codes(img: np.ndarray) -> np.ndarray:
    c = np.round(np.clip(img[..., :3], 0, 1) * 255).astype(np.int64)
    return c[..., 0] * 65536 + c[..., 1] * 256 + c[..., 2]


def largest_flat(img: np.ndarray) -> tuple[int, int, int]:
    """(side, y, x) of the widest square of one colour, with (y, x) its bottom-right texel."""
    key = _codes(img)
    h, w = key.shape
    s = np.ones((h, w), dtype=int)
    best = (1, 0, 0) if h and w else (0, 0, 0)
    for y in range(1, h):
        row, up = key[y], key[y - 1]
        same = (row[1:] == row[:-1]) & (row[1:] == up[1:]) & (row[1:] == up[:-1])
        for x in np.nonzero(same)[0] + 1:
            v = 1 + min(s[y - 1, x], s[y, x - 1], s[y - 1, x - 1])
            s[y, x] = v
            if v > best[0]:
                best = (int(v), y, int(x))
    return best


def break_flats(img: np.ndarray, limit: int = FLAT_MAX) -> np.ndarray:
    """Steps a 2x2 tile a tone up (or down) in the middle of any patch of one colour wider than
    `limit`, until there is none: the tile-by-tile shift every big surface gets."""
    for _ in range(200):
        side, y, x = largest_flat(img)
        if side <= limit:
            break
        cy, cx = y - side // 2, x - side // 2
        code = int(_codes(img[cy : cy + 1, cx : cx + 1])[0, 0])
        ramp, tone = _TONE_OF.get(code, (None, 0))
        if ramp is None:
            break
        step = 1 if tone < ramp.top and (tone < ramp.key or tone == 0) else -1
        img[cy : cy + 2, cx : cx + 2, :3] = ramp(tone + step)
    return img


def off_palette(img: np.ndarray, ramps) -> int:
    """How many opaque texels are not a colour of the given ramps."""
    allowed = np.array(sorted(palette(ramps)))
    codes = _codes(img)[img[..., 3] > 0.5]
    return int((~np.isin(codes, allowed)).sum())
