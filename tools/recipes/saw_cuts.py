"""Finishing cuts for the saw table, after stripping and sawing the log."""

WOODS = (
    "Blackwood", "Darkwood", "Deadwood", "Drywood", "Goldenwood", "Greenwood",
    "Hardwood", "Lightwood", "Redwood", "Softwood", "Tropicalwood",
)
STONES = (
    "Aqua", "Basalt", "Calcite", "Ledge", "Lime", "Magma_Cooled", "Marble", "Peach",
    "Quartzite", "Sandstone", "Sandstone_Red", "Sandstone_White", "Shale", "Slate", "Stone", "Volcanic",
)


def saw_cuts(recipe) -> dict[str, dict]:
    """Use whole blocks by item id. A half slab can carry a plank or rock resource tag too."""
    cuts = {}

    def cut(source: str, shape: str, product: str, count: int = 1):
        group = "Wood" if source.startswith("Wood_") else "Stone"
        name = f"Cutting/{group}/Kinetic_Cutting_{source}_{shape}"
        cuts[name] = recipe("Kinetic_Mechanical_Saw", source, 1, [(product, count)], 2.5)

    for wood in WOODS:
        base = f"Wood_{wood}"
        planks = f"{base}_Planks"
        cut(planks, "Beam", f"{base}_Beam", 2)
        cut(planks, "Fence", f"{base}_Fence", 2)
        cut(planks, "Half", f"{planks}_Half", 2)
        cut(planks, "Stairs", f"{base}_Stairs")

    for stone in STONES:
        base = f"Rock_{stone}"
        brick = f"{base}_Brick"
        cobble = f"{base}_Cobble"
        # These two stones only come as cobble and brick. The others also have a solid block.
        if stone not in ("Ledge", "Peach"):
            cut(base, "Brick", brick)
            cut(base, "Beam", f"{base}_Beam", 2)
            cut(base, "Stairs", f"{base}_Stairs")
            # Only cut halves that builders can make from this same stone.
            if stone not in ("Magma_Cooled", "Volcanic"):
                cut(base, "Half", f"{base}_Half", 2)
        cut(cobble, "Brick", brick)
        for block in (cobble, brick):
            cut(block, "Half", f"{block}_Half", 2)
            cut(block, "Stairs", f"{block}_Stairs")
            cut(block, "Wall", f"{block}_Wall", 2)
        cut(brick, "Pillar_Base", f"{brick}_Pillar_Base")
        cut(brick, "Pillar_Middle", f"{brick}_Pillar_Middle")

    return cuts
