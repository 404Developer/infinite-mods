package com.hytaleinfinite.kinetic.journal;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.journal.Milestones.Goal;
import com.hytaleinfinite.kinetic.journal.Milestones.Need;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** High-water marks for the current character. No coordinates, inventory contents or world references. */
public final class WorkshopJournal implements Component<EntityStore> {
    static ComponentType<EntityStore, WorkshopJournal> type;
    private final Map<String, Integer> records = new TreeMap<>();
    private boolean quiet;
    private int revision;

    private static final class Entry {
        static final BuilderCodec<Entry> CODEC = BuilderCodec.builder(Entry.class, Entry::new)
            .append(new KeyedCodec<>("Key", Codec.STRING), (e, v) -> e.key = v, e -> e.key).add()
            .append(new KeyedCodec<>("Peak", Codec.INTEGER), (e, v) -> e.peak = v, e -> e.peak).add()
            .build();
        private String key;
        private int peak;
        Entry() {}
        Entry(String key, int peak) { this.key = key; this.peak = peak; }
    }

    public static final BuilderCodec<WorkshopJournal> CODEC = BuilderCodec.builder(WorkshopJournal.class, WorkshopJournal::new)
        .append(new KeyedCodec<>("Progress", new ArrayCodec<>(Entry.CODEC, n -> {
            if (n > 1024) throw new IllegalArgumentException("Too many milestone records");
            return new Entry[n];
        })), WorkshopJournal::read, WorkshopJournal::write)
        .documentation("Best observed quantities, verified placements and workshop actions.").add()
        .append(new KeyedCodec<>("Quiet", Codec.BOOLEAN), (j, v) -> j.quiet = v, j -> j.quiet)
        .documentation("Hide this player's milestone notifications.").add()
        .build();

    private Entry[] write() {
        return records.entrySet().stream().map(e -> new Entry(e.getKey(), e.getValue())).toArray(Entry[]::new);
    }

    private void read(Entry[] saved) {
        for (var e : saved) if (e != null && e.key != null && e.peak > 0) raise(e.key, e.peak);
    }

    private boolean raise(String key, int value) {
        int peak = Math.min(value, Milestones.limit(key));
        if (peak <= records.getOrDefault(key, 0)) return false;
        records.put(key, peak);
        revision++;
        return true;
    }

    /** Repetition and moving an item between slots cannot add to its best simultaneous count. */
    List<Goal> record(Map<String, Integer> observations) {
        if (observations.entrySet().stream().noneMatch(e -> e.getValue() > records.getOrDefault(e.getKey(), 0)
                && Milestones.limit(e.getKey()) > records.getOrDefault(e.getKey(), 0))) return List.of();
        var open = Milestones.ALL.stream().filter(g -> !earned(g)).toList();
        observations.forEach(this::raise);
        return open.stream().filter(this::earned).toList();
    }

    public int count(Need need) { return Math.min(need.amount(), records.getOrDefault(need.key(), 0)); }
    public boolean met(Need need) { return count(need) >= need.amount(); }
    public boolean earned(Goal goal) { return goal.needs().stream().allMatch(this::met); }
    public int total() { return (int) Milestones.ALL.stream().filter(this::earned).count(); }
    public boolean quiet() { return quiet; }
    public void quiet(boolean value) { if (quiet != value) { quiet = value; revision++; } }
    public int revision() { return revision; }

    @Override public WorkshopJournal clone() {
        var copy = new WorkshopJournal();
        copy.records.putAll(records);
        copy.quiet = quiet;
        copy.revision = revision;
        return copy;
    }
}
