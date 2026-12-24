package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.PressurePlate;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

/** Optical materials shared by the mining head and the handheld emitter. */
public final class BeamMaterials {
    static final String TARGET = "Deco_Target";
    static final String SEED = "Circuitry_Prism_Seed";
    static final String SMALL = "Rock_Crystal_Purple_Small";
    static final String MEDIUM = "Rock_Crystal_Purple_Medium";
    static final String LARGE = "Rock_Crystal_Purple_Large";
    private static final Set<String> GLASS = Set.of("Kinetic_Clear_Glass", "Glass_Test_Blue", "Glass_Test_Green",
        "Glass_Test_Purple", "Glass_Test_Red", "Glass_Test_White", "Glass_Test_Yellow");

    private BeamMaterials() {}

    /** Some raw materials double as decoration. Only the corresponding source rock
     * may award a mining bonus when it is converted into that material. */
    public static boolean isDepositProduct(String block, String item) {
        var resource = Deposits.candidate(block);
        return resource != null && !block.equals(item) && item.equals(Deposits.product(resource));
    }

    public static boolean passes(@Nullable BlockType type) {
        if (type == null || type.isUnknown() || type.getBlockEntity() != null || type.getBench() != null) return false;
        String id = Blocks.withoutState(type).getId();
        return SMALL.equals(id) || MEDIUM.equals(id) || GLASS.contains(id)
            || id.startsWith("Kinetic_Stained_") && id.endsWith("_Glass");
    }

    /** Only tracking beams ignore small vegetation and low treads. Mining and power still see those blocks. */
    static boolean hunterPass(@Nullable String id) {
        if (id == null) return false;
        if (id.isEmpty()) return true;
        var type = Blocks.withoutState(BlockType.getAssetMap().getAsset(id));
        if (type == null || type.isUnknown()) return false;
        String base = type.getId();
        if (PressurePlate.IDS.contains(base) || base.equals("Signals_Pressure_Plate") || base.equals("Signals_Wooden_Pressure_Plate")
                || base.equals("Signals_Light_Weighted_Pressure_Plate") || base.equals("Signals_Heavy_Weighted_Pressure_Plate")) {
            return true;
        }
        // Native caps carry a farming component. Sight never reads or changes it.
        if (base.startsWith("Plant_Crop_Mushroom_Cap_") || base.startsWith("Plant_Crop_Mushroom_Flatcap_")
                || base.startsWith("Plant_Crop_Mushroom_Common_") && !base.endsWith("_Large")) return true;
        if (type.getBlockEntity() != null || type.getBench() != null) return false;
        return base.startsWith("Plant_Grass_") || base.equals("Plant_Vine")
            || base.startsWith("Plant_Vine_") && !base.startsWith("Plant_Vine_Thick_");
    }

    public static boolean seed(@Nullable BlockType type) {
        return type != null && !type.isUnknown() && SEED.equals(type.getId());
    }

    /** Accepted work, capped to one physical growth step per pulse. */
    public static long energize(World world, long source, long target, UUID owner, long energy, String action) {
        return energize(world, source, target, owner, energy, action, () -> true);
    }

    public static long energize(World world, long source, long target, UUID owner, long energy, String action,
                                BooleanSupplier valid) {
        if (!world.isInThread() || source == target || energy <= 0) return 0;
        var seed = PrismSeed.at(world, target);
        return seed == null ? 0 : seed.advance(world, source, target, owner, energy, action, valid);
    }

    /** A sample setting can still recover the unprocessed crystal. */
    @Nullable
    public static String refine(String block) {
        return switch (block) {
            case LARGE -> "Circuitry_Prism_Dust";
            case "Circuitry_Uranite_Crystal" -> "Circuitry_Dust_Plutonium";
            default -> null;
        };
    }
}
