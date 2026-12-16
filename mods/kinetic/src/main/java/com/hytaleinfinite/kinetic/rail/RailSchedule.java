package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** An ordered, bounded itinerary carried by the leading car. Only stopped time counts. */
public final class RailSchedule {
    public static final int LIMIT = 8;
    public static final int NAME_LIMIT = 18;
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} ._'-]{0,17}");

    public enum Action {
        VISIT("Visit"), LOAD("Load"), FILL("Load all"), UNLOAD("Unload"), SIGNAL("Pulse");

        final String label;
        Action(String label) { this.label = label; }
    }

    public record Visit(String station, Action action, int seconds) {
        public Visit {
            station = clean(station);
            if (station.isEmpty() || action == null || seconds < 0 || seconds > 60) {
                throw new IllegalArgumentException("Invalid timetable entry");
            }
        }

        String encode() { return action.name() + ":" + seconds + ":" + station; }
    }

    static final BuilderCodec<RailSchedule> CODEC = BuilderCodec.builder(RailSchedule.class, RailSchedule::new)
        .documentation("Named destinations, departure conditions and the progress of one train.")
        .append(new KeyedCodec<>("Calls", Codec.STRING_ARRAY), RailSchedule::read,
            s -> s.visits.stream().map(Visit::encode).toArray(String[]::new))
        .documentation("One condition, delay in seconds and destination per stop.").add()
        .append(new KeyedCodec<>("Repeat", Codec.BOOLEAN), (s, b) -> s.repeat = b, s -> s.repeat)
        .documentation("Start a new circuit after the final call.").add()
        .append(new KeyedCodec<>("Next", Codec.INTEGER), (s, i) -> s.index = Math.clamp(i, 0, LIMIT - 1), s -> s.index)
        .documentation("Next call in the timetable.").add()
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (s, n) -> s.remaining = Math.clamp(n, -1, 3600), s -> s.remaining)
        .documentation("Ticks until departure, or minus one while waiting for the condition.").add()
        .build();

    private List<Visit> visits = List.of();
    private boolean repeat;
    private int index;
    int remaining = -1;

    // A short-lived path hint. Never serialize a world, cells or references to another car.
    TrackPath.Plan plan;
    long retry;

    private RailSchedule() {}

    public RailSchedule(List<Visit> visits, boolean repeat) {
        if (visits.isEmpty() || visits.size() > LIMIT) throw new IllegalArgumentException("Timetable needs one to eight stops");
        this.visits = List.copyOf(visits);
        this.repeat = repeat;
    }

    public List<Visit> visits() { return visits; }
    public boolean repeat() { return repeat; }
    public int index() { return index; }
    public int remaining() { return remaining; }
    public Visit next() { return index >= visits.size() ? null : visits.get(index); }

    static String clean(String name) {
        if (name == null || name.length() > 64) return "";
        String value = name.strip().replaceAll(" +", " ");
        return NAME.matcher(value).matches() ? value : "";
    }

    private void read(String[] rows) {
        if (rows == null || rows.length == 0 || rows.length > LIMIT) return;
        var stops = new ArrayList<Visit>();
        for (String row : rows) {
            if (row == null || row.length() > 64) return;
            String[] fields = row.split(":", 3);
            if (fields.length != 3) return;
            try {
                stops.add(new Visit(fields[2], Action.valueOf(fields[0]), Integer.parseInt(fields[1])));
            } catch (IllegalArgumentException invalid) {
                return;
            }
        }
        visits = List.copyOf(stops);
    }

    RailSchedule copy() {
        var copy = new RailSchedule();
        copy.visits = visits;
        copy.repeat = repeat;
        copy.index = index;
        copy.remaining = remaining;
        return copy;
    }

    void restart() {
        remaining = -1;
        plan = null;
        retry = 0;
    }

    boolean advance() {
        restart();
        if (++index < visits.size()) return true;
        index = 0;
        return repeat;
    }
}
