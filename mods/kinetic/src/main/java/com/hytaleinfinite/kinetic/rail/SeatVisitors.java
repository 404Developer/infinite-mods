package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Walk-in seats. Only collect fixed-chair contacts inside ECS iteration. Mount on the world thread. */
final class SeatVisitors extends EntityTickingSystem<EntityStore> {
    private static final int PERIOD = 5;
    private final Query<EntityStore> query = Query.and(NPCComponent.getComponentType(),
        TransformComponent.getComponentType(), Query.not(MountedComponent.getComponentType()));

    @Override public Query<EntityStore> getQuery() { return query; }
    @Override public boolean isParallel(int chunkSize, int taskCount) { return false; }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                     @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        var world = store.getExternalData().getWorld();
        if ((world.getTick() + index) % PERIOD != 0) return;
        var transform = chunk.getComponent(index, TransformComponent.getComponentType());
        if (transform == null) return;
        var feet = transform.getPosition();
        long pos = BlockPos.pack((int) Math.floor(feet.x), (int) Math.floor(feet.y), (int) Math.floor(feet.z));
        var seat = RailSeat.stationary(world, pos);
        if (seat == null || !RailRiders.isChair(seat.id())) return;
        var actor = chunk.getReferenceTo(index);
        world.execute(() -> {
            if (RailSeat.stationary(world, pos) != null) RailRiders.boardSeat(world, actor, pos, null);
        });
    }

    static boolean creature(Ref<EntityStore> ref) {
        return ref.isValid() && ref.getStore().getComponent(ref, NPCComponent.getComponentType()) != null;
    }

    static String name(Ref<EntityStore> ref) {
        var npc = ref.getStore().getComponent(ref, NPCComponent.getComponentType());
        return npc == null || npc.getRoleName() == null ? "Passenger" : npc.getRoleName().replace('_', ' ');
    }

    static final String ROPE = "Deco_Rope";

    static boolean rope(Ref<EntityStore> handler) {
        var bar = handler.getStore().getComponent(handler, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0) return false;
        var held = bar.getInventory().getItemStack(bar.getActiveSlot());
        return !ItemStack.isEmpty(held) && ROPE.equals(held.getItemId());
    }

    private static boolean fits(RailContacts.Person p) {
        return p.halfX() <= .5 && p.halfZ() <= .5 && p.top() > p.bottom() && p.top() - p.bottom() <= 2;
    }

    /** Lead one nearby creature to a particular seat. Never reach through a wall or pull off another mount. */
    @Nullable static Ref<EntityStore> nearest(World world, RailSeat.Pose pose, long base) {
        var c = pose.center();
        var feet = pose.feet();
        var low = new Vector3d(c).sub(3, 2, 3);
        var high = new Vector3d(c).add(3, 2, 3);
        double best = 9;
        Ref<EntityStore> chosen = null;
        for (var ref : Creatures.touching(world, low, high)) {
            if (!creature(ref) || !RailRide.available(world, ref) || RailRiders.riding(world, ref)) continue;
            var p = RailContacts.Person.at(ref);
            if (!fits(p) || Math.abs(p.bottom() - feet.y) > 1.25) continue;
            var start = new Vector3d(p.x(), p.bottom(), p.z());
            double distance = start.distanceSquared(feet);
            if (distance > best || !passage(world, start, feet, p, base)) continue;
            best = distance;
            chosen = ref;
        }
        return chosen;
    }

    private static boolean passage(World world, Vector3d start, Vector3d end, RailContacts.Person p, long base) {
        long seat = BlockPos.pack((int) Math.floor(end.x), (int) Math.floor(end.y), (int) Math.floor(end.z));
        int steps = Math.max(1, (int) Math.ceil(start.distance(end) * 12));
        for (int i = 0; i <= steps; i++) {
            var at = new Vector3d(start).lerp(end, i / (double) steps);
            for (int x = (int) Math.floor(at.x - p.halfX() + .001); x < at.x + p.halfX() - .001; x++)
                for (int y = (int) Math.floor(at.y + .015); y < at.y + p.top() - p.bottom() - .001; y++)
                    for (int z = (int) Math.floor(at.z - p.halfZ() + .001); z < at.z + p.halfZ() - .001; z++) {
                        long cell = BlockPos.pack(x, y, z);
                        if (cell != base && cell != seat && !Blocks.isClear(Blocks.type(world, x, y, z))) return false;
                    }
        }
        return true;
    }

    /** A rider must actually be over the cushion and fit the two-block berth. */
    static boolean touches(Ref<EntityStore> ref, RailSeat.Pose pose, boolean bareCart) {
        var p = RailContacts.Person.at(ref);
        var c = pose.center();
        return fits(p)
            && Math.abs(p.x() - c.x) <= .5 && Math.abs(p.z() - c.z) <= .5
            && p.bottom() >= c.y - (bareCart ? 1.55 : .75) && p.bottom() <= c.y + .51;
    }

    static void check(World world, long pos, Wagon wagon) {
        if (wagon.phase != 0 || wagon.spacer || wagon.derailed || (world.getTick() + pos) % PERIOD != 0
                || wagon.fitting == null && (wagon.body == null || wagon.body.standing != 0)) return;
        WagonPose frame = null;
        for (var seat : RailSeat.in(wagon)) {
            if (!RailRiders.isChair(seat.id()) || RailRiders.seatTaken(world, wagon, seat.part())) continue;
            if (frame == null) {
                frame = wagon.body == null ? WagonPose.physical(world, pos, wagon) : WagonPose.loadedBody(world, pos, wagon);
                if (frame == null) return;
            }
            var c = seat.on(wagon, frame).center();
            var low = new Vector3d(c).sub(.5, seat.part() == null ? 1.55 : .75, .5);
            var high = new Vector3d(c).add(.5, .55, .5);
            for (var ref : Creatures.touching(world, low, high)) {
                if (creature(ref) && RailRiders.boardSeat(world, ref, pos, seat)) break;
            }
        }
    }

    /** Let a released animal walk clear even when the nearest exit is next to another chair. */
    static final class Departures {
        private final Map<Ref<EntityStore>, Long> until = new HashMap<>();

        void remember(World world, Ref<EntityStore> ref) {
            if (creature(ref)) until.put(ref, world.getTick() + 3L * world.getTps());
        }

        boolean recent(Ref<EntityStore> ref) { return until.containsKey(ref); }

        void expire(World world) {
            if (!until.isEmpty()) until.entrySet().removeIf(e -> !e.getKey().isValid() || e.getValue() <= world.getTick());
        }
    }
}
