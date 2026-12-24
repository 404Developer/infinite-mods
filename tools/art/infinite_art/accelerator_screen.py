"""Split field guides, a travelling pair of lights and a research orrery."""

import math

from . import pixel as px
from .advanced_screen import LILAC, WHITE, key, meter, page, prism, progress, sockets, spark
from .bank_screen import label
from .fuel_generator_screen import picture
from .instrument_screen import hub
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from .screen import paste, save
from .service_screen import AQUA, GOLD, GREEN, base, caption, chase, cycle, painted
from .solar_screen import glass, lamp, plate

FIELD = "Circuitry_Field_Accelerator"
LAB = "Circuitry_Quantum_Research"


def pulse(frame):
    """A pulse travels under the brass retaining hoops and around the return guide."""
    img = base()
    paste(img, plate(179, 31, FRAME, cut=10), 12, 9)
    paste(img, plate(171, 26, PEARL, 3, 9), 16, 11)
    paste(img, plate(153, 23, DEEP_TEAL, cut=8), 25, 12)
    paste(img, glass(142, 20), 31, 13)
    paste(img, plate(123, 6, PEARL, 3, 2), 40, 20)
    for x in (26, 164):
        paste(img, plate(14, 34, PEARL, 3, 4), x, 7)
        paste(img, plate(8, 23, AMBER, cut=2), x+3, 13)
        for i in range(4):
            paste(img, plate(18, 4, FRAME), x-2, 15+5*i)
    for y in (6, 34):
        paste(img, plate(120, 8, PEARL, 3, 2), 42, y)
        for i in range(8):
            px.rect(img, FRAME, 1, 49+14*i, y+2, 58+14*i, y+4)
    if frame:
        # Each point keeps the same distance from its predecessor at both bends.
        for i in range(38, -1, -1):
            travel = ((frame-1)*16 - i) % 256
            x, y = (38+travel, 17) if travel < 128 else (293-travel, 28)
            colour = EMERALD if i < 15 else VIOLET
            span = 2 if i < 8 else 1 if i < 24 else 0
            px.rect(img, colour, 3-(i//13), x, y-span, x, y+span)
            if i == 0:
                spark(img, x, y, EMERALD)
    for x in (51, 127):
        paste(img, plate(26, 9, FRAME, cut=3), x, 0)
        for y in (4, 31):
            paste(img, plate(28, 14, DEEP_TEAL, cut=3), x-1, y)
            for i in range(5):
                paste(img, plate(4, 16, AMBER), x+1+i*5, y-2)
            paste(img, plate(32, 6, PEARL), x-3, y+3)
            for dx in (0, 22):
                px.rivet(img, x+dx, y+5, FRAME)
            paste(img, lamp(14, 6, EMERALD if frame else FRAME), x+6, y+3)
        paste(img, plate(5, 27, FRAME), x+10, 9)
        paste(img, lamp(5, 22, VIOLET if frame else DEEP_TEAL), x+10, 12)
    chase(img, frame, frame, EMERALD)
    return painted(img)


def orbit(img, slope, angle, front, frame):
    """Draw one half of a tilted ring, then the other half in front of the sample."""
    for i in range(144):
        t = math.pi*(i/144 + int(not front))
        x = 102+round(34*math.cos(t))
        y = 21+round(slope*13*math.cos(t)+7*math.sin(t))
        px.put(img, FRAME, 0, x, y+1)
        px.put(img, AMBER if slope > 0 else PEARL, 3 if front else 1, x, y)
    a = angle if slope == 1 else math.pi - angle
    if (math.sin(a) >= 0) == front:
        x = 102+round(34*math.cos(a))
        y = 21+round(slope*13*math.cos(a)+7*math.sin(a))
        paste(img, hub(7, FRAME), x-3, y-3)
        paste(img, hub(5, EMERALD if frame else DEEP_TEAL), x-2, y-2)
        if frame:
            spark(img, x, y, EMERALD)


def orrery(frame):
    img = base()
    angle = cycle(frame)
    for x in (23, 146):
        paste(img, plate(35, 28, PEARL, 3, 5), x, 14)
        paste(img, plate(40, 10, DEEP_TEAL, cut=3), x-2, 33)
        paste(img, hub(25, FRAME), x+5, 12)
        paste(img, hub(19, PEARL, 3), x+8, 15)
        for i in range(7):
            a = i*math.pi/6
            px.put(img, FRAME, 0, x+17+round(7*math.cos(a)), 24-round(7*math.sin(a)))
        a = (1+.78*math.sin(angle+x))*math.pi/2 if frame else math.pi
        for r in range(7):
            px.put(img, DEEP_TEAL, 1, x+17+round(r*math.cos(a)), 24-round(r*math.sin(a)))
        paste(img, hub(5, AMBER), x+15, 22)
        for i in range(4):
            px.rect(img, FRAME, 0, x+3+8*i, 37, x+7+8*i, 40)
    paste(img, plate(83, 11, FRAME, cut=4), 60, 32)
    paste(img, plate(47, 10, DEEP_TEAL, cut=3), 78, 28)
    paste(img, lamp(32, 5, VIOLET if frame else FRAME), 86, 34)
    for side in (-1, 1):
        orbit(img, side, angle, False, frame)
    prism(img, 102, 19+round(3*math.sin(angle)), 11, 16, angle, VIOLET, frame)
    for side in (-1, 1):
        orbit(img, side, angle, True, frame)
    if frame:
        spark(img, 103+round(6*math.cos(angle)), 12+round(4*math.sin(angle)), VIOLET)
    chase(img, frame, frame)
    return painted(img)


def instruments(body, folder, research):
    yield "$M.@NameplateButton #ItemFaces {}"
    paste(body, glass(215, 21), 9, 80)
    yield label("Recipe", 14, 84, 119, 13, 16, LILAC)
    yield label("Index", 135, 84, 82, 13, 14, AQUA)
    yield key(folder, "Next", 224, 81, 67, "fieldLoop.next")
    if research:
        yield from sockets(body, ("Input1", "Input2", "Output"), 102,
                           ("fieldLab.a", "fieldLab.b", "panel.output"), (AQUA, LILAC, GREEN))
    else:
        yield from sockets(body, ("Input1", "Output"), 102,
                           ("fieldLoop.feed", "panel.output"), (AQUA, GREEN))
    paste(body, glass(282, 19), 9, 158)
    yield label("Ingredients", 13, 161, 155, 13, 14, WHITE)
    yield label("Product", 182, 161, 103, 13, 14, GREEN)
    for i in range(2):
        for j in range(-3, 4):
            x = 170+5*i-abs(j)
            px.rect(body, AMBER, 3, x, 167+j, x+1, 167+j)
    yield from progress(body, folder, 177, "panel.progress" if research else "fieldLoop.charge")
    width = 140 if research else 93
    for i, name in enumerate(("Run", "Stop")):
        button = key(folder, name, 10+i*width, 201, width, "panel."+name.lower(), True, AMBER if i else DEEP_TEAL)
        if research and name == "Run":
            # The page shows exactly one of these controls, including on initial open and after reload.
            for choice in (button, key(folder, "Prerequisite", 10, 201, width)):
                yield choice.replace("{\n", "{\n      Visible: false;\n", 1)
        else:
            yield button
    if not research:
        yield key(folder, "Reverse", 196, 201, 94)
    # Six rows of telemetry. The diagnostics stay visible while inspecting the player's inventory.
    if research:
        yield caption("TierLabel", "fieldLab.tier", 312, 138, 63, AQUA)
        yield label("Tier", 377, 138, 42, 12, 16, LILAC)
        save(lamp(45, 6, EMERALD), folder / "Milestone@2x.png")
        for i in range(2):
            x = 319+i*50
            paste(body, lamp(45, 6, FRAME), x, 152)
            yield picture(f"Milestone{i+1}", folder.name+"/Milestone", x, 152, 45, 6)
        for i, (field, text) in enumerate((("Access", "fieldLab.access"), ("Cost", "panel.cost"))):
            y = 162+i*16
            yield caption(field+"Label", text, 311, y, 46, AQUA)
            yield label(field, 359, y, 60, 12, 15, WHITE)
        px.rect(body, DEEP_TEAL, 1, 313, 195, 420, 195)
        yield caption("Hint1", "fieldLab.change", 311, 198, 111, GOLD, 13)
        yield label("Hint2", 311, 213, 111, 12, 13, WHITE)
    else:
        fields = (("Speed", "upgrades.speed"), ("Laps", "fieldLoop.laps"), ("Length", "fieldLoop.length"),
                  ("Detectors", "fieldLoop.detectors"), ("Direction", "fieldLoop.direction"), ("Cost", "panel.cost"))
        for i, (field, title) in enumerate(fields):
            y = 138 if i == 0 else 146+i*13
            yield caption(field+"Label", title, 312, y, 52, AQUA)
            yield label(field, 365, y, 55, 12, 14, GOLD if i < 2 else WHITE)
        # The single-shot program exchanges the cost readout for this smaller switch.
        yield """Button #Repeat {
      Anchor: (Left: 636, Top: 421, Width: 188, Height: 26);
      Visible: false;
      Style: (
        Default: (Background: "Circuitry_Field_Accelerator/Key93Amber.png"),
        Hovered: (Background: "Circuitry_Field_Accelerator/Key93AmberHovered.png"),
        Pressed: (Background: "Circuitry_Field_Accelerator/Key93AmberPressed.png"),
        Sounds: $C.@ButtonSounds
      );
      Label #RepeatText {
        Anchor: (Left: 8, Top: 1, Width: 172, Height: 24);
        Style: (FontSize: 14, RenderBold: true, TextColor: #f0f2f4, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
        Text: "";
      }
    }"""
        yield from meter(body, folder, "Pulse", 319, 151, 8, AMBER)
        # Local to each viewer. The flight monitor covers the energy figures, never the side keys.
        yield """Button #Readings {
  Anchor: (Left: 626, Top: 46, Width: 172, Height: 28);
  Visible: false;
  Style: (
    Default: (Background: "Circuitry_Field_Accelerator/Key93.png"),
    Hovered: (Background: "Circuitry_Field_Accelerator/Key93Hovered.png"),
    Pressed: (Background: "Circuitry_Field_Accelerator/Key93Pressed.png"),
    Sounds: $C.@ButtonSounds
  );
  Label #ReadingsText {
    Anchor: (Left: 6, Top: 1, Width: 160, Height: 26);
    Style: (FontSize: 14, RenderBold: true, TextColor: #f0f2f4, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
    Text: "";
  }
}
Group #FlightReport {
  LayoutMode: Full;
  Anchor: (Left: 620, Top: 101, Width: 226, Height: 157);
  Visible: false;
  Background: #10252b;
  Label #FlightItem {
    Anchor: (Left: 3, Top: 3, Width: 220, Height: 24);
    Style: (FontSize: 17, RenderBold: true, TextColor: #decaff, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
    Text: "";
  }
  Label #FlightSpeed {
    Anchor: (Left: 3, Top: 28, Width: 220, Height: 24);
    Style: (FontSize: 15, RenderBold: true, TextColor: #8aeea8, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
    Text: "";
  }
  Label #FlightGap {
    Anchor: (Left: 3, Top: 53, Width: 220, Height: 24);
    Style: (FontSize: 15, RenderBold: true, TextColor: #f0f2f4, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
    Text: "";
  }
  Label #FlightTurn {
    Anchor: (Left: 3, Top: 78, Width: 220, Height: 24);
    Style: (FontSize: 15, RenderBold: true, TextColor: #f0f2f4, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
    Text: "";
  }
  Label #FlightEvent {
    Anchor: (Left: 3, Top: 103, Width: 220, Height: 24);
    Style: (FontSize: 15, RenderBold: true, TextColor: #ffcf79, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
    Text: "";
  }
  Label #FlightPos {
    Anchor: (Left: 3, Top: 128, Width: 220, Height: 24);
    Style: (FontSize: 15, RenderBold: true, TextColor: #89e2dd, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
    Text: "";
  }
}"""


def build_accelerator_screens():
    page(FIELD, "fieldLoop", pulse, lambda img, folder: instruments(img, folder, False))
    page(LAB, "fieldLab", orrery, lambda img, folder: instruments(img, folder, True))


if __name__ == "__main__":
    build_accelerator_screens()
