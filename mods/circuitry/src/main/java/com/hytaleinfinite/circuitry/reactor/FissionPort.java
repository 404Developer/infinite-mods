package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import java.util.List;
import javax.annotation.Nullable;

/** One service point on the shell. Reserve and pending feed always belong to this physical port. */
public final class FissionPort implements Component<ChunkStore>, ItemPorts.Station {
    public static final String ID = "CircuitryFissionPort";
    public static final int RATE = 25_000;
    public static final BuilderCodec<FissionPort> CODEC = BuilderCodec.builder(FissionPort.class, FissionPort::new)
        .append(new KeyedCodec<>("Kind", Codec.STRING), (p, v) -> p.kind = Part.valueOf(v), p -> p.kind.name()).add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (p, v) -> Containers.copy(v, p.input), p -> p.input).add()
        .append(new KeyedCodec<>("Capacity", Codec.INTEGER), (p, v) -> p.capacity = Math.clamp(v, 0, 40_000), p -> p.capacity).add()
        .append(new KeyedCodec<>("Left", Codec.INTEGER), (p, v) -> p.left = v, p -> p.left).add()
        .append(new KeyedCodec<>("Meter", Codec.INTEGER), (p, v) -> p.meter = Math.clamp(v, 0, 2), p -> p.meter).add()
        .afterDecode(p -> p.left = Math.clamp(p.left, 0, p.capacity)).build();

    private Part kind = Part.FUEL;
    private final SimpleItemContainer input = PrismSlots.slot(this::accepts);
    private final ContainerPort intake = new ContainerPort(List.of(input), List.of());
    private int capacity, left, meter;
    private long controller;
    private long frame = Long.MIN_VALUE;
    private long sent;
    private Direction face;
    private boolean dirty;

    public Part kind() { return kind; }
    public int remaining() { return left; }
    public int capacity() { return capacity; }
    public SimpleItemContainer input() { return input; }
    public boolean intake() { return kind == Part.FUEL || kind == Part.COOLANT; }
    public Direction face() { return face; }

    public static int fuel(String id) {
        return switch (id) {
            case "Circuitry_Small_Uranium_Pellet" -> 400;
            case "Circuitry_Uranium_Pellet", "Circuitry_Small_Plutonium_Pellet" -> 4_000;
            case "Circuitry_Plutonium_Pellet" -> 40_000;
            default -> 0;
        };
    }

    public boolean accepts(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        String item = stack.getItemId();
        if (kind == Part.FUEL) return fuel(item) > 0;
        return kind == Part.COOLANT && (item.equals("Rock_Ice") || item.equals("Rock_Ice_Permafrost")
            || item.equals("Ingredient_Ice_Essence"));
    }

    @Override @Nullable public ItemPort port(@Nullable Direction side) { return intake() ? intake : null; }

    boolean spend(int amount, boolean reload) {
        if (left < amount) {
            if (!reload) return false;
            var next = input.getItemStack((short) 0);
            if (!accepts(next) || !PrismSlots.take(input, 1)) return false;
            capacity = kind == Part.COOLANT ? 1_000 : fuel(next.getItemId());
            // Retain the partial step when column demand does not divide the pellet or ice reserve.
            left += capacity;
        }
        left -= amount;
        dirty = true;
        return true;
    }

    void flush(World world, long pos) {
        if (!dirty) return;
        dirty = false;
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    void link(long panel, Direction outward) {
        controller = panel;
        face = outward;
    }

    @Nullable
    public FissionReactor owner(World world, long pos) {
        if (face == null) return null;
        var plant = FissionPlants.reactor(world, BlockPos.x(controller), BlockPos.y(controller), BlockPos.z(controller));
        return plant != null && plant.hasPort(pos, this) ? plant : null;
    }

    public void advanceMeter() { meter = (meter + 1) % 3; }

    public String meter() {
        return switch (meter) {
            case 1 -> "Burning columns";
            case 2 -> "Energy stored";
            default -> "Highest heat";
        };
    }

    int level(@Nullable FissionReactor plant) {
        if (plant == null || plant.grid() == null) return 0;
        return switch (meter) {
            case 1 -> Math.min(15, plant.grid().active());
            case 2 -> plant.stored() == 0 ? 0 : 1 + (int) (plant.stored() * 14 / FissionReactor.CAPACITY);
            default -> plant.grid().peak() == 0 ? 0 : Math.clamp(plant.grid().peak() * 15 / FissionGrid.MAX_HEAT, 1, 15);
        };
    }

    long available(World world, FissionReactor plant) {
        return Math.min(plant.stored(), frame == world.getTick() ? RATE - sent : RATE);
    }

    void debit(World world, FissionReactor plant, long amount) {
        if (frame != world.getTick()) {
            sent = 0;
            frame = world.getTick();
        }
        sent += amount;
        plant.export(amount);
    }

    /** Pushing and pulling share this outlet's allowance. An old cable handle cannot use a replacement port. */
    record Outlet(World world, long pos, FissionPort port, Direction side) implements EnergyStorage {
        @Nullable private FissionReactor live() {
            if (port.face != side || FissionPlants.port(world, pos) != port) return null;
            return port.owner(world, pos);
        }

        @Override public long getAmount() { var owner = live(); return owner == null ? 0 : owner.stored(); }
        @Override public long getCapacity() { return live() == null ? 0 : FissionReactor.CAPACITY; }
        @Override public long insert(long amount, boolean simulate) { return 0; }
        @Override public boolean canInsert() { return false; }
        @Override public boolean canExtract() { return live() != null; }

        @Override
        public long extract(long amount, boolean simulate) {
            var plant = live();
            if (amount <= 0 || plant == null || plant.pushing()) return 0;
            long moved = Math.min(amount, port.available(world, plant));
            if (!simulate && moved > 0) port.debit(world, plant, moved);
            return moved;
        }
    }

    @Override
    public FissionPort clone() {
        var copy = new FissionPort();
        copy.kind = kind;
        copy.left = left;
        copy.capacity = capacity;
        copy.meter = meter;
        Containers.copy(input, copy.input);
        return copy;
    }
}
