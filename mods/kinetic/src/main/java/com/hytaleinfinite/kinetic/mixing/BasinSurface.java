package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.Bits;
import java.util.List;
import org.joml.Vector3d;

/** A short-lived horizontal patch in the bowl, at the same height as the floating ingredients. */
public final class BasinSurface {
    private BasinSurface() {}

    static void show(World world, int x, int y, int z, Basin basin) {
        Vector3d at = new Vector3d(x + .5, y + basin.level() + .003, z + .5);
        draw(world, "Kinetic_Basin_Surface", at, basin, Bits.near(world, at));
    }

    public static void splash(World world, int x, int y, int z, Basin basin) {
        Vector3d at = new Vector3d(x + .5, y + .75, z + .5);
        splash(world, at, basin, Bits.near(world, at));
    }

    static void splash(World world, Vector3d at, Basin basin, List<Ref<EntityStore>> near) {
        draw(world, "Kinetic_Mixing", at, basin, near);
    }

    private static void draw(World world, String system, Vector3d at, Basin basin, List<Ref<EntityStore>> near) {
        var liquid = basin.fluids.surface();
        if (liquid == null || near.isEmpty()) {
            return;
        }
        int colour = switch (liquid.fluid()) {
            case "Lava" -> 0xffb02e;
            case "CrudeOil" -> 0x54595e;
            case "HeavyOil" -> 0x8b5cf6;
            case "Naphtha" -> 0xeecb6a;
            case "Diesel" -> 0xd87800;
            case "Biofuel" -> 0x25d48a;
            case "Steam" -> 0xf2e9d6;
            default -> 0x3cb4c4;
        };
        Color tint = new Color((byte) (colour >> 16), (byte) (colour >> 8), (byte) colour);
        ParticleUtil.spawnParticleEffect(system, at, 0, 0, 0, 1, tint, near, world.getEntityStore().getStore());
    }
}
