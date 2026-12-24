package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;
import javax.annotation.Nullable;

/** A survey and a machine identify the very same deposits. Existing worlds need no changes. */
final class Deposits {
    enum Match { DEPOSIT, NONE, UNLOADED }

    static final String NODE = "Circuitry_Resource_Node_";
    static final String SEAM = "Circuitry_Seam_";
    static final List<String> GENERATED = List.of("Iron", "Copper", "Gold", "Cobalt", "Silver", "Thorium",
        "Adamantite", "Mithril", "Onyxium", "Prisma", "Uranium",
        "Charcoal", "RedCrystal", "BlueCrystal", "Emerald", "Diamond");
    private static final Map<String, String> ORES = ores();

    private Deposits() {}

    static String product(String metal) {
        return switch (metal) {
            case "Uranium" -> "Circuitry_Raw_Uranium";
            case "Charcoal" -> "Ingredient_Charcoal";
            case "RedCrystal" -> "Ingredient_Crystal_Red";
            case "BlueCrystal" -> "Ingredient_Crystal_Blue";
            case "Emerald" -> "Rock_Gem_Emerald";
            case "Diamond" -> "Rock_Gem_Diamond";
            default -> "Ore_" + metal;
        };
    }

    static String label(String resource) {
        return switch (resource) {
            case "RedCrystal" -> "Red Crystal";
            case "BlueCrystal" -> "Blue Crystal";
            default -> resource;
        };
    }

    private static Map<String, String> ores() {
        var ores = new HashMap<String, String>();
        for (String metal : GENERATED) {
            ores.put(NODE + metal, metal);
            ores.put(SEAM + metal, metal);
        }
        ores.put("Circuitry_Uranium_Ore", "Uranium");
        for (String metal : List.of("Iron", "Silver", "Copper", "Gold", "Cobalt", "Thorium", "Adamantite", "Mithril")) {
            String rocks = switch (metal) {
                case "Iron", "Silver" -> "Basalt Sandstone Shale Slate Stone Volcanic";
                case "Copper" -> "Sandstone Shale Stone";
                case "Gold" -> "Basalt Calcite Sandstone Shale Stone Volcanic";
                case "Cobalt" -> "Shale Slate";
                case "Thorium" -> "Mud Sandstone";
                case "Adamantite" -> "Magma";
                case "Mithril" -> "Stone";
                default -> throw new IllegalArgumentException(metal);
            };
            for (String rock : rocks.split(" ")) {
                ores.put("Ore_" + metal + "_" + rock, metal);
            }
        }
        return Map.copyOf(ores);
    }

    /** A null cell is unloaded. Only actual air lets a drill or a lens look past it. */
    @Nullable
    static String read(World world, long pos) {
        var type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return type == null ? null : type == BlockType.EMPTY ? "" : type.getId();
    }

    @Nullable
    static String candidate(@Nullable String block) {
        return block == null ? null : ORES.get(block);
    }

    /** A resource node or a seam of three touching ore blocks. Never count loose ore items or machines. */
    static Match check(LongFunction<String> read, long pos, String block) {
        String metal = candidate(block);
        if (metal == null) {
            return Match.NONE;
        }
        if (block.startsWith(NODE)) {
            return Match.DEPOSIT;
        }
        int neighbours = 0, unknown = 0;
        for (Direction face : Direction.ALL) {
            String other = read.apply(BlockPos.offset(pos, face));
            if (other == null) {
                unknown++;
            } else if (!other.startsWith(NODE) && metal.equals(candidate(other)) && ++neighbours == 2) {
                return Match.DEPOSIT;
            }
        }
        return neighbours + unknown >= 2 ? Match.UNLOADED : Match.NONE;
    }
}
