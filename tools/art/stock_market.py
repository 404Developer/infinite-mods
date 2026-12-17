"""Kinetic stock controls, sales counter, sorting gate and reusable shopping list."""

import build as b
import freight as f
from infinite_art import pixel as px
from infinite_art.model import Box, Model, Node, quat, save_png
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from freight import block, shelf, move, swing


@b.painter
def marks(face, w, h, seed, state):
    """A stepped scale in the stock link's glass, read by the travelling red cursor."""
    img = px.fill(w, h, GRAPHITE, 1)
    px.inset(img, STEEL, 0, 0, w - 1, h - 1)
    for i in range(9):
        x = w // 2 + 2 * (i - 4)
        y = h - 4 - i // 2
        lit = i <= {"Idle": 0, "Blocked": 1, "Paused": 2, "Active": 6, "Loaded": 8}[state]
        ramp = (RED if state == "Blocked" else BRASS if state == "Paused" else TEAL) if lit else STEEL
        px.rect(img, ramp, 3 if lit else 1, x, y, x, h - 4)
        px.put(img, ramp, 4 if lit else 2, x, y)
        px.put(img, IVORY, 3, x, h - 2)
    return img


@b.painter
def register(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 0)
    px.inset(img, STEEL, 0, 0, w - 1, h - 1)
    for y in range(2, h - 1, 3):
        for x in range(2, w - 2, 3):
            ramp = RED if x == 2 else IVORY if y == 2 else BRASS
            px.rect(img, ramp, 2, x, y, x + 1, y + 1)
            px.rect(img, ramp, 4, x, y, x + 1, y)
    return img


@b.painter
def checklist(face, w, h, seed):
    img = px.fill(w, h, IVORY, 3)
    px.raised(img, IVORY, 0, 0, w - 1, h - 1)
    for row, width in enumerate((8, 6, 8, 5)):
        y = row * 5 + 4
        px.border(img, COPPER, 2, y, 5, y + 3, 1)
        px.rect(img, STEEL, 1, 8, y + 1, 7 + width, y + 1)
        px.rect(img, STEEL, 3, 8, y + 2, 5 + width, y + 2)
        if row < 2:
            for dx, dy in ((1, 1), (2, 2), (3, 1), (4, 0), (5, -1)):
                px.put(img, TEAL, 1, dx + 2, dy + y)
    return img


def shopping_list():
    return Model([
        block("Board", (0, 13, 0), (20, 26, 2), COBALT),
        block("Leaves", (0, 13, 1.5), (18, 24, 1), IVORY, front=checklist()),
        block("Spine", (-9.5, 13, 1.5), (1, 22, 1), BRASS),
        block("Clip", (0, 24, 2.5), (10, 3, 1), BRASS),
        block("Catch", (0, 25.5, 3.5), (6, 2, 1), STEEL),
        block("Ring", (0, 27, 1), (4, 2, 3), BRASS),
        block("Bookmark", (5, 1.5, 2.5), (4, 3, 1), RED),
        block("Lead", (11.5, 4, .5), (1, 2, 1), GRAPHITE),
        block("Nib", (11.5, 6, .5), (2, 2, 2), IVORY),
        block("Pencil", (11.5, 13, .5), (3, 12, 3), RED),
        block("Band", (11.5, 20, .5), (3, 2, 3), BRASS),
        block("Eraser", (11.5, 22, .5), (3, 2, 3), IVORY),
    ])


def gauge(state):
    cursor = 8 if state == "Loaded" else -8
    parts = [
        *shelf("Skid", 22, 16, 0, 2, STEEL),
        *shelf("Plinth", 24, 18, 2, 8, COBALT),
        *shelf("Trim", 24, 18, 8, 9, BRASS),
        *shelf("Deck", 20, 14, 9, 10, COBALT),
        block("Socket", (0, 6, -11), (14, 8, 4), STEEL),
        block("Back", (0, 6, -14.5), (12, 6, 3), BRASS),
        block("Mast", (0, 12, 0), (10, 4, 8), STEEL),
        block("Cradle", (0, 15, 0), (22, 2, 9), BRASS),
        block("Housing", (0, 22, 0), (26, 12, 8), COBALT),
        block("Cover", (0, 29, 0), (24, 2, 7), BRASS),
        block("Cap", (0, 30.5, 0), (20, 1, 6), COBALT, top=f.lid(COBALT)),
        block("Rim", (0, 22, 4.5), (24, 12, 1), BRASS),
        block("Scale", (0, 22, 5.5), (22, 10, 1), GRAPHITE, front=marks(state)),
        block("Rail", (0, 16.5, 6), (24, 1, 2), STEEL),
        block("Pilot", (0, 5, 9.5), (12, 4, 1), f.LAMPS[state]),
        block("Motor", (0, 22, -5), (18, 8, 2), RED),
        Node("Pointer", (cursor, 0, 0), children=[
            block("Slider", (0, 16.5, 7.5), (5, 3, 1), BRASS),
            block("Needle", (0, 22, 7.5), (2, 8, 1), RED),
            block("Point", (0, 26.5, 7.5), (1, 1, 1), IVORY),
            block("Knob", (0, 16.5, 8.5), (3, 2, 1), RED),
        ]),
    ]
    for side in (-1, 1):
        x = side * 9
        parts += [
            block("Pillar", (x, 12, 0), (2, 4, 5), COPPER),
            block("Stud", (x, 5, 9.5), (3, 4, 1), BRASS),
            block("Boss", (side * 14, 22, 0), (2, 6, 6), BRASS),
            block("Pivot", (side * 15.5, 22, 0), (1, 4, 4), STEEL),
        ]
    tracks = {"Pointer": move((1, 0, 0), (0, 0), (4, 2), (9, 15), (11, 16), (15, 16), (20, 2), (23, 0))}
    return parts, tracks


def table(state):
    parts = [
        *shelf("Foot", 28, 20, 0, 2, STEEL),
        *shelf("Base", 30, 22, 2, 4, RED),
        block("Till", (0, 7, -3), (28, 6, 14), RED),
        *shelf("Edging", 32, 24, 10, 11, BRASS),
        *shelf("Counter", 30, 22, 11, 12, RED),
        block("Register", (6, 14.5, 1), (11, 5, 10), COBALT, top=register()),
        block("Reader", (6, 18, -2), (11, 2, 4), BRASS),
        block("Pilot", (6, 14.5, 6.5), (8, 3, 1), f.LAMPS[state]),
        block("Rail", (0, 26, -7), (22, 2, 2), STEEL),
        *shelf("Awning", 32, 24, 27, 29, BRASS),
        *shelf("Crown", 30, 15, 29, 31, RED, -3.5),
        *shelf("Ridge", 26, 8, 31, 32, RED),
        Node("Drawer", (0, 0, 3 if state == "Loaded" else 0), children=[
            block("Tray", (0, 7, 6.5), (18, 5, 5), STEEL),
            block("Lip", (0, 7, 9.5), (19, 5, 1), BRASS),
            block("Pull", (0, 7, 10.5), (7, 2, 1), COBALT),
        ]),
        block("Receipt", (6, 19.5, -4.5), (7, 7, 1), IVORY, front=f.bill()),
        Node("Display", (-5.5, 12, 2), children=[
            Box("Parcel", (0, 4, 0), size=(10, 8, 10),
                paint={"*": f.paper(False), "top": f.paper(False, True)}),
            block("Ticket", (-2, 4, 5.5), (5, 5, 1), IVORY, front=f.bill()),
            block("Seal", (0, 8.5, 0), (3, 1, 3), RED),
        ]),
    ]
    for sign in (-1, 1):
        parts += [
            block("Post", (sign * 12.5, 19.5, -6), (3, 15, 4), BRASS),
            block("PostFoot", (sign * 12.5, 14, -6), (5, 4, 6), COBALT),
            block("Cheek", (sign * 12, 7, 7), (5, 6, 6), RED),
            block("Clasp", (sign * 12, 7, 10.5), (4, 4, 1), BRASS),
        ]
    for i in range(7):
        h = 3 if i in (0, 6) else 2
        ramp = IVORY if i % 2 else RED
        parts += [
            block("Stripe", (4 * (i - 3), 30, 7.5), (4, 2, 7), ramp),
            block("Fringe", (4 * (i - 3), 27 - h / 2, 11), (4, h, 2), ramp),
        ]
    return parts, {
        "Drawer": move((0, 0, 1), (0, 0), (4, 0), (8, 4), (15, 4), (20, 0)),
        "Receipt": move((0, 1, 0), (0, 0), (7, 0), (11, 3), (17, 3), (22, 0)),
        "Display": move((0, 0, 1), (0, 0), (7, 4), (12, 4), (18, 0)),
    }


def sorter(state):
    tracks = {}
    waiting = state in ("Loaded", "Blocked")
    carton = f.payload(7, 10 if waiting else -10, tracks, 3, 18, 13, 8, 10)
    for part in carton:
        part.hidden = not waiting
    parts = [
        *shelf("Skid", 28, 30, 0, 2, STEEL),
        *shelf("Bed", 30, 32, 2, 5, COBALT),
        block("Belt", (0, 6, 0), (20, 2, 32), GRAPHITE, top=f.arrows(STEEL)),
        block("Bridge", (0, 23.5, 0), (28, 7, 8), RED),
        *shelf("Hood", 28, 10, 27, 29, BRASS),
        *shelf("Top", 24, 8, 29, 31, RED),
        block("Window", (0, 23.5, 4.5), (14, 7, 1), GRAPHITE, front=f.indicator(state)),
        Node("Flap", (0, 20, 3), children=[
            block("Barrier", (0, -5.5, -1), (17, 11, 2), BRASS, front=f.arrows(COBALT)),
            block("Edge", (0, -11.5, -1), (18, 1, 2), RED),
        ]),
        Node("Transit", children=carton),
    ]
    for side in (-1, 1):
        parts += [
            block("Guide", (side * 12, 6, 0), (4, 2, 30), BRASS),
            block("Pillar", (side * 12, 13.5, 0), (4, 13, 8), COBALT),
            block("Cap", (side * 12, 13.5, 4.5), (4, 10, 1), STEEL),
            block("Lamp", (side * 12, 19, 4.5), (4, 1, 1), f.LAMPS[state]),
        ]
    tracks["Transit"] = move((0, 0, 1), (0, 0), (3, 0), (6, 1), (16, 19), (17, 20), (18, 20), (23, 0))
    tracks["Flap"] = swing("x", (0, 0), (2, 0), (7, -77), (18, -77), (23, 0))
    return parts, tracks


# Front is local -Z after turning the art to match the existing shipping machines.
MACHINES = (
    ("Factory_Gauge", gauge, [
        ((-11, 0, -8), (11, 2, 8)), ((-12, 2, -10), (12, 10, 9)), ((-7, 2, 9), (7, 10, 16)),
        ((-10, 10, -4), (10, 14, 4)), ((-11, 14, -5), (11, 16, 5)),
        ((-13, 16, -8), (13, 28, 6)), ((-16, 19, -3), (16, 25, 3)), ((-12, 28, -4), (12, 31, 4)),
    ]),
    ("Sale_Table", table, [
        ((-14, 0, -10), (14, 2, 10)), ((-15, 2, -11), (15, 10, 11)), ((-10, 4, -15), (10, 10, -11)),
        ((-16, 10, -12), (16, 12, 12)), ((-12, 12, -7), (0, 19, 4)), ((0, 12, -12), (11, 21, 3)),
        ((-10, 16, 4), (-2, 26, 5)),
        ((-14, 12, 4), (-11, 27, 8)), ((11, 12, 4), (14, 27, 8)),
        ((-11, 25, 4), (11, 27, 8)), ((-16, 27, -12), (16, 31, 12)),
        ((-15, 24, -12), (15, 27, -10)), ((-13, 31, -4), (13, 32, 4)),
    ]),
    ("Parcel_Filter", sorter, [
        ((-15, 0, -16), (15, 7, 16)), ((-14, 7, -5), (-10, 20, 4)), ((10, 7, -5), (14, 20, 4)),
        ((-9, 8, -3), (9, 20, -1)), ((-14, 20, -5), (14, 29, 5)), ((-12, 29, -4), (12, 31, 4)),
    ]),
)
RECIPES = {
    "Factory_Gauge": [("Kinetic_Stock_Requester", 1), ("Kinetic_Plate_Bronze", 2), ("Kinetic_Cogwheel", 1)],
    "Market_Cloth": [("Ingredient_Fibre", 4), ("Kinetic_Plate_Copper", 1), ("Kinetic_Paper", 1)],
    "Sale_Table": [("Kinetic_Item_Vault", 1), ("Kinetic_Plate_Copper", 2), ("Wood_Planks", 3), ("Ingredient_Fibre", 2)],
    "Parcel_Filter": [("Kinetic_Address_Tag", 1), ("Kinetic_Plate_Bronze", 2), ("Kinetic_Cogwheel", 1)],
    "Shopping_List": [("Ingredient_Fibre", 3), ("Ingredient_Stick", 1), ("Kinetic_Plate_Copper", 1)],
}


def item(name, model):
    data = f.common_item(name, model, name != "Shopping_List")
    data.pop("Variant", None)
    data.pop("Interactions", None)
    data.update(Categories=["Infinite.Logistics"], Recipe={
        "Input": [{("ResourceTypeId" if part == "Wood_Planks" else "ItemId"): part, "Quantity": quantity}
                  for part, quantity in RECIPES[name]],
        "OutputQuantity": 1,
        "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
    })
    return data


def machine(kind, name, make, bounds):
    common = b.KINETIC / "Common"
    path = f.FOLDER + name
    states = {}
    for state in ("Idle", "Active", "Loaded", "Blocked", "Paused"):
        b._made[0] = 78000 + 1000 * kind
        nodes, tracks = make(state)
        placed = Model([Node("Machine", rot=quat("y", 180), children=nodes)])
        placed.pack()
        b.write_report(name + state, placed, px.KINETIC)
        suffix = "" if state == "Idle" else "_" + state
        save_png(placed.texture, common / (path + suffix + ".png"))
        skin = {"CustomModelTexture": f.skin(path + suffix)}
        if state == "Idle" or placed.to_json() != idle:
            b.write_small_json(common / (path + suffix + ".blockymodel"), placed.to_json())
            skin["CustomModel"] = path + suffix + ".blockymodel"
        if state == "Idle":
            idle = placed.to_json()
            sample = Model([n for n in nodes if n.name != "Transit"])
            data = item(name, sample)
            assert all(placed.find(key) for key in tracks)
            b.write_small_json(common / (path + ".blockyanim"), {
                "formatVersion": 1, "duration": f.FRAMES, "holdLastKeyframe": True, "nodeAnimations": tracks,
            })
        else:
            if state == "Active":
                skin.update(CustomModelAnimation=path + ".blockyanim", CustomModelAnimationSpeed=1, Looping=False)
            states[state] = skin

    if name in ("Sale_Table", "Parcel_Filter"):
        data["Tags"] = {"Infinite": ["ItemPort"]}
    data["BlockType"] = {
        "BlockEntity": {"Components": {"KineticStockMarket": {"Kind": kind}}},
        "ParticleColor": "#B21E1E" if name == "Sale_Table" else "#123D8F",
        "InteractionHitboxType": "Kinetic_" + name,
        "State": {"Definitions": states},
        "InteractionHint": "kinetic.interactionHints.stockMarket",
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [
            {"Type": "OpenCustomUI", "Page": {"Id": "Kinetic_Stock_Market"}},
        ]}},
    }
    f.save_item(name, data, bounds)


@b.painter
def weave(face, w, h, seed, ramp):
    cloth = px.fill(w, h, ramp, 2)
    for y in range(h):
        for x in range(w):
            stitch = (x + y) % 4 == 0
            band = x % 16 in (7, 8) or y % 16 in (7, 8)
            if band or stitch:
                px.put(cloth, ramp, 3 if stitch else 1, x, y)
    return cloth


def market_cloth():
    """Share the woven surface between sixteen layouts. Fold the hem out of sight at each join."""
    from power_colours import WOOL, material
    name = "Market_Cloth"
    path = f.FOLDER + name
    common = b.KINETIC / "Common"
    states = {}
    fabrics = {colour: material(colour, code) for colour, code in WOOL.items()}
    fabrics.update(Red=RED, Iron=STEEL, Bronze=BRASS, Copper=COPPER)
    seed = b._made[0]
    template = None
    for tint, cloth in fabrics.items():
        b._made[0] = 82300
        parts = [Box("Fabric", (0, 1, 0), size=(32, 2, 32),
                     paint={"*": weave(cloth)})]
        for side, dx, dz in [("North", 0, -1), ("East", 1, 0), ("South", 0, 1), ("West", -1, 0)]:
            hem = block("Hem" + side, (15 * dx, 2.5, 15 * dz), (2, 1, 28) if dx else (32, 1, 2), BRASS)
            thread = block("Thread" + side, (13.5 * dx, 2.5, 13.5 * dz),
                           (1, 1, 26) if dx else (26, 1, 1), IVORY)
            parts.append(Node(side, children=[hem, thread]))
        model = Model(parts)
        model.pack()
        if template is None:
            template = model.to_json()
        assert model.to_json() == template, "Market cloths must share one set of seam meshes"
        fabric = tint.replace("_", "")
        skin = path if tint == "Red" else path + "_" + fabric
        save_png(model.texture, common / (skin + ".png"))
        for mask in range(16):
            mesh = path if not mask else path + "_Join" + str(mask)
            if tint == "Red":
                for i, edge in enumerate(parts[1:]):
                    for trim in edge.children:
                        trim.hidden = bool(mask & (1 << i))
                b.write_small_json(common / (mesh + ".blockymodel"), model.to_json())
            if tint == "Red" and mask == 0:
                data = item(name, model)
            else:
                states[f"Cloth{fabric}Join{mask}"] = {"CustomModel": mesh + ".blockymodel",
                                                       "CustomModelTexture": f.skin(skin)}
    b._made[0] = seed
    data["Tags"] = {"Infinite": ["ItemPort"]}
    data["BlockType"] = {
        "BlockEntity": {"Components": {"KineticStockMarket": {"Kind": 1, "Cloth": "Red"}}},
        "InteractionHitboxType": "Kinetic_" + name,
        "State": {"Definitions": states},
        "ParticleColor": "#BA2D35",
        "InteractionHint": "kinetic.interactionHints.stockMarket",
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [
            {"Type": "OpenCustomUI", "Page": {"Id": "Kinetic_Stock_Market"}},
        ]}},
    }
    f.save_item(name, data, [((-16, 0, -16), (16, 3, 16))])


def build_stock_market():
    from infinite_art.stock_market_screen import build_screen

    seed = b._made[0]
    try:
        for kind, (name, make, bounds) in enumerate(MACHINES):
            machine(kind, name, make, bounds)
        market_cloth()
        b._made[0] = 81000
        data = item("Shopping_List", shopping_list())
        data["Interactions"] = {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "KineticShoppingListUse"}]}}
        f.save_item("Shopping_List", data)
        build_screen()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_stock_market()
