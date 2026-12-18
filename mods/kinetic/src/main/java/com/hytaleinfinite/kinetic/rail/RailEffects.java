package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3d;

/** One pair of axle strikes per train, spaced by distance and rate limited on fast lines. */
final class RailEffects {
    private int travel;
    private long next;
    private double lastSpeed;
    private boolean exhaust;

    void advance(int distance, boolean powered) {
        travel += distance;
        exhaust |= powered;
    }

    void show(World world, Wagon lead, WagonPose pose) {
        double speed = lead.drive.speed();
        boolean brake = speed < .01 && lastSpeed >= 1;
        lastSpeed = speed;
        if (world.getPlayerRefs().isEmpty()) {
            travel = 0;
            exhaust = false;
            return;
        }
        var store = world.getEntityStore().getStore();
        if (brake) {
            ParticleUtil.spawnParticleEffect("Kinetic_Rail_Sparks",
                new Vector3d(pose.x(), pose.y() - .35, pose.z()), store);
            travel = 0;
            exhaust = false;
        }
        if (travel < 2 * Wagon.HALF || world.getTick() < next || speed <= 0) return;
        travel %= 2 * Wagon.HALF;
        next = world.getTick() + Math.max(1, world.getTps() / 6);
        int index = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Rail_Roll", -1);
        float power = (float) Math.min(1, Math.sqrt(speed / 28));
        if (index >= 0) SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, pose.x(), pose.y() - .25, pose.z(),
            .16f + power * .64f, .79f + power * .51f, store);
        if (exhaust) {
            ParticleUtil.spawnParticleEffect("Kinetic_Whistle_Steam",
                new Vector3d(pose.x() + pose.dz() * .5, pose.y() + .15, pose.z() - pose.dx() * .5), store);
            exhaust = false;
        }
    }
}
