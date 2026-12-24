"""Modular induction press and chemical workshop. Each cell has its own shield and inspection panel."""
import json

import build as b
from core_parts import block, lit
from infinite_art import anim
from infinite_art.model import Model, Node, save_png, write_json
from infinite_art.pixel import AMBER, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET
from oil_processing import check_motion
from steam_devices import identify

COMMON = b.CIRCUITRY / "Common"
ITEMS = b.CIRCUITRY / "Server/Item/Items/Infinite"
BASE = "Blocks/Infinite/Circuitry/Workshop/"
PLANS = {
    "Module_Splicer": [["F*F", "F F"]],
    "Tainted_Refinery": [["F*", "FF", "F "], ["FF", "FF", "F "]],
}


def plinth(width, depth, x, z, paint):
    return [block("Boot", (x, 2, z), (width - 2, 4, depth - 2), FRAME),
            block("Rail", (x, 5, z), (width - 4, 2, depth - 4), paint),
            block("Deck", (x, 7, z), (width - 2, 2, depth - 2), PEARL)]


def controls(x, z, active, paint):
    return [block("Cabinet", (x, 14, z), (26, 12, 28), DEEP_TEAL),
            block("Panel", (x, 14, z + 14), (22, 10, 2), FRAME),
            lit("Display", (x - 4, 15, z + 15), (10, 4, 1), EMERALD, 3 if active else 1, active),
            block("Selector", (x + 5, 14, z + 15), (5, 6, 1), paint),
            block("Pointer", (x + 5, 15, z + 15.5), (1, 3, 1), PEARL),
            block("Rim", (x, 20, z), (28, 2, 29), PEARL)]


def press(name, active=False, loose=False):
    splicer = name == "Module_Splicer"
    paint = AMBER if splicer else VIOLET
    if loose:
        return Model(plinth(32, 32, 0, 0, paint) + controls(0, 0, active, paint) + [
            block("Latch", (0, 23, 0), (24, 4, 24), paint),
            block("Core", (0, 27, 0), (20, 4, 20), FRAME),
            block("Inlet", (0, 30, 0), (12, 2, 12), DEEP_TEAL)])
    return identify(splicing_press(active) if splicer else still(active))


def splicing_press(active):
    # The die sits inside a U-shaped frame. Both sliding jaws close before the ram lands.
    base = plinth(96, 32, 0, 0, AMBER)
    mechanism = []
    base += [block("Table", (0, 11, 0), (92, 6, 28), FRAME),
             block("Bed", (0, 15, 1), (54, 2, 20), DEEP_TEAL),
             block("Anvil", (0, 17, 3), (14, 2, 12), PEARL),
             lit("Heart", (0, 19, 3), (9, 2, 8), VIOLET, 3, active),
             block("Screen", (0, 11, 14.5), (24, 4, 1), DEEP_TEAL)]
    for i in range(-2, 3):
        base.append(lit("Lamp", (i * 4, 11, 15.5), (2, 2, 1), EMERALD if i < 2 else AMBER, 3, active))
    for sign, side in ((-1, "Left"), (1, "Right")):
        x = sign * 32
        base += plinth(32, 32, x, 32, AMBER)
        base += controls(x, 32, active, AMBER)
        base += [block("Guide", (x, 17, 12), (18, 6, 30), FRAME),
                 block("FeedBand", (x, 20, 11), (10, 3, 23), COPPER)]
        for dz in (9, 13, 17, 20.5):
            base.append(block("Roller", (x, 21, dz), (14, 3, 3), PEARL))
        top = [block("Seat", (x, 22, 34), (24, 4, 22), FRAME),
               block("Reel", (x, 25, 34), (20, 2, 20), AMBER)]
        rotor = [block("Bobbin", (0, 0, 0), (12, 4, 12), DEEP_TEAL),
                 block("Axle", (0, 2, 0), (5, 4, 5), PEARL)]
        for a in (-1, 1):
            rotor.append(block("Arm", (a * 7, 0, 0), (6, 3, 4), COPPER))
        top.append(Node(side + "Drum", (x, 27.5, 34), children=rotor))
        top += [block("Drive", (x, 22, -3), (23, 16, 20), DEEP_TEAL),
                block("Cover", (x, 30, -3), (25, 3, 22), AMBER),
                block("Tie", (x, 31, -3), (6, 2, 24), FRAME)]
        jaw = [block("Bolt", (sign * 6, 0, 0), (16, 5, 5), PEARL),
               block("Clamp", (0, 0, 0), (6, 6, 12), COPPER),
               lit("Face", (-sign * 3, 0, 0), (2, 5, 10), AMBER, 3, active)]
        top.append(Node(side + "Jaw", (sign * 16, 21, 3), children=jaw))
        mechanism += top
    mechanism += [block("Support", (0, 22, -10), (16, 16, 6), FRAME),
                  block("Bridge", (0, 29, -2), (44, 4, 14), PEARL),
                  block("Cylinder", (0, 29, 3), (14, 6, 14), AMBER),
                  Node("Ram", (0, 24, 3), children=[block("Rod", (0, 2, 0), (6, 8, 6), PEARL),
                         block("Press", (0, 0, 0), (8, 3, 7), FRAME)])]
    return Model(base + [Node("Lift", children=mechanism)])


def still(active):
    # The pressure column rises above two receivers. A violet return pipe links the condensers.
    base = plinth(64, 64, -16, 16, VIOLET) + plinth(32, 32, -32, 64, VIOLET)
    base += [block("Foundation", (-16, 14, 16), (60, 12, 58), FRAME),
             block("Rim", (-16, 21, 16), (62, 2, 60), PEARL),
             block("Inlet", (-16, 15, -14), (40, 8, 3), DEEP_TEAL)]
    for x in (-45, 13):
        for z in (-6, 4, 14, 24, 34):
            base.append(block("Fin", (x, 15, z), (5, 12, 4), COPPER))
    base += controls(-32, 64, active, VIOLET)
    base += [block("Pedestal", (-32, 23, 58), (26, 4, 38), FRAME),
             block("Supply", (-32, 26.5, 59), (22, 3, 36), VIOLET)]
    lift = []
    for x, z, h, colour in ((-32, 0, 52, DEEP_TEAL), (0, 0, 45, COPPER),
                             (0, 32, 51, COPPER), (-32, 64, 47, VIOLET)):
        low = 28 if z == 64 else 22
        tube = [block("Base", (0, low + 2, 0), (24, 4, 24), PEARL),
                block("Reservoir", (0, (h + low) / 2, 0), (20, h - low, 20), colour),
                block("Collar", (0, h - 1, 0), (24, 4, 24), FRAME),
                block("Cap", (0, h + 2, 0), (19, 3, 19), PEARL),
                block("Valve", (0, h + 5, 0), (10, 4, 10), colour)]
        for sign in (-1, 1):
            # Each strip fits between the base and collar without sharing their outer faces.
            tube.append(block("Hoop", (sign * 10.5, (h + low + 1) / 2, 0), (2, h - low - 7, 14), FRAME))
            tube.append(lit("Gauge", (0, (h + low) / 2, sign * 10), (5, h - low - 8, 2), EMERALD, 2, active))
        lift.append(Node("Tank", (x, 0, z), children=tube))
    lift.extend([block("Elbow", (0, 56, 16), (5, 5, 32), COPPER),
                 block("Feed", (0, 52, 0), (6, 8, 6), COPPER),
                 block("Return", (-16, 56, 0), (32, 4, 5), VIOLET),
                 block("Manifold", (-32, 36, 32), (25, 8, 54), FRAME),
                 block("Pressure", (-32, 38, 32), (27, 6, 52), VIOLET),
                 block("Well", (-32, 31, 32), (24, 18, 24), DEEP_TEAL),
                 block("Seal", (-32, 41, 32), (29, 4, 29), PEARL)])
    for dx in (-11, 11):
        for dz in (-11, 11):
            lift.append(block("Strut", (-32 + dx, 51, 32 + dz), (3, 20, 3), FRAME))
    lift += [block("Crown", (-32, 61.5, 32), (27, 3, 27), VIOLET),
             block("Cap", (-32, 63, 32), (16, 2, 16), PEARL),
             Node("Catalyst", (-32, 51, 32), children=[
                 lit("Crystal", (0, 0, 0), (11, 13, 11), VIOLET, 3, active),
                 lit("Band", (0, 0, 0), (13, 4, 13), EMERALD, 3, active),
                 block("Collar", (0, 6, 0), (7, 3, 7), COPPER)])]
    return Model(base + [Node("Lift", children=lift)])


def operation(splicer):
    if not splicer:
        return anim.machine({}, spins={"Catalyst": ("y", 1)}, frames=72)
    zero = (0, 0, 0)
    moves = {"Ram": [(0, zero), (14, zero), (19, (0, -2.5, 0)), (24, (0, -2.5, 0)),
                     (33, zero), (48, zero)]}
    for side, x in (("LeftJaw", 7.5), ("RightJaw", -7.5)):
        moves[side] = [(0, zero), (11, (x, 0, 0)), (30, (x, 0, 0)), (42, zero), (48, zero)]
    return anim.machine({}, spins={"LeftDrum": ("y", 1), "RightDrum": ("y", -1)}, moves=moves, frames=48)


def build_workshop():
    initial = b._made[0]
    for name, plan in PLANS.items():
        splicer = name == "Module_Splicer"
        source = "Assembler" if splicer else "Refinery"
        key = "Circuitry_" + name
        data = json.loads((ITEMS / f"Circuitry_{source}.json").read_bytes())
        data["TranslationProperties"] = {k: f"circuitry.items.{key}.{k.lower()}" for k in ("Name", "Description")}
        parts = ("Machine_Frame", "Piston", "Core_Carbon", "Processor") if splicer else (
            "Refinery", "Rune_Crystal", "Core_Prism", "Heating_Coil")
        data["Recipe"]["Input"] = [{"ItemId": "Circuitry_" + part, "Quantity": 1} for part in parts]
        data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
        body = data["BlockType"]
        components = body["BlockEntity"]["Components"]
        components["InfiniteAssembly"] = {"Key": {"F": "Circuitry_Machine_Frame"}, "Layers": plan, "UnfoldTime": 1.0,
            "Sound": "SFX_Circuitry_Unfold_Large", "Particles": "Circuitry_Unfold_Steam", "Screen": key}
        if splicer:
            components["CircuitryMachine"].update(Recipes=key, LongCycle=0, EnergyPerTick=256, Capacity=50_000_000, MaxTransfer=833_333)
        else:
            components["CircuitryFluidProcessor"]["Tainted"] = True
            data["Interactions"] = {"Ability1": {"RequireNewClick": True,
                                                 "Interactions": [{"Type": "CircuitryReclaimRefinery"}]}}
        states = {}
        for suffix, state in [("_Base", body), ("", {}), ("_On", {})]:
            b._made[0] = 63300
            model = press(name, suffix == "_On", suffix == "_Base")
            model.pack()
            b.write_report(name + suffix, model, b.px.CIRCUITRY + (b.TEAL, COPPER))
            stem = BASE + name + suffix
            b.write_small_json(COMMON / (stem + ".blockymodel"), model.to_json())
            save_png(model.texture, COMMON / (stem + ".png"))
            state.update(CustomModel=stem + ".blockymodel", CustomModelTexture=[{"Texture": stem + ".png", "Weight": 1}])
            state.pop("HitboxType", None)
            if not suffix:
                data.update(b.held_item(b.CIRCUITRY, key, model, miniature=True, center_height=True))
                save_png(b.render_icon(model, yaw=-33, pitch=22, margin=.04), COMMON / data["Icon"])
            if suffix != "_Base":
                state["InteractionHint"] = "circuitry.interactionHints.machine"
                states["Working" if suffix else "Built"] = state
            if suffix == "_On":
                state.update(Light={"Color": "#479"}, CustomModelAnimation=stem + ".blockyanim", Looping=True)
                motion = operation(splicer)
                check_motion(name, model, motion, (0, 6, 11, 16, 19, 27, 33, 41))
                write_json(COMMON / (stem + ".blockyanim"), motion)
            if not suffix:
                # Seat the press on the workpiece at the end of its stroke. Going
                # farther would drive the ram through it and sink the reels into the rim.
                low, high = (0, -2.5 if splicer else -12, 0), (0, 0, 0)
                for label, start, end in (("Unfold", low, high), ("Fold", high, low)):
                    path = stem + "_" + label + ".blockyanim"
                    motion = anim.unfolding({"Lift": [(0, 56, start, end)]}, {}, 60)
                    check_motion(name, model, motion, (0, 2, 5, 13, 23, 29, 40, 56))
                    write_json(COMMON / path, motion)
                    states[label] = dict(state, CustomModelAnimation=path, Looping=False)
        body["State"]["Definitions"] = states
        write_json(ITEMS / (key + ".json"), data)
        pages = COMMON / "UI/Custom/Pages/Infinite"
        layout = (pages / f"Circuitry_{source}.ui").read_text(encoding="utf8")
        if splicer:
            begin = layout.index("      $M.@InputMode #InputMode")
            end = layout.index("      $M.@Side #TopSide", begin)
            layout = layout[:begin] + """      $M.@InputMode #Press { TooltipText: %circuitry.customUI.splicer.pressHint; }
      $M.@Program #Signal {
        @Left = 215;
        @Top = 254;
        @Width = 90;
        TooltipText: %circuitry.customUI.splicer.signalHint;
      }
      ItemGrid #RackPreview {
        Anchor: (Left: 310, Top: 250, Width: 30, Height: 30);
        SlotsPerRow: 1;
        AreItemsDraggable: false;
        RenderItemQualityBackground: false;
        RenderEmptySlots: false;
        ShowScrollbar: false;
        Style: (SlotSize: 30, SlotIconSize: 30, SlotSpacing: 0);
      }
      Label #Status {
        Anchor: (Left: 346, Top: 250, Width: 178, Height: 30);
        Style: (FontSize: 14, TextColor: #a9c4c6, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 10);
      }

""" + layout[end:]
        title = "splicer" if splicer else "tainted"
        (pages / (key + ".ui")).write_text(layout.replace(source.lower() + ".title", title + ".title"), encoding="utf8")
    b._made[0] = initial


if __name__ == "__main__":
    build_workshop()
