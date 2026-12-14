package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3d;

/** Fixed, short-lived sleeves. Nearby players see the same shaft without placing anything in it. */
final class IntakeSleeve {
    private IntakeSleeve() {}

    static void show(World world, int x, int y, int z, int length) {
        if (world.getPlayerRefs().isEmpty()) {
            return;
        }
        var store = world.getEntityStore().getStore();
        // Use long sections for deep shafts and reserve the final cell for the strainer.
        int remaining = length - 1;
        while (remaining > 0) {
            int size = Math.min(8, Integer.highestOneBit(remaining));
            var at = new Vector3d(x + 0.5, y - size * 0.5, z + 0.5);
            ParticleUtil.spawnParticleEffect("Circuitry_Intake_" + size, at, store);
            y -= size;
            remaining -= size;
        }
        ParticleUtil.spawnParticleEffect("Circuitry_Intake_Tip", new Vector3d(x + 0.5, y - 0.5, z + 0.5), store);
    }
}
