package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A placed pack has one authoritative shell. The page and automation edit that same slot. */
public final class PlacedPack implements Component<ChunkStore>, ItemPorts, FluidPorts {
    static ComponentType<ChunkStore, PlacedPack> type;
    static final BuilderCodec<PlacedPack> CODEC = BuilderCodec.builder(PlacedPack.class, PlacedPack::new)
        .append(new KeyedCodec<>("Kind", Codec.STRING), (p, v) -> p.kind = v, p -> p.kind).add()
        .append(new KeyedCodec<>("Shell", ItemStack.CODEC), (p, v) -> p.init(v), p -> p.slot.get()).add()
        .build();

    private PackPorts.Tank tank;
    SupplyPort supplyPort; // Do not move this grant with the shell.
    final PackGauges.Badges badges = new PackGauges.Badges();
    // A meter payment changes the encoded shell, but not the cargo or its controls.
    // All other replacements, including a different item from a listener, retire open views.
    private long cargoRevision;
    private ItemStack levelPayment;

    long cargoRevision() { return cargoRevision; }

    boolean updateLevels(ItemStack before, ItemStack next) {
        if (levelPayment != null) return false;
        levelPayment = next;
        try {
            return slot.replace(before, next);
        } finally {
            levelPayment = null;
        }
    }
    @Override public FluidPort fluidPort(Direction face) { return tank == null ? null : tank.view(face); }

    private String kind;
    private final Slot slot = new Slot(new SimpleItemContainer((short) 1), (short) 0);

    Slot slot() { return slot; }
    private void init(ItemStack stack) { slot.container().setItemStackForSlot((short) 0, stack, false); }
    private List<ItemStack> drops() { return ItemStack.isEmpty(slot.get()) ? List.of() : List.of(slot.get()); }

    @Override public PlacedPack clone() {
        var copy = new PlacedPack();
        copy.kind = kind;
        if (!ItemStack.isEmpty(slot.get())) copy.init(slot.get());
        return copy;
    }

    boolean live(World world, long pos, Direction face, UUID actor) {
        if (!world.isInThread() || tank != null && tank.sending()
                || ItemStack.isEmpty(slot.get()) || !slot.get().getItemId().equals(kind)) return false;
        return BlockEntities.get(type, world, x(pos), y(pos), z(pos)) == this
            && Wall.permitted(world, pos, face, actor);
    }

    boolean lift(Carry carry, long pos, ItemStack expected) {
        var world = carry.world();
        if (WildsMark.on(Pack.read(expected), Fitting.BEDROLL) != null
                || !WildsLoad.accepts(carry, expected, 0)
                || !PackProtection.editable(this, carry, pos) || !live(world, pos, null, carry.player().getUuid())
                || slot.get() != expected || carry.receiver().insert(expected, true) != 1) return false;
        if (!StorageTransfer.during(world, p -> p == pos, () ->
                Blocks.place(world, x(pos), y(pos), z(pos), "air", Direction.UP))) return false;
        carry.recover(expected);
        return true;
    }

    @Override public ItemPort port(Direction side) { return null; }

    @Override public ItemPort port(World world, int x, int y, int z, Direction side) {
        long pos = pack(x, y, z);
        if (!live(world, pos, side, null)) return null;
        if (Channels.bound(slot.get())) return ChannelPackPort.open(this, world, pos, side);
        if (Pack.read(slot.get()) == null) return null;
        return port(world, pos, side, true);
    }

    private ItemPort port(World world, long pos, Direction side, boolean machine) {
        return new ItemPort() {
            @Override public List<ItemPort> stockSources() {
                return List.of(machine ? port(world, pos, side, false) : this);
            }
            private boolean current(ItemStack before) {
                return live(world, pos, side, null) && before == slot.get();
            }
            @Override public Object storageKey(long adjacentBase) { return PlacedPack.this; }
            @Override public long storageBase(long adjacentBase) { return pos; }
            @Override public boolean canInsert() {
                return live(world, pos, side, null) && Pack.read(slot.get()) != null;
            }
            @Override public boolean canExtract() { return canInsert(); }

            @Override public boolean bulkStock() { return true; }

            @Override public void visitStock(java.util.function.BiConsumer<ItemStack, Long> sink) {
                var before = slot.get();
                if (!current(before)) return;
                var bag = Pack.read(before);
                if (bag == null) return;
                for (short i = 0; i < bag.items().getCapacity() && current(before); i++) {
                    var item = bag.items().getItemStack(i);
                    if (!bag.protectedSlot(i) && Cargo.automatic(item) && bag.output(item))
                        sink.accept(item.withQuantity(1), (long) bag.units(i));
                }
            }

            private int transfer(ItemStack sample, int amount, boolean add, boolean simulate) {
                var before = slot.get();
                if (amount <= 0 || !current(before) || !Cargo.automatic(sample)) return 0;
                var bag = Pack.read(before);
                if (bag == null) return 0;
                int n = add ? bag.fromPort(sample, amount) : bag.extractAmount(sample, amount);
                if (n == 0) return 0;
                var after = bag.write(before);
                return after != null && current(before) && (simulate || slot.replace(before, after)) ? n : 0;
            }

            @Override public int insertStock(ItemStack sample, int amount, boolean simulate) {
                return transfer(sample, amount, true, simulate);
            }

            @Override public int extractStock(ItemStack sample, int amount, boolean simulate) {
                return transfer(sample, amount, false, simulate);
            }

            @Override public boolean canInsertAll(List<ItemStack> offers) {
                var before = slot.get();
                if (!current(before) || offers.isEmpty()) return false;
                var bag = Pack.read(before);
                if (bag == null) return false;
                for (var stack : offers) {
                    if (!Cargo.automatic(stack) || bag.fromPort(stack, stack.getQuantity()) != stack.getQuantity()) return false;
                }
                return bag.write(before) != null && current(before);
            }

            @Override public int insert(ItemStack offer, boolean simulate) {
                return Cargo.automatic(offer) ? transfer(offer, offer.getQuantity(), true, simulate) : 0;
            }

            @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
                var before = slot.get();
                long policy = FittingProviders.revision();
                if (max <= 0 || !current(before)) return null;
                var bag = Pack.read(before);
                if (bag == null) return null;
                var supply = machine && !Disposal.preserving() ? Fitting.SUPPLY.active(bag.sockets()) : null;
                if (supply != null && supply.vending != null)
                    return SupplyPort.copy(world,pos,PlacedPack.this,supply,max,bag::output,filter,() -> current(before));
                for (short i = 0; i < bag.items().getCapacity(); i++) {
                    var item = bag.items().getItemStack(i);
                    if (bag.protectedSlot(i) || !Cargo.automatic(item) || !bag.output(item)) continue;
                    boolean pass = filter.test(item);
                    if (!current(before) || policy != FittingProviders.revision()) return null;
                    if (!pass) continue;
                    int n = Math.min(max, item.getQuantity());
                    bag.debit(i, n);
                    var after = bag.write(before);
                    if (after == null || !current(before) || !simulate && !slot.replace(before, after)) return null;
                    return item.withQuantity(n);
                }
                return null;
            }
        };
    }

    static void register(StowagePlugin plugin, Unpack unpack) {
        var registry = plugin.getChunkStoreRegistry();
        type = registry.registerComponent(PlacedPack.class, "StowagePlacedPack", CODEC);
        registry.registerSystem(new Attach(unpack));
        registry.registerSystem(new ScatterOnBreak<>(type, PlacedPack::drops, true) {});
        ItemLookup.registerComponent(type);
        PackPorts.register();
        for (var shell : PackCanvas.SHELLS.keySet()) {
            SignalReadings.register(shell, (world, x, y, z, mode) -> {
                if (mode != SignalReadings.Kind.ITEMS) return null;
                var pack = BlockEntities.get(type, world, x, y, z);
                if (pack == null || !pack.live(world, pack(x, y, z), null, null)) return null;
                if (Channels.bound(pack.slot.get())) {
                    var view = Channels.resolve(shell, Channels.token(pack.slot.get()));
                    return view == null ? null : view.tray().reading();
                }
                var bag = Pack.read(pack.slot.get());
                if (bag == null) return null;
                return bag.space() == null ? SignalReadings.inventory(bag.items())
                    : new SignalReadings.Reading(SignalReadings.Kind.ITEMS, bag.space().fullness(bag.items()), bag.items().getCapacity());
            });
        }
        Inspector.register((world, x, y, z, lines) -> {
            var placed = BlockEntities.get(type, world, x, y, z);
            if (placed == null || !placed.live(world, pack(x, y, z), null, null)) return;
            if (Channels.bound(placed.slot.get())) {
                var view = Channels.resolve(placed.kind, Channels.token(placed.slot.get()));
                lines.add(view == null ? "Channel offline" : "Shared pack    /    " + view.tray().contents().size()
                    + " / " + view.tray().slots() + " slots used");
                return;
            }
            var bag = Pack.read(placed.slot.get());
            if (bag != null) {
                lines.add(bag.name() + "    /    " + bag.modules());
                WildsMark.describe(bag, lines::add);
                for (var role : List.of(Fitting.TANK, Fitting.CELL)) {
                    var unit = PackUnit.of(bag, role);
                    if (unit != null) lines.add(unit.amount() + "    /    " + unit.face() + "    /    " + unit.mode());
                }
            }
        });
    }

    private static final class Attach extends RefSystem<ChunkStore> {
        private final Unpack unpack;
        Attach(Unpack unpack) { this.unpack = unpack; }

        @Override public Query<ChunkStore> getQuery() {
            return Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
        }

        @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason reason, Store<ChunkStore> store,
                                             CommandBuffer<ChunkStore> buffer) {
            var placed = buffer.getComponent(ref, type);
            var at = BlockEntities.position(ref, buffer);
            if (placed == null || at == null) return;
            var world = store.getExternalData().getWorld();
            if (reason == AddReason.SPAWN && ItemStack.isEmpty(placed.slot.get())) {
                var stack = unpack.placedPack(world, at, placed.kind);
                if (stack == null) stack = new ItemStack(placed.kind);
                var pack = Pack.read(stack);
                var encoded = pack != null ? pack.write(stack) : Channels.validBag(stack) ? stack : null;
                if (encoded == null) return;
                placed.init(encoded);
                buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
            }
            placed.tank = new PackPorts.Tank(placed, world, pack(at.x, at.y, at.z));
            placed.slot.container().registerChangeEvent(event -> {
                if (placed.levelPayment == null || placed.slot.get() != placed.levelPayment) placed.cargoRevision++;
                BlockEntities.markChanged(world, at.x, at.y, at.z);
            });
        }

        @Override public void onEntityRemove(Ref<ChunkStore> ref, RemoveReason reason, Store<ChunkStore> store,
                                              CommandBuffer<ChunkStore> buffer) {
            // Removal drops the shell through ScatterOnBreak. A chunk unload keeps it in the save.
        }
    }
}
