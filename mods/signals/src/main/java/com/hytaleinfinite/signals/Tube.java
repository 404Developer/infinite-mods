package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;

/** The live stack belongs to exactly one block. Neither the filter example nor the moving picture is cargo. */
public final class Tube implements Component<ChunkStore> {
    static ComponentType<ChunkStore, Tube> type;
    enum Kind { TUBE, FILTER, LOADER, DISTRIBUTOR, HOPPER, DROPPER }
    private static final Kind[] KINDS = Kind.values();
    // Ordinals 0–4 are already in saves. Only neutral may bridge different colors.
    static final String[] COLORS = {
        "Neutral", "Red", "Blue", "Yellow", "Green", "White", "Orange", "Magenta", "Light_Blue",
        "Lime", "Pink", "Gray", "Light_Gray", "Cyan", "Purple", "Brown", "Black"
    };
    static final int TRAVEL = 10;
    static final int CENTER = TRAVEL / 2;
    static final int INTERVAL = 8;

    public static final BuilderCodec<Tube> CODEC = BuilderCodec.builder(Tube.class, Tube::new)
        .documentation("A transport device with saved settings and cargo.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (t, n) -> t.kind = KINDS[Math.clamp(n, 0, KINDS.length - 1)], t -> t.kind.ordinal())
        .documentation("Device type.").add()
        .append(new KeyedCodec<>("Color", Codec.INTEGER), (t, n) -> t.color = Math.clamp(n, 0, COLORS.length - 1), t -> t.color)
        .documentation("Zero connects to every color.").add()
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (t, n) -> t.closed = n & 63, t -> t.closed)
        .documentation("Links closed by a wrench, in world directions.").add()
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), Tube::sample, t -> t.sample)
        .documentation("An item type to let through.").add()
        .append(new KeyedCodec<>("Storage", SimpleItemContainer.CODEC), (t, v) -> t.storage = v, t -> t.storage)
        .documentation("Hopper or dropper inventory.").add()
        .append(new KeyedCodec<>("Cargo", ItemStack.CODEC), (t, v) -> t.cargo = ItemStack.isEmpty(v) ? null : v, t -> t.cargo)
        .documentation("Item in transit.").add()
        .append(new KeyedCodec<>("Origin", Codec.LONG), (t, n) -> t.origin = n, t -> t.origin)
        .documentation("Original inventory excluded from the route.").add()
        .append(new KeyedCodec<>("Entry", Codec.INTEGER), (t, n) -> t.entry = Direction.ALL[Math.clamp(n, 0, 5)], t -> t.entry.ordinal())
        .documentation("The inlet the item came through.").add()
        .append(new KeyedCodec<>("Route", Codec.STRING), (t, s) -> t.route = TubeRoutes.valid(s) ? s : "", t -> t.route)
        .documentation("Remaining directions to the receiving inventory.").add()
        .append(new KeyedCodec<>("Progress", Codec.INTEGER), (t, n) -> t.progress = Math.clamp(n, 0, TRAVEL), t -> t.progress)
        .documentation("Twentieths of a second spent crossing this block.").add()
        .append(new KeyedCodec<>("Turns", Codec.INTEGER), (t, n) -> t.turns = n, t -> t.turns)
        .documentation("Three bits per inlet for the next distributor exit.").add()
        .append(new KeyedCodec<>("Cooldown", Codec.INTEGER), (t, n) -> t.cooldown = Math.clamp(n, 0, INTERVAL), t -> t.cooldown)
        .documentation("Remaining hopper transfer delay.").add()
        .append(new KeyedCodec<>("Powered", Codec.BOOLEAN), (t, v) -> t.powered = v, t -> t.powered)
        .documentation("Remember a held input across saves.").add()
        .build();

    Kind kind = Kind.TUBE;
    int color;
    int closed;
    private int turns;
    private SimpleItemContainer storage;
    @Nullable ItemStack sample;
    @Nullable ItemStack cargo;
    Direction entry = Direction.DOWN;
    long origin;
    String route = "";
    int progress;
    int cooldown;
    boolean powered;

    // Transient polling delays and Probe status. A reload always checks the current neighbours.
    int retry;
    long receivedAt = Long.MIN_VALUE;
    boolean blocked;
    int links = -1;
    int refresh;

    @Nullable
    public static Tube at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    static Tube at(World world, long pos) {
        return at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    public boolean open(Direction face) { return (closed & bit(face)) == 0; }
    static int bit(Direction face) { return 1 << face.ordinal(); }
    boolean junction() { return kind == Kind.TUBE || kind == Kind.DISTRIBUTOR; }
    boolean store() { return kind == Kind.HOPPER || kind == Kind.DROPPER; }
    boolean locked() { return powered && kind != Kind.DROPPER; }

    Direction output(World world, long pos) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Direction.of(Blocks.rotate(rotation, 0, kind == Kind.HOPPER ? -1 : 1, 0));
    }

    boolean inlet(World world, long pos, Direction face) {
        return junction() ? open(face) : output(world, pos) == face.opposite();
    }

    boolean outlet(World world, long pos, Direction face) {
        return junction() ? open(face) : output(world, pos) == face;
    }

    boolean joins(Tube other) {
        return color == 0 || other.color == 0 || color == other.color;
    }

    void sample(@Nullable ItemStack stack) {
        sample = ItemStack.isEmpty(stack) ? null : new ItemStack(stack.getItemId(), 1);
    }

    boolean accepts(ItemStack stack) {
        return !locked() && (sample == null || sample.getItemId().equals(stack.getItemId()));
    }

    SimpleItemContainer inventory() {
        if (storage == null) {
            storage = new SimpleItemContainer((short) (kind == Kind.HOPPER ? 5 : 9));
        }
        return storage;
    }

    public List<ItemStack> contents() {
        if (store()) {
            return storage == null ? List.of() : Containers.stacks(storage);
        }
        return cargo == null ? List.of() : List.of(cargo);
    }

    public String colorName() { return COLORS[color].replace('_', ' '); }
    public int progress() { return progress; }
    public boolean powered() { return powered; }
    @Nullable public ItemStack sample() { return sample; }

    int next(Direction from) {
        return (turns >>> (3 * from.ordinal()) & 7) % 6;
    }

    void delivered(Direction exit) {
        if (kind == Kind.DISTRIBUTOR) {
            int shift = 3 * entry.ordinal();
            turns = (turns & ~(7 << shift)) | ((exit.ordinal() + 1) % 6 << shift);
        }
        clear();
    }

    void clear() {
        cargo = null;
        route = "";
        retry = progress = 0;
        blocked = false;
    }

    void receive(ItemStack item, long source, Direction from, String path) {
        clear();
        cargo = item;
        origin = source;
        entry = from;
        // Choose an exit when the parcel reaches the distributor, with the latest turns and room.
        route = kind == Kind.DISTRIBUTOR ? "" : path;
    }

    @Override
    public Tube clone() {
        Tube copy = new Tube();
        copy.kind = kind;
        copy.color = color;
        copy.closed = closed;
        copy.turns = turns;
        if (storage != null) {
            Containers.copy(storage, copy.inventory());
        }
        copy.sample = sample;
        copy.cargo = cargo;
        copy.entry = entry;
        copy.origin = origin;
        copy.route = route;
        copy.progress = progress;
        copy.cooldown = cooldown;
        copy.receivedAt = receivedAt;
        copy.powered = powered;
        return copy;
    }
}
