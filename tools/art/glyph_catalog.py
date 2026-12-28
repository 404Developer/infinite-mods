"""Workbench progression, independent of the optional factory mods."""
IRON, COPPER, GOLD = ("Ingredient_Bar_" + m for m in ("Iron", "Copper", "Gold"))
CYAN, RED, BLUE, VIOLET = ("Ingredient_Crystal_" + c for c in ("Cyan", "Red", "Blue", "Purple"))
FIBRE = "Ingredient_Fibre"
COAL = "Ingredient_Charcoal"
CORE = "Logic_Core"
# A finished machine is never consumed in a recipe. Its programs and serial number stay with it.
BLOCKS = {
    "Terminal": ("Write Lua programs and operate machines on all six sides.", [CORE, (IRON, 3), CYAN]),
    "Gilded_Terminal": ("A colour terminal with a gold chassis.", [CORE, (GOLD, 3), CYAN]),
    "Display": ("Connect to a terminal and write to the display with a program.", [(IRON, 2), CYAN, COPPER]),
    "Gilded_Display": ("A colour display with touch input.", [(GOLD, 2), CYAN, COPPER]),
    "Rover": ("Load charcoal to travel. Each move costs one fuel.", [CORE, (IRON, 5), (COPPER, 2)]),
    "Quarry_Rover": ("A tracked computer fitted with a mining pick.", [CORE, (IRON, 8), (COPPER, 2)]),
    "Orchard_Rover": ("A tracked computer fitted with a harvesting hoe.", [CORE, (IRON, 5), (COPPER, 2), (FIBRE, 6)]),
    "Gilded_Rover": ("A colour rover with a crystal tool and a larger fuel tank.", [CORE, (GOLD, 5), (COPPER, 2), BLUE]),
    "Disk_Dock": ("Share files on a removable disk. Insert the disk in the tray.", [CORE, (IRON, 2), COPPER]),
    "Press": ("Load paper and ink to print pages from Lua.", [CORE, (IRON, 3), (FIBRE, 2)]),
    "Chime": ("A program-controlled loudspeaker.", [CORE, (COPPER, 3), IRON]),
    "Signal_Relay": ("Control signals on six local faces from a connected terminal.", [CORE, (RED, 2), COPPER]),
    "Link_Port": ("Connect adjacent hardware to a wired data network.", [CORE, COPPER]),
    "Link_Plate": ("Mount on one machine face. Use the plate to fit a Data Cable and share that device.", [CORE, FIBRE]),
    "Data_Cable": ("Join link ports. Fitted ends follow nearby connections.", [(COPPER, 2), FIBRE]),
    "Radio": ("Reach 64 blocks at Y 96 or lower. Gain range above Y 96, up to 384 blocks.", [CORE, (COPPER, 3), CYAN]),
    "Rift_Radio": ("Send messages at any distance, even to radios in other loaded worlds.", [CORE, (GOLD, 2), (VIOLET, 2)]),
    "Copper_Sign": ("Write four lines by hand or place it with a Rover to leave a message.", [COPPER, ("Ingredient_Stick", 2)]),
    "Print_Frame": ("Exhibit a Print, a Folio or Journal page, or a fitted Rover. Use the frame to change pages.",
                    [COPPER, FIBRE, ("Ingredient_Stick", 4)]),
    "Script_Stand": ("Set out a book or run a Pocket above another device. Page turns send a short signal.",
                     ["Print_Frame", (IRON, 2), COPPER, CYAN]),
    "Runic_Terminal": ("A colour terminal for workshop commands and block inspection. Refit a server-issued Rune Relay in Rover Cargo.", []),
    "Rune_Relay": ("Connect a terminal to store and run a permitted workshop command.", []),
    "Lenskeeper_Head": ("A watchful brass lens. Wear it or set it on a shelf. Made from eight Bone Fragments and a Display in Rover Cargo.", []),
    "Archivist_Head": ("A ceramic owl with a violet gaze. Wear it or place it. Made from eight Bone Fragments and a fresh Gilded Terminal in Rover Cargo.", []),
}
ITEMS = {
    CORE: ("A copper circuit built around a cyan crystal.", [(COPPER, 2), CYAN]),
    "Disk": ("Carry files between disk docks.", [COPPER, BLUE]),
    "Archive_Disk": ("Slot this read-only treasure into a Disk Dock to play Firefly or survey the workshop. Copy a program to edit it.", []),
    "Paper": ("A blank sheet for the press.", [(FIBRE, 2)]),
    "Ink": ("Each press page uses one ink.", [COAL, FIBRE]),
    "Print": ("Read a page produced by a press.", []),
    "Folio": ("Use a Print to join sheets with fibre. Holds up to sixteen pages.", []),
    "Journal": ("A leather-bound volume. Use it to read the finished pages.", []),
    "Field_Case": ("Carry 27 stacks. Open by hand or equip it on a Rover for a portable inventory.",
                   [CORE, (COPPER, 2), ("Ingredient_Leather_Light", 3)]),
    "Pocket_Terminal": ("Hold and use to run a portable Lua terminal.", [CORE, IRON, CYAN, (FIBRE, 2)]),
    "Gilded_Pocket_Terminal": ("A portable colour terminal with a built-in radio.", [CORE, GOLD, (CYAN, 2), (FIBRE, 2)]),
}
# Keep the original Disk, its blue crystal recipe and item ID for existing saves.
# The indices match the computer's 16 inks and the painted Rover panels.
DISK_TINTS = {}
for number,(colour,dyes) in enumerate([
    ("White","White"), ("Orange","Orange"), ("Magenta",("Pink","Purple")), ("Light_Blue","Azure"),
    ("Yellow","Yellow"), ("Lime",("Yellow","Green")), ("Pink","Pink"), ("Gray","Storm"),
    ("Light_Gray",("White","Void")), ("Cyan","Cyan"), ("Purple","Purple"), ("Blue",None),
    ("Brown",("Red","Green")), ("Green","Green"), ("Red","Red"), ("Black","Black"),
],1):
    if dyes is None:
        continue
    key=colour+"_Disk"
    DISK_TINTS[key]=number
    parts=["Plant_Petals_"+dyes] if isinstance(dyes,str) else ["Ingredient_Crystal_"+d for d in dyes]
    ITEMS[key]=("Carry files in a colour-coded Disk. Change its colour in a Disk Dock.",[COPPER,*parts])

YIELD = {CORE: 2, "Data_Cable": 6, "Paper": 4, "Ink": 4}


def family(name):
    """Names shown by Hytale filters and Lua item and block details."""
    if name in ("Pocket_Terminal","Gilded_Pocket_Terminal"):
        return "Pocket"
    if name in ("Print","Folio","Journal"):
        return "Print"
    if name in ("Link_Plate","Link_Port","Data_Cable"):
        return "Link"
    for group in ("Terminal","Rover","Display","Radio","Disk"):
        if name == group or name.endswith("_"+group):
            return group
    return None


def recipe(name, bill):
    inputs = []
    for row in bill:
        key, n = row if isinstance(row, tuple) else (row, 1)
        local=key in ITEMS or key in BLOCKS
        assert local or key.startswith(("Ingredient_", "Plant_Petals_")), key
        inputs.append({"ItemId": "Glyph_" + key if local else key, "Quantity": n})
    return {"Input": inputs, "OutputQuantity": YIELD.get(name, 1),
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]}
