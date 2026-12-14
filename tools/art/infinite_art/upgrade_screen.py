"""The instrument strip between a machine's side switches and its inventory.

Run python -m tools.art.infinite_art.upgrade_screen to draw the strip and update its six layouts.
"""

from pathlib import Path
from textwrap import indent

from . import pixel as px
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import box, paste, relief, save, symbol, tiled, well

MACHINES = ("Powered_Furnace", "Pulverizer", "Grinder", "Foundry", "Assembler", "Centrifuge")
STRIP = "Circuitry_Upgrades/Strip"
WIDTH, HEIGHT = 288, 18

# The symbol, the name, the count in its metal socket and the effective value.
ARROWS = (
    "##...##...",
    "###..###..",
    ".###..###.",
    "..###..###",
    "..###..###",
    ".###..###.",
    "###..###..",
    "##...##...",
)
BOLT = (
    "....###..",
    "...###...",
    "..###....",
    ".#######.",
    "#######..",
    "...###...",
    "..###....",
    "..##.....",
)
CELLS = (
    "##########",
    "#........#",
    "#.##.#.#.#",
    "#.##.#.#.#",
    "#.##.#.#.#",
    "#.##.#.#.#",
    "#........#",
    "##########",
)

# All coordinates here are in texels. The layout uses twice as many screen units.
METERS = (
    ("speed", "SpeedModules", "SpeedFactor", ARROWS, DEEP_TEAL, "#89e2dd", 5, 42, 79),
    ("efficiency", "EfficiencyModules", "WorkCost", BOLT, AMBER, "#ffcf79", 83, 130, 174),
    ("capacitors", "Capacitors", "ModuleCapacity", CELLS, EMERALD, "#8aeea8", 178, 227, 285),
)


def strip():
    img = relief(box(WIDTH, HEIGHT, 2), FRAME, tiled(WIDTH, HEIGHT, 3181, 2, p=.2),
                 light=4, dark=0, rim=(FRAME, 0))
    paste(img, well(WIDTH - 4, HEIGHT - 4, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4), 1), 2, 2)
    for x in (79, 174):
        paste(img, relief(box(3, 14), FRAME, 2, light=4, dark=0), x, 2)
        for y in (4, 12):
            px.rivet(img, x, y, FRAME)
    for _, _, _, icon, ramp, _, x, count, _ in METERS:
        paste(img, symbol(icon, ramp, (4, 3, 2)), x, 5)
        # Light along the upper edge of the fitted count. Keep all type on plain glass.
        paste(img, well(13, 12, FRAME, 1, (FRAME, 0), (FRAME, 4), 1), count, 3)
        px.rect(img, ramp, 3, count + 2, 4, count + 10, 4)
        px.put(img, PEARL, 3, count + 2, 4)
    return img


def label(name, x, width, size, colour, text='""'):
    return f"""Label #{name} {{
  Anchor: (Left: {2*x}, Top: 8, Width: {2*width}, Height: 20);
  Style: (FontSize: {size}, RenderBold: true, TextColor: {colour}, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 11);
  Text: {text};
}}"""


def readout():
    labels = []
    for key, name, value, _, _, colour, x, count, end in METERS:
        labels.append(label(name + "Label", x + 11, count - x - 12, 13, "#d6d8da", "%circuitry.customUI.upgrades." + key))
        labels.append(label(name, count + 1, 11, 14, "#f0f2f4"))
        labels.append(label(value, count + 14, end - count - 15, 14, colour))
    rows = indent("\n\n".join(labels), "  ")
    return f"""Group #Upgrades {{
  LayoutMode: Full;
  Anchor: (Left: 12, Top: 370, Width: {2*WIDTH}, Height: {2*HEIGHT});
  Background: "{STRIP}.png";
  Visible: false;

{rows}
}}"""


def save_all(pages):
    save(strip(), pages / (STRIP + "@2x.png"))


def update_layout(path):
    """Replace only the instrument strip, leaving each machine's own controls and art alone."""
    text = path.read_text(encoding="utf-8")
    start = "// Begin upgrade_screen.py"
    end = "// End upgrade_screen.py"
    before, after = text.split(start)
    _, after = after.split(end)
    margin = before.rsplit("\n", 1)[-1]
    block = start + "\n" + indent(readout(), margin) + "\n" + margin + end
    result = before + block + after
    if result != text:
        path.write_text(result, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    folder = Path(__file__).resolve().parents[3] / "mods/circuitry/src/main/resources/Common/UI/Custom/Pages/Infinite"
    save_all(folder)
    for machine in MACHINES:
        update_layout(folder / f"Circuitry_{machine}.ui")
