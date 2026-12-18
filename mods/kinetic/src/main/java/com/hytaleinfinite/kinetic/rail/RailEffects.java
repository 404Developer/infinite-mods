package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import org.joml.Vector3d;

/** One pair of axle strikes per train, spaced by distance and rate limited on fast lines. */
final class RailEffects {
    private int travel;
    private long next;
    private double lastSpeed;
    private boolean exhaust;

    /** Limit an assembled chord to four sources, in order from the front of the train. */
    static boolean horn(Train train) {
        var world = train.world();
        var store = world.getEntityStore().getStore();
        int played = 0;
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.body == null || wagon.workshop == null || wagon.spacer) continue;
            var pose = WagonPose.loadedBody(world, car.pos(), wagon);
            if (pose == null) continue;
            for (var part : wagon.body.parts()) {
                boolean whistle = SteamPower.WHISTLE.equals(part.id());
                if (!whistle && !Instruments.isBell(part.id())) continue;
                var mount = wagon.workshop.control(part);
                if (mount == null || (whistle ? mount.whistle() == null : mount.instrument() == null)) continue;
                var at = pose.center(part.dx(), part.dy(), part.dz(), wagon.body.forward());
                if (!WagonDisplays.loaded(world, at, null)) continue;
                var tone = whistle ? mount.whistle().tone() : mount.instrument().chime();
                int index = SoundEvent.getAssetMap().getIndexOrDefault(tone, -1);
                if (index < 0) continue;
                SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, at.x, at.y, at.z, 1f, 1f, store);
                if (whistle) ParticleUtil.spawnParticleEffect("Kinetic_Whistle_Steam", at.add(0, .5, 0), store);
                if (++played == 4) return true;
            }
        }
        return played > 0;
    }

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
