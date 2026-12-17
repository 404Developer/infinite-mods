package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.Instrument.Mode;
import javax.annotation.Nullable;

/** A value stays in its native units until it reaches the display. Null means no source, distinct from zero. */
record Reading(long value, String unit, String lines) {
    Reading(long value, String unit) { this(value, unit, ""); }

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
        if (observer && (mode == Mode.AUTO || mode == Mode.ITEMS)) {
            var gate = BeltGate.at(world, x, y, z);
            if (gate != null) return new Reading(gate.count(world, stack -> accepts(sensor, stack)), "passing");
        }
        if (observer && (mode == Mode.AUTO || mode == Mode.FLUID)) {
            String flow = MechanicalPumps.flowing(world, x, y, z);
            if (flow != null) {
                var item = flow.isEmpty() ? null : FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), flow);
                return new Reading(!ItemStack.isEmpty(item) && accepts(sensor, item) ? 1 : 0, "flowing");
            }
        }
        if (!observer && (mode == Mode.ITEMS || mode == Mode.FLUID || mode.ordinal() > Mode.TEXT.ordinal())) {
            return DisplaySources.report(world, x, y, z, face, sensor);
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
        return DisplaySources.liquids(world, x, y, z, face, sensor, false);
    }

    @Nullable
    private static Reading items(World world, int x, int y, int z, Direction face, Instrument sensor) {
        return DisplaySources.stock(world, x, y, z, face, sensor, Mode.ITEMS);
    }

    private static boolean matches(Instrument sensor, String id) {
        if (sensor.rule == null) return sensor.filter.isEmpty() || sensor.filter.equals(id);
        return Item.getAssetMap().getAsset(id) != null && sensor.rule.accepts(new ItemStack(id, 1));
    }

    static boolean accepts(Instrument sensor, ItemStack stack) {
        return sensor.rule == null ? sensor.filter.isEmpty() || sensor.filter.equals(stack.getItemId())
            : sensor.rule.accepts(stack);
    }
}
