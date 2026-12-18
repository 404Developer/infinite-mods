package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.random.RandomGenerator;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.fluid.FluidContainers.VOLUME;

/** Two fillable inputs and two output reservoirs. A coupling on any face reaches all four. */
final class BasinFluids {
    // Saved compass keys are local to the model. Turning the block never moves liquid between stores.
    static final BuilderCodec<BasinFluids> CODEC = BuilderCodec.builder(BasinFluids.class, BasinFluids::new)
        .append(new KeyedCodec<>("West", FluidStore.CODEC), (b, v) -> restore(b.west, v), b -> b.west)
        .documentation("Ingredient tank on the west and top.").add()
        .append(new KeyedCodec<>("North", FluidStore.CODEC), (b, v) -> restore(b.north, v), b -> b.north)
        .documentation("Ingredient tank on the north.").add()
        .append(new KeyedCodec<>("East", FluidStore.CODEC), (b, v) -> restore(b.east, v), b -> b.east)
        .documentation("First liquid product on the east and bottom.").add()
        .append(new KeyedCodec<>("South", FluidStore.CODEC), (b, v) -> restore(b.south, v), b -> b.south)
        .documentation("Second liquid product on the south.").add()
        .build();

    private final FluidStore west = new FluidStore(VOLUME);
    private final FluidStore north = new FluidStore(VOLUME);
    private final FluidStore east = new FluidStore(VOLUME);
    private final FluidStore south = new FluidStore(VOLUME);
    private final List<FluidStore> feeds = List.of(west, north);
    private final List<FluidStore> products = List.of(east, south);

    private static void restore(FluidStore tank, FluidStore saved) {
        tank.set(saved.fluid(), saved.amount());
    }

    void copyFrom(BasinFluids other) {
        restore(west, other.west);
        restore(north, other.north);
        restore(east, other.east);
        restore(south, other.south);
    }

    /** Reverse an inlet pump to recover a partial measure. No port can inject a product. */
    FluidPort port(@Nullable Direction side) {
        return switch (side) {
            case NORTH -> north;
            case EAST, DOWN -> east.output();
            case SOUTH -> south.output();
            case WEST, UP -> west;
            case null -> west;
        };
    }

    List<FluidPort> ports(@Nullable Direction side) {
        return switch (side) {
            case NORTH -> List.of(north, west, east.output(), south.output());
            case EAST, DOWN -> List.of(east.output(), south.output(), west, north);
            case SOUTH -> List.of(south.output(), east.output(), north, west);
            case null, default -> List.of(west, north, east.output(), south.output());
        };
    }

    boolean hasFeed() {
        return amount() > 0;
    }

    /** The directed spout drains finished liquid only. A full receiver leaves the balance in place. */
    boolean pour(List<FluidPort> sinks) {
        for (FluidStore product : products) {
            if (product.amount() <= 0) continue;
            String fluid = product.fluid();
            FluidPort receiver = null;
            int budget = Math.min(250, product.amount());
            for (var sink : sinks) {
                if (!sink.canInsert() || sink.insert(fluid, budget, true) <= 0) continue;
                if (receiver == null || fluid.equals(sink.fluid())) receiver = sink;
                if (fluid.equals(sink.fluid())) break;
            }
            if (receiver != null) {
                int sent = receiver.insert(fluid, budget, false);
                if (sent > 0) {
                    product.extract(fluid, sent, false);
                    return true;
                }
            }
        }
        return false;
    }

    int amount() {
        return west.amount() + north.amount() + east.amount() + south.amount();
    }

    boolean wipe() {
        if (!hasFeed()) return false;
        for (var tank : feeds) tank.set("", 0);
        for (var tank : products) tank.set("", 0);
        return true;
    }

    /** The largest share gives the surface its colour. */
    @Nullable
    FluidStore surface() {
        FluidStore tank = west.amount() >= north.amount() ? west : north;
        if (east.amount() > tank.amount()) {
            tank = east;
        }
        if (south.amount() > tank.amount()) {
            tank = south;
        }
        return tank.amount() > 0 ? tank : null;
    }

    int available(String fluid) {
        return west.extract(fluid, VOLUME, true) + north.extract(fluid, VOLUME, true)
            + east.extract(fluid, VOLUME, true) + south.extract(fluid, VOLUME, true);
    }

    boolean has(List<Mixes.Liquid> ingredients) {
        for (var liquid : ingredients) {
            if (available(liquid.id()) < liquid.amount()) {
                return false;
            }
        }
        return true;
    }

    boolean fits(List<Mixes.Liquid> ingredients, List<Mixes.Liquid> made) {
        if (room(made)) return true;
        if (ingredients.isEmpty()) return false;
        // The new batch may replace a product it consumes. Never empty real tanks during selection.
        var trial = new BasinFluids();
        trial.copyFrom(this);
        trial.consume(ingredients);
        return trial.room(made);
    }

    private boolean room(List<Mixes.Liquid> made) {
        for (int i = 0; i < made.size(); i++) {
            var liquid = made.get(i);
            if (liquid.chance() <= 0) continue;
            if (products.get(i).insert(liquid.id(), liquid.amount(), true) != liquid.amount()) {
                return false;
            }
        }
        return true;
    }

    private void consume(List<Mixes.Liquid> ingredients) {
        for (var liquid : ingredients) {
            String id = liquid.id();
            int needed = liquid.amount();
            needed -= east.extract(id, needed, false);
            needed -= south.extract(id, needed, false);
            needed -= west.extract(id, needed, false);
            if (needed > 0) north.extract(id, needed, false);
        }
    }

    /** The caller checks both sides together with all the item slots on the world thread. */
    void process(List<Mixes.Liquid> ingredients, List<Mixes.Liquid> made, RandomGenerator random) {
        consume(ingredients);
        for (int i = 0; i < made.size(); i++) {
            var liquid = made.get(i);
            // A missed first output must never send the second to a different pipe.
            if (liquid.chance() <= 0 || liquid.chance() < 1 && random.nextFloat() >= liquid.chance()) continue;
            products.get(i).insert(liquid.id(), liquid.amount(), false);
        }
    }

    /** Exchange a complete measure. Do not strand half a container across the two cells. */
    @Nullable
    ItemStack exchange(ItemStack held) {
        if (LiquidMeasure.empty(held)) {
            ItemStack made = fill(held, products);
            return made == null ? fill(held, feeds) : made;
        }
        var measure = LiquidMeasure.drain(held);
        if (measure == null) return null;
        String id = measure.liquid();
        int n = measure.amount();
        if (west.insert(id, n, true) + north.insert(id, n, true) < n) return null;
        FluidStore first = id.equals(north.fluid()) ? north : west;
        int accepted = first.insert(id, n, false);
        (first == west ? north : west).insert(id, n - accepted, false);
        return measure.result();
    }

    @Nullable
    private static ItemStack fill(ItemStack held, List<FluidStore> tanks) {
        for (FluidStore first : tanks) {
            var measure = LiquidMeasure.fill(held, first.fluid());
            if (measure == null) continue;
            String id = measure.liquid();
            int n = measure.amount();
            var other = first == tanks.getFirst() ? tanks.getLast() : tanks.getFirst();
            if (first.extract(id, n, true) + other.extract(id, n, true) < n) continue;
            int taken = first.extract(id, n, false);
            other.extract(id, n - taken, false);
            return measure.result();
        }
        return null;
    }

    void inspect(List<String> lines, RotationTuple rotation) {
        lines.add("In · " + contents(rotation, Direction.WEST, west) + " · " + contents(rotation, Direction.NORTH, north));
        lines.add("Out · " + contents(rotation, Direction.EAST, east) + " · " + contents(rotation, Direction.SOUTH, south));
    }

    private static String contents(RotationTuple rotation, Direction side, FluidStore tank) {
        String value = tank.amount() == 0 ? "empty" : tank.amount() + " / " + VOLUME + " mB " + FluidContainers.name(tank.fluid());
        return Basins.faceName(side.toWorld(rotation)) + " " + value;
    }
}
