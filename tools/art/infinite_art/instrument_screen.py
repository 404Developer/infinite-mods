"""Shared faceplate, energy display and animation export for the field machines and turbine."""

from pathlib import Path

import numpy as np

from . import machine_screen as machine, pixel as px
from .bank_screen import label
from .fuel_generator_screen import finish, picture
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import clear, disc, paste, relief, save, well
from .solar_screen import anchor, lamp, plate

PAGES = Path(__file__).resolve().parents[3] / "mods/circuitry/src/main/resources/Common/UI/Custom/Pages/Infinite"
WORDS = "%circuitry.customUI."
FRAMES = machine.TOP_FRAMES
STEPS = 12


def hub(size, metal=FRAME, tone=2):
    return relief(disc(size), metal, tone, light=4, dark=1, rim=(FRAME, 0))


def rail(width, height, colour, glow):
    """Recessed strip with a travelling indicator and amber catches at either end."""
    img = plate(width, height, FRAME, 2, 3)
    paste(img, plate(width - 14, height - 2, PEARL, 3, 2), 7, 0)
    paste(img, well(width - 24, height - 6, FRAME, 1, (FRAME, 0), (PEARL, 4)), 12, 2)
    for x in range(16, width - 17, 5):
        tone = (x // 5 - glow) % 8
        px.rect(img, colour if glow else FRAME, max(1, 4 - tone) if glow else 2, x, 4, x+3, height-7)
    for x in (4, width - 15):
        paste(img, plate(11, height, AMBER, 2, 2), x, 0)
        paste(img, lamp(7, height - 4, FRAME), x+2, 2)
        px.rivet(img, x+4, height//2 - 1, FRAME)
    return img


def level_cell(width, height, colour):
    """A lit part of a recessed glass tube."""
    img = px.fill(width, height, colour, 2)
    for x, tone in ((0, 1), (1, 3), (2, 4), (width-2, 3), (width-1, 1)):
        px.rect(img, colour, tone, x, 0, x, height-1)
    if colour is DEEP_TEAL:
        px.rect(img, DEEP_TEAL, 4, 3, 0, width-2, 0)
        px.put(img, EMERALD, 4, 2, 0)
    return img


def tank(img, x, y, width, step):
    """The bottom division starts at x, y. Every third mark spans the rim."""
    top = y - (STEPS - 1) * step
    paste(img, plate(width+6, STEPS*step + 5, PEARL, 3, 2), x-3, top-3)
    paste(img, well(width+2, STEPS*step + 1, FRAME, 0, (FRAME, 0), (FRAME, 4)), x-1, top-1)
    for i in range(STEPS):
        py = y - i * step
        px.rect(img, DEEP_TEAL, 1, x, py, x + width - 1, py + step - 2)
        if i % 3 == 2:
            px.rect(img, PEARL, 0, x + width - 3, py, x + width - 1, py)


def levels(name, field, x, y, width, step):
    for i in range(STEPS):
        yield picture(f"{field}{i+1}", f"{name}/{field}", x, y - i*step, width, step-1)


def power(generator=False):
    for i in range(6):
        yield f"$M.@Digit #Digit{i+1} {{ @Left = {machine.digit_x(i)*2}; }}"
    yield "$M.@Comma #Comma {}"
    yield "$M.@Capacity #Capacity {}"
    fields = ("Made", "Out") if generator else ("In", "Used")
    group = "generator." if generator else "machine."
    for field, y, colour in zip(fields, (94, 106), ("#8aeea8", "#ffb02e")):
        yield f"$M.@Rate {{ @Left = 332; @Top = {y*2}; @Color = {colour}; @Text = {WORDS}{group}{field.lower()}; }}"
        yield label(field, 198, y, 63, 12, 14, "#d3dee3", "End")
    yield "$M.@Status #Status {}"
    for i, side in enumerate(("Top", "Bottom", "Left", "Right", "Front", "Back")):
        yield f"$M.@Side #{side}Side {{ @Name = {WORDS}sides.{side.lower()}; @Left = {68+78*i}; }}"


def poses(folder, body, frames, save_frame=save):
    """Bake stationary ends into the faceplate so only the moving rectangle occupies atlas space."""
    frames = np.stack([finish(frame) for frame in frames])
    _, h, w, _ = frames.shape
    offset = (body.shape[1] - w) // 2
    changing = np.any(frames != frames[0], axis=(0, 3))
    ys, xs = np.nonzero(changing)
    x0, x1, y0, y1 = xs.min(), xs.max()+1, ys.min(), ys.max()+1
    # Small icons use denser textures. Keep the header in the large picture class.
    if (x1-x0) * (y1-y0) <= 64 * 64:
        x0, x1, y0, y1 = 0, w, 0, h
    frozen = frames[0].copy()
    frozen[y0:y1, x0:x1] = 0
    paste(body, frozen, offset, 0)
    for i, frame in enumerate(frames):
        key = "Top" + str(i or "Idle")
        tile = frame[y0:y1, x0:x1]
        assert np.array_equal(paste(frozen.copy(), tile, x0, y0), frame)
        save_frame(tile, folder / f"{key}@2x.png")
        yield picture(key, f"{folder.name}/{key}", offset + x0, y0, x1 - x0, y1 - y0)


def write_page(pages, name, title, header, cabinet, controls, save_frame=save):
    """The cabinet begins at the same height below the lid for all five instruments."""
    folder = pages / name
    frames = [header(i) for i in range(FRAMES + 1)]
    rise = len(frames[0]) - machine.LID[0]
    body = paste(clear(300, len(cabinet)+rise), finish(cabinet), 0, rise)
    tops = "\n    ".join(poses(folder, body, frames, save_frame))
    save_frame(body, folder / "Front@2x.png")
    rows = "\n      ".join(row.replace("\n", "\n  ") for row in controls)
    button = ""
    if name in ("Circuitry_Rune_Loom", "Circuitry_Augmentation_Station", "Circuitry_Research_Station"):
        button = "$M.@NameplateButton #ItemFaces {}\n      "
    elif name in ("Circuitry_Archive", "Circuitry_Transmission_Pole"):
        button = "$M.@NameplateButton #OpenHistory { @Text = %circuitry.customUI.history.open; }\n      "
    elif name == "Circuitry_Block_Breaker":
        button = ("$M.@NameplateButton #Uproot { Visible: false; }\n      "
                  "$M.@NameplateButton #Liquids { Visible: false; }\n      ")
    elif name == "Circuitry_Block_Placer":
        button = "$M.@NameplateButton #Bridge {}\n      "
    elif name == "Circuitry_Steam_Turbine":
        button = "$M.@NameplateButton #Condense {}\n      "
    elif name == "Circuitry_Mining_Laser":
        button = "$M.@NameplateButton #RunMode { Visible: false; }\n      "
    layout = f"""// tools/art/infinite_art/instrument_screen.py
$C = "../../Common.ui";
$M = "Circuitry_Machine.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: 600, Height: {len(body)*2});
    Background: "{name}/Front.png";
    {tops}
    Group {{
      LayoutMode: Full;
      {anchor(0, rise, 300, len(cabinet))}
      $M.@Title {{ @Text = {WORDS}{title}.title; }}
      {button}$M.@Close #Close {{}}
      {rows}
    }}
  }}
}}
"""
    (pages / (name + ".ui")).write_text(layout, encoding="utf-8", newline="\n")
