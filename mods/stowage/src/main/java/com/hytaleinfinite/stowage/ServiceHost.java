package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One private trial per operation. Never take payment from player equipment or a second host. */
final class ServiceHost {
    final World world;
    final Carry carry;
    private final UUID actor;
    private final boolean automated;
    final long pos;
    final UUID id;
    final SimpleItemContainer stock, tray;
    final Pack bag;
    private final Wall wall;
    private final Cabinet store;
    private final long revision;
    private final long policy = FittingProviders.revision();
    private final Slot held;
    private final PlacedPack placed;
    private final ItemStack shell;
    private java.util.function.BooleanSupplier consent;

    void requireConsent(java.util.function.BooleanSupplier check) { consent = check; }

    boolean authorised() {
        return (consent == null || consent.getAsBoolean()) && policy == FittingProviders.revision();
    }

    private ServiceHost(Carry carry, Wall wall, PlacedPack placed, long pos, Slot held, Pack bag) {
        this(carry.world(), carry.player().getUuid(), carry, wall, placed, pos, held, bag, false);
    }

    private ServiceHost(World world, UUID actor, Carry carry, Wall wall, PlacedPack placed, long pos,
                        Slot held, Pack bag, boolean automated) {
        this.world = world;
        this.actor = actor;
        this.automated = automated;
        this.carry = carry;
        this.pos = pos;
        this.wall = wall;
        this.placed = placed;
        this.held = held;
        this.bag = bag;
        shell = held == null ? null : held.get();
        store = wall == null ? null : wall.root.clone();
        revision = store == null ? 0 : store.revision();
        id = store == null ? bag.id() : store.id();
        stock = store == null ? bag.items() : store.items();
        tray = store == null ? bag.sockets() : store.gear();
    }

    static ServiceHost open(Carry carry, Wall wall, PlacedPack placed, long pos, Slot held) {
        if (carry == null) return null;
        if (wall != null) {
            if (!wall.root.supportsGear() || !wall.live() || !wall.clearLid()
                    || !carry.player().getUuid().equals(wall.actor)) return null;
            return new ServiceHost(carry, wall, null, wall.pos, null, null);
        }
        if (held == null || !held.operational() || Containers.isPortableSlot(held.root().container(), held.root().index())
                || Channels.bound(held.get())) return null;
        var bag = Pack.read(held.get());
        if (bag == null) return null;
        var host = new ServiceHost(carry, null, placed, pos, held, bag);
        return host.live() ? host : null;
    }

    /** Loaded, local stock only. Repeat work needs machine access in addition to its owner's permission. */
    static ServiceHost station(World world, long pos, PlacedPack placed, WorkOrder order, Carry carry, Slot slot) {
        ServiceHost host;
        if (placed == null) {
            var wall = Wall.open(world, pos, null, order.owner, order.repeat);
            if (wall == null || !wall.root.supportsGear() || wall.root.controller()) return null;
            host = new ServiceHost(world, order.owner, carry, wall, null, pos, null, null, order.repeat);
        } else {
            if (slot == null || slot.root() != placed.slot() || !slot.operational()) return null;
            var bag = Channels.bound(slot.get()) ? null : Pack.read(slot.get());
            if (bag == null) return null;
            host = new ServiceHost(world, order.owner, carry, null, placed, pos, slot, bag, order.repeat);
        }
        return host.live() ? host : null;
    }

    ServiceHost fresh() {
        if (!live()) return null;
        var next = held == null ? null : Pack.read(shell);
        if (held != null && next == null) return null;
        return new ServiceHost(world, actor, carry, wall, placed, pos, held, next, automated);
    }

    boolean permitsRepeat() {
        if (carried()) return true;
        return (wall == null || wall.root.closed(null) == 0) && Wall.permitted(world, pos, null, null);
    }

    boolean carried() { return wall == null && placed == null; }
    Object placement() { return wall == null ? placed : wall.root; }
    int smithTier() { return bag == null ? 0 : Math.clamp(PackCanvas.SHELLS.get(shell.getItemId()).grade() - 1, 1, 3); }
    Object version() { return bag == null ? revision : shell; }

    ItemStack module(short slot) {
        return slot < 0 || slot >= tray.getCapacity() ? null : tray.getItemStack(slot);
    }

    /** Publish the changed socket and its accompanying trial stock as one checked edit. */
    boolean saveFitting(short slot, ItemStack next) {
        var previous = module(slot);
        if (ItemStack.isEmpty(previous) || ItemStack.isEmpty(next) || !next.getItemId().equals(previous.getItemId())
                || FittingRule.read(next) == null || !tray.setItemStackForSlot(slot, next, false).succeeded()) return false;
        return (store == null || store.gear(tray)) && save();
    }

    UUID identify(Fitting role) {
        short index = role.index(tray);
        if (index < 0) return null;
        var item = tray.getItemStack(index);
        var serial = item.getFromMetadataOrNull(ServiceState.SERIAL);
        if (serial != null) return serial;
        serial = UUID.randomUUID();
        return saveFitting(index, item.withMetadata(ServiceState.SERIAL, serial)) ? serial : null;
    }

    boolean live() {
        if (policy != FittingProviders.revision()) return false;
        if (automated && !permitsRepeat()) return false;
        if (wall != null) return wall.live() && wall.clearLid() && revision == wall.root.revision() && authorised();
        if (held.get() != shell) return false;
        if (placed == null) return carry.owns(held) && authorised();
        return held.root() == placed.slot() && held.operational() && placed.live(world, pos, null, actor) && authorised();
    }

    int units(short i) { return store == null ? bag.units(i) : store.units(i); }

    private boolean reserved(int i) { return store == null ? bag.protectedSlot(i) : store.preserveSlot(i); }

    ItemStack usable(short i) {
        if (i < 0 || i >= stock.getCapacity() || reserved(i)) return null;
        var item = stock.getItemStack(i);
        if (!Cargo.allowed(item) || !Fitting.OUTPUT.allows(tray, item, stock)) return null;
        return item;
    }

    void debit(short i, int amount) {
        if (store == null) bag.debit(i, amount);
        else store.debit(i, amount);
    }

    /** Replace one non-stacked item in its original slot. Never erase a counted balance. */
    boolean replace(short i, ItemStack output) {
        if (usable(i) == null || units(i) != 1 || ItemStack.isEmpty(output) || output.getQuantity() != 1
                || !Cargo.allowed(output) || !Fitting.INPUT.allows(tray, output, stock)) return false;
        debit(i, 1);
        if (store != null && store.priority(i / store.spec().stacks(), output) < 0) return false;
        return stock.setItemStackForSlot(i, output, false).succeeded();
    }

    /** Reserve a bottle return on the trial. A full host cancels the whole dose. */
    boolean give(ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getQuantity() == 1 && offer(item);
    }

    boolean offer(ItemStack item) {
        if (!Cargo.allowed(item) || !Fitting.INPUT.allows(tray, item, stock)) return false;
        int count = item.getQuantity();
        if (store != null && store.drawer()) return store.put(item, false) == count;
        var space = store == null ? bag.space() : store.space();
        return (space == null ? Cargo.insert(stock, item, this::reserved, false)
            : space.offer(stock, item, count, this::reserved, false)) == count;
    }

    boolean save() {
        if (store == null) {
            var written = bag.write(shell);
            if (written == null || !live() || !held.replace(shell, written)) return false;
            if (placed != null) BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
            if (carry != null) carry.changed(held, shell, written);
            return true;
        }
        store.touch();
        if (Packed.write(store, new ItemStack(store.spec().id())) == null || !live()) return false;
        wall.root.adopt(store);
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        return true;
    }

    /** Native effects can veto an application. Revert only the trial we just published. */
    boolean dose(java.util.function.BooleanSupplier apply) {
        var before = wall == null ? null : wall.root.clone();
        if (!save()) return false;
        if (apply.getAsBoolean()) return true;
        if (before != null && wall.root.revision() == store.revision()) {
            wall.root.adopt(before);
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        } else if (held != null) {
            var written = bag.write(shell);
            var now = held.get();
            if (written != null && written.equals(now)) held.replace(now, shell);
        }
        return false;
    }
}
