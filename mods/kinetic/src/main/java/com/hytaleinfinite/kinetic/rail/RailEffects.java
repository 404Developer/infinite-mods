package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import org.joml.Vector3d;

/** One pair of axle strikes per train, spaced by distance and rate limited on fast lines. */
final class RailEffects {
    private int travel;
    private long next;
    private double lastSpeed;
    private boolean exhaust;
    private long smoke;

    /** A burst of hot metal with a short pressure wave. The track and surrounding builds survive. */
    static void crash(Train first, Train second, long target) {
        var world = first.world();
        var store = world.getEntityStore().getStore();
        long pos = first.head().pos();
        var center = new Vector3d((BlockPos.x(pos) + BlockPos.x(target) + 1) * .5,
            BlockPos.y(pos) + .85, (BlockPos.z(pos) + BlockPos.z(target) + 1) * .5);
        int impact = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Crushing_1", -1);
        if (impact >= 0) SoundUtil.playSoundEvent3d(impact, SoundCategory.SFX, center.x, center.y, center.z, 1, .66f, store);
        ParticleUtil.spawnParticleEffect("Kinetic_Splash_Ember", center, store);
        for (int i = 0; i < 6; i++) {
            var point = new Vector3d(center).add(Math.cos(i * Math.PI / 3), (i & 1) * .6, Math.sin(i * Math.PI / 3));
            ParticleUtil.spawnParticleEffect("Kinetic_Rail_Sparks", point, store);
            ParticleUtil.spawnParticleEffect("Kinetic_Fan_Smoke", point, store);
        }
        if (!KineticSettings.current().trainImpacts()) return;
        for (var ref : Creatures.touching(world, new Vector3d(center).sub(3, 3, 3), new Vector3d(center).add(3, 3, 3))) {
            if (!ref.isValid() || RailSpace.allowed(first, null, ref) || RailSpace.allowed(second, null, ref)
                || Creatures.isCreative(store, ref)) continue;
            var person = RailContacts.Person.at(ref);
            var direction = new Vector3d(person.x() - center.x, (person.bottom() + person.top()) / 2 - center.y, person.z() - center.z);
            double reach = 3 - direction.length();
            if (reach <= 0) continue;
            direction.y = Math.max(.5, direction.y);
            Pushing.push(world, ref, direction.normalize(6 * reach), false);
        }
    }

    /** A note carries its pitch. Its instrument depends on the deck directly below it. */
    static boolean play(World world, Wagon wagon, WagonPose pose, WagonBody.Part part) {
        var voice = SignalFittings.voice(part.id());
        if (voice == null || wagon.body == null || wagon.workshop == null) return false;
        int pitch = wagon.workshop.pitch(part);
        if (pitch < 0 || pitch > voice.highest()) return false;
        String support = "";
        boolean covered = false;
        for (var other : wagon.body.parts()) {
            if (other.dx() != part.dx() || other.dz() != part.dz()) continue;
            if (other.dy() == part.dy() - 1) support = other.id();
            if (other.dy() == part.dy() + 1) covered = true;
        }
        var tone = voice.sound(pitch, support, covered);
        if (tone == null) return false;
        int index = SoundEvent.getAssetMap().getIndexOrDefault(tone, -1);
        if (index < 0) return false;
        var at = pose.center(part.dx(), part.dy(), part.dz(), wagon.body.forward());
        if (!WagonDisplays.loaded(world, at, null)) return false;
        SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, at.x, at.y, at.z, 1f, 1f, world.getEntityStore().getStore());
        return true;
    }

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
        if (lead.derailed && world.getTick() >= smoke) {
            smoke = world.getTick() + Math.max(1, world.getTps() / 4);
            ParticleUtil.spawnParticleEffect("Kinetic_Fan_Smoke", new Vector3d(pose.x(), pose.y() + .65, pose.z()), store);
        }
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
