package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.rail.Train.Car;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Wrench the first visible piece of rolling stock, even when the client selected air or track. */
public final class RailWrench {
    private static final Map<Ref<EntityStore>, Long> USED = Collections.synchronizedMap(new WeakHashMap<>());
    private static final double MARGIN = 1.0 / 32;

    private RailWrench() {}

    /** Occupied track and drawn curves have their own actions before ordinary tool pickup. */
    static void registerParts() {
        var track = new WrenchInteraction.Part() {
            @Override public RotationTuple turn(BlockType type, RotationTuple before) { return null; }

            @Override public boolean canRemove(World world, long pos, boolean pickup) {
                if (!pickup) return false;
                var post = RailPost.at(world, pos);
                if (post != null) {
                    if (post.loose()) return true;
                    if (RailPost.linked(world, pos) == null) return false;
                    pos = post.track(pos);
                }
                var rail = Railways.at(world, pos);
                return rail != null && !rail.occupied() && !rail.wreck() && !rail.gate()
                    && (post != null || rail.post == 0 && rail.flex() == null)
                    && !RailSections.claimed(world, pos, null) && !TrackPath.reserved(world, pos, pos)
                    && !Railways.intersects(world, LongSet.of(), LongSet.of(pos));
            }

            // RailTraffic and RailPost.Watch invalidate routes and release links on actual removal.
            @Override public void changed(World world, long pos) {}
        };
        for (var gauge : Railways.TRACKS) {
            for (var id : gauge) WrenchInteraction.registerPart(id, track);
        }
        for (var id : RailPost.ITEMS) WrenchInteraction.registerPart(id, track);
    }

    private record Hit(Car car, boolean joint) {}

    /** A protected or refused train click is consumed so it cannot also operate a block behind it. */
    public static boolean hit(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor) {
        if (!world.isInThread() || !holding(world, entities, actor)) return false;
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !actor.equals(player.getReference())) return false;
        long tick = world.getTick();
        if (USED.getOrDefault(actor, Long.MIN_VALUE) == tick) return true;
        Hit hit = aimed(world, entities, actor);
        if (hit == null) return false;
        USED.put(actor, tick);

        long pos = hit.car.pos();
        var at = new Vector3i(x(pos), y(pos), z(pos));
        var block = Blocks.type(world, at.x, at.y, at.z);
        var manager = entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        if (manager == null || block == null || block.isUnknown()) return true;
        var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, entities);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), block);
        entities.invoke(actor, event);
        if (event.isCancelled() || !at.equals(event.getTargetBlock()) || !holding(world, entities, actor)
                || !actor.equals(player.getReference()) || block != Blocks.type(world, at.x, at.y, at.z)
                || !hit.equals(aimed(world, entities, actor))) return true;

        var motion = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        boolean crouching = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        // Standing on a train target always reverses, even above a manually held signal post.
        var result = RailOrders.wrench(world, at.x, at.y, at.z, crouching, !crouching || hit.joint);
        RailUse.report(player, hit.car.rail(), result);
        return true;
    }

    private static boolean permitted(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor,
                                     PlayerRef player, long pos) {
        var at = new Vector3i(x(pos), y(pos), z(pos));
        var block = Blocks.type(world, at.x, at.y, at.z);
        var manager = entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        if (manager == null || block == null || block.isUnknown()) return false;
        var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, entities);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), block);
        entities.invoke(actor, event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && holding(world, entities, actor)
            && actor.equals(player.getReference()) && block == Blocks.type(world, at.x, at.y, at.z);
    }

    /** Standing primary selects and relocates a parked train. Crouch-primary packs a cart. */
    public static boolean pickup(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor, Vector3i at) {
        if (!world.isInThread() || !holding(world, entities, actor)) return false;
        var state = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        if (state == null || state.getMovementStates() == null) return false;
        var rail = Rail.at(world, at.x, at.y, at.z);
        var player = RailUse.nearby(entities, actor, at);
        if (rail == null || player == null || !actor.equals(player.getReference())) return false;
        long pos = pack(at.x, at.y, at.z);
        if (!state.getMovementStates().crouching) {
            var result = RailRiders.of(world).transfer.click(world, actor, pos, rail,
                cell -> permitted(world, entities, actor, player, cell));
            if (result == null) return false;
            RailUse.report(player, rail, result);
            return true;
        }
        if (rail.derailed()) {
            RailUse.report(player, rail, rail.wreck() ? RailOrders.Result.BROKEN_TRACK : RailOrders.Result.DERAILED);
            return true;
        }
        if (!rail.occupied()) {
            if (rail.flex() == null) return false;
            CurveRecovery.request(world, actor, pack(at.x, at.y, at.z), rail);
            return true;
        }
        var before = rail.car;
        if (!permitted(world, entities, actor, player, pos) || rail != Railways.at(world, pos) || rail.car != before) return true;
        var inventory = InventoryComponent.getCombined(actor.getStore(), actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var result = PackedCart.pickup(world, pack(at.x, at.y, at.z), inventory);
        RailUse.report(player, rail, result);
        return true;
    }

    private static boolean holding(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor) {
        if (actor == null || !actor.isValid() || actor.getStore() != entities.getStore()
                || entities.getExternalData().getWorld() != world
                || entities.getComponent(actor, DeathComponent.getComponentType()) != null) return false;
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        short slot = bar == null ? -1 : bar.getActiveSlot();
        if (slot < 0 || slot >= bar.getInventory().getCapacity()) return false;
        var held = bar.getInventory().getItemStack(slot);
        return !ItemStack.isEmpty(held) && WrenchInteraction.ID.equals(held.getItemId());
    }

    @Nullable
    private static Hit aimed(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor) {
        var head = entities.getComponent(actor, HeadRotation.getComponentType());
        return head == null ? null : find(world, BlockHit.eye(entities, actor), new Vector3d(head.getDirection()));
    }

    /** Packed rail position of the selected frame, or the closest reserved gap on a visible link. */
    @Nullable
    public static Long target(World world, Vector3d eye, Vector3d direction) {
        var hit = find(world, eye, direction);
        return hit == null ? null : hit.car.pos();
    }

    @Nullable
    private static Hit find(World world, Vector3d eye, Vector3d direction) {
        var sight = WrenchSight.of(eye, direction);
        if (sight == null || !world.isInThread()) return null;
        var best = new Nearest();
        for (long pos : Railways.cars(world)) {
            var rail = Railways.at(world, pos);
            if (rail == null || rail.car == null || rail.car.spacer) continue;
            var car = new Car(pos, rail, rail.car);
            // A long deck or a drawbar can be in reach even with its origin far out of reach.
            double distance = eye.distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5);
            double range = WrenchSight.REACH + 4;
            if (car.wagon().body != null || distance <= range * range) best.frame(world, sight, car);
            if (!rail.coupled() || rail.index() + 1 >= rail.length()) continue;
            range += 2.0 * (rail.length() - rail.index() - 1);
            if (distance > range * range) continue;
            for (var part : RailCouplers.parts(world, pos)) {
                double reach = WrenchSight.REACH + 2;
                if (eye.distanceSquared(part.at()) > reach * reach) continue;
                WrenchSight local = sight.local(part.at(), part.yaw(), part.pitch(), 0);
                String id = part.item().getItemId();
                best.offer(car, true, local.coupler(id, 0), false);
                if (best.padded) best.offer(car, true, local.coupler(id, MARGIN), true);
            }
        }
        if (best.hit == null || !new RailSeatSight(eye, sight.look()).visible(world, best.distance)) return null;
        if (!best.hit.joint) return best.hit;
        return new Hit(gap(world, best.hit.car, sight.at(best.distance)), true);
    }

    /** The leading frame owns a joint without a gap. Only actual spacer cells may override it. */
    private static Car gap(World world, Car front, Vector3d point) {
        Car nearest = front, next = front;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = 1; i < Train.MAX_LENGTH; i++) {
            next = TrainLinks.adjacent(world, next, 1);
            if (next == null || !next.wagon().spacer) break;
            double d = distanceSquared(world, next, point);
            if (d < distance) {
                nearest = next;
                distance = d;
            }
        }
        return nearest;
    }

    private static double distanceSquared(World world, Car car, Vector3d point) {
        var pose = WagonPose.at(world, car.pos(), car.wagon());
        return point.distanceSquared(pose.x(), pose.y(), pose.z());
    }

    /** A direct hit wins over the one-pixel tolerance on small hardware. */
    private static final class Nearest {
        Hit hit;
        double distance = Double.POSITIVE_INFINITY;
        boolean padded = true;

        void offer(Car car, boolean joint, double d, boolean nearMiss) {
            if (!Double.isFinite(d) || nearMiss && !padded) return;
            if (nearMiss == padded && d > distance) return;
            if (nearMiss == padded && d == distance && hit != null) {
                // Prefer exposed hardware where two surfaces coincide, then a stable rail cell.
                if (joint != hit.joint ? !joint : car.pos() >= hit.car.pos()) return;
            }
            hit = new Hit(car, joint);
            distance = d;
            padded = nearMiss;
        }

        void frame(World world, WrenchSight sight, Car car) {
            var wagon = car.wagon();
            var boxes = RailPlatforms.localBoxes(wagon, car.rail().gauge());
            var frame = WagonPose.at(world, car.pos(), wagon);
            var local = sight.local(frame);
            var chassis = local;
            if (wagon.extended) {
                // The long frame follows the chord between axles through a bend.
                var model = LongBogies.show(world, car.pos(), wagon, frame.oriented(wagon), car.rail().gauge())[0];
                chassis = sight.local(model.at(), model.yaw(), model.pitch(), .25);
            }
            offer(car, false, chassis.entry(boxes.getFirst(), 0), false);
            offer(car, false, chassis.mount(wagon, car.rail().gauge()), false);
            if (padded) offer(car, false, chassis.entry(boxes.getFirst(), MARGIN), true);
            if (boxes.size() == 1) return;
            Car other = wagon.body == null ? null : Train.buddy(world, car.pos(), wagon);
            if (wagon.buddy != 0 && wagon.body != null && other == null) return;
            if (other != null) {
                var mate = WagonPose.at(world, other.pos(), other.wagon());
                local = sight.local(WagonPose.body(frame, mate, wagon.buddy));
            }
            double d = Double.POSITIVE_INFINITY;
            for (int i = 1; i < boxes.size(); i++) d = Math.min(d, local.entry(boxes.get(i), 0));
            if (!Double.isFinite(d)) return;
            // The owner displays the whole deck. A click near the other pivot operates that end.
            if (other != null) {
                var point = sight.at(d);
                if (distanceSquared(world, other, point) < distanceSquared(world, car, point)) car = other;
            }
            offer(car, false, d, false);
        }
    }
}
