package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.accelerator.RiftLanding;
import com.hytaleinfinite.circuitry.accelerator.RiftTransit;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** A one-use, five-second return portal. Resolve the destination on its own world thread. */
record ReturnGate(Vector3d center, float angle, long expires, World destination, long home) {
    static String open(World world, PlayerRef player, Ref<EntityStore> ref, AugmentProfile profile) {
        if (profile.motion.gate != null || profile.nextPortal > world.getTick()) return "Gateway is already open.";
        World target;
        try {
            target = Universe.get().getWorld(UUID.fromString(profile.homeWorld));
        } catch (IllegalArgumentException badHome) {
            return "Fit Gateway again to record a destination.";
        }
        if (target == null) return "The destination world is offline.";
        var look = TargetUtil.getLook(ref, ref.getStore());
        var ray = new Vector3d(look.getDirection()).normalize(.25);
        var point = new Vector3d(look.getPosition());
        if (!point.isFinite() || !ray.isFinite()) return "Aim at a clear space.";
        Vector3d center = null;
        for (int step = 1; step <= 24; step++) {
            point.add(ray);
            if (!clear(world, point.x, point.y, point.z)) break;
            if (step >= 5) center = new Vector3d(point);
        }
        if (center == null) return "Aim into clear space at least two blocks away.";
        if (!access(world, center, player)) return "Gateway is not permitted here.";
        profile.motion.gate = new ReturnGate(center, (float) Math.atan2(ray.x, ray.z),
            world.getTick() + 5L * world.getTps(), target, profile.home);
        profile.nextPortal = world.getTick() + world.getTps();
        return "Step into the gateway within five seconds.";
    }

    private static boolean clear(World world, double x, double y, double z) {
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        var block = Blocks.type(world, bx, by, bz);
        return block != null && Blocks.isClear(block) && Fluids.fluid(world, bx, by, bz) == null;
    }

    private static boolean access(World world, Vector3d center, PlayerRef player) {
        return clear(world, center.x, center.y, center.z) && RiftLanding.access(world,
            (int) Math.floor(center.x), (int) Math.floor(center.y), (int) Math.floor(center.z), player.getUuid());
    }

    /** Intersect the body with the upright aperture, including the wearer's applied scale. */
    private boolean touching(Vector3d feet, RiftLanding shape) {
        var local = new Vector3d(feet).sub(center).rotateY(-angle);
        var low = shape.min();
        var high = shape.max();
        double width = Math.max(Math.abs(low.x), Math.abs(high.x));
        double depth = Math.max(Math.abs(low.z), Math.abs(high.z));
        double sin = Math.abs(Math.sin(angle)), cos = Math.abs(Math.cos(angle));
        return Math.abs(local.x) <= .65 + width * cos + depth * sin
            && Math.abs(local.z) <= .075 + depth * cos + width * sin
            && local.y + high.y >= -1 && local.y + low.y <= 1;
    }

    boolean tick(World world) {
        if (world.getTick() >= expires) return true;
        if (world.getTick() % Math.max(1, world.getTps() / 5) == 0) {
            var matrix = new Matrix4f().translation((float) center.x, (float) center.y, (float) center.z)
                .rotateY(angle).scale(1.3f, 2f, .15f).get(new float[16]);
            for (var player : world.getPlayerRefs()) {
                var ref = ChargeStations.live(world, player);
                var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (body == null || body.getPosition().distanceSquared(center) > 64 * 64) continue;
                player.getPacketHandler().writeNoCache(new DisplayDebug(DebugShape.Cube, matrix,
                    new Vector3f(.65f, .23f, 1), .26f, (byte) DebugUtils.FLAG_NO_SOLID, null, 1f, null));
            }
            ParticleUtil.spawnParticleEffect("Circuitry_Spectrum", center, world.getEntityStore().getStore());
        }
        for (var traveller : world.getPlayerRefs()) {
            var ref = ChargeStations.live(world, traveller);
            var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (body == null || body.getPosition().distanceSquared(center) > 100 || !RiftTransit.available(ref)) continue;
            var shape = RiftLanding.traveller(ref);
            if (!touching(body.getPosition(), shape) || !access(world, center, traveller)) continue;
            transport(world, traveller, ref, shape);
            return true;
        }
        return false;
    }

    private void transport(World source, PlayerRef traveller, Ref<EntityStore> ref, RiftLanding shape) {
        var passenger = traveller.getUuid();
        CompletableFuture.completedFuture(destination).thenComposeAsync(world -> shape.gateway(world, home, passenger), destination)
            .whenCompleteAsync((at, error) -> {
                if (!ref.equals(ChargeStations.live(source, traveller)) || !RiftTransit.available(ref)
                        || !shape.equals(RiftLanding.traveller(ref)) || !access(source, center, traveller)) return;
                var store = ref.getStore();
                var body = store.getComponent(ref, TransformComponent.getComponentType());
                if (!touching(body.getPosition(), shape)) return;
                if (error != null || at == null || !destination.isAlive()
                        || Universe.get().getWorld(destination.getWorldConfig().getUuid()) != destination) {
                    traveller.sendMessage(Message.raw("The landing is obstructed, protected or too small."));
                    return;
                }
                if (destination == source) Creatures.put(source, ref, at);
                else store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(destination, at, body.getRotation()));
            }, source);
    }
}
