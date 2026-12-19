"""A brass timetable and a matching station sign. All positions are half-size UI units."""

from math import cos, pi
from pathlib import Path

from . import motor_screen as motor, pixel as px
from .control_screen import anchor, inset, label, plate
from .pixel import BRASS, COBALT, COPPER, GRAPHITE, RED, STEEL, TEAL
from .screen import LOOKS, box, clear, disc, paste, relief, save

ROOT = Path(__file__).resolve().parents[3] / "mods/kinetic/src/main/resources/Common/UI/Custom/Pages/Infinite"
PANEL = "Kinetic_Rail_Timetable"
TEXT = "%kinetic.customUI.timetable."
MINT, GOLD, WHITE = "#91f1ed", "#ffda7a", "#fff3da"
KEYS = {"Call": (198, 20, GRAPHITE), "Step": (22, 21, COBALT), "Small": (46, 21, COBALT),
        "Drop": (49, 21, RED), "Add": (51, 21, BRASS), "Action": (110, 21, COBALT),
        "Commit": (110, 21, BRASS)}


def train(index):
    """A miniature electric shuttle runs between two signal masts, slowing at both ends."""
    img = clear(244, 23)
    paste(img, plate(232, 5, STEEL, 2121, 2, 1), 6, 18)
    for x in range(9, 232, 7):
        px.rivet(img, x, 20, STEEL)
    for x, hold in ((8, index < 4 or index >= 13), (225, 5 <= index <= 11)):
        paste(img, plate(5, 12, BRASS, 2141, 2, 1), x + 3, 8)
        paste(img, plate(11, 14, GRAPHITE, 2140, 2, 2), x, 1)
        for i, lit in enumerate((hold, not hold)):
            lamp = RED if i == 0 else TEAL
            paste(img, relief(disc(5), lamp if lit else GRAPHITE, 2 if lit else 1, light=3, dark=0), x+3, 3+i*5)
    left = 22 + round(69 * (1 - cos(index * pi / 8)))
    for car, colour in enumerate((COBALT, RED)):
        x = left + car * 31
        paste(img, plate(32, 5, STEEL, 2182, 2, 1), x, 11)
        for dx in (4, 20):
            paste(img, relief(disc(7), GRAPHITE, 2, light=4, dark=0), x+dx, 12)
            px.rivet(img, x+dx+2, 14, BRASS)
        paste(img, plate(28, 10, colour, 2171), x+2, 4)
        paste(img, plate(24, 3, BRASS, 2111, 3, 1), x+4, 2)
        for dx in (5, 12, 19):
            paste(img, relief(box(6, 5, 1), TEAL, 1, light=3, dark=0), x+dx, 6)
        px.rect(img, BRASS, 3, x+3, 12, x+28, 12)
    img[:, :, 3] = img[:, :, :3].any(axis=2)
    return img


def case(w, h, name):
    img = clear(w, h)
    paste(img, plate(w-6, h-25, COBALT, 2131, 2, 5), 3, 20)
    paste(img, plate(w, 11, STEEL, 2137, 2, 3), 0, h-11)
    paste(img, plate(w-2, 26, COBALT, 2147, 2, 4), 1, 19)
    paste(img, plate(164, 18, BRASS, 2159, 3, 3), (w-164)//2, 23)
    for x in ((w-164)//2 + 5, (w+164)//2 - 8):
        px.screw(img, x, 30, BRASS)
    paste(img, motor._lamp(), 17, 28)
    for x in (5, w-14):
        paste(img, plate(9, h-62, STEEL, 2152, 2, 2), x, 47)
        for y in range(53, h-18, 18):
            px.rivet(img, x+3, y, STEEL)
    for y in (44, h-39):
        paste(img, plate(w, 5, BRASS, 2132, 3, 1), 0, y)
        for x in range(12, w-7, 21):
            px.rivet(img, x, y+1)
    paste(img, inset(w-34, 17), 17, h-31)
    if name:
        paste(img, inset(170, 24), 22, 60)
        paste(img, inset(170, 24), 22, 90)
        paste(img, plate(109, 25, COPPER, 2123, 2, 3), 204, 59)
        for x in (210, 302):
            px.screw(img, x, 70, COPPER)
    else:
        paste(img, inset(206, 192), 18, 54)
        paste(img, plate(133, 219, STEEL, 2153, 2, 4), 229, 54)
        paste(img, plate(129, 215, GRAPHITE, 2161, 2, 3), 231, 56)
        for y in (69, 91, 113, 135, 157, 179, 201, 223):
            paste(img, plate(198, 20, GRAPHITE, y*11, 1, 2), 22, y)
        paste(img, inset(123, 25), 234, 79)
        paste(img, inset(61, 22), 265, 192)
        for y in (60, 218):
            paste(img, plate(109, 4, BRASS, 2160, 2, 1), 241, y)
    return img


def key(key_id, kind, x, y, text="", extra="", *, hidden=False):
    w, h, material = KEYS[kind]
    path = PANEL + "/" + kind
    ink = "#3b2208" if material == BRASS else WHITE
    value = label(text, 0, 0, w, h, 15, ink, "" if text else f" #{key_id}Text") if not extra else extra
    visibility = "\n      Visible: false;" if hidden else ""
    return f"""Button #{key_id} {{
      {anchor(x, y, w, h)}{visibility}
      Style: (
        Default: (Background: "{path}.png"),
        Hovered: (Background: "{path}Hovered.png"),
        Pressed: (Background: "{path}Pressed.png"),
        Sounds: $C.@ButtonSounds
      );
      {value}
    }}"""


def panel(key_id, children):
    return "Group #" + key_id + " {\n      Visible: false;\n      LayoutMode: Full;\n      " + "\n      ".join(children) + "\n    }"


def entry(field, placeholder, x, y, w, length=18):
    visibility = " Visible: false;" if field == "Match" else ""
    return f"""TextField #{field} {{{visibility}
      {anchor(x, y, w, 20)}
      Padding: (Left: 10, Right: 10);
      Style: (FontSize: 17, TextColor: {WHITE});
      PlaceholderStyle: (FontSize: 15, TextColor: #adbdc9);
      PlaceholderText: {TEXT}{placeholder};
      MaxLength: {length};
    }}"""


def options():
    yield label(TEXT+"service", 23, 55, 196, 13, 14, GOLD)
    yield label("", 23, 69, 196, 20, 16, MINT, " #Service")
    yield entry("Title", "routeName", 23, 91, 196, 35)
    yield key("Rename", "Action", 35, 113, TEXT+"renameRoute")
    yield key("TrainName", "Small", 158, 113, TEXT+"nameTrain")
    yield label("", 23, 135, 196, 20, 16, MINT, " #Selected")
    yield entry("Target", "pattern", 23, 157, 196, 25)
    yield key("SetTarget", "Action", 35, 179, TEXT+"replace")
    yield key("SetMail", "Small", 158, 179, TEXT+"mail", hidden=True)
    yield key("Append", "Action", 66, 201, TEXT+"append")
    yield label(TEXT+"any", 23, 223, 82, 20, 14, GOLD)
    yield key("Crew", "Action", 109, 223)
    yield label(TEXT+"card", 236, 64, 120, 14, 14, GOLD)
    yield key("Write", "Action", 240, 80, TEXT+"write")
    yield key("Read", "Action", 240, 105, TEXT+"read")
    yield panel("Limit", [
        key("Checks", "Action", 240, 134),
        label(TEXT+"speed", 236, 162, 120, 19, 14, GOLD),
        key("Slower", "Step", 240, 192, "-"),
        label("", 265, 192, 61, 21, 17, MINT, " #Speed"),
        key("Faster", "Step", 329, 192, "+"),
        key("Skip", "Small", 240, 222, TEXT+"skip"),
        key("Reset", "Small", 304, 222, TEXT+"reset"),
        entry("TimeValue", "delay", 23, 248, 59, 3),
        key("Unit", "Small", 87, 248),
        key("SetDelay", "Add", 141, 248, TEXT+"apply"),
        key("Start", "Commit", 240, 248, TEXT+"start"),
    ])


def conditions():
    yield label("", 23, 55, 196, 13, 14, GOLD, " #ForStop")
    for i in range(8):
        yield key(f"Check{i}", "Call", 22, 69+22*i, hidden=True)
    yield key("ChecksBack", "Step", 22, 248, "‹", hidden=True)
    yield label(TEXT+"groups", 45, 249, 151, 22, 14, WHITE)
    yield key("ChecksNext", "Step", 197, 248, "›", hidden=True)
    yield label("", 236, 64, 120, 14, 14, GOLD, " #ValueHint")
    yield entry("Threshold", "value", 235, 81, 120, 9)
    yield f'Group {{ {anchor(235, 105, 120, 21)} Background: #141a25; }}'
    yield entry("Match", "filter", 235, 105, 120, 48)
    yield key("Kind", "Action", 240, 134)
    yield key("Compare", "Action", 240, 160)
    yield key("Logic", "Action", 240, 192, hidden=True)
    yield key("AddCheck", "Commit", 240, 223, TEXT+"addCheck", hidden=True)
    yield key("RemoveCheck", "Action", 240, 248, TEXT+"removeCheck", hidden=True)


def board():
    yield key("Tools", "Small", 285, 22)
    yield panel("RoutePanel", route_panel())
    yield panel("Options", options())
    yield panel("Conditions", conditions())


def route_panel():
    yield key("PrevPage", "Step", 24, 22, "<", hidden=True)
    yield label("", 46, 22, 31, 21, 15, WHITE, " #Page")
    yield key("NextPage", "Step", 77, 22, ">", hidden=True)
    # BlockScreen sends only visibility changes. Every conditional element starts hidden.
    # Keep room for an 18-character stop name without borrowing space from its task.
    columns = (("stop", "Station", 21, 119, WHITE), ("task", "Task", 140, 35, MINT),
               ("wait", "Delay", 175, 21, GOLD))
    for title, _, x, w, _ in columns:
        yield label(TEXT+title, 22+x, 55, w, 13, 14, GOLD)
    for i in range(8):
        children = [f'Group #Mark{i} {{ {anchor(2, 2, 4, 16)} Background: "{PANEL}/Mark.png"; Visible: false; }}',
                    label("", 6, 0, 15, 20, 14, GOLD, f" #Number{i}")]
        children.extend(label("", x, 0, w, 20, 14, colour, f" #{field}{i}")
                        for _, field, x, w, colour in columns)
        yield key(f"Row{i}", "Call", 22, 69+22*i, extra="\n      ".join(children), hidden=True)
    yield f"""Group #Empty {{
      {anchor(26, 136, 190, 18)}
      Visible: false;
      LayoutMode: Full;
      {label(TEXT+"empty", 0, 0, 190, 18, 16, MINT)}
    }}"""
    yield key("Add", "Add", 19, 250, TEXT+"add", hidden=True)
    yield key("Remove", "Drop", 72, 250, TEXT+"remove", hidden=True)
    yield key("Earlier", "Small", 125, 250, TEXT+"earlier", hidden=True)
    yield key("Later", "Small", 175, 250, TEXT+"later", hidden=True)
    editor = [
        label(TEXT+"destination", 236, 65, 120, 14, 14, GOLD),
        label("", 234, 80, 123, 23, 14, WHITE, " #Destination"),
        key("Previous", "Small", 240, 106, "<"),
        key("Next", "Small", 305, 106, ">"),
        label(TEXT+"condition", 236, 130, 120, 15, 14, GOLD),
        key("Mode", "Action", 240, 146),
        label(TEXT+"duration", 235, 175, 120, 14, 14, GOLD),
        key("Less", "Step", 240, 192, "-"),
        label("", 265, 192, 61, 21, 17, MINT, " #Duration"),
        key("More", "Step", 329, 192, "+")]
    yield "Group #Editor {\n      Visible: false;\n      LayoutMode: Full;\n      " + "\n      ".join(editor) + "\n    }"
    yield key("Repeat", "Action", 240, 224)
    yield key("Save", "Commit", 240, 248)


def sign(landing=False):
    yield label("", 24, 60, 166, 24, 18, MINT, " #Current")
    if landing:
        yield key("Doors", "Action", 203, 61)
    else:
        yield label(TEXT+"current", 214, 59, 88, 25, 15, WHITE)
    yield f"""TextField #Entry {{
      {anchor(23, 91, 121 if landing else 168, 22)}
      Padding: (Left: 10, Right: 10);
      Style: (FontSize: 18, TextColor: {WHITE});
      PlaceholderStyle: (FontSize: 16, TextColor: #adbdc9);
      PlaceholderText: {TEXT}placeholder;
      MaxLength: 18;
    }}"""
    if landing:
        yield entry("Code", "code", 149, 92, 42, 4)
    yield key("Save", "Commit", 203, 91, TEXT+"rename")


def controls(width, height, naming):
    for i in range(1, 17):
        yield f"""Group #Top{i} {{
      {anchor((width-244)//2, 0, 244, 23)}
      Background: "{PANEL}/Top{i}.png";
      Visible: false;
    }}"""
    yield label(TEXT+("sign" if naming else "title"), (width-138)//2, 23, 138, 18, 18, "#3b2208")
    yield f"""Button #Close {{
      {anchor(width-33, 24, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}"""
    yield from sign() if naming else board()
    yield label("", 19, height-31, width-38, 17, 15, MINT, " #Notice")


def build_timetable_screen():
    folder = ROOT / PANEL
    for i in range(16):
        save(train(i), folder / f"Top{i+1}@2x.png")
    for size, (width, height, material) in KEYS.items():
        for look in LOOKS:
            tone = 2 + int(material == BRASS) + int(look == "Hovered") - int(look == "Pressed")
            cap = plate(width, height, material, 2181+width, tone, 2)
            save(cap, folder / f"{size}{look}@2x.png")
    save(relief(box(4, 16, 1), TEAL, 2, light=3, dark=0), folder / "Mark@2x.png")
    for title, width, height, naming in ((PANEL, 380, 317, False), (PANEL+"_Stop", 334, 163, True)):
        front = "Sign" if naming else "Board"
        save(case(width, height, naming), folder / f"{front}@2x.png")
        body = "\n\n    ".join(controls(width, height, naming))
        layout = f"""// tools/art/infinite_art/timetable_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {width*2}, Height: {height*2});
    Background: "{PANEL}/{front}.png";

    {body}
  }}
}}
"""
        station = layout
        if naming:
            station = layout.replace(label(TEXT+"current", 214, 59, 88, 25, 15, WHITE),
                                     key("Assembly", "Action", 203, 61))
            works = panel("Workshop", [
                key("Mark", "Action", 23, 91),
                key("Mount", "Commit", 140, 91, TEXT+"mount"),
                key("One", "Add", 140, 91, TEXT+"mount", hidden=True),
                key("Whole", "Add", 199, 91, hidden=True),
                key("Recover", "Commit", 140, 91, hidden=True),
                key("Lower", "Small", 263, 91, TEXT+"lower")
            ])
            works += "\n    " + panel("Routing", [
                key("Install", "Commit", 23, 91, TEXT+"install"),
                key("Gate", "Small", 145, 91),
                key("Uninstall", "Action", 203, 91, TEXT+"uninstall")
            ])
            station = station.replace(key("Save", "Commit", 203, 91, TEXT+"rename"),
                                      key("Save", "Commit", 203, 91, TEXT+"rename") + "\n    " + works)
        (ROOT / f"{title}.ui").write_text(station, encoding="utf-8", newline="\n")
        if naming:
            landing = layout.replace("\n\n    ".join(sign()), "\n\n    ".join(sign(landing=True)))
            landing = landing.replace("kinetic.customUI.timetable.", "kinetic.customUI.landing.")
            (ROOT / "Kinetic_Landing_Name.ui").write_text(landing, encoding="utf-8", newline="\n")
            tag = layout.replace(key("Save", "Commit", 203, 91, TEXT+"rename"),
                                 key("Save", "Add", 203, 91, TEXT+"rename") + "\n\n    " +
                                 key("Blank", "Small", 261, 91, TEXT+"blank"))
            tag = tag.replace("kinetic.customUI.timetable.", "kinetic.customUI.address.")
            tag = tag.replace("MaxLength: 18;", "MaxLength: 25;")
            choices = panel("Suggestions", [
                key("Back", "Step", 39, 166, extra=label("‹", 0, 0, 22, 21, 22, WHITE)),
                key("Suggest", "Call", 68, 166),
                key("Forward", "Step", 273, 166, extra=label("›", 0, 0, 22, 21, 22, WHITE))
            ])
            tag = tag.replace("Anchor: (Width: 668, Height: 326);", """Anchor: (Width: 668, Height: 382);
    Group {
      LayoutMode: Full;
      Anchor: (Top: 0, Left: 0, Width: 668, Height: 326);""")
            tag = tag.removesuffix("  }\n}\n") + "    }\n    " + choices + "\n  }\n}\n"
            (ROOT / "Kinetic_Address_Tag.ui").write_text(tag, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    build_timetable_screen()
