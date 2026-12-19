package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A filled vessel waits for room in the tank. Other horizontal cargo passes straight through. */
public final class ItemDrain implements Component<ChunkStore>, FluidPorts, ItemPorts.Station {
    static final String ID = "KineticItemDrain";
    static final double TOP = 30 / 32.0;
    private static final double SPEED = 2.5;
    // Item displays are drawn at 53% scale. The canister is 26 units tall and its cap is 4 units off centre.
    private static final double HALF_HEIGHT = 13 * .53 / 32;
    private static final double CAP = 4 * .53 / 32;
    static ComponentType<ChunkStore, ItemDrain> type;
    public static final BuilderCodec<ItemDrain> CODEC = BuilderCodec.builder(ItemDrain.class, ItemDrain::new)
        .append(new KeyedCodec<>("Tank", FluidStore.CODEC), (d, v) -> d.tank.set(v.fluid(), v.amount()), d -> d.tank)
        .documentation("Liquid ready to pump out.").add()
        .append(new KeyedCodec<>("Item", ItemStack.CODEC), (d, v) -> d.item = ItemStack.isEmpty(v) ? null : v, d -> d.item)
        .documentation("Canister on the grate.").add()
        .append(new KeyedCodec<>("Stroke", FillingStroke.CODEC), (d, v) -> d.stroke = v, d -> d.stroke)
        .documentation("Draining progress.").add()
        .append(new KeyedCodec<>("Exit", Codec.INTEGER), (d, n) -> d.exit = n >= 0 && n < Direction.ALL.length
            && Direction.ALL[n].dy == 0 ? Direction.ALL[n] : null, d -> d.exit == null ? -1 : d.exit.ordinal())
        .documentation("Face opposite the conveyor that supplied this canister.").add()
        .append(new KeyedCodec<>("Offset", Codec.DOUBLE), (d, v) -> d.offset = Math.clamp(v, -.5, .5), d -> d.offset)
        .documentation("Distance from the middle along the conveyor.").add()
        .build();

    final FluidStore tank = new FluidStore(1_500);
    FillingStroke stroke = new FillingStroke();
    @Nullable private ItemStack item;
    @Nullable private Direction exit;

    void turnExit(java.util.function.UnaryOperator<Direction> turn) {
        if (exit == null) return;
        Direction next = turn.apply(exit);
        if (next.dy == 0) exit = next;
    }
    private double offset;

    @Nullable
    public static ItemDrain at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Override
    @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return side == Direction.UP ? null : tank.output();
    }

    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new Port(side);
    }

    @Nonnull
    List<ItemStack> contents() {
        return item == null ? List.of() : List.of(item);
    }

    @Nullable
    public ItemStack item() {
        return item;
    }

    @Nullable
    ItemStack take() {
        ItemStack taken = item;
        item = null;
        exit = null;
        offset = 0;
        stroke.reset();
        return taken;
    }

    private final class Port implements ItemPort {
        private final Direction side;

        private Port(@Nullable Direction side) {
            this.side = side;
        }

        @Override public boolean canInsert() { return side != Direction.DOWN; }
        @Override public boolean canExtract() { return side != Direction.UP; }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (!canInsert() || item != null || ItemStack.isEmpty(stack)
                    || (side == null || side.dy != 0) && LiquidMeasure.drain(stack) == null) {
                return 0;
            }
            if (!simulate) {
                item = stack.withQuantity(1);
                exit = side != null && side.dy == 0 ? side.opposite() : null;
                offset = exit == null ? 0 : -.5;
            }
            return 1;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            if (max <= 0 || !canExtract() || stroke.active() || item == null || LiquidMeasure.drain(item) != null || !filter.test(item)) {
                return null;
            }
            return simulate ? item : take();
        }
    }

    /** Returns true only when saved progress, contents, or position changed. */
    boolean tick(World world, int x, int y, int z) {
        if (item == null) {
            return false;
        }
        int tps = Math.max(1, world.getTps());
        if (offset < 0) {
            offset = Math.min(0, offset + SPEED / tps);
            return true;
        }
        var transfer = LiquidMeasure.drain(item);
        boolean fits = transfer != null && tank.insert(transfer.liquid(), transfer.amount(), true) == transfer.amount();
        if (stroke.ready(fits ? transfer.liquid() : "")) {
            if (stroke.advance(tps)) {
                // No third party can insert liquid. Capacity was checked in this same world tick.
                if (transfer != null && tank.insert(transfer.liquid(), transfer.amount(), false) == transfer.amount()) {
                    item = transfer.result();
                } else {
                    stroke.reset();
                }
            }
            return true;
        }
        // A side feed travels straight ahead. Only an open, loaded cell can receive a free drop.
        if (exit == null || transfer != null) {
            return false;
        }
        if (offset < .5) {
            offset = Math.min(.5, offset + SPEED / tps);
            return true;
        }
        ItemPort next = ItemLookup.find(world, x + exit.dx, y, z + exit.dz, exit.opposite());
        if (next != null) {
            if (!next.canInsert() || next.insert(item, false) != 1) return false;
        } else {
            int dx = exit.dx, dz = exit.dz;
            if (!Blocks.isClear(Blocks.type(world, x + dx, y, z + dz))
                    || !Blocks.isClear(Blocks.type(world, x + dx, y + 1, z + dz))) return false;
            var from = new Vector3d(x + .5 + .72 * dx, y + TOP + .1, z + .5 + .72 * dz);
            if (DroppedItems.spawn(world, from, new Vector3d(SPEED * dx, 1.8, SPEED * dz), item) == null) return false;
        }
        take();
        return true;
    }

    @Nullable
    ItemDisplays.Shown display(int x, int y, int z) {
        if (item == null) {
            return null;
        }
        Vector3d at = new Vector3d(x + .5, y + TOP, z + .5);
        if (exit != null) {
            at.add(exit.dx * offset, 0, exit.dz * offset);
        }
        // The display pivots at its base. Lift it around its middle so the cap meets the grate.
        double tilt = stroke.tilt();
        double angle = tilt * Math.PI;
        double swing = Math.sin(angle);
        at.add(CAP * tilt, HALF_HEIGHT * (1 - Math.cos(angle)) + .12 * swing + .025 * tilt, -HALF_HEIGHT * swing);
        return new ItemDisplays.Shown(item, at, 0, (float) angle, 1);
    }

    @Override
    public ItemDrain clone() {
        ItemDrain copy = new ItemDrain();
        copy.tank.set(tank.fluid(), tank.amount());
        copy.item = item;
        copy.exit = exit;
        copy.offset = offset;
        copy.stroke = stroke.copy();
        return copy;
    }
}
