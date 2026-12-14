"""Window colours shared by the canister, station and cartridge."""
from infinite_art.pixel import AMBER, BRASS, COPPER, EMERALD, GRAPHITE, IVORY, STEEL, VIOLET

LIQUIDS = {
    "CrudeOil": (GRAPHITE, COPPER),
    "HeavyOil": (VIOLET, STEEL),
    "Naphtha": (BRASS, IVORY),
    "Diesel": (AMBER, BRASS),
    "Biofuel": (EMERALD, IVORY),
    "Steam": (STEEL, IVORY),
}
ACCENTS = (AMBER, EMERALD, VIOLET)

GLYPHS = {
    "CrudeOil": (14, 17, 16, 16, 17, 14), "HeavyOil": (17, 17, 31, 17, 17, 17),
    "Naphtha": (17, 25, 21, 19, 17, 17), "Diesel": (30, 17, 17, 17, 17, 30),
    "Biofuel": (30, 17, 30, 17, 17, 30), "Steam": (15, 16, 14, 1, 17, 14),
}
