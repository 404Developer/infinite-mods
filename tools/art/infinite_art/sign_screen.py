"""Use the workshop clipboard's ruled paper and brass keys for a short sign."""
from .control_screen import anchor, button, label
from .clipboard_screen import NAME, W, H, INK

KEY = "%kinetic.customUI.sign."


def elements():
    yield label(KEY+"title", 94, 16, 164, 19, 19, "#3a2205")
    yield label(KEY+"current", 25, 41, 139, 19, 16, "#fff1d5")
    yield label(KEY+"replace", 171, 41, 155, 19, 16, "#fff1d5")
    for i in range(4):
        y = 69 + 25 * i
        yield label(str(i+1), 23, y, 18, 20, 15, INK)
        yield label("", 45, y, 122, 20, 16, INK, f" #Line{i}")
        yield f"""TextField #Draft{i} {{
      {anchor(171, y, 155, 20)}
      Padding: (Left: 8, Right: 8);
      Background: #29384f;
      Style: (FontSize: 16, TextColor: #ffefca);
      PlaceholderStyle: (FontSize: 15, TextColor: #a4c8ca);
      PlaceholderText: {KEY}draft;
      MaxLength: 15;
    }}"""
    yield label("", 22, 171, 306, 19, 15, INK, " #Address")
    yield label(KEY+"hint", 23, 202, 305, 19, 15, "#fff1d5")
    yield button("Clear", "Stop", KEY+"clear", 115, 226)
    yield button("Save", "Go", KEY+"save", 182, 226)
    yield label("", 23, 249, 305, 16, 15, "#9ce7e9", " #Hint")
    yield f"""Button #Close {{
      {anchor(310, 28, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}"""


def build_screen():
    import build as b

    root = b.KINETIC / "Common/UI/Custom/Pages/Infinite"
    body = "\n\n    ".join(elements())
    page = f"""// tools/art/infinite_art/sign_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {2*W}, Height: {2*H});
    Background: "{NAME}/Front.png";

    {body}
  }}
}}
"""
    (root / "Kinetic_Workshop_Sign.ui").write_text(page, encoding="utf-8", newline="\n")
