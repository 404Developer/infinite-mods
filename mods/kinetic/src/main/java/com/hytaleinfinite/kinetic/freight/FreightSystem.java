package com.hytaleinfinite.kinetic.freight;

import com.hytaleinfinite.kinetic.KineticSettings;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import com.hytaleinfinite.kinetic.rail.Railways;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.freight.Freight.*;

/** Inventory changes and routing decisions run on the thread of the stations' own world. */
public final class FreightSystem {
    public static int deliveryRange() { return KineticSettings.current().deliveryRange(); }
    public static final List<String> BLOCKS = List.of("Kinetic_Packager", "Kinetic_Repackager",
        "Kinetic_Delivery_Port", Freight.POSTBOX_ITEM, "Kinetic_Stock_Link", "Kinetic_Stock_Requester");
    private static final int RETRY = 8;
    private static BlockTracker tracker;

    private FreightSystem() {}

    public static void setup(JavaPlugin plugin) {
        FreightAccess.setup(plugin);
        StockTuning.setup(plugin);
        PostOffice.setup(plugin);
        StockDirectory.setup(plugin);
        Freight.type = plugin.getChunkStoreRegistry().registerComponent(Freight.class, Freight.ID, Freight.CODEC);
        for (String item : BLOCKS) {
            new IdleStock<>(Freight.type) {
                @Override public boolean suppliesDrop() { return Freight.POSTBOX_ITEM.equals(item); }
                @Override protected void bind(Freight station, UUID builder) { station.install(builder, 0); }
                @Override protected boolean localIdentity(Freight fresh, Freight live) { return fresh.matchGroup(live); }
                @Override public boolean clear(World world, long pos) {
                    return !suppliesDrop() || Railways.mailStop(world, pos) == pos
                        && PostOffice.of(world).availableSite(world, pos);
                }
                @Override protected boolean idle(World world, long pos, Freight f) {
                    return f.canDismantle() && !f.powered && !f.queued() && f.repeatDelay == 0 && f.activity == 0
                        && !f.incoming && !f.reserving && f.cargo.isEmpty() && f.fragments.isEmpty()
                        && f.receiptSound == null && f.blocked.isEmpty() && f.program == null
                        && !linked(world, pos);
                }
            }.register(item);
        }
        var interactions = plugin.getCodecRegistry(Interaction.CODEC);
        interactions.register(ParcelUse.ID, ParcelUse.class, ParcelUse.CODEC);
        interactions.register("KineticFreightUse", FreightUse.class, FreightUse.CODEC);
        interactions.register("KineticAddressTagUse", AddressTag.class, AddressTag.CODEC);
        ItemLookup.registerProvider(FreightPort::find);
        WrenchInteraction.register(FreightUse::wrench);
        Inspector.register(FreightSystem::inspect);
        for (String id : BLOCKS) {
            SignalInputs.register(id, FreightSystem::signal);
            SignalReadings.register(id, FreightSystem::read);
        }
    }

    public static void start(JavaPlugin plugin) {
        StockTuning.start(plugin);
        tracker = new PostOffice.Tracker();
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(Freight.type, Freight::drops) {});
        Deliveries routes = new Deliveries();
        WorldTicks.register(world -> {
            StockTuning.bind(world);
            long[] positions = tracker.positions(world);
            Arrays.sort(positions);
            int budget = KineticSettings.current().stockProgramBudget();
            LongArrayList ready = null;
            for (long pos : positions) {
                Freight station = at(world, pos);
                if (station != null) {
                    if (station.kind() == POSTBOX) PostOffice.of(world).update(world, pos, station);
                    if (station.kind() == LINK && (world.getTick() + Long.hashCode(pos)) % 30 == 0)
                        StockDirectory.observe(world, pos, station);
                    tick(world, pos, station);
                    if (budget > 0 && station.kind() == LINK && station.program != null
                            && !station.paused() && !station.reserving && station.program.ready(world.getTick())) {
                        if (ready == null) ready = new LongArrayList();
                        ready.add(pos);
                    }
                }
            }
            if (ready != null) StockProgram.run(world, ready, budget);
            routes.advance(world, positions);
            WorldStock.publish(world, positions);
            FreightAccess.publish(world);
        });
    }

    @Nullable
    static Freight at(World world, long pos) {
        return Freight.at(world, x(pos), y(pos), z(pos));
    }

    static void changed(World world, long pos) {
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
    }

    static Direction front(World world, long pos) {
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        return FreightFacing.front(rotation);
    }

    @Nullable
    static ItemPort adjacent(World world, long pos, Direction face) {
        return adjacent(world, pos, face, false);
    }

    /** Only a network order can draw from a listed supply. Never unpack a delivery into its disposal slot. */
    @Nullable
    static ItemPort adjacent(World world, long pos, Direction face, boolean fromLink) {
        long next = BlockPos.offset(pos, face);
        if (!loaded(world, next)) {
            return null;
        }
        long base = Blocks.base(world, x(next), y(next), z(next));
        if (base == pos || !loaded(world, base) || !fromLink && SupplyCrate.at(world, x(base), y(base), z(base)) != null) {
            return null;
        }
        ItemPort port = ItemLookup.find(world, x(next), y(next), z(next), face.opposite());
        if (port == null) return null;
        long storage = port.storageBase(base);
        if (storage == pos || !loaded(world, storage)
            || !fromLink && storage != base && SupplyCrate.at(world, x(storage), y(storage), z(storage)) != null) return null;
        return port;
    }

    static boolean loaded(World world, long pos) {
        return Blocks.sectionRef(world, x(pos), y(pos), z(pos)) != null;
    }

    static long distanceSquared(long a, long b) {
        long dx = x(a) - x(b), dy = y(a) - y(b), dz = z(a) - z(b);
        return dx * dx + dy * dy + dz * dz;
    }

    /** Tie-break on position, never on insertion or chunk load order. */
    static long[] nearby(World world, long origin, int kind) {
        long[] positions = tracker.positions(world);
        int count = 0;
        for (long pos : positions) {
            if (kind == LINK || distanceSquared(origin, pos) <= deliveryRange() * deliveryRange()) {
                Freight f = at(world, pos);
                if (f != null && f.kind() == kind) {
                    positions[count++] = pos;
                }
            }
        }
        LongArrays.quickSort(positions, 0, count, (a, b) -> {
            int closer = Long.compare(distanceSquared(origin, a), distanceSquared(origin, b));
            return closer != 0 ? closer : Long.compare(a, b);
        });
        return Arrays.copyOf(positions, count);
    }

    static void sound(World world, long pos, String effect) {
        int event = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_" + effect, -1);
        if (event >= 0) {
            SoundUtil.playSoundEvent3d(event, SoundCategory.SFX, x(pos) + .5, y(pos) + .5, z(pos) + .5,
                world.getEntityStore().getStore());
        }
    }

    /** Only a link mounted on this machine reserves it for stock orders, including a paused link. */
    static boolean linked(World world, long pos) {
        for (Direction side : Direction.ALL) {
            long next = BlockPos.offset(pos, side);
            var neighbor = at(world, next);
            if (neighbor == null || neighbor.kind() != LINK) continue;
            var pose = Blocks.rotation(world, x(next), y(next), z(next));
            if (Direction.of(Blocks.rotate(pose, 0, -1, 0)) == side.opposite()) return true;
        }
        return false;
    }

    private static void signal(World world, int x, int y, int z, int previous, int level) {
        Freight station = Freight.at(world, x, y, z);
        if (station == null) return;
        boolean stop = station.kind() == LINK ? level >= SignalInputs.MAX : level > 0;
        int priority = station.kind() == LINK && !stop ? Math.clamp(level, 0, SignalInputs.MAX - 1) : 0;
        if (station.powered == stop && station.priority == priority) return;
        station.priority = priority;
        station.powered = stop;
        if (!stop) station.repeatDelay = 0;
        if (station.powered) {
            if (station.kind() == PACKAGER && !linked(world, BlockPos.pack(x, y, z))
                || station.kind() == REQUESTER && station.sample() != null || station.relay()) station.enqueuePulse();
        }
        station.retry = 0;
        BlockEntities.markChanged(world, x, y, z);
    }

    /** Empty-hand use requires an idle station. A rising edge can also wait through a stroke. */
    public static boolean trigger(World world, int x, int y, int z) {
        Freight station = Freight.at(world, x, y, z);
        if (station == null || station.kind() == PACKAGER && linked(world, BlockPos.pack(x, y, z)) || !station.trigger()) {
            return false;
        }
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    private static void tick(World world, long pos, Freight station) {
        if ((station.powered || station.priority != 0) && !SignalInputs.hasDriver()) {
            station.priority = 0;
            station.powered = false;
            changed(world, pos);
        }
        if (station.repeatDelay > 0) {
            station.repeatDelay = station.powered ? station.repeatDelay - 1 : 0;
            changed(world, pos);
        }
        if (!station.paused()) {
            if (station.activity > 0) {
                station.activity--;
                changed(world, pos);
            } else if (station.retry > 0) {
                station.retry--;
            } else {
                work(world, pos, station);
            }
        }
        // Play receipt sounds only after the sender has finished its half of the transfer.
        if (station.receiptSound != null) {
            String effect = station.receiptSound;
            station.receiptSound = null;
            sound(world, pos, effect);
        }
        display(world, pos, station);
    }

    public static boolean paint(World world, int x, int y, int z, ItemStack swatch) {
        var postbox = Freight.at(world, x, y, z);
        if (postbox == null || !postbox.paint(swatch)) return false;
        long pos = BlockPos.pack(x, y, z);
        changed(world, pos);
        display(world, pos, postbox);
        return true;
    }

    private static void display(World world, long pos, Freight station) {
        String state = station.paused() ? "Paused" : station.activity > 0 ? "Active"
            : !station.blocked.isEmpty() ? "Blocked"
            : station.kind() == LINK || station.flight > 0
                || station.cargo.isEmpty() && station.fragments.isEmpty() && station.outgoing.isEmpty() ? Blocks.DEFAULT_STATE : "Loaded";
        Blocks.setState(world, x(pos), y(pos), z(pos), station.finish(state));
    }

    private static void work(World world, long pos, Freight station) {
        if (station.kind() == LINK) return; // A register never pushes sales into adjacent storage.
        // A remote order can outlive a short pulse. Leave the next edge queued until the
        // world that owns the supply confirms the withdrawal or releases the reservation.
        if (station.reserving) return;
        if (station.kind() == PACKAGER && (station.powered || station.queued()) && station.cargo.isEmpty()) {
            // A button can outlast a stroke. Delay held repeats only, never a new edge,
            // an outgoing parcel, or a retry that has not consumed stock yet.
            if (!station.queued() && station.repeatDelay > 0) return;
            if (linked(world, pos)) {
                if (station.queued()) {
                    station.clearPulses();
                    changed(world, pos);
                }
                station.retry = RETRY;
                return;
            }
            if (!station.queued()) station.enqueuePulse();
        }
        if (station.relay() && !station.queued() && !station.powered && station.cargo.isEmpty()) return;
        if (station.queued() && !station.relay() && station.cargo.isEmpty()) {
            station.consumePulse();
            if (station.kind() == REQUESTER) {
                StockNetwork.request(world, pos, station);
            } else if (station.kind() == PACKAGER && station.cargo.isEmpty()) {
                ItemPort source = adjacent(world, pos, front(world, pos).opposite());
                if (source == null || !source.canExtract()) {
                    station.blocked = "Check rear supply";
                } else {
                    pack(world, pos, station, source);
                    if (station.powered && station.activity > 0) station.repeatDelay = 2 * world.getTps();
                }
            }
            if (station.kind() == PACKAGER && station.cargo.isEmpty()) station.retry = RETRY;
            changed(world, pos);
            return;
        }
        if (station.cargo.isEmpty()) {
            if (station.kind() == REPACKAGER || station.kind() == PORT) {
                station.retry = RETRY;
                ItemPort input = adjacent(world, pos, front(world, pos).opposite());
                if (input != null && input.canExtract()) {
                    FreightPort receiver = new FreightPort(world, pos, station, null);
                    ItemStack pulled = input.extract(1, receiver::accepts, false);
                    if (!ItemStack.isEmpty(pulled)) {
                        receiver.receive(pulled);
                    }
                }
            }
            return;
        }
        if (station.incoming) {
            open(world, pos, station);
        } else if (station.kind() != PORT) {
            push(world, pos, station);
        }
    }

    /** Send one intact shipment before packing loose goods. Keep its receipts and any external marks. */
    private static void pack(World world, long pos, Freight station, ItemPort source) {
        String address = AddressBook.press(world, pos, station);
        source = source.outputsOnly();
        ItemStack sealed = source.extract(1, item -> Parcel.box(item) && !Parcel.contents(item).isEmpty(), false);
        ItemStack box;
        if (!ItemStack.isEmpty(sealed)) {
            station.cargo.add(sealed);
            changed(world, pos);
            box = Parcel.seal(Parcel.contents(sealed), address, sealed);
        } else {
            collect(world, pos, station, source, Parcel::packable, Parcel.SLOTS * Parcel.LIMIT);
            if (station.cargo.isEmpty()) return;
            box = Parcel.seal(station.cargo, address);
        }
        if (box == null) station.blocked = "Cannot seal";
        else dispatch(world, pos, station, box);
    }

    /** Take into saved cargo first. Never create a package from the simulation or from an order sample. */
    static int collect(World world, long pos, Freight machine, ItemPort source, Predicate<ItemStack> filter, int limit) {
        int count = 0;
        while (count < limit && machine.cargo.size() < Parcel.SLOTS) {
            ItemStack removed = source.extract(Math.min(Parcel.LIMIT, limit - count), filter, false);
            if (ItemStack.isEmpty(removed)) {
                break;
            }
            Parcel.combine(machine.cargo, removed);
            count += removed.getQuantity();
            changed(world, pos);
        }
        if (count == 0) {
            machine.blocked = "No loose stock";
        }
        return count;
    }

    static void dispatch(World world, long pos, Freight machine, ItemStack box) {
        append(world, pos, machine, 0, List.of(box));
    }

    /** The prefix is already sealed. Replace only loose items withdrawn for the new order. */
    static void append(World world, long pos, Freight machine, int prefix, List<ItemStack> boxes) {
        machine.cargo.subList(prefix, machine.cargo.size()).clear();
        machine.cargo.addAll(boxes);
        machine.incoming = false;
        if (prefix == 0) {
            machine.start();
            machine.receiptSound = "Pack";
        }
        changed(world, pos);
    }

    // Test the entire delivery at the inlet, then again after the animation. The store
    // might have filled, changed its filters or unloaded during those 24 ticks.
    private static boolean deliver(World world, long pos, Direction face, ItemStack box, List<ItemStack> contents,
                                   ParcelHandlers.Receiver handler, boolean simulate) {
        var ticket = StockTicket.read(box);
        long store = pos;
        if (ticket != null) {
            var port = ItemLookup.find(world, x(pos), y(pos), z(pos), face);
            store = Blocks.base(world, x(pos), y(pos), z(pos));
            if (port != null) store = port.storageBase(store);
            if (ticket.waitForGauge(world, store)) return false;
        }
        var label = OrderLabel.read(box);
        var cargo = new ParcelHandlers.Delivery(Parcel.destination(box), label == null ? "" : label.product(),
            contents, label == null ? List.of() : label.pattern());
        if (!handler.receive(world, pos, face, cargo, simulate)) return false;
        if (!simulate && ticket != null) {
            for (var item : contents) ticket.received(world, store, item, item.getQuantity());
        }
        return true;
    }

    static boolean canUnpack(World world, long pos, List<ItemStack> contents, ItemStack box) {
        var ticket = StockTicket.read(box);
        Direction back = front(world, pos).opposite();
        long next = BlockPos.offset(pos, back);
        if (!loaded(world, next)) return false;
        var handler = ParcelHandlers.receiver(world, next);
        if (handler != null) return deliver(world, next, back.opposite(), box, contents, handler, true);
        ItemPort destination = adjacent(world, pos, back);
        if (destination == null || !destination.canInsert()) return false;
        long store = destination.storageBase(Blocks.base(world, x(next), y(next), z(next)));
        return (ticket == null || !ticket.waitForGauge(world, store)) && destination.canInsertAll(contents);
    }

    /** Redirect mode combines whole, compatible shipments. Stop before taking a box that would overflow. */
    private static void open(World world, long pos, Freight machine) {
        ItemStack first = machine.cargo.getFirst();
        List<ItemStack> contents = Parcel.contents(first);
        if (contents.isEmpty()) {
            machine.blocked = "Check package";
            machine.retry = RETRY;
            return;
        }
        String address = machine.kind() == REPACKAGER ? AddressBook.press(world, pos, machine) : "";
        if (machine.relay() && address.isEmpty()) address = Parcel.destination(first);
        if (!address.isEmpty()) {
            var batch = new ArrayList<>(contents);
            ItemPort source = adjacent(world, pos, front(world, pos).opposite());
            // A tracked parcel keeps its receipt through a redirect. Never combine two receipts.
            boolean combine = StockTicket.read(first) == null && OrderLabel.read(first) == null;
            while (combine && source != null && source.canExtract() && batch.size() < Parcel.SLOTS) {
                ItemStack next = source.extract(1, box -> {
                    if (!AddressPattern.same(Parcel.destination(box), Parcel.destination(first)) || StockTicket.read(box) != null
                        || OrderLabel.read(box) != null) return false;
                    var extra = Parcel.contents(box);
                    return !extra.isEmpty() && batch.size() + extra.size() <= Parcel.SLOTS;
                }, false);
                if (ItemStack.isEmpty(next)) break;
                machine.cargo.add(next);
                changed(world, pos);
                var extra = Parcel.contents(next);
                if (extra.isEmpty()) {
                    machine.incoming = false;
                    machine.blocked = "Check package";
                    return;
                }
                batch.addAll(extra);
            }
            ItemStack redirected = Parcel.seal(batch, address, machine.cargo.size() == 1 ? first : null);
            if (redirected != null) {
                dispatch(world, pos, machine, redirected);
            } else {
                machine.blocked = "Cannot redirect";
            }
        } else {
            StockTicket ticket = StockTicket.read(first);
            Direction front = front(world, pos);
            Direction side = machine.kind() == PACKAGER ? front.opposite() : front;
            long target = offset(pos, side);
            if (!loaded(world, target)) {
                machine.blocked = "Destination unloaded";
                machine.retry = RETRY;
                return;
            }
            var handler = ParcelHandlers.receiver(world, target);
            if (handler != null) {
                if (deliver(world, target, side.opposite(), first, contents, handler, false)) {
                    machine.give(0, 1);
                    changed(world, pos);
                } else {
                    machine.blocked = "Destination rejected package";
                    machine.retry = RETRY;
                }
                return;
            }
            if (machine.kind() == PACKAGER && !canUnpack(world, pos, contents, first)) {
                machine.blocked = "Waiting for room in rear store";
                machine.retry = RETRY;
                return;
            }
            machine.cargo.clear();
            machine.cargo.addAll(contents);
            machine.ticket = ticket;
            machine.incoming = false;
            // Commit the verified group on this world tick. A third-party port that changes
            // during a write leaves the exact undelivered remainder in saved cargo.
            if (machine.kind() == PACKAGER) {
                int previous = machine.cargo.size();
                while (previous > 0) {
                    push(world, pos, machine);
                    if (machine.cargo.size() >= previous) break;
                    previous = machine.cargo.size();
                }
            }
        }
        machine.incoming = false;
        changed(world, pos);
    }

    private static void push(World world, long pos, Freight machine) {
        Direction output = front(world, pos);
        if (machine.kind() == PACKAGER && !Parcel.box(machine.cargo.getFirst())) {
            output = output.opposite();
        }
        ItemPort destination = adjacent(world, pos, output);
        if (destination != null && destination.canInsert()) {
            StockTicket ticket = machine.ticket;
            long next = BlockPos.offset(pos, output);
            long store = ticket == null ? 0 : destination.storageBase(Blocks.base(world, x(next), y(next), z(next)));
            if (ticket != null && ticket.waitForGauge(world, store)) {
                machine.blocked = "Gauge unloaded";
                machine.retry = RETRY;
                return;
            }
            int limit = machine.kind() == PACKAGER && Parcel.box(machine.cargo.getFirst()) ? 1 : machine.cargo.size();
            for (int i = 0; i < limit; i++) {
                ItemStack goods = machine.cargo.get(i);
                int taken = ticket == null ? destination.insert(goods, false) : StockTransfer.insert(destination, goods, false);
                if (taken > 0) {
                    machine.give(i, taken);
                    if (ticket != null) ticket.received(world, store, goods, taken);
                    machine.blocked = "";
                    changed(world, pos);
                    return;
                }
            }
        }
        machine.retry = RETRY;
        long next = BlockPos.offset(pos, output);
        boolean waiting = destination == null && Blocks.isClear(Blocks.type(world, x(next), y(next), z(next)));
        machine.blocked = waiting ? "" : "Output blocked";
    }

    @Nullable
    private static SignalReadings.Reading read(World world, int x, int y, int z, SignalReadings.Kind kind) {
        Freight f = Freight.at(world, x, y, z);
        if (f == null) return null;
        if (kind == SignalReadings.Kind.ACTIVITY) {
            boolean active = f.kind() == REQUESTER ? f.lastSuccess : f.activity > 0 || f.flight > 0;
            return new SignalReadings.Reading(kind, active ? 1 : 0, 1);
        }
        if (kind == SignalReadings.Kind.ITEMS && f.kind() <= POSTBOX) {
            if (f.kind() == POSTBOX) {
                int mail = f.cargo.size() + f.outgoing.size();
                // Report both trays, retaining full signal at the original 18-parcel threshold.
                int signal = new SignalReadings.Reading(kind, mail, MAIL_SLOTS).level();
                return new SignalReadings.Reading(kind, mail, 2 * MAIL_SLOTS, signal);
            }
            return new SignalReadings.Reading(kind, Math.min(1, f.cargo.size() + f.waiting()), 1);
        }
        return null;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        Freight f = Freight.at(world, x, y, z);
        if (f == null) return;
        Direction face = front(world, BlockPos.pack(x, y, z));
        String address = f.kind() == PACKAGER || f.kind() == REPACKAGER
            ? AddressBook.press(world, BlockPos.pack(x, y, z), f) : f.destination();
        lines.add(f.status() + " · " + switch (f.kind()) {
            case PACKAGER -> "Address " + address + " · Supply " + face.opposite() + " · Send " + face;
            case REPACKAGER -> (f.relay() ? "Signal relay · " : "")
                + (!address.isEmpty() ? "Redirect to " + address : f.relay() ? "Keep address" : "Unpack") + " · Out " + face;
            case PORT -> (f.addressed() ? "Address " + f.destination() : "All addresses") + " · Range " + deliveryRange();
            case POSTBOX -> "Address " + f.destination() + " · " + f.cargo.size() + " / " + MAIL_SLOTS + " · Out " + face;
            case LINK -> (f.locked() ? "Private" : "Public") + " network " + f.networkLabel() + " · Priority " + f.priority();
            case REQUESTER -> (f.locked() ? "Private" : "Public") + " network " + f.networkLabel() + " · Address " + f.destination();
            default -> "Stock network " + f.network() + " · Address " + f.destination();
        });
        if (f.kind() == POSTBOX) {
            long here = BlockPos.pack(x, y, z);
            long station = Railways.mailStop(world, here);
            lines.add(here == station ? "Place within 5 blocks of a Rail Stop or Station Post" : "Train stop · " + BlockPos.toString(station));
            if (!f.acceptsPickup(false)) lines.add(f.acceptsPickup(true) ? "Pickup · Fetch calls only" : "Pickup · By hand");
            if (f.cargo.size() == MAIL_SLOTS) lines.add("Inbox full · Collect a delivery");
            if (!f.outgoing.isEmpty()) lines.add("For the train · " + f.outgoing.size() + " / " + MAIL_SLOTS
                + " · Next " + Parcel.destination(f.outgoing.getFirst()));
        }
        if (f.kind() == PACKAGER) {
            if (linked(world, BlockPos.pack(x, y, z))) lines.add("Stock orders only · Stock Link attached");
            if (f.locked()) lines.add("Private · Only the owner’s locked links can request stock");
        }
        if (f.kind() == REQUESTER) {
            var order = f.orderLines();
            if (order.isEmpty()) lines.add("Use F with a sample or a written shopping list");
            else lines.add((f.partial ? "Allow partial orders" : "Full orders only")
                + (f.lastSuccess ? " · Last sent" : ""));
            for (ItemStack line : order) lines.add("Order " + Format.items(line));
        }
        if (f.kind() == LINK || f.kind() == REQUESTER) {
            if (f.kind() == LINK && !f.cargo.isEmpty()) lines.add("Payments · " + f.cargo.size() + " / "
                + StockMarket.DRAWER + (f.outlet() ? " · Outlet open" : ""));
            List<Stock> stock = f.ledger(world, x, y, z);
            if (stock.isEmpty()) lines.add("No stock · Mount a link on a supplied Packager");
            for (Stock row : stock.subList(0, Math.min(4, stock.size()))) {
                lines.add(row.count() == Integer.MAX_VALUE ? "Infinite · " + Format.items(new ItemStack(row.item(), 1))
                    : Format.items(new ItemStack(row.item(), row.count())));
            }
            if (stock.size() > 4) lines.add("+" + (stock.size() - 4) + " other item types");
        } else if (!f.cargo.isEmpty()) {
            // Show physical cargo separately from parcels awaiting the rest of their order.
            ItemStack first = f.cargo.getFirst();
            if (Parcel.box(first)) {
                lines.add("Parcel for " + Parcel.destination(first));
                var label = OrderLabel.read(first);
                if (label != null) lines.add(label.description(label.part()));
            }
            var shown = Parcel.box(first) ? Parcel.contents(first) : f.cargo;
            for (ItemStack stack : shown.subList(0, Math.min(3, shown.size()))) {
                lines.add(Format.items(stack));
            }
            if (shown.size() > 3) lines.add("+" + (shown.size() - 3) + " more stacks");
            if (f.flight > 0) lines.add("Delivery " + (100 * f.elapsed / f.flight) + "%");
        }
        if (!f.fragments.isEmpty()) {
            lines.add(f.waiting() + " held · Empty F to retrieve a part");
            var orders = new LinkedHashMap<UUID, Integer>();
            for (ItemStack box : f.fragments) {
                var label = OrderLabel.read(box);
                if (label != null) orders.merge(label.id(), 1, Integer::sum);
            }
            for (ItemStack box : f.fragments) {
                var label = OrderLabel.read(box);
                if (label == null) continue;
                Integer arrived = orders.remove(label.id());
                if (arrived != null) lines.add(label.description(arrived) + " · Address " + Parcel.destination(box));
            }
        }
    }
}
