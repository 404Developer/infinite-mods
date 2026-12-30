"""Section tanks and individually measured drawer fronts in the workshop palette."""
from functools import partial
from infinite_art import pixel as px

def case(part, oak, dark, teal, brass, linen):
    pieces = [part("Skid", 0, 2, 0, 24, 4, 18, dark),
              part("Lid", 0, 28, 0, 24, 4, 18, oak), part("Cradle", 0, 16, 0, 20, 20, 14, teal),
              part("Seal", 0, 16, 9, 8, 10, 2, linen), part("Drop", 0, 15, 11, 4, 4, 2, teal),
              part("Point", 0, 18, 11, 2, 2, 2, teal)]
    for y in (5, 16, 25):
        pieces.append(part("Collar", 0, y, 0, 22, 2, 16, brass))
    for side in (-1, 1):
        pieces.extend([part("Strap", 7*side, 16, 9, 3, 22, 2, dark),
                       part("Buckle", 7*side, 21, 11, 5, 4, 2, brass),
                       part("Grip", 13*side, 27, 0, 2, 4, 10, brass)])
    return pieces


GLASS = px.Ramp("Blue gauge glass", "101E36 123657 175174 287E9D 59BBD0 A0E4ED".split(), 2)
SIZES = (8000, 12000, 16000, 32000, 64000, 128000)


def column(part, trim, dark, brass, linen):
    pieces = [part("Reservoir", 0, 16, 0, 26, 24, 26, GLASS),
              part("Cap", 0, 30.5, 0, 16, 1, 16, brass),
              part("Fill port", 0, 31.5, 0, 10, 1, 10, dark)]
    for y in (3, 29):
        pieces.append(part("Hoop", 0, y, 0, 32, 2, 32, trim, 1))
    pieces.append(part("Sill", 0, 1, 0, 30, 2, 30, dark, 1))
    for s in (-1, 1):
        for t in (-1, 1):
            pieces += [part("Pillar", s*13.5, 16, t*13, 5, 24, 4, dark, 1),
                       part("Binding", s*13.5, 16, t*15.5, 2, 18, 1, trim, 1)]
            for y in (5.5, 26.5):
                pieces.append(part("Bolt", s*13.5, y, t*15.5, 2, 2, 1, brass, 1))
        pieces.append(part("Reflection", s*9.5, 18, 13.5, 1, 18, 1, GLASS, 2))
        pieces.append(part("Side light", s*13.5, 17, 7, 1, 20, 2, GLASS, 1))
    for i in range(8):
        width = 5 if i % 2 == 0 else 3
        pieces.append(part("Measure", 8-width/2, 6+i*2.75, 13.5, width, 1, 1, linen, 1))
    return pieces + [part("Tap", 0, 8, 14, 5, 5, 2, brass),
                     part("Valve", 0, 8, 15.5, 3, 3, 1, dark, 1)]


def drawer(part, oak, dark, brass, linen, n):
    cols, rows = min(n, 2), 2 if n == 4 else 1
    pieces = [part("Case", 0, 16, -2, 32, 32, 28, oak), part("Seat", 0, 16, 12.5, 31, 31, 1, dark)]
    for i in range(n):
        x, y = (0 if cols == 1 else i%2*15-7.5), (16 if rows == 1 else 23.5-i//2*15)
        w, h = 30//cols-1, 30//rows-1
        pieces += [part("Surround", x, y, 13.5, w, h, 1, brass),
                   part("Glass", x, y, 14.5, w-2, h-2, 1, GLASS),
                   part("Spigot", x, y-h/2+3, 15.5, 5, 3, 1, brass, 1),
                   part("Light", x-w/2+2.5, y, 15.5, 1, h-5, 1, GLASS, 2)]
        for j in range(3 if rows == 2 else 7):
            pieces.append(part("Division", x+w/2-3, y+h/2-3-j*3, 15.5, 2, 1, 1, linen))
    return pieces


def register(items, blocks, part, trim, oak, dark, brass, linen):
    names = set()
    for i, (tier, metal) in enumerate(trim.items()):
        key = tier + "_Cistern"
        capacity = SIZES[i]
        bill = [("Wood_Planks", 6), ("Ingredient_Bar_Copper", 2)]
        if i:
            bill.append(("Stowage_" + tier + "_Kit", 1))
        items[key] = (f"{capacity:,} mB. Stack matching cisterns vertically. Each section keeps its own contents on break.", bill)
        blocks[key] = partial(column, part, metal, dark, brass, linen)
        names.add(key)
    for n in (1, 2, 4):
        key = "Fluid_Drawer" + ("" if n == 1 else f"_{n}")
        items[key] = (f"{32000//n:,} mB per reservoir. Select one to fill or lock its type.",
                      [("Wood_Planks", 6), ("Ingredient_Bar_Copper", n), ("Ingredient_Bar_Iron", 2)])
        blocks[key] = partial(drawer, part, oak, dark, brass, linen, n)
        names.add(key)
    return names


def layout(folder):
    out = ['$C = "../../Common.ui";', '$C.@PageOverlay { LayoutMode: Middle;',
           ' Group { Anchor: (Width: 674, Height: 683); Background: #b77d3f;',
           '  Group { Anchor: (Left: 3, Right: 3, Top: 3, Bottom: 3); Background: #211e29; }',
           '  Group { Anchor: (Left: 12, Top: 12, Width: 650, Height: 50); Background: #43283e; }']

    def label(name, x, y, w, h, size=16, colour="f2e9d6", caption=""):
        key = " #"+name if name else ""
        out.append(f'  Label{key} {{ {"Visible: false; " if name.startswith("Tip") else ""}Anchor: (Left: {x}, Top: {y}, Width: {w}, Height: {h}); '
                   f'Style: (FontSize: {size}, TextColor: #{colour}, RenderBold: true, VerticalAlignment: Center); '
                   f'Text: "{caption}"; }}')

    def button(key, x, y, w, h, text="", accent=False):
        shade, hover = ("236268", "2b8187") if accent else ("593858", "835175")
        out.append(f'  Button #{key} {{ Anchor: (Left: {x}, Top: {y}, Width: {w}, Height: {h}); '
                   f'Style: (Default: (Background: #{shade}), Hovered: (Background: #{hover}), '
                   'Pressed: (Background: #372139), Sounds: $C.@ButtonSounds);')
        cell = key.startswith("Cell")
        if cell or key.startswith("Rack") or key in ("Lock", "Deploy"):
            out.append('    Visible: false;')
        label("" if text else key+"Text", 14, 0, w-24, 32 if cell else h, caption=text)
        if cell:
            for j in range(10):
                out.append(f'    Group #{key}Level{j+1} {{ Anchor: (Left: {14+60*j}, Top: 35, Width: 56, Height: 6); '
                           'Background: #7cd9d7; Visible: false; }')
        out.append('  }')

    label("Title", 29, 12, 510, 28, 19, "ffdb89")
    button("Close", 563, 20, 89, 34, "Close")
    for i in range(4):
        button("Cell"+str(i+1), 24, 76+i*59, 626, 51)
    label("Hand", 29, 39, 510, 21, 14, "cfbca5")
    label("PortHint", 36, 308, 408, 40, 15, "cfbca5", "Pause transfers before moving a live tank.")
    button("PortFace", 24, 310, 201, 38)
    button("PortCell", 234, 310, 212, 38)
    button("PausePorts", 455, 310, 195, 38, "Pause ports")
    button("ResumePorts", 455, 310, 195, 38, "Resume ports", True)
    button("Pour", 24, 355, 201, 42, "Pour into tank", True)
    button("Fill", 234, 355, 212, 42, "Fill held container", True)
    button("Lock", 455, 355, 195, 42)
    out.append('  TextField #Name { Anchor: (Left: 24, Top: 407, Width: 302, Height: 40); Padding: (Left: 8, Right: 8); '
               'Background: #352f40; Style: (FontSize: 15, TextColor: #ffefca); MaxLength: 30; }')
    button("Rename", 335, 407, 111, 40, "Rename")
    button("PackColumn", 455, 407, 195, 40, accent=True)
    out.append('  Group #RackBox { LayoutMode: Full; Visible: false;')
    button("FitCapacity", 24, 463, 108, 40, "Fit size", True)
    button("UtilityNext", 140, 463, 110, 40)
    for i in range(4):
        button("Rack"+str(i), 258+i*100, 463, 92, 40)
    for i, key in enumerate(("Fit", "Run", "Face", "Rate", "Cell", "Pulse")):
        button("Utility"+key, 24+i%3*212, 511+i//3*48, 202, 40, accent=i in (0, 5))
    out.append('  }')
    out.append('  Group #TankBox { LayoutMode: Full; Visible: false;')
    for i, key in enumerate(("Part", "Info", "Scope")):
        label("Tank"+key, 40, 150+41*i, 594, 34, 16, "ffdb89" if i == 1 else "cfbca5")
    button("TankArm", 455, 355, 195, 42, accent=True)
    for i, key in enumerate(("Next", "Fit", "Upgrade", "Power", "Face", "Mode", "Rate", "Batch", "Filter")):
        button("Tank"+key, 24+i%3*212, 463+i//3*48, 202, 40, accent=i in (1, 2))
    out.append('  }')
    out.append('  Group { Anchor: (Left: 16, Top: 610, Width: 642, Height: 53); Background: #171a22; }')
    label("Notice", 28, 610, 619, 53, 15, "ffdc9f")
    out += [' }', '}']
    (folder / "Stowage_Cistern.ui").write_text("\n".join(out)+"\n", encoding="utf-8", newline="\n")

    out = ['$C = "../../Common.ui";', '$C.@PageOverlay { LayoutMode: Middle;',
           ' Group { Anchor: (Width: 586, Height: 306); Background: #b77d3f;',
           '  Group { Anchor: (Left: 3, Right: 3, Top: 3, Bottom: 3); Background: #211e29; }',
           '  Group { Anchor: (Left: 12, Top: 12, Width: 562, Height: 50); Background: #43283e; }']
    label("", 29, 12, 394, 50, 21, "ffdb89", "Column Case")
    button("Close", 474, 20, 89, 34, "Close")
    label("Summary", 28, 78, 530, 36, 19, "7cd9d7")
    label("Position", 28, 116, 530, 36)
    label("Notice", 28, 159, 530, 47, 15, "ffdc9f")
    button("Refresh", 27, 231, 252, 48, "Refresh preview")
    button("Deploy", 294, 231, 264, 48, "Deploy", True)
    out += [' }', '}']
    (folder / "Stowage_Column.ui").write_text("\n".join(out)+"\n", encoding="utf-8", newline="\n")
