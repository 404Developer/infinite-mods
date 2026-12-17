package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Per-world display sources. Deaths are anonymous and count once per player death event. */
public final class WorkshopScores implements Resource<ChunkStore> {
    private static final int LIMIT = 4096;
    private static ResourceType<ChunkStore, WorkshopScores> type;

    private static final class Row {
        private static final BuilderCodec<Row> CODEC = BuilderCodec.builder(Row.class, Row::new)
            .append(new KeyedCodec<>("Board", Codec.STRING), (r, v) -> r.board = v, r -> r.board)
            .documentation("Board selected by the sign.").add()
            .append(new KeyedCodec<>("Name", Codec.STRING), (r, v) -> r.name = v, r -> r.name)
            .documentation("Score label.").add()
            .append(new KeyedCodec<>("Points", Codec.INTEGER), (r, v) -> r.points = v, r -> r.points)
            .documentation("Current points.").add().build();
        String board = "", name = "";
        int points;

        Row() {}
        Row(String board, String name, int points) {
            this.board = board;
            this.name = name;
            this.points = points;
        }
    }

    public static final BuilderCodec<WorkshopScores> CODEC = BuilderCodec.builder(WorkshopScores.class, WorkshopScores::new)
        .append(new KeyedCodec<>("Deaths", Codec.LONG), (s, v) -> s.deaths = Math.max(0, v), s -> s.deaths)
        .documentation("Number of player deaths observed in this world.").add()
        .append(new KeyedCodec<>("Rows", new ArrayCodec<>(Row.CODEC, n -> {
            if (n > LIMIT) throw new IllegalArgumentException("Too many score rows");
            return new Row[n];
        })), (s, rows) -> {
            for (var row : rows) s.set(row.board, row.name, row.points);
        }, s -> s.rows.values().toArray(Row[]::new))
        .documentation("Entries across all scoreboards.").add().build();

    private final Map<String, Row> rows = new HashMap<>();
    private final Map<String, Reading> rankings = new HashMap<>();
    private long deaths;

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(WorkshopScores.class, "KineticScores", CODEC);
        plugin.getEntityStoreRegistry().registerSystem(new Deaths());
        plugin.getCommandRegistry().registerCommand(new ScoreCommand());
    }

    public static WorkshopScores of(World world) { return world.getChunkStore().getStore().getResource(type); }

    private static final class Deaths extends DeathSystems.OnDeathSystem {
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                                                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            var scores = of(store.getExternalData().getWorld());
            if (scores.deaths < Long.MAX_VALUE) scores.deaths++;
        }
    }

    @Override public WorkshopScores clone() {
        var copy = new WorkshopScores();
        copy.deaths = deaths;
        copy.rows.putAll(rows); // Published rows are never edited in place.
        return copy;
    }

    private static String label(String value) { return value.strip().toUpperCase(Locale.ROOT); }
    private static String key(String board, String name) { return label(board) + "/" + label(name); }

    public long deaths() { return deaths; }
    public boolean set(String board, String name, int score) {
        var id = key(board, name);
        if (!id.matches("[A-Z0-9_-]{1,15}/[A-Z0-9_-]{1,15}") || rows.size() >= LIMIT && !rows.containsKey(id)) return false;
        rows.put(id, new Row(label(board), label(name), score));
        rankings.remove(label(board));
        return true;
    }

    public boolean remove(String board, String name) {
        rankings.remove(label(board));
        return rows.remove(key(board, name)) != null;
    }

    public int points(String board, String name) {
        var row = rows.get(key(board, name));
        return row == null ? 0 : row.points;
    }

    @Nullable Reading report(World world, int x, int y, int z) {
        String board = "MAIN";
        if (Instruments.SIGN.equals(Instruments.block(world, x, y, z))) {
            var sign = Instrument.at(world, x, y, z);
            if (sign == null) return null;
            var lines = sign.sign.lines();
            if (!lines.getFirst().isBlank()) board = label(lines.getFirst());
            if (!lines.get(1).isBlank()) {
                var row = rows.get(key(board, lines.get(1)));
                return row == null ? null : new Reading(row.points, "points", row.name + " " + row.points);
            }
        }
        return rankings.computeIfAbsent(board, this::leaders);
    }

    private Reading leaders(String board) {
        var sorted = rows.values().stream().filter(r -> r.board.equals(board))
            .sorted(Comparator.comparingInt((Row r) -> r.points).reversed().thenComparing(r -> r.name))
            .limit(DisplayText.LINES).toList();
        if (sorted.isEmpty()) return null;
        return new Reading(sorted.getFirst().points, "points",
            sorted.stream().map(r -> r.name + " " + r.points).collect(Collectors.joining("|")));
    }
}
