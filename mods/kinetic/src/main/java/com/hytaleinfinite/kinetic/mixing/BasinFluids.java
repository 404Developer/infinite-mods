package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.fluid.FluidContainers.VOLUME;

/** The two feeds can be swapped or split across tanks. Products have fixed outlets for routing. */
final class BasinFluids {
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

    boolean hasFeed() {
        return west.amount() > 0 || north.amount() > 0;
    }

    /** The directed spout drains finished liquid only. A full receiver leaves the balance in place. */
    boolean pour(FluidPort sink) {
        if (!sink.canInsert()) return false;
        for (FluidStore product : products) {
            if (product.amount() <= 0) continue;
            String fluid = product.fluid();
            int sent = sink.insert(fluid, Math.min(250, product.amount()), false);
            if (sent > 0) {
                product.extract(fluid, sent, false);
                return true;
            }
        }
        return false;
    }

    int amount() {
        return west.amount() + north.amount() + east.amount() + south.amount();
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
        return west.extract(fluid, VOLUME, true) + north.extract(fluid, VOLUME, true);
    }

    boolean has(List<Mixes.Liquid> ingredients) {
        for (var liquid : ingredients) {
            if (available(liquid.id()) < liquid.amount()) {
                return false;
            }
        }
        return true;
    }

    boolean fits(List<Mixes.Liquid> made) {
        for (int i = 0; i < made.size(); i++) {
            var liquid = made.get(i);
            if (products.get(i).insert(liquid.id(), liquid.amount(), true) != liquid.amount()) {
                return false;
            }
        }
        return true;
    }

    /** The caller checks both sides together with all the item slots on the world thread. */
    void process(List<Mixes.Liquid> ingredients, List<Mixes.Liquid> made) {
        for (var liquid : ingredients) {
            int first = west.extract(liquid.id(), liquid.amount(), false);
            north.extract(liquid.id(), liquid.amount() - first, false);
        }
        for (int i = 0; i < made.size(); i++) {
            var liquid = made.get(i);
            products.get(i).insert(liquid.id(), liquid.amount(), false);
        }
    }

    /** Exchange exactly one canister. A failed attempt leaves both tanks and hand alone. */
    @Nullable
    ItemStack exchange(ItemStack held) {
        if (FluidContainers.empty(held)) {
            ItemStack made = fill(held, products);
            return made == null ? fill(held, feeds) : made;
        }
        String id = FluidContainers.fluid(held);
        if (id.isEmpty() || west.insert(id, VOLUME, true) + north.insert(id, VOLUME, true) < VOLUME) {
            return null;
        }
        // Top up the existing measure before occupying a spare tank.
        FluidStore first = id.equals(north.fluid()) ? north : west;
        int accepted = first.insert(id, VOLUME, false);
        (first == west ? north : west).insert(id, VOLUME - accepted, false);
        return FluidContainers.drain(held);
    }

    @Nullable
    private static ItemStack fill(ItemStack held, List<FluidStore> tanks) {
        FluidStore a = tanks.getFirst(), b = tanks.getLast();
        String id = a.amount() < VOLUME && b.amount() == VOLUME ? b.fluid() : a.fluid();
        ItemStack full = FluidContainers.fill(held, id);
        if (full == null || a.extract(id, VOLUME, true) + b.extract(id, VOLUME, true) < VOLUME) {
            return null;
        }
        int taken = a.extract(id, VOLUME, false);
        b.extract(id, VOLUME - taken, false);
        return full;
    }

    void inspect(List<String> lines) {
        lines.add("In · West " + contents(west) + " · North " + contents(north));
        lines.add("Out · East " + contents(east) + " · South " + contents(south));
    }

    private static String contents(FluidStore tank) {
        return tank.amount() == 0 ? "empty" : tank.amount() + " / " + VOLUME + " mB " + FluidContainers.name(tank.fluid());
    }
}
