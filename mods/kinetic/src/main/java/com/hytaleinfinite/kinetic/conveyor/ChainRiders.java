package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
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
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.side.WrenchRay;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.PassengerMount;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Short-lived native passengers on overhead chains. No mount state is saved with the wheel. */
public final class ChainRiders implements Resource<EntityStore> {
    private static ResourceType<EntityStore, ChainRiders> type;
    private final Map<Ref<EntityStore>, Ride> riders = new HashMap<>();
    private final Map<Ref<EntityStore>, Long> clicks = new HashMap<>();

    /** A signed arc is reversible until the rider has left the hub on the new strand. */
    private record Bend(ChainTarget exit, int sign, double angle, double length) {
        Vector3d point(Site wheel, double progress, Ref<EntityStore> rider) {
            double radius = ChainDisplays.RADIUS;
            double turn = angle - sign * progress / radius;
            return ChainTarget.suspend(new Vector3d(wheel.x() + .5 + radius * Math.cos(turn), wheel.y() + ChainTarget.HUB_HOOK,
                wheel.z() + .5 + radius * Math.sin(turn)), rider);
        }

        float yaw(double progress) {
            double turn = angle - sign * progress / ChainDisplays.RADIUS;
            return (float) Math.atan2(sign * Math.sin(turn), -sign * Math.cos(turn));
        }
    }

    private static final class Ride {
        final PassengerMount mount;
        ChainTarget on;
        double along;
        Bend bend;
        double progress;
        boolean leave;

        Ride(PassengerMount mount, ChainTarget on) {
            this.mount = mount;
            this.on = on;
            along = on.along();
        }

        boolean follow(World world, Ref<EntityStore> rider) {
            if (leave || !mount.valid() || mount.crouched() || !holding(rider.getStore(), rider)) return false;
            var at = connected(world, on);
            if (at == null || bend != null && connected(world, bend.exit()) == null) return false;
            var actor = rider.getStore().getComponent(rider, TransformComponent.getComponentType());
            if (actor == null) return false;
            int sign = (int) Math.signum(at.node().rpm);
            double remaining = ChainDisplays.step(world, at.node().rpm);
            // Sweep short chords around the wheel, using the rest of the tick on the next span.
            while (remaining > 1e-7) {
                double move = Math.min(.18, remaining);
                if (bend != null) {
                    var wheel = connected(world, bend.exit());
                    if (wheel == null) return false;
                    boolean forward = sign == bend.sign();
                    double next = Math.clamp(progress + (forward ? move : -move), 0, bend.length());
                    if (!moveTo(world, rider, actor, bend.point(wheel, next, rider), bend.yaw(next))) return false;
                    remaining -= Math.abs(next - progress);
                    progress = next;
                    if (forward && progress >= bend.length()) {
                        on = bend.exit();
                        along = 0;
                        at = wheel;
                        bend = null;
                    } else if (!forward && progress <= 0) bend = null;
                    continue;
                }
                var span = at.node().spans[on.side()];
                int way = sign * on.strand();
                double next = Math.clamp(along + way * move, 0, span.length());
                if (!moveTo(world, rider, actor, on.feet(at, next, rider), span.yaw())) return false;
                remaining -= Math.abs(next - along);
                along = next;
                if (way > 0 ? along >= span.length() : along <= 0) {
                    bend = choose(world, rider, at, on, sign, way);
                    if (bend == null) return false;
                    progress = 0;
                }
            }
            return true;
        }

        private boolean moveTo(World world, Ref<EntityStore> rider, TransformComponent actor, Vector3d feet, float yaw) {
            if (!ChainTarget.passage(world, actor.getPosition(), feet, rider)) return false;
            mount.follow(feet, yaw);
            return true;
        }
    }

    /** Pick the outgoing tangent nearest the player's look. At a terminal the other strand returns. */
    @Nullable
    private static Bend choose(World world, Ref<EntityStore> rider, Site at, ChainTarget on, int sign, int way) {
        var span = at.node().spans[on.side()];
        Site wheel = way < 0 ? at : ChainConveyors.site(world, span.other(at.pos()));
        if (wheel == null) return null;
        int back = way < 0 ? on.side() : wheel.node().paired(on.token());
        if (back < 0) return null;
        var store = rider.getStore();
        var head = store.getComponent(rider, HeadRotation.getComponentType());
        var look = head == null ? new Vector3d() : new Vector3d(head.getDirection());
        if (!look.isFinite() || Math.hypot(look.x, look.z) < .15)
            look.set(span.dx(), span.dy(), span.dz()).mul(way).normalize();
        double score = -Double.MAX_VALUE;
        int selected = -1;
        for (int i = 0; i < wheel.node().spans.length; i++) {
            var candidate = wheel.node().spans[i];
            if (candidate == null) continue;
            double alignment = candidate.toward(look.x, look.y, look.z);
            if (i == back) alignment -= .15;
            if (alignment <= score) continue;
            score = alignment;
            selected = i;
        }
        if (selected < 0) return null;
        var next = new ChainTarget(wheel.pos(), wheel.node().links[selected], selected, sign, 0, 0);
        var exit = wheel.node().spans[selected];
        if (connected(world, next) == null) return null;
        if (selected != back && (!allowed(world, store, rider, wheel.pos())
                || !allowed(world, store, rider, exit.other(wheel.pos())) || connected(world, next) == null)) return null;
        // The right-hand normal of travel is the outward radius at positive RPM.
        double start = Math.atan2(way * span.dz(), way * span.dx()) + sign * Math.PI / 2;
        double end = Math.atan2(exit.dz(), exit.dx()) + sign * Math.PI / 2;
        double angle = sign * (start - end);
        if (angle < -1e-7) angle += 2 * Math.PI;
        return new Bend(next, sign, start, Math.max(0, angle) * ChainDisplays.RADIUS);
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(ChainRiders.class, ChainRiders::new);
        WrenchRay.register(ChainRiders::hit);
    }

    @Override
    public ChainRiders clone() { return new ChainRiders(); }

    private static ChainRiders of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    public static boolean riding(World world, Ref<EntityStore> rider) {
        return world.isInThread() && of(world).riders.containsKey(rider);
    }

    static void tick(World world) {
        var state = of(world);
        if (!state.clicks.isEmpty()) state.clicks.values().removeIf(tick -> tick < world.getTick());
        if (state.riders.isEmpty()) return;
        for (var it = state.riders.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var ride = entry.getValue();
            if (ride.follow(world, entry.getKey())) continue;
            it.remove();
            ride.mount.release(true);
        }
    }

    private static boolean holding(ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor) {
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        short slot = bar == null ? -1 : bar.getActiveSlot();
        if (slot < 0 || slot >= bar.getInventory().getCapacity()) return false;
        var held = bar.getInventory().getItemStack(slot);
        return !ItemStack.isEmpty(held) && WrenchInteraction.ID.equals(held.getItemId());
    }

    @Nullable
    private static Site connected(World world, ChainTarget on) {
        var a = ChainConveyors.site(world, on.owner());
        if (a == null || a.node().links[on.side()] != on.token()) return null;
        var b = ChainConveyors.site(world, a.node().other(on.owner(), on.side()));
        if (b == null) return null;
        int back = b.node().paired(on.token());
        return back >= 0 && b.node().other(b.pos(), back) == on.owner() ? a : null;
    }

    @Nullable
    private static ChainTarget aimed(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor) {
        var head = entities.getComponent(actor, HeadRotation.getComponentType());
        var eye = BlockHit.eye(entities, actor);
        if (head == null || eye == null || !eye.isFinite()) return null;
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite()) return null;
        ChainTarget best = null;
        for (long pos : ChainConveyors.positionsIn(world)) {
            if (eye.distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5) > 40 * 40) continue;
            var at = ChainConveyors.site(world, pos);
            if (at == null || at.node().station()) continue;
            for (int side = 0; side < 4; side++) {
                if (at.node().links[side] <= 0) continue;
                for (int strand = -1; strand <= 1; strand += 2) {
                    var hit = ChainTarget.hit(at, side, strand, eye, look, best == null ? Double.MAX_VALUE : best.distance());
                    if (hit != null && connected(world, hit) != null) best = hit;
                }
            }
        }
        return best;
    }

    private static boolean allowed(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor, long pos) {
        var manager = entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (manager == null || block == null || block.isUnknown()) return false;
        var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, entities);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), block);
        entities.invoke(actor, event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && block == Blocks.type(world, at.x, at.y, at.z);
    }

    private static boolean hit(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor) {
        if (!world.isInThread()) return false;
        var state = of(world);
        if (state.clicks.getOrDefault(actor, Long.MIN_VALUE) == world.getTick()) return true;
        var ride = state.riders.get(actor);
        if (ride != null) {
            ride.leave = true;
            return true;
        }
        var motion = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        if (motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching) return false;
        var target = aimed(world, entities, actor);
        if (target == null) return false;
        state.clicks.put(actor, world.getTick());
        var at = connected(world, target);
        if (at == null) return true;
        long far = at.node().other(target.owner(), target.side());
        if (!allowed(world, entities, actor, target.owner()) || !allowed(world, entities, actor, far)) return true;
        // The ECS may still be iterating the player. Attach only after the interaction has flushed.
        world.execute(() -> board(world, actor, target));
        return true;
    }

    private static void board(World world, Ref<EntityStore> actor, ChainTarget expected) {
        if (!PassengerMount.available(world, actor) || !holding(actor.getStore(), actor)) return;
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !player.isValid() || !actor.equals(player.getReference())) return;
        var current = aimed(world, actor.getStore(), actor);
        if (current == null || current.owner() != expected.owner() || current.token() != expected.token()
                || current.strand() != expected.strand() || Math.abs(current.along() - expected.along()) > .5) return;
        var at = connected(world, current);
        if (at == null) return;
        var feet = current.feet(at, current.along(), actor);
        var transform = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        if (transform == null || !ChainTarget.passage(world, transform.getPosition(), feet, actor)) {
            player.sendMessage(Message.raw("Clear a path underneath the chain"));
            return;
        }
        var mount = PassengerMount.attach(world, actor, feet, at.node().spans[current.side()].yaw());
        if (mount == null) return;
        of(world).riders.put(actor, new Ride(mount, current));
        player.sendMessage(Message.raw("Look toward the next chain · Crouch or put away the wrench to let go"));
    }
}
