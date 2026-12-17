"""Window colours shared by the canister, station and cartridge."""
from infinite_art.pixel import AMBER, BRASS, COPPER, EMERALD, GRAPHITE, IVORY, RED, STEEL, TEAL, VIOLET

LIQUIDS = {
    "CrudeOil": (GRAPHITE, COPPER),
    "HeavyOil": (VIOLET, STEEL),
    "Naphtha": (BRASS, IVORY),
    "Diesel": (AMBER, BRASS),
    "Biofuel": (EMERALD, IVORY),
    "Steam": (STEEL, IVORY),
}
PORTABLE = {
    **LIQUIDS,
    "Poison": (TEAL, EMERALD),
    "Slime": (EMERALD, TEAL),
    "Slime_Red": (RED, COPPER),
    "Tar": (GRAPHITE, STEEL),
    "Tar_Void": (GRAPHITE, VIOLET),
    "Honey": (BRASS, AMBER),
    "Chocolate": (COPPER, BRASS),
    "BuildersTea": (EMERALD, AMBER),
    "Milk": (STEEL, IVORY),
    "Sample": (VIOLET, IVORY),
}
ACCENTS = (AMBER, EMERALD, VIOLET)

GLYPHS = {
    "CrudeOil": (14, 17, 16, 16, 17, 14), "HeavyOil": (17, 17, 31, 17, 17, 17),
    "Naphtha": (17, 25, 21, 19, 17, 17), "Diesel": (30, 17, 17, 17, 17, 30),
    "Biofuel": (30, 17, 30, 17, 17, 30), "Steam": (15, 16, 14, 1, 17, 14),
    "Poison": (30, 17, 17, 30, 16, 16),
    "Slime": (14, 17, 31, 21, 31, 14),
    "Slime_Red": (30, 17, 17, 30, 18, 17),
    "Tar": (31, 4, 4, 4, 4, 4),
    "Tar_Void": (17, 17, 17, 17, 10, 4),
    "Honey": (17, 17, 31, 17, 17, 17),
    "Chocolate": (14, 17, 16, 16, 17, 14),
    "BuildersTea": (4, 2, 0, 31, 21, 14),
    "Milk": (17, 27, 21, 21, 17, 17),
    "Sample": (14, 17, 2, 4, 0, 4),
}
