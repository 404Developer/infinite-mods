package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A sealed vessel or cargo box. Only the carrier's escrow transfer may relocate its contents. */
public final class MobileHold implements Component<ChunkStore>, ItemPorts, FluidPorts {
    static ComponentType<ChunkStore, MobileHold> type;
    public static final int CAPACITY = 8_000;
    public static final short SLOTS = 27;
    static final KeyedCodec<FluidStore> VESSEL = new KeyedCodec<>("KineticMobileLiquid", FluidStore.CODEC);
    public static final BuilderCodec<MobileHold> CODEC = BuilderCodec.builder(MobileHold.class, MobileHold::new)
        .append(new KeyedCodec<>("Tank", Codec.BOOLEAN), (h, v) -> h.tank = v, h -> h.tank)
        .documentation("Liquid vessel instead of an item chest.").add()
        .append(new KeyedCodec<>("Loading", Codec.BOOLEAN), (h, v) -> h.loading = v, h -> h.loading)
        .documentation("Take from the station when docking.").add()
        .append(new KeyedCodec<>("WaitForSpace", Codec.BOOLEAN), (h, v) -> h.waitForSpace = v, h -> h.waitForSpace)
        .documentation("Hold mounted cutters until there is room for all their drops.").add()
        .append(new KeyedCodec<>("Cargo", SimpleItemContainer.CODEC), (h, v) -> Containers.copy(v, h.items), h -> h.items instanceof SimpleItemContainer simple ? simple : h.boxSnapshot())
        .documentation("Cargo stacks with their original item data.").add()
        .append(new KeyedCodec<>("Liquid", FluidStore.CODEC), MobileHold::fill, h -> h.local)
        .documentation("Fluid type and exact volume.").add()
        .append(new KeyedCodec<>("CollectOnArrival", Codec.BOOLEAN), (h, v) -> h.collectOnArrival = v,
            h -> h.collectOnArrival)
        .documentation("One pending pickup at the committed destination of a moving chest.").add()
        .build();

    final ItemContainer items;
    private final boolean ordinary;
    // Shared by viewers of this physical box. A saved or cloned inventory starts a fresh session.
    CargoPage.Location viewed;

    public MobileHold() {
        items = new SimpleItemContainer(SLOTS);
        ordinary = false;
        liquid = local;
    }

    private MobileHold(ItemContainer contents) {
        items = contents;
        ordinary = true;
        liquid = local;
    }

    private MobileHold(FluidPort port) {
        items = new SimpleItemContainer((short) 1);
        ordinary = false;
        tank = true;
        liquid = port;
    }

    @Nullable private KineticTank section;

    /** A carried tank uses the same live store for docking, work, saving and disassembly. */
    public static MobileHold carriedTank(KineticTank section) {
        var view = new MobileHold(section.carriedPort());
        view.section = section;
        return view;
    }

    @Nullable public KineticTank section() { return section; }

    @Nullable static MobileHold onBuild(World world, long pos, LongSet frame) {
        if (!KineticTank.BLOCK.equals(MobileWorkshop.id(world, pos))) return onBuild(world, pos);
        var shared = KineticTank.cargo(world, pos, frame);
        return shared == null ? null : new MobileHold(shared);
    }

    boolean sameStorage(MobileHold other) {
        return tank == other.tank && (tank ? liquid == other.liquid : items == other.items);
    }

    /** Detached ordinary storage keeps the original slot count on a wagon. */
    public static MobileHold carriedBox(ItemContainer contents) {
        return new MobileHold(snapshot(contents));
    }

    private static SimpleItemContainer snapshot(ItemContainer contents) {
        if (contents instanceof SimpleItemContainer simple) return simple.clone();
        var copy = new SimpleItemContainer(contents.getCapacity());
        Containers.copy(contents, copy);
        return copy;
    }

    public boolean protectDrawers() {
        return ordinary && com.hytaleinfinite.kinetic.workshop.Toolbox.protectDrawers(items);
    }

    /** Run a carried device against its own slots. These are excluded from shared supply and dock transfers. */
    public boolean pass(World world, long pos, Direction front, int setting, BlockMotion.ActiveStorage device,
                        List<MobileHold> stores) {
        if (!ordinary || retired || inTransit) return false;
        inTransit = true;
        try {
            boolean refilled = device.refill(setting, items, () -> stores.stream()
                .filter(h -> h != this && !h.tank && !h.retired && !h.inTransit).map(h -> h.items).iterator());
            device.pass(world, pos, front, setting, items);
            return refilled;
        } finally {
            inTransit = false;
        }
    }

    public boolean ordinary() { return ordinary; }
    public short slots() { return items.getCapacity(); }

    @Nullable public SimpleItemContainer boxSnapshot() {
        return ordinary ? snapshot(items) : null;
    }

    /** A view of the actual slots, never an extra block component. */
    @Nullable
    static MobileHold onBuild(World world, long pos) {
        var own = at(world, pos);
        if (own != null) return own;
        var storage = BlockMotion.storage(world, pos);
        return storage == null ? null : new MobileHold(storage);
    }

    boolean attached(World world, long pos) {
        if (liquid != local) {
            var section = KineticTank.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            return section != null && section.fluidPort(null) == liquid && liquid.canExtract();
        }
        return ordinary ? BlockMotion.storage(world, pos) == items : at(world, pos) == this;
    }

    private final FluidStore local = new FluidStore(CAPACITY);
    final FluidPort liquid;
    boolean tank;
    boolean loading;
    boolean waitForSpace;
    boolean inTransit;
    boolean retired;
    boolean collectOnArrival;

    @Nullable
    public static MobileHold at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    static MobileHold at(World world, long pos) {
        return at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    public boolean loading() { return loading; }
    public boolean waitForSpace() { return waitForSpace; }
    public boolean tank() { return tank; }
    public int capacity() { return liquid.capacity(); }
    public int amount() { return liquid.amount(); }
    public String fluid() { return liquid.fluid(); }
    public List<ItemStack> contents() { return Containers.stacks(items); }

    @Nullable
    public static FluidStore stored(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) || !MobileWorkshop.TANK.equals(stack.getItemId())
            ? null : stack.getFromMetadataOrNull(VESSEL);
    }

    /** The load indicator on the block and on its moving model use the same live cargo. */
    public boolean canPack() { return !inTransit && !retired; }
    public boolean canDismantle() { return canPack() && !filled(); }

    public boolean filled() {
        return tank ? amount() > 0 : !items.isEmpty();
    }

    void fill(FluidStore stored) {
        local.set(stored.fluid(), stored.amount());
    }

    void restore(MobileHold source) {
        loading = source.loading;
        waitForSpace = source.waitForSpace;
        fill(source.local);
        Containers.copy(source.items, items);
    }

    String gauge() {
        return (amount() == 0 ? "Empty" : FluidContainers.name(fluid())) + " · "
            + Format.number(amount()) + " / " + Format.number(capacity()) + " mB";
    }

    /** The tank has an empty native drop table. Its single replacement carries even a partial fill. */
    public ItemStack sealed() {
        if (section != null) return section.sealed();
        ItemStack stack = new ItemStack(MobileWorkshop.TANK, 1);
        if (amount() == 0) {
            return stack;
        }
        var label = new ItemDisplayMetadata(stack.getItem().getTranslationMessage(), Message.raw(gauge()));
        return stack.withMetadata(VESSEL, local.copy()).withMetadata(ItemDisplayMetadata.KEYED_CODEC, label);
    }

    @Override
    @Nullable
    public ItemPort port(@Nullable Direction side) {
        return tank || retired || inTransit ? null : new Hatch(this, ContainerPort.of(items));
    }

    @Override
    @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return tank && !retired && !inTransit ? new Valve(this) : null;
    }

    private record Hatch(MobileHold hold, ContainerPort port) implements ItemPort {
        @Override public boolean canInsert() { return !hold.retired && !hold.inTransit; }
        @Override public boolean canExtract() { return canInsert(); }
        @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
            return canInsert() ? port.insert(stack, simulate) : 0;
        }
        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return canExtract() ? port.extract(max, filter, simulate) : null;
        }
    }

    // A pipe can keep an old port for a tick. Never let it drain a departed tank a second time.
    private record Valve(MobileHold hold) implements FluidPort {
        private boolean available() { return !hold.retired && !hold.inTransit; }
        @Override public boolean canInsert() { return available(); }
        @Override public boolean canExtract() { return available(); }
        @Override public int capacity() { return available() ? hold.capacity() : 0; }
        @Override public int amount() { return available() ? hold.amount() : 0; }
        @Override @Nonnull public String fluid() { return available() ? hold.fluid() : ""; }
        @Override public int insert(@Nonnull String id, int n, boolean simulate) {
            return available() ? hold.liquid.insert(id, n, simulate) : 0;
        }
        @Override public int extract(@Nonnull String id, int n, boolean simulate) {
            return available() ? hold.liquid.extract(id, n, simulate) : 0;
        }
    }

    @Override
    public MobileHold clone() {
        if (section != null) return carriedTank(section.clone());
        if (ordinary) return carriedBox(items);
        var copy = new MobileHold();
        copy.tank = tank;
        copy.collectOnArrival = collectOnArrival;
        copy.restore(this);
        return copy;
    }
}
