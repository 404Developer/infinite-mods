package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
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
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(world -> {
            if (world.getTick() % 10 != 0) return;
            for (var player : world.getPlayerRefs()) {
                var carry = Carry.of(world, player);
                if (carry == null) continue;
                var slot = carry.pack();
                if (slot != null) portable(world, slot, carry.at(), player.getUuid(), null, 0);
            }
            var placements = tracker.positions(world);
            badges.keep(world,placements);
            for (long pos : placements) {
                var placed = BlockEntities.get(PlacedPack.type, world, x(pos), y(pos), z(pos));
                if (placed == null) continue;
                placed.badges.update(badges,world,pos,placed);
                if (Pack.hasService(placed.slot().get(), true)) MachineFeed.run(world, pos, placed);
                portable(world, placed.slot(), centre(pos), null, placed, pos);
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
            int n = store.intake(0, item, false, false, null);
            if (n > 0) Workshop.dirty(wall);
            return n;
        });
    }

    private static void portable(World world, ReturnTrip.Slot slot, Vector3d at, UUID player, PlacedPack placed, long pos) {
        if (Pack.hasService(slot.get()) && (placed == null || placed.live(world, pos, null, null)))
            PackPorts.service(slot, () -> placed == null || placed.live(world, pos, null, null));
        var before = slot.get();
        if (!Pack.hasCollector(before, placed != null)) return;
        var bag = Pack.read(before);
        if (bag == null) return;
        boolean magnet = bag.fitted(Fitting.MAGNET.id);
        if (!magnet && (placed == null || !bag.fitted(Pack.PICKUP) && !bag.fitted(Fitting.NEST.id))) return;
        if (placed != null && !placed.live(world, pos, null, null)) return;
        double radius = magnet ? bag.fitted(Fitting.MAGNET.upgrade) ? 8 : 4 : 1.25;
        collect(world, at, radius, player, (item, distance) -> {
            if (slot.get() != before || placed != null && !placed.live(world, pos, null, null)) return 0;
            // Decode afresh for each candidate so failed validation cannot leave an unpaid detached edit.
            var trial = Pack.read(before);
            if (trial == null) return 0;
            int n = magnet && trial.permits(Fitting.MAGNET, item) ? trial.collect(item)
                : placed != null && distance <= 1.25 ? trial.pickup(item) : 0;
            return n > 0 && slot.replace(before, trial.write(before)) ? n : 0;
        });
    }

    private interface Receive { int apply(ItemStack stack, double distance); }

    private static void collect(World world, Vector3d centre, double radius, UUID actor, Receive action) {
        var store = world.getEntityStore().getStore();
        var low = new Vector3d(centre).sub(radius, radius, radius);
        var high = new Vector3d(centre).add(radius, radius, radius);
        int left = 24;
        for (var ref : DroppedItems.within(world, low, high)) {
            if (!ref.isValid() || ref.getStore() != store) continue;
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body == null || item == null || !item.canPickUp() || !Cargo.automatic(item.getItemStack())) continue;
            var location = body.getPosition();
            double distance = location.distance(centre);
            if (distance > radius) continue;
            long source = pack((int)Math.floor(location.x), (int)Math.floor(location.y), (int)Math.floor(location.z));
            if (!Wall.permitted(world, source, null, actor)) continue;
            if (--left < 0) break;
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
}
