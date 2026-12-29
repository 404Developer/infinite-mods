"""Produce the optional pearl scheme from the same controls, anchors and asset references."""
from pathlib import Path
import re

from infinite_art import pixel as px
from infinite_art.model import save_png

SOURCE = Path(__file__).resolve().parents[2] / "mods/lattice/src/main/resources/Common/UI/Custom"
LAYOUTS = ("Pages/Infinite/Lattice_Console", "Pages/Infinite/Lattice_Guide",
           "Pages/Infinite/Lattice_NetworkTool", "Pages/Infinite/Lattice_Research",
           "Hud/Infinite/Lattice_Compass", "Pages/Infinite/Lattice_Settings",
           "Pages/Infinite/Lattice_WorkArea", "Pages/Infinite/Lattice_Standby")
COLOR = re.compile(r"#[a-fA-F0-9]{6}\b")
LIGHT = {
    "d3d6db": "173c50", "121d2a": "ffffff", "1b283a": "e1edf2",
    "117281": "116b7b", "128597": "10778a", "135963": "135963",
    "ad2136": "ad2136", "ffffff": "ffffff",
    "091621": "091621", "34dcf5": "34dcf5",
    "101d28": "f6f9fb", "0e1a27": "f6f9fb", "0b1d2b": "f2fafc",
    "182b37": "e1edf2", "1a2d3c": "e1edf2", "203848": "deebf0", "243443": "ffffff",
    "234353": "cee3eb", "33677a": "afe8f1", "132832": "94cbd8",
    "d6dce1": "879da9", "d7dee2": "879da9", "335564": "8daab8",
    "eff9ff": "122c3b", "f1f6fa": "082536", "deebf6": "153345", "e3edf1": "152a39",
    "9cdbec": "1c495a", "91acbf": "475f70", "93f6ff": "004b60",
    "ffac63": "873900", "ffb066": "873900", "ffc980": "873900",
    "ff872d": "e96916", "51eaff": "006278", "60eaff": "03596d", "64e3f7": "006278", "11c4c9": "11c4c9",
    "112637": "c0d6df", "345064": "93b2bd", "41657a": "7895a0", "8aaab7": "4d7183",
    "26bedc": "00819b", "59f1ff": "005870", "5eeaff": "007289", "6eeaff": "00586d",
    "bad3e0": "1c495a", "d8eff7": "123242", "e4fdff": "123242", "edfaff": "0c2636", "f0fcff": "0c2636",
}


def palette(overrides=None):
    """Merge an optional older palette with session-independent defaults."""
    result = LIGHT.copy()
    for key, value in (overrides or {}).items():
        if key.lower() not in LIGHT or not re.fullmatch("[a-fA-F0-9]{6}", value):
            raise ValueError(f"Invalid palette entry {key!r}")
        result[key.lower()] = value.lower()
    return result


def light_sprite(path):
    """Insert the variant name before the last extension, if present."""
    name = Path(path)
    return name.with_name(name.stem + "Light" + name.suffix).as_posix()


def light_page(source, overrides=None):
    colors = palette(overrides)
    body = COLOR.sub(lambda match: "#" + colors[match.group(0)[1:].lower()], source)
    body = body.replace("Background: #006278", "Background: #00a7be")
    body = re.sub(r'\(TexturePath: "\.\./\.\./Common/ContainerHeaderNoRunes.png", [^)]*\)', "#cee3eb", body)
    body = re.sub(r'\(TexturePath: "\.\./\.\./Common/Container(?:Full)?Patch.png", [^)]*\)', "#e1edf2", body)
    body = body.replace('(TexturePath: "../../Common/Buttons/Secondary.png", Border: 12)', '#cee3eb')
    body = body.replace("Style: $C.@SecondaryButtonStyle;", "Style: (Default: (Background: #cee3eb), "
                        "Hovered: (Background: #afe8f1), Pressed: (Background: #94cbd8), Sounds: $C.@ButtonSounds);")
    body = body.replace("../Memories/SlotDefault.png", "Lattice/Slot.png")
    return body.replace("Lattice/Slot.png", light_sprite("Lattice/Slot.png"))


def render(common, overrides=None):
    root = common / "UI/Custom"
    slot = px.fill(48, 48, px.PEARL, 3)
    px.border(slot, px.PEARL, 0, 0, 47, 47, 0, 1, 4, 4)
    px.rect(slot, px.TEAL, 2, 0, 0, 6, 1)
    save_png(slot, root / light_sprite("Pages/Infinite/Lattice/Slot.png"))
    for path in LAYOUTS:
        source = (SOURCE / (path + ".ui")).read_text(encoding="utf8")
        body = light_page(source, overrides)
        target = root / (path + "_Light.ui")
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(body, encoding="utf8", newline="\n")


if __name__ == "__main__":
    render(SOURCE.parent.parent)
