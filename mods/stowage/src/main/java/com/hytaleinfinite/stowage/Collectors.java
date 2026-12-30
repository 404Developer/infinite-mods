package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Spectating;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.UUID;
import java.util.function.Predicate;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Only inspect loose objects near a functioning collector. One paid stack per pulse and fitting host. */
final class Collectors {
    private Collectors() {}

    static void register(StowagePlugin plugin) {
        var tracker = new BlockTracker(PlacedPack.type) {};
        var badges = new ItemDisplays();
        var refills = new Refill();
        var pumps = new PackPumps();
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(world -> {
            pumps.tick(world, tracker);
            if (world.getTick() % 5 != 0) return;
            boolean collect = world.getTick() % 10 == 0;
            var nearby = new java.util.ArrayList<Carry>();
            for (var player : world.getPlayerRefs()) {
                var carry = Carry.of(world, player);
                if (carry == null) continue;
                var ref = player.getReference();
                if (ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null
                    || ref.getStore().getComponent(ref, Spectating.getComponentType()) != null) continue;
                nearby.add(carry);
                boolean[] watched = {false};
                for (var outer : carry.packs()) outer.visit(slot -> {
                    if (Pack.hasModule(slot.get(), k -> k == Fitting.REFILL)) {
                        if (!watched[0]) refills.observe(carry);
                        watched[0] = true;
                        refills.tick(carry, slot, null, 0);
                    }
                    if (collect) portable(world, slot, carry.at(), carry, null, 0);
                });
                if (!watched[0]) refills.forget(player);
            }
            var placements = tracker.positions(world);
            if (collect) badges.keep(world,placements);
            for (long pos : placements) {
                var placed = BlockEntities.get(PlacedPack.type, world, x(pos), y(pos), z(pos));
                if (placed == null) continue;
                if (collect) {
                    placed.badges.update(badges,world,pos,placed);
                    if (Pack.hasService(placed.slot().get(), true)) MachineFeed.run(world, pos, placed);
                }
                placed.slot().visit(slot -> {
                    if (!nearby.isEmpty() && Pack.hasModule(slot.get(), k -> k == Fitting.REFILL)) {
                        var at = centre(pos);
                        for (var carry : nearby) if (carry.at().distanceSquared(at) <= 9)
                            refills.tick(carry, slot, placed, pos);
                    }
                    if (collect) portable(world, slot, centre(pos), null, placed, pos);
                });
            }
        });
    }

    private static Vector3d centre(long pos) { return new Vector3d(x(pos)+.5, y(pos)+.5, z(pos)+.5); }

    static void stationary(World world, long pos, Cabinet store) {
        if (!store.fitted()) return;
        var magnet = store.rule(Fitting.MAGNET);
        var pickup = store.rule(Fitting.PICKUP);
        if (magnet == null && pickup == null) return;
        var wall = Wall.open(world, pos, null, null);
        if (wall == null || wall.root != store || (store.closed(null) & 1) != 0) return;
        double radius = magnet == null ? 1.25 : store.advanced(Fitting.MAGNET) ? 8 : 4;
        collect(world, centre(pos), radius, null, (item, distance) -> {
            if (!wall.live() || (store.closed(null) & 1) != 0) return 0;
            boolean near = distance <= 1.25 && pickup != null && (pickup.mode == FittingRule.Mode.DEFAULT
                ? store.priority(item) >= 0 && store.priority(item) < 2 : pickup.matches(item, store.items()));
            if (!near && (magnet == null || !magnet.matches(item, store.items()))) return 0;
            int n = intake(store, item);
            if (n > 0) Workshop.dirty(wall);
            return n;
        });
    }

    /** Try matching and reserved fronts before empty ones. Charge overflow only at the end. */
    static int intake(Cabinet store, ItemStack item) {
        if (store.priority(item) < 0 || !store.acceptsIntake(item)) return 0;
        return Disposal.admit(store.rule(Fitting.DISPOSAL), item, false, () -> store.put(item, false), null);
    }

    private static void portable(World world, ReturnTrip.Slot slot, Vector3d at, Carry carry, PlacedPack placed, long pos) {
        if (Pack.hasService(slot.get()) && (placed == null || placed.live(world, pos, null, null))) {
            var start = slot.get();
            var result = PackPorts.service(slot, () -> placed == null || placed.live(world, pos, null, null));
            if (carry != null) carry.changed(slot, start, result);
        }
        var before = slot.get();
        // The outer handles close-range Pickup once, in the selected Nesting order.
        if (!Pack.hasCollector(before, slot.parent() == null)) return;
        var bag = Pack.read(before);
        if (bag == null) return;
        boolean magnet = bag.fitted(Fitting.MAGNET.id);
        if (!magnet && !bag.fitted(Pack.PICKUP) && !bag.fitted(Fitting.NEST.id)) return;
        if (placed != null && !placed.live(world, pos, null, null)) return;
        double radius = magnet ? bag.fitted(Fitting.MAGNET.upgrade) ? 8 : 4 : 1.25;
        collect(world, at, radius, carry == null ? null : carry.player().getUuid(), (item, distance) -> {
            if (slot.get() != before || !slot.accepts(item) || placed != null && !placed.live(world, pos, null, null)) return 0;
            // Decode afresh for each candidate so failed validation cannot leave an unpaid detached edit.
            var trial = Pack.read(before);
            if (trial == null) return 0;
            int n;
            if (magnet && trial.permits(Fitting.MAGNET, item)) n = trial.collect(item);
            else {
                // Normally let the native inventory decide who picks it up. A full
                // inventory cannot send the add event that would feed Pickup.
                if (slot.parent() != null || distance > 1.25 || carry != null && carry.receiver().insert(item, true) != 0) return 0;
                n = trial.pickup(item);
            }
            if (n <= 0) return 0;
            var written = trial.write(before);
            if (!slot.replace(before, written)) return 0;
            if (carry != null) carry.changed(slot, before, written);
            return n;
        });
    }

    private interface Receive { int apply(ItemStack stack, double distance); }

    private static void collect(World world, Vector3d centre, double radius, UUID actor, Receive action) {
        var store = world.getEntityStore().getStore();
        var low = new Vector3d(centre).sub(radius, radius, radius);
        var high = new Vector3d(centre).add(radius, radius, radius);
        var drops = DroppedItems.within(world, low, high);
        int size = drops.size();
        // Advance the bounded window even when every drop in it failed the filter.
        int start = firstCandidate(world.getTick(), size);
        for (int i = 0; i < Math.min(24, size); i++) {
            var ref = drops.get((start + i) % size);
            if (!ref.isValid() || ref.getStore() != store) continue;
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body == null || item == null || !item.canPickUp() || !Cargo.automatic(item.getItemStack())) continue;
            var location = body.getPosition();
            double distance = location.distance(centre);
            if (distance > radius) continue;
            long source = pack((int)Math.floor(location.x), (int)Math.floor(location.y), (int)Math.floor(location.z));
            if (!Wall.permitted(world, source, null, actor)) continue;
            int taken = DroppedItems.collect(world, ref, new ItemPort() {
                @Override public boolean canExtract() { return false; }
                @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) { return null; }
                @Override public int insert(ItemStack offer, boolean simulate) {
                    return simulate || !Cargo.automatic(offer) ? 0 : action.apply(offer, distance);
                }
            });
            if (taken > 0) break;
        }
    }

    static int firstCandidate(long tick, int size) {
        return size <= 24 ? 0 : (int) ((Math.floorMod(tick / 10, size) * 24L) % size);
    }
}
