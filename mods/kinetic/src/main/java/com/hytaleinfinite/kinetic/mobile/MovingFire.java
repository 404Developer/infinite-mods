package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Short-lived smoke at the moving hearth. Placed flames keep their own native particle loops. */
public final class MovingFire {
    private static final String VEIL = "Kinetic_Veil_Brazier";

    private MovingFire() {}

    public static boolean lit(BlockType type) {
        if (type == null) return false;
        var id = Blocks.withoutState(type).getId();
        if (id.equals("Bench_Campfire")) {
            String state = type.getCurrentInteractionState();
            return "Processing".equals(state) || "ProcessCompleted".equals(state);
        }
        return id.endsWith("_Brazier") && type.getAmbientSoundEventId() != null;
    }

    /** A gantry supplies a base item ID. Other displays retain the actual block state in their model. */
    public static void follow(World world, String id, long pos, Vector3dc center) {
        if (!due(world, id, pos)) return;
        puff(world, Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)), center);
    }

    public static void show(World world, String model, long pos, Vector3dc center) {
        if (!due(world, model, pos)) return;
        puff(world, BlockType.getAssetMap().getAsset(model), center);
    }

    private static boolean due(World world, String id, long pos) {
        return id != null && (id.contains("Brazier") || id.contains("Bench_Campfire"))
            && Math.floorMod(world.getTick() + Long.hashCode(pos), Math.max(1, world.getTps() / 3)) == 0;
    }

    private static void puff(World world, BlockType type, Vector3dc center) {
        if (!lit(type)) return;
        var smoke = VEIL.equals(type.getId()) ? "Kinetic_Veil_Puff" : "Kinetic_Fan_Smoke";
        ParticleUtil.spawnParticleEffect(smoke, new Vector3d(center).add(0, .32, 0), world.getEntityStore().getStore());
    }
}
