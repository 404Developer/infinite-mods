package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.Instrument.Mode;
import javax.annotation.Nullable;

/** A value stays in its native units until it reaches the display. Null means no source, distinct from zero. */
record Reading(long value, String unit) {
    static Reading signal(int level) {
        return new Reading(level, "signal");
    }

    int digits() {
        return unit.equals("time") ? 4 : Long.toString(value).length();
    }

    String label() {
        if (unit.equals("time")) {
            return two(value / 100) + ":" + two(value % 100);
        }
        return Format.number(value) + " " + unit;
    }

    static String two(long number) {
        return number < 10 ? "0" + number : Long.toString(number);
    }

    @Nullable
    static Reading measure(World world, int x, int y, int z, Direction face, Instrument sensor, boolean observer,
                           int input) {
        Mode mode = sensor.mode;
        if (mode == Mode.SIGNAL || mode == Mode.TEXT) {
            return signal(input);
        }
        if (mode == Mode.PULSES) {
            return new Reading(sensor.count, "pulses");
        }
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null || Blocks.isClear(block)) {
            return null;
        }
        String id = block.getId();
        String filter = sensor.filter;
        if (mode == Mode.AUTO) {
            if (!observer && (id.equals(Instruments.OBSERVER) || id.equals(Instruments.CLOCK) || id.equals(Instruments.BELL))) {
                Instrument other = Instrument.at(world, x, y, z);
                return other == null ? null : other.reading;
            }
            var sample = filter.isEmpty() ? null : Item.getAssetMap().getAsset(filter);
            if (sample != null && (filter.equals(id) || id.equals(sample.getBlockId()))) {
                return new Reading(1, "block");
            }
            Reading items = items(world, x, y, z, face, sensor);
            if (items != null && items.value > 0) {
                return items;
            }
            Reading fluid = fluid(world, x, y, z, face, sensor);
            if (fluid != null && fluid.value > 0) {
                return fluid;
            }
            if (items != null || fluid != null || !filter.isEmpty()) {
                return items == null ? fluid : items;
            }
            if (sensor.rule != null) return matches(sensor, id) ? new Reading(1, "block") : null;
            Reading energy = stored(world, x, y, z, SignalReadings.Kind.ENERGY);
            if (energy != null) {
                return energy;
            }
            Reading speed = rotation(world, x, y, z, false);
            if (speed != null) {
                return speed;
            }
            Reading activity = stored(world, x, y, z, SignalReadings.Kind.ACTIVITY);
            return activity != null ? activity : signal(input);
        }
        return switch (mode) {
            case ITEMS -> items(world, x, y, z, face, sensor);
            case FLUID -> fluid(world, x, y, z, face, sensor);
            case ENERGY -> stored(world, x, y, z, SignalReadings.Kind.ENERGY);
            case RPM, STRESS -> rotation(world, x, y, z, mode == Mode.STRESS);
            case FILL -> stored(world, x, y, z, SignalReadings.Kind.AUTO);
            case ACTIVITY -> stored(world, x, y, z, SignalReadings.Kind.ACTIVITY);
            default -> null;
        };
    }

    @Nullable
    private static Reading stored(World world, int x, int y, int z, SignalReadings.Kind kind) {
        var reading = SignalReadings.read(world, x, y, z, kind);
        if (reading == null) {
            return null;
        }
        return switch (kind) {
            case ENERGY -> new Reading(Math.round(reading.amount()), "E");
            case ACTIVITY -> new Reading(reading.amount() > 0 ? 1 : 0, "active");
            default -> new Reading(reading.percent(), "% full");
        };
    }

    @Nullable
    private static Reading rotation(World world, int x, int y, int z, boolean stress) {
        var node = KineticNetworks.of(world).node(x, y, z);
        if (node == null) {
            return null;
        }
        return stress ? new Reading(Math.round(node.network().stress()), "stress")
            : new Reading(Math.round(Math.abs(node.speed())), "RPM");
    }

    @Nullable
    private static Reading fluid(World world, int x, int y, int z, Direction face, Instrument sensor) {
        var port = FluidLookup.find(world, x, y, z, face);
        if (port == null || port.capacity() == 0) {
            return null;
        }
        boolean match = matches(sensor, FluidContainers.EMPTY + "_" + port.fluid());
        return new Reading(match ? port.amount() : 0, "mB " + FluidContainers.name(port.fluid()));
    }

    @Nullable
    private static Reading items(World world, int x, int y, int z, Direction face, Instrument sensor) {
        // The open stacks on a belt or depot can be busy, and so absent from an extraction port.
        var open = ItemLookup.open(world, x, y, z);
        if (open != null) {
            long count = 0;
            for (var stack : open.lying()) {
                count += quantity(stack.stack(), sensor);
            }
            return new Reading(count, "items");
        }
        var port = ItemLookup.find(world, x, y, z, face);
        if (port == null || !port.canExtract()) {
            return null;
        }
        // Visit each offered stack once. Declining every stack lets the port continue to its last
        // slot, even across joined vault sections. Simulation cannot roll loot or transfer stock.
        long[] count = {0};
        port.extract(1, stack -> {
            count[0] += quantity(stack, sensor);
            return false;
        }, true);
        return new Reading(count[0], "items");
    }

    private static boolean matches(Instrument sensor, String id) {
        if (sensor.rule == null) return sensor.filter.isEmpty() || sensor.filter.equals(id);
        return Item.getAssetMap().getAsset(id) != null && sensor.rule.accepts(new ItemStack(id, 1));
    }

    private static int quantity(ItemStack stack, Instrument sensor) {
        if (ItemStack.isEmpty(stack)) return 0;
        boolean match = sensor.rule == null ? sensor.filter.isEmpty() || sensor.filter.equals(stack.getItemId())
            : sensor.rule.accepts(stack);
        return match ? stack.getQuantity() : 0;
    }
}
