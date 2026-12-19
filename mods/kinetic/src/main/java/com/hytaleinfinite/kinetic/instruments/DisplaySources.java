package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.instruments.Instrument.Mode;
import com.hytaleinfinite.kinetic.logistics.WorkshopContents;
import com.hytaleinfinite.kinetic.rail.RailReports;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.workshop.PostedClipboard;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

/** Longer reports carry both a number for meters and a caption for letter displays. */
final class DisplaySources {
    private DisplaySources() {}

    @Nullable
    static Reading report(World world, int x, int y, int z, Direction face, Instrument link) {
        Mode mode = link.mode;
        if (mode == Mode.GAUGE_ROW && !link.gauges.isEmpty()) {
            long pos = BlockPos.offset(BlockPos.pack(x, y, z), face);
            return rows(link.gauges.size(), i -> link.gauges.get(i).read(world, pos));
        }
        Instrument filter = link;
        if (Instruments.OBSERVER.equals(Instruments.block(world, x, y, z))) {
            filter = Instrument.at(world, x, y, z);
            if (filter == null) return null;
            face = Instruments.front(world, x, y, z);
            x -= face.dx;
            y -= face.dy;
            z -= face.dz;
        }
        if (mode.rate()) {
            var gate = BeltGate.at(world, x, y, z);
            if (gate == null) return null;
            var selection = filter;
            long moved = gate.count(world, stack -> Reading.accepts(selection, stack));
            if (link.rate == null) link.rate = new ItemRate();
            link.rate.sample(world.getTick(), world.getTps(), moved);
            link.throughput += Math.min(moved, Long.MAX_VALUE - link.throughput);
            return switch (mode) {
                case PER_SECOND -> new Reading(link.rate.average(1), "items/s");
                case PER_MINUTE -> new Reading(link.rate.average(60), "items/min");
                case PER_HOUR -> new Reading(link.rate.average(3600), "items/h");
                default -> new Reading(link.throughput, "items passed");
            };
        }
        return switch (mode) {
            case ITEMS, ITEM_LIST, NAMES, ADDRESS -> stock(world, x, y, z, face, filter, mode);
            case FLUID, FLUID_LIST -> liquids(world, x, y, z, face, filter, mode == Mode.FLUID_LIST);
            case LOAD, CAPACITY, FREE, STRESS_BAR -> network(world, x, y, z, mode);
            case ARRIVALS, TRAIN_STATUS, PASSING -> {
                long pos = BlockPos.pack(x, y, z);
                var report = switch (mode) {
                    case ARRIVALS -> RailReports.arrivals(world, pos, link.caption, link.litCaption);
                    case PASSING -> RailReports.passing(world, pos);
                    default -> RailReports.status(world, pos);
                };
                yield report == null ? null : new Reading(report.number(), "trains", report.lines());
            }
            case FLOOR, FLOOR_CODE -> {
                var lift = Elevators.serving(world, BlockPos.pack(x, y, z));
                if (lift == null) yield null;
                int floor = lift.floor();
                if (mode == Mode.FLOOR_CODE) {
                    int shown = floor == 0 ? lift.destination() : floor;
                    yield new Reading(floor, "floor", shown == 0 ? "-" : lift.floorCode(shown));
                }
                String name = floor != 0 ? lift.floorName(floor)
                    : lift.destination() != 0 ? "> " + lift.floorName(lift.destination()) : "BETWEEN FLOORS";
                yield new Reading(floor, "floor", name);
            }
            case SEATED -> {
                var names = RailRiders.seatedNames(world, BlockPos.pack(x, y, z));
                if (names == null) yield null;
                yield new Reading(names.size(), "seated", names.isEmpty() ? "EMPTY" : String.join("|", names));
            }
            case TUBES -> {
                if (!Instruments.TUBE.equals(Instruments.block(world, x, y, z))) yield null;
                Instrument tube = Instrument.at(world, x, y, z);
                if (tube == null || tube.reading == null || tube.channel == link.channel) yield null;
                // Only relay an original source. A pair of repeaters cannot keep a stale message alive.
                if (tube.source != null) {
                    Instrument source = Instrument.at(world, BlockPos.x(tube.source), BlockPos.y(tube.source), BlockPos.z(tube.source));
                    if (source == null || source.mode == Mode.TUBES) yield null;
                }
                String text = tube.text.isEmpty() ? (tube.reading.unit().equals("time") ? tube.reading.label()
                    : Long.toString(tube.value())) : tube.text;
                yield new Reading(tube.value(), "tube", text);
            }
            case DEATHS -> WorkshopScores.of(world).deathReport();
            case SCORES -> WorkshopScores.of(world).report(world, x, y, z);
            case ARCANE, RUNE_LEVEL -> arcane(world, x, y, z, mode);
            case NOTES -> {
                if (Instruments.SIGN.equals(Instruments.block(world, x, y, z))) {
                    var sign = Instrument.at(world, x, y, z);
                    if (sign == null) yield null;
                    yield new Reading(sign.sign.lines().stream().filter(row -> !row.isBlank()).count(), "lines",
                        String.join("|", sign.sign.lines()).replaceFirst("[|]+$", ""));
                }
                var book = PostedClipboard.at(world, x, y, z);
                yield book == null || book.item() == null ? null : new Reading(book.page() + 1, "page", book.display());
            }
            case BOILER -> boiler(world, x, y, z);
            case GAUGE, GAUGE_ROW -> gauge(world, x, y, z, mode == Mode.GAUGE_ROW);
            case STOPWATCH -> {
                if (!Instruments.isClock(Instruments.block(world, x, y, z))) yield null;
                long seconds = link.elapsed / Math.max(1, world.getTps());
                yield new Reading(seconds, "seconds", Reading.two(seconds / 3600) + ":" +
                    Reading.two((seconds / 60) % 60) + ":" + Reading.two(seconds % 60));
            }
            default -> null;
        };
    }

    @Nullable
    private static Reading arcane(World world, int x, int y, int z, Mode mode) {
        int level = ArcanePower.read(world, x, y, z);
        return level < 0 ? null : mode == Mode.RUNE_LEVEL ? new Reading(ArcanePower.level(level), "rune level")
            : new Reading(level, "arcane power");
    }

    private static String name(ItemStack stack) {
        return DisplayText.clean(Format.name(stack.getItem(), "en-US")).replace('|', ' ');
    }

    private static String top(Map<String, Long> counts, String unit) {
        if (counts.isEmpty()) return "EMPTY";
        return counts.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()
                .thenComparing(Map.Entry.comparingByKey()))
            .limit(DisplayText.LINES).map(entry -> entry.getValue() + unit + " " + entry.getKey())
            .collect(Collectors.joining("|"));
    }

    @Nullable
    static Reading stock(World world, int x, int y, int z, Direction face, Instrument filter, Mode mode) {
        long[] count = {0};
        var names = new LinkedHashMap<String, Long>();
        boolean found = false;
        for (int i = 0; i < (mode == Mode.NAMES ? 32 : 1); i++) {
            if (!WorkshopContents.visit(world, x - i * face.dx, y - i * face.dy, z - i * face.dz, face, stack -> {
                if (ItemStack.isEmpty(stack) || !Reading.accepts(filter, stack)) return;
                if (mode == Mode.ADDRESS) {
                    if (!Parcel.box(stack)) return;
                    String destination = Parcel.destination(stack);
                    names.put(destination.isEmpty() ? "UNADDRESSED" : destination, 1L);
                } else if (mode == Mode.ITEM_LIST || mode == Mode.NAMES) {
                    names.merge(name(stack), (long) stack.getQuantity(), Long::sum);
                }
                count[0] += stack.getQuantity();
            })) break;
            found = true;
        }
        if (!found) return null;
        String lines = switch (mode) {
            case ITEM_LIST -> top(names, "");
            case NAMES, ADDRESS -> names.isEmpty() ? "EMPTY" : names.keySet().stream()
                .limit(DisplayText.LINES).collect(Collectors.joining("|"));
            default -> "";
        };
        return new Reading(count[0], mode == Mode.ADDRESS ? "parcels" : "items", lines);
    }

    @Nullable
    static Reading liquids(World world, int x, int y, int z, Direction face, Instrument filter, boolean list) {
        long amount = 0, capacity = 0;
        var fluids = new LinkedHashMap<String, Long>();
        for (var port : FluidLookup.findAll(world, x, y, z, face)) {
            capacity += port.capacity();
            if (port.amount() <= 0) continue;
            String id = port.fluid();
            if (!filter.filter.isEmpty() || filter.rule != null) {
                var sample = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), id);
                if (sample == null || !Reading.accepts(filter, sample)) continue;
            }
            amount += port.amount();
            fluids.merge(FluidContainers.name(id), (long) port.amount(), Long::sum);
        }
        if (capacity == 0) return null;
        String unit = fluids.size() == 1 ? "mB " + fluids.keySet().iterator().next() : "mB";
        return new Reading(amount, unit, list ? top(fluids, "MB") : "");
    }

    private static String bar(double amount, double max) {
        int lit = amount <= 0 || max <= 0 ? 0 : amount >= max ? 8 : Math.clamp(Math.round(8 * amount / max), 1, 7);
        return "=".repeat(lit) + ".".repeat(8 - lit);
    }

    @Nullable
    private static Reading network(World world, int x, int y, int z, Mode mode) {
        var node = KineticNetworks.of(world).node(x, y, z);
        if (node == null) return null;
        var drive = node.network();
        double capacity = drive.capacity(), used = drive.stress();
        int percent = capacity <= 0 ? (used == 0 ? 0 : 100) : (int) Math.round(used * 100 / capacity);
        return switch (mode) {
            case CAPACITY -> new Reading(Math.round(capacity), "SU capacity");
            case FREE -> new Reading(Math.max(0, Math.round(capacity - used)), "SU free");
            case STRESS_BAR -> new Reading(percent, "% load", bar(used, capacity) + " " + percent + "%");
            default -> new Reading(percent, "% load");
        };
    }

    @Nullable
    private static Reading gauge(World world, int x, int y, int z, boolean compact) {
        var gauge = StockMarket.at(world, x, y, z);
        if (gauge == null || gauge.kind() != StockMarket.GAUGE) return null;
        if (compact || gauge.panelCount() > 1) return rows(gauge.panelCount(), gauge::panel);
        var sample = gauge.sample();
        String item = ItemStack.isEmpty(sample) ? "NO ITEM" : name(sample);
        if (gauge.incomplete()) return new Reading(0, "items", item + "|?/" + gauge.target() + "|Network unloaded");
        return new Reading(gauge.current(), "items", item
            + "|" + gauge.current() + "/" + gauge.target() + "|" + gauge.status());
    }

    /** The meter retains the first gauge's value. Never add unrelated products or shift sleeping rows. */
    private static Reading rows(int size, java.util.function.IntFunction<StockMarket> source) {
        long first = 0;
        var lines = new java.util.StringJoiner("|");
        for (int i = 0; i < size; i++) {
            var gauge = source.apply(i);
            if (gauge == null) {
                lines.add("? UNAVAILABLE");
                continue;
            }
            var sample = gauge.sample();
            if (gauge.incomplete()) lines.add("? " + (sample == null ? "NO ITEM" : name(sample)));
            else {
                if (i == 0) first = gauge.current();
                String status = gauge.current() >= gauge.target() ? "OK" : gauge.pending() > 0 ? "DUE" : "LOW";
                lines.add(sample == null ? "NO ITEM" : gauge.current() + " " + status + " " + name(sample));
            }
        }
        return new Reading(first, "items", lines.toString());
    }

    @Nullable
    private static Reading boiler(World world, int x, int y, int z) {
        var tank = KineticTank.at(world, x, y, z);
        var panel = tank == null ? null : tank.boiler();
        if (panel == null) return null;
        var water = FluidLookup.find(world, x, y, z, null);
        if (water == null) return null;
        String state = panel.wrongFluid() ? "WRONG LIQUID" : panel.level() == 0 ? "IDLE"
            : panel.passive() ? "PASSIVE" : "LEVEL " + panel.level();
        return new Reading(panel.level(), "boiler level", state + "|SIZE " + bar(panel.sizeLimit(), 18)
            + "|WATER " + bar(panel.wrongFluid() ? 0 : water.amount(), water.capacity())
            + "|HEAT " + bar(panel.heat(), 18));
    }
}
