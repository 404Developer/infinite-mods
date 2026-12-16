package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** One station. Even in flight the only transferable copy of a package belongs to its sending port. */
public final class Freight implements Component<ChunkStore> {
    public static final int PACKAGER = 0;
    public static final int REPACKAGER = 1;
    public static final int PORT = 2;
    public static final int POSTBOX = 3;
    public static final int LINK = 4;
    public static final int REQUESTER = 5;
    public static final int MAIL_SLOTS = 18;
    static final int STROKE = 24;
    static final String ID = "KineticFreight";
    static ComponentType<ChunkStore, Freight> type;

    public record Stock(String item, int count) {}

    public static final BuilderCodec<Freight> CODEC = BuilderCodec.builder(Freight.class, Freight::new)
        .documentation("A shipping machine, mail stop or stock control.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (f, v) -> f.kind = v, f -> f.kind)
        .documentation("Packager, repackager, delivery port, postbox, stock link or requester.").add()
        .append(new KeyedCodec<>("Address", Codec.INTEGER), (f, v) -> f.address = Math.clamp(v, 1, Parcel.ADDRESSES), f -> f.address)
        .documentation("Mailing address or destination.").add()
        .append(new KeyedCodec<>("Network", Codec.INTEGER), (f, v) -> f.network = Math.clamp(v, 1, Parcel.ADDRESSES), f -> f.network)
        .documentation("Stock network, independent of mailing addresses.").add()
        .append(new KeyedCodec<>("Addressed", Codec.BOOLEAN), (f, v) -> f.addressed = v, f -> f.addressed)
        .documentation("Filter incoming mail at a port or redirect it at a repackager.").add()
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), (f, v) -> f.sample = ItemStack.isEmpty(v) ? null : v, f -> f.sample)
        .documentation("The order template. It never becomes inventory.").add()
        .append(new KeyedCodec<>("Powered", Codec.BOOLEAN), (f, v) -> f.powered = v, f -> f.powered)
        .documentation("The last signal level, including across reloads.").add()
        .append(new KeyedCodec<>("Queued", Codec.BOOLEAN), (f, v) -> f.queued = v, f -> f.queued)
        .documentation("One unprocessed press or rising edge.").add()
        .append(new KeyedCodec<>("Activity", Codec.INTEGER), (f, v) -> f.activity = Math.clamp(v, 0, STROKE), f -> f.activity)
        .documentation("Ticks remaining in this stroke.").add()
        .append(new KeyedCodec<>("Incoming", Codec.BOOLEAN), (f, v) -> f.incoming = v, f -> f.incoming)
        .documentation("Waiting for the station to open a sealed delivery.").add()
        .append(new KeyedCodec<>("Cargo", new ArrayCodec<>(ItemStack.CODEC, ItemStack[]::new)), Freight::restore,
            f -> f.cargo.toArray(ItemStack[]::new))
        .documentation("Real packages or the remainder of a partly unloaded shipment.").add()
        .append(new KeyedCodec<>("Fragments", new ArrayCodec<>(ItemStack.CODEC, n -> {
            if (n > OrderLabel.CAPACITY) throw new IllegalArgumentException("Repackager inbox too large");
            return new ItemStack[n];
        })), (f, boxes) -> {
            for (ItemStack box : boxes) if (!ItemStack.isEmpty(box)) f.fragments.add(box);
        }, f -> f.fragments.toArray(ItemStack[]::new))
        .documentation("Sealed parts awaiting other suppliers of the same order.").add()
        .append(new KeyedCodec<>("StockTicket", StockTicket.CODEC), (f, v) -> f.ticket = v, f -> f.ticket)
        .documentation("The restocking order belonging to loose cargo in this unpacker.").add()
        .append(new KeyedCodec<>("Target", Codec.LONG), (f, v) -> f.target = v, f -> f.target)
        .documentation("Postbox chosen for the shipment.").add()
        .append(new KeyedCodec<>("Flight", Codec.INTEGER), (f, v) -> f.flight = Math.max(0, v), f -> f.flight)
        .documentation("Duration of this route, zero while waiting to depart.").add()
        .append(new KeyedCodec<>("Elapsed", Codec.INTEGER), (f, v) -> f.elapsed = Math.max(0, v), f -> f.elapsed)
        .documentation("Loaded, unpaused travel ticks.").add()
        .build();

    private int kind;
    private int address = 1;
    private int network = 1;
    private boolean addressed;
    @Nullable private ItemStack sample;
    boolean powered;
    boolean queued;
    int activity;
    boolean incoming;
    final List<ItemStack> cargo = new ArrayList<>();
    final List<ItemStack> fragments = new ArrayList<>();
    @Nullable StockTicket ticket;
    long target;
    int flight;
    int elapsed;

    // Re-evaluated when the station wakes up. No deadlines use wall time.
    String blocked = "";
    int retry;
    @Nullable String receiptSound;

    @Nullable
    public static Freight at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public int kind() { return kind; }
    public int address() { return address; }
    public int network() { return network; }
    public boolean addressed() { return addressed; }
    public boolean powered() { return powered; }
    public int activity() { return activity; }
    public int flight() { return flight; }
    public int elapsed() { return elapsed; }
    @Nullable public ItemStack sample() { return sample; }

    public String status() {
        if (paused()) return "Paused";
        if (!blocked.isEmpty()) return blocked;
        if (flight > 0) return "In transit";
        if (activity > 0) return "Active";
        if (queued) return "Queued";
        if (!cargo.isEmpty()) return "Loaded";
        return fragments.isEmpty() ? "Ready" : "Waiting for matching parcels";
    }

    public List<Stock> ledger(World world, int x, int y, int z) {
        return (kind == LINK || kind == REQUESTER) && at(world, x, y, z) == this
            ? StockNetwork.ledger(world, BlockPos.pack(x, y, z), network) : List.of();
    }

    public void cycleNetwork(int delta) {
        network = cycle(network, delta);
        blocked = "";
    }

    static int cycle(int number, int delta) {
        return Math.floorMod(number - 1 + delta, Parcel.ADDRESSES) + 1;
    }

    public void address(int number) {
        address = Math.clamp(number, 1, Parcel.ADDRESSES);
        addressed = kind == PORT || kind == REPACKAGER;
        blocked = "";
        retry = 0;
    }

    public void clearFilter() {
        addressed = false;
        blocked = "";
        retry = 0;
    }

    /** Remember the exact variant and quantity, without taking it from the player. */
    public boolean order(@Nullable ItemStack example) {
        if (kind != REQUESTER || !ItemStack.isEmpty(example) && !Parcel.packable(example)) {
            return false;
        }
        if (ShoppingListUse.paper(example)) {
            var lines = ShoppingListUse.read(example);
            if (lines == null || lines.isEmpty()) return false;
        }
        sample = ItemStack.isEmpty(example) ? null : example.withQuantity(Math.min(Parcel.LIMIT, example.getQuantity()));
        queued = false;
        blocked = "";
        return true;
    }

    public List<ItemStack> orderLines() {
        if (kind != REQUESTER || sample == null) return List.of();
        if (!ShoppingListUse.paper(sample)) return List.of(sample);
        var lines = ShoppingListUse.read(sample);
        return lines == null ? List.of() : lines;
    }

    public int waiting() { return fragments.size(); }

    public List<ItemStack> contents() {
        if (fragments.isEmpty()) return List.copyOf(cargo);
        var all = new ArrayList<>(cargo);
        all.addAll(fragments);
        return List.copyOf(all);
    }

    private void restore(ItemStack[] stacks) {
        cargo.clear();
        for (ItemStack stack : stacks) {
            if (!ItemStack.isEmpty(stack)) {
                cargo.add(stack);
            }
        }
    }

    boolean paused() {
        return powered && kind != REQUESTER && kind != PACKAGER;
    }

    boolean ready() {
        return activity == 0 && cargo.isEmpty() && !queued && !paused();
    }

    boolean trigger() {
        if (!ready() || kind != PACKAGER && (kind != REQUESTER || sample == null)) {
            return false;
        }
        queued = true;
        retry = 0;
        blocked = "";
        return true;
    }

    void start() {
        activity = STROKE;
        blocked = "";
        retry = 0;
    }

    void give(int slot, int count) {
        var stack = cargo.get(slot);
        if (count < stack.getQuantity()) {
            cargo.set(slot, stack.withQuantity(stack.getQuantity() - count));
        } else {
            cargo.remove(slot);
        }
        if (cargo.isEmpty()) {
            if (flight > 0) activity = 0;
            incoming = false;
            ticket = null;
            target = 0;
            flight = elapsed = 0;
            blocked = "";
            retry = 0;
        }
    }

    @Override
    public Freight clone() {
        var copy = new Freight();
        copy.kind = kind;
        copy.address = address;
        copy.network = network;
        copy.addressed = addressed;
        copy.sample = sample;
        copy.powered = powered;
        copy.queued = queued;
        copy.activity = activity;
        copy.incoming = incoming;
        copy.cargo.addAll(cargo);
        copy.fragments.addAll(fragments);
        copy.ticket = ticket;
        copy.target = target;
        copy.flight = flight;
        copy.elapsed = elapsed;
        copy.blocked = blocked;
        copy.retry = retry;
        return copy;
    }
}
