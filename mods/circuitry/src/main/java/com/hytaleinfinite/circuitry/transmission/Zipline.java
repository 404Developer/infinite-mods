package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.PassengerMount;
import com.hytaleinfinite.api.entity.SuspendedRider;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.side.WrenchRay;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.transmission.TransmissionDisplays.Route;
import com.hytaleinfinite.circuitry.transmission.TransmissionDisplays.Segment;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A native passenger follows one strand of the same segmented curve that is shown to clients. */
public final class Zipline implements Resource<EntityStore> {
    private static ResourceType<EntityStore, Zipline> type;
    private static final ItemStack HANDLE = new ItemStack("Circuitry_Zipline_Handle");
    private static final Vector3d ZERO = new Vector3d();
    private static final VelocityConfig JUMP = new VelocityConfig();
    private final Map<Ref<EntityStore>, Ride> riders = new HashMap<>();
    private final Map<Ref<EntityStore>, Long> clicks = new HashMap<>();

    static void register(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(Zipline.class, Zipline::new);
        WrenchRay.register(Zipline::hit);
    }

    private static Zipline of(World world) { return world.getEntityStore().getStore().getResource(type); }
    @Override public Zipline clone() { return new Zipline(); }

    public static boolean riding(World world, Ref<EntityStore> actor) {
        return world.isInThread() && of(world).riders.containsKey(actor);
    }

    private record Target(Route route, Segment[] segments, int index, double progress, int sign, double depth) {
        Segment part() { return segments[index]; }
        Vector3d feet(Ref<EntityStore> rider) {
            return SuspendedRider.suspend(new Vector3d(part().start()).lerp(part().end(), progress), rider);
        }
        float yaw() {
            return (sign > 0 ? Rotation3f.lookAt(part().start(), part().end())
                : Rotation3f.lookAt(part().end(), part().start())).yaw();
        }
    }

    @Nullable private static Target aim(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor) {
        var head = entities.getComponent(actor, HeadRotation.getComponentType());
        var eye = BlockHit.eye(entities, actor);
        if (head == null || eye == null || !eye.isFinite()) return null;
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite()) return null;
        Target[] best = new Target[1];
        TransmissionDisplays.of(world).conductors((route, wire) -> {
            for (int i = 0; i < wire.length; i++) {
                var start = wire[i].start();
                var end = wire[i].end();
                var offset = new Vector3d(eye).sub(start);
                var axis = new Vector3d(end).sub(start);
                double length = axis.length();
                axis.div(length);
                double dot = axis.dot(look);
                double cross = 1 - dot * dot;
                double along = cross < .000001 ? offset.dot(axis) + dot
                    : (offset.dot(axis) - dot * offset.dot(look)) / cross;
                double t = Math.clamp(along / length, 0, 1);
                var point = new Vector3d(start).lerp(end, t);
                double distance = new Vector3d(point).sub(eye).dot(look);
                if (distance <= 0 || distance > 6 || best[0] != null && distance >= best[0].depth) continue;
                if (new Vector3d(eye).fma(distance, look).distanceSquared(point) > .22 * .22
                        || !SuspendedRider.clear(world, eye, point, ZERO, ZERO)) continue;
                int way = Math.abs(dot) > .05 ? (dot < 0 ? -1 : 1) : (axis.y > 0 ? -1 : 1);
                best[0] = new Target(route, wire, i, t, way, distance);
            }
        });
        return best[0];
    }

    private static boolean access(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor, long pos) {
        if (!MachinePermissions.registered()) return true;
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        var tower = Transmission.pole(world, pos);
        return player != null && tower != null && FieldImpact.permitted(world, pos, pos, player.getUuid(),
            MachinePermissions.Kind.USE, WrenchInteraction.ID, tower.terminal() ? Transmission.TERMINAL : Transmission.POLE);
    }

    private static boolean permitted(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor, long pos) {
        var manager = entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (manager == null || block == null || !Transmission.ready(world, pos) || !access(world, entities, actor, pos)) return false;
        var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, entities);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), block);
        entities.invoke(actor, event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && block == Blocks.type(world, at.x, at.y, at.z);
    }

    private static boolean hit(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor) {
        var state = of(world);
        if (state.clicks.getOrDefault(actor, -1L) == world.getTick()) return true;
        var riding = state.riders.get(actor);
        if (riding != null) {
            var head = entities.getComponent(actor, HeadRotation.getComponentType());
            riding.jump = head != null && head.getDirection().y > .7;
            riding.exit = true;
            state.clicks.put(actor, world.getTick());
            return true;
        }
        var movement = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching) return false;
        var target = aim(world, entities, actor);
        if (target == null) return false;
        state.clicks.put(actor, world.getTick());
        if (permitted(world, entities, actor, target.route.start()) && permitted(world, entities, actor, target.route.end())) {
            world.execute(() -> board(world, actor, target));
        }
        return true;
    }

    private static boolean equipped(Ref<EntityStore> actor) {
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        short slot = bar == null ? -1 : bar.getActiveSlot();
        if (slot < 0 || slot >= bar.getInventory().getCapacity()) return false;
        var item = bar.getInventory().getItemStack(slot);
        return !ItemStack.isEmpty(item) && WrenchInteraction.ID.equals(item.getItemId());
    }

    private static boolean intact(World world, Route route) {
        var grid = LineGrid.of(world);
        return grid.reciprocal(route.start(), route.end(), route.key())
            && grid.reciprocal(route.end(), route.start(), route.key());
    }

    private static void board(World world, Ref<EntityStore> actor, Target expected) {
        if (!PassengerMount.available(world, actor) || !equipped(actor)) return;
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        var pose = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        if (player == null || !player.isValid() || !actor.equals(player.getReference()) || pose == null) return;
        var point = aim(world, actor.getStore(), actor);
        if (point == null || !point.route.equals(expected.route)) return;
        var feet = point.feet(actor);
        if (!intact(world, point.route) || !access(world, actor.getStore(), actor, point.route.start())
                || !access(world, actor.getStore(), actor, point.route.end())
                || !SuspendedRider.passage(world, pose.getPosition(), feet, actor)) {
            player.sendMessage(Message.raw("Use an active span with clear space underneath"));
            return;
        }
        var mount = PassengerMount.attach(world, actor, feet, point.yaw(), HANDLE, false);
        if (mount == null) return;
        of(world).riders.put(actor, new Ride(mount, point));
        player.sendMessage(Message.raw("Face an end to accelerate or reverse. Look sideways to coast. Jump or wrench upward to leap. Crouch or put the wrench away to drop."));
    }

    private static final class Ride {
        private final PassengerMount mount;
        private Target point;
        private boolean exit, jump;
        private double speed;

        private Ride(PassengerMount mount, Target point) {
            this.mount = mount;
            this.point = point;
            speed = point.sign * 3;
        }

        // A native passenger can turn their head even when the client consumes movement keys.
        // Use the horizontal bearing on ordinary spans so a glance up the sag never reverses it.
        private double throttle(HeadRotation head, Vector3d tangent) {
            var look = new Vector3d(head.getDirection());
            double side = Math.hypot(tangent.x, tangent.z);
            double gaze = Math.hypot(look.x, look.z);
            double along = side < .1 ? tangent.dot(look) : gaze < .02 ? 0
                : (tangent.x * look.x + tangent.z * look.z) / (side * gaze);
            return Math.abs(along) > .25 ? Math.signum(along) : 0;
        }

        /** Give a fast rider room to jump before reaching the last mast on this strand. */
        private boolean nearEnd(int sign, double window) {
            var part = point.part();
            double remaining = part.start().distance(part.end()) * (sign > 0 ? 1 - point.progress : point.progress);
            for (int i = point.index + sign; remaining < window; i += sign) {
                if (i < 0 || i >= point.segments.length || point.segments[i].strand() != part.strand()) return true;
                var next = point.segments[i];
                remaining += next.start().distance(next.end());
            }
            return false;
        }

        private boolean tick(World world, Ref<EntityStore> actor) {
            if (!mount.valid() || mount.crouched() || !equipped(actor) || !intact(world, point.route)
                    || !access(world, actor.getStore(), actor, point.route.start())
                    || !access(world, actor.getStore(), actor, point.route.end())) {
                jump = false;
                return false;
            }
            var movement = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType());
            jump |= movement != null && movement.getMovementStates() != null && movement.getMovementStates().jumping;
            if (exit || jump) return false;
            var pose = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
            var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
            if (pose == null || head == null) return false;
            int tps = Math.max(1, world.getTps());
            var part = point.part();
            var tangent = new Vector3d(part.end()).sub(part.start()).normalize();
            if (!tangent.isFinite()) return false;
            double drive = 40 * throttle(head, tangent) - 32 * tangent.y;
            speed = Math.clamp((speed + drive / tps) * Math.pow(.97, 20d / tps), -160, 160);
            int sign = speed < 0 ? -1 : 1;
            double left = Math.abs(speed) / tps;
            if (Math.abs(speed) > 12 && nearEnd(sign, 3 + left)) {
                jump = true;
                return false;
            }
            while (left > .00001) {
                part = point.part();
                double length = part.start().distance(part.end());
                double move = Math.min(4, left);
                double progress = Math.clamp(point.progress + sign * move / length, 0, 1);
                left -= length * Math.abs(progress - point.progress);
                point = new Target(point.route, point.segments, point.index, progress, sign, 0);
                var feet = point.feet(actor);
                if (!SuspendedRider.passage(world, pose.getPosition(), feet, actor)) return false;
                mount.follow(feet, point.yaw());
                if (progress == (point.sign > 0 ? 1 : 0)) {
                    int next = point.index + point.sign;
                    if (next < 0 || next >= point.segments.length || point.segments[next].strand() != part.strand()) {
                        jump = true;
                        return false;
                    }
                    point = new Target(point.route, point.segments, next, 1 - progress, point.sign, 0);
                }
            }
            return true;
        }

        private void release(World world, Ref<EntityStore> actor) {
            if (!mount.release(true) || !jump) return;
            var velocity = actor.getStore().getComponent(actor, Velocity.getComponentType());
            if (velocity == null) return;
            var feet = point.feet(actor);
            var impulse = new Vector3d(point.part().end()).sub(point.part().start()).normalize()
                .mul(Math.clamp(speed, -10d, 10d));
            impulse.y = 5.2;
            // Release in place if the jump would carry the rider into a mast or a low roof.
            if (SuspendedRider.passage(world, feet, new Vector3d(feet).fma(.25, impulse), actor))
                velocity.addInstruction(impulse, JUMP, ChangeVelocityType.Set);
        }
    }

    static void tick(World world) {
        var state = of(world);
        state.clicks.values().removeIf(tick -> tick < world.getTick());
        state.riders.entrySet().removeIf(entry -> {
            if (entry.getValue().tick(world, entry.getKey())) return false;
            entry.getValue().release(world, entry.getKey());
            return true;
        });
    }
}
