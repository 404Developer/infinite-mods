package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hytaleinfinite.api.world.BlockPos;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.NamePattern;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

/** One extra departure check. Adjacent checks form an AND group, an alternative starts a new group. */
public record RailWait(Kind kind, Comparison comparison, int amount, String filter, boolean alternative,
                       @Nullable DepartureFilter sample) {
    public RailWait(Kind kind, Comparison comparison, int amount, String filter, boolean alternative) {
        this(kind, comparison, amount, filter, alternative, null);
    }

    public static RailWait sampled(Kind kind, Comparison comparison, int amount, ItemStack source, boolean alternative) {
        return new RailWait(kind, comparison, amount, "", alternative, DepartureFilter.sample(source, kind == Kind.FLUID));
    }

    // The card byte budget still applies across all stops, including item filters.
    public static final int LIMIT = 256;
    private static final Pattern FILTER = Pattern.compile("[\\p{L}\\p{N}_.*' /-]{0,48}");

    public enum Kind {
        ITEMS(100000000), STACKS(1000000), FLUID(100000000),
        RIDERS(4096), TIME(1439), IDLE(3600), WIRELESS(15),
        UNWATCHED(0), DELAY(RailSchedule.MAX_WAIT), PULSE(0), PLAYERS(4096);

        final int max;

        Kind(int max) { this.max = max; }

        String label(KineticText labels) { return labels.ui("timetable.kind." + name()); }

        boolean freight() { return this == ITEMS || this == STACKS || this == FLUID; }
        boolean filtered() { return freight() || this == WIRELESS || this == TIME; }
        boolean toggle() { return this == UNWATCHED || this == PULSE; }
        boolean duration() { return this == IDLE || this == DELAY; }
    }

    public enum Comparison {
        AT_LEAST("≥"), EXACT("="), AT_MOST("≤"), GREATER(">"), LESS("<");

        final String label;
        Comparison(String label) { this.label = label; }

        boolean accepts(long value, int amount) {
            return switch (this) {
                case AT_LEAST -> value >= amount;
                case EXACT -> value == amount;
                case AT_MOST -> value <= amount;
                case GREATER -> value > amount;
                case LESS -> value < amount;
            };
        }
    }

    public RailWait {
        if (kind == null || comparison == null || amount < 0 || amount > kind.max
                || filter == null || !FILTER.matcher(filter).matches()) throw new IllegalArgumentException("Invalid departure check");
        if (sample != null && (!kind.freight() || sample.fluid() != (kind == Kind.FLUID) || !filter.isEmpty()))
            throw new IllegalArgumentException("Wrong departure sample");
        filter = kind.filtered() ? filter.strip() : "";
        if (kind.toggle()) comparison = Comparison.EXACT;
        if (kind.duration()) comparison = Comparison.AT_LEAST;
        if (kind == Kind.TIME && !filter.isEmpty()) {
            if (comparison != Comparison.EXACT || !filter.matches("[0-9]{1,4}"))
                throw new IllegalArgumentException("Invalid clock interval");
            int minutes = Integer.parseInt(filter);
            if (minutes < 15 || minutes > 1440 || minutes % 15 != 0) throw new IllegalArgumentException("Invalid interval");
            filter = Integer.toString(minutes);
        }
        if (kind == Kind.WIRELESS && !filter.matches("[1-9]|1[0-6]")) throw new IllegalArgumentException("Invalid channel");
    }

    /** A clock window spans 40 of the 24,000 day ticks, independent of the simulation rate. */
    public boolean clockMatches(int secondOfDay) {
        if (kind != Kind.TIME || secondOfDay < 0 || secondOfDay >= 86400) return false;
        if (comparison != Comparison.EXACT) return comparison.accepts(secondOfDay / 60, amount);
        int interval = filter.isEmpty() ? 1440 : Integer.parseInt(filter);
        int elapsed = Math.floorMod(secondOfDay - amount * 60, interval * 60);
        return elapsed * 24_000L < 40L * 86_400;
    }

    String encode() {
        return kind.name() + "," + comparison.name() + "," + amount + "," + (alternative ? "1" : "0") + ","
            + (sample == null ? filter : "@" + sample.encoded());
    }

    static RailWait decode(String text) {
        String[] fields = text.split(",", 5);
        if (fields.length != 5 || !("1".equals(fields[3]) || "0".equals(fields[3]))) {
            throw new IllegalArgumentException("Invalid departure check");
        }
        var kind = Kind.valueOf(fields[0]);
        boolean card = fields[4].startsWith("@");
        return new RailWait(kind, Comparison.valueOf(fields[1]), Integer.parseInt(fields[2]),
            card ? "" : fields[4], fields[3].equals("1"),
            card ? DepartureFilter.decode(fields[4].substring(1), kind == Kind.FLUID) : null);
    }

    String label() { return label(KineticText.DEFAULT); }

    String label(KineticText labels) {
        if (kind == Kind.UNWATCHED) return labels.ui("timetable.unwatched");
        if (kind == Kind.PULSE) return kind.label(labels);
        if (kind == Kind.WIRELESS) return labels.ui("desk.channel") + " " + filter + " " + comparison.label + " " + amount;
        String number = switch (kind) {
            case TIME -> String.format(Locale.ROOT, "%02d:%02d", amount / 60, amount % 60);
            case IDLE, DELAY -> amount + " s";
            default -> Integer.toString(amount);
        };
        String match = sample == null ? filter : sample.label();
        if (kind == Kind.TIME && !filter.isEmpty()) match = labels.ui("timetable.every", filter);
        return kind.label(labels) + " " + comparison.label + " " + number + (match.isEmpty() ? "" : " · " + match);
    }

    private boolean matches(String value) {
        if (sample != null) return sample.matches(value);
        return filter.isEmpty() || NamePattern.matches(filter, value);
    }

    private boolean matches(ItemStack stack) {
        return sample == null ? matches(stack.getItemId()) : sample.matches(stack);
    }

    private record Liquid(String id, int amount) {}

    /** Do not retain live containers or a world. Recheck the exact loads, including metadata and liquid identity. */
    record Freight(List<ItemStack> stacks, List<Liquid> fluids) {
        static Freight aboard(Train train) {
            var stacks = new ArrayList<ItemStack>();
            var fluids = new ArrayList<Liquid>();
            for (var car : train.cars()) {
                var w = car.wagon();
                if (w.spacer) continue;
                if (!ItemStack.isEmpty(w.cargo)) stacks.add(w.cargo);
                stacks.addAll(w.mail);
                for (var hold : w.holds()) {
                    if (hold.tank()) {
                        if (hold.amount() > 0) fluids.add(new Liquid(hold.fluid(), hold.amount()));
                    } else stacks.addAll(hold.contents());
                }
            }
            return new Freight(stacks, fluids);
        }

        boolean matches(RailDetector filter) {
            for (var stack : stacks) if (filter.matches(stack)) return true;
            for (var liquid : fluids) if (filter.matches(liquid.id)) return true;
            return false;
        }

        long count(RailWait check) {
            long total = 0;
            if (check.kind == Kind.FLUID) {
                for (var liquid : fluids) if (check.matches(liquid.id)) total += liquid.amount;
            } else {
                for (var stack : stacks) if (check.matches(stack)) {
                    total += check.kind == Kind.ITEMS ? stack.getQuantity() : 1;
                }
            }
            return total;
        }
    }

    static boolean cargo(List<RailWait> rules) {
        for (var rule : rules) if (rule.kind.freight() || rule.kind == Kind.IDLE) return true;
        return false;
    }

    /** A railway ticket can keep the server section alive after all player views have unloaded it. */
    private static boolean watched(Train train) {
        var world = train.world();
        long pos = train.head().pos();
        int x = ChunkUtil.chunkCoordinate(BlockPos.x(pos));
        int y = ChunkUtil.chunkCoordinate(BlockPos.y(pos));
        int z = ChunkUtil.chunkCoordinate(BlockPos.z(pos));
        for (var viewer : world.getPlayerRefs()) {
            if (viewer.getChunkTracker().isLoaded(world.getChunkStore(), x, y, z)) return true;
            // Include a newly arrived visitor even while their first section is still streaming.
            var ref = viewer.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) continue;
            var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (pose == null) continue;
            var p = pose.getPosition();
            if (ChunkUtil.chunkCoordinate((int) Math.floor(p.x)) == x
                && ChunkUtil.chunkCoordinate((int) Math.floor(p.y)) == y
                && ChunkUtil.chunkCoordinate((int) Math.floor(p.z)) == z) return true;
        }
        return false;
    }

    /** Check a single platform snapshot. Inactivity starts over after sleeping or restoring a train. */
    static boolean ready(Train train, RailSchedule order, List<RailWait> rules, boolean serviced) {
        if (rules.isEmpty()) return serviced;
        var world = train.world();
        Freight freight = cargo(rules) ? Freight.aboard(train) : null;
        long tick = world.getTick();
        if (freight != null && (!freight.equals(order.freight) || tick - order.sampled > 10 || tick < order.sampled)) {
            order.freight = freight;
            order.quietSince = tick;
        }
        order.sampled = tick;
        boolean group = serviced;
        for (int i = 0; i < rules.size(); i++) {
            var rule = rules.get(i);
            if (rule.alternative && (i != 0 || order.next().hasTask())) {
                if (group) return true;
                group = true;
            }
            if (!group) continue;
            long actual = switch (rule.kind) {
                case UNWATCHED -> watched(train) ? 1 : 0;
                case RIDERS -> RailRiders.seated(train);
                case PLAYERS -> RailRiders.seatedPlayers(train);
                case WIRELESS -> Instruments.wireless(world, train.head().pos(), Integer.parseInt(rule.filter));
                case TIME -> {
                    var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime();
                    boolean match = rule.clockMatches(time.getHour() * 3600 + time.getMinute() * 60 + time.getSecond());
                    yield match ? rule.amount : -1;
                }
                case PULSE -> order.pulsed ? 0 : 1;
                case DELAY -> order.waited / Math.max(1, world.getTps());
                case IDLE -> (tick - order.quietSince) / Math.max(1, world.getTps());
                case ITEMS, STACKS, FLUID -> freight.count(rule);
            };
            group = rule.kind == Kind.TIME ? actual >= 0 : rule.comparison.accepts(actual, rule.amount);
        }
        return group;
    }
}
