package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Adjacent door bases share a curtain along local X. Each panel keeps its own rotation and input. */
public final class IndustrialDoors {
    public static final String DOOR = "Circuitry_Industrial_Door";
    private static final Map<World, Rows> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private IndustrialDoors() {}

    public static void setup(JavaPlugin plugin, Query<ChunkStore> fixtures) {
        plugin.getChunkStoreRegistry().registerSystem(new Changes(fixtures));
        SignalInputs.register(DOOR, (world, x, y, z, before, after) -> rows(world).edits.add(BlockPos.pack(x, y, z)));
        Inspector.register((world, x, y, z, lines) -> {
            long pos = BlockPos.pack(x, y, z);
            Row row = Row.find(pos, p -> east(world, p), p -> powered(world, p));
            if (row == null) {
                return;
            }
            int width = row.width();
            lines.add("Door · " + width + (width == 1 ? " panel" : " panels") + (row.open ? " · Open" : " · Closed"));
            if (!SignalInputs.hasDriver()) {
                lines.add("No signal provider installed");
            } else if (row.open && !powered(world, pos)) {
                lines.add("Held open by another panel");
            } else if (!row.open) {
                lines.add("Power any base to open");
            }
        });
    }

    public static void start() {
        WorldTicks.register(world -> {
            Rows rows = WORLDS.get(world);
            if (rows != null) {
                rows.tick(p -> east(world, p), p -> powered(world, p), row -> apply(world, row));
            }
        });
    }

    private static Rows rows(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new Rows());
    }

    /** Resolve only upright bases on the loaded main grid. A header is never another input. */
    @Nullable
    private static Direction east(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var section = Blocks.section(world, x, y, z);
        if (section == null || section.getFiller(x, y, z) != FillerBlockUtil.NO_FILLER) {
            return null;
        }
        var block = Blocks.withoutState(BlockType.getAssetMap().getAsset(section.get(x, y, z)));
        if (block == null || !DOOR.equals(block.getId())) {
            return null;
        }
        var rotation = section.getRotation(x, y, z);
        return Blocks.rotate(rotation, 0, 1, 0).y == 1 ? Direction.of(Blocks.rotate(rotation, 1, 0, 0)) : null;
    }

    private static boolean powered(World world, long pos) {
        return SignalInputs.level(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) > 0;
    }

    /** Read the settled inputs of the entire row before sending any state changes. */
    record Row(long first, Direction firstEast, long last, Direction lastEast, Direction step, boolean open) {
        @Nullable
        static Row find(long base, LongFunction<Direction> east, LongPredicate powered) {
            Direction start = east.apply(base);
            if (start == null) {
                return null;
            }
            Direction step = start.sign() > 0 ? start : start.opposite();
            long first = base, last = base;
            Direction firstEast = start, lastEast = start;
            boolean open = powered.test(base);
            for (long p = BlockPos.offset(base, step.opposite()); ; p = BlockPos.offset(p, step.opposite())) {
                Direction side = east.apply(p);
                if (side == null || side.axis() != step.axis()) {
                    break;
                }
                first = p;
                firstEast = side;
                open |= powered.test(p);
            }
            for (long p = BlockPos.offset(base, step); ; p = BlockPos.offset(p, step)) {
                Direction side = east.apply(p);
                if (side == null || side.axis() != step.axis()) {
                    break;
                }
                last = p;
                lastEast = side;
                open |= powered.test(p);
            }
            return new Row(first, firstEast, last, lastEast, step, open);
        }

        int width() {
            return 1 + BlockPos.x(last) - BlockPos.x(first) + BlockPos.z(last) - BlockPos.z(first);
        }

        String state(long pos, String current) {
            if (first == last) {
                if (open) {
                    return "Open";
                }
                return Blocks.DEFAULT_STATE.equals(current) ? Blocks.DEFAULT_STATE : "Closed";
            }
            String edge = "Middle";
            if (pos == first) {
                edge = firstEast == step ? "West" : "East";
            } else if (pos == last) {
                edge = lastEast == step ? "East" : "West";
            }
            return edge + (open ? "Open" : "Closed");
        }
    }

    /** World thread only. Keep positions for rotation checks, and always resolve a row from live blocks. */
    static final class Rows {
        final LongLinkedOpenHashSet edits = new LongLinkedOpenHashSet();
        final LongLinkedOpenHashSet arrivals = new LongLinkedOpenHashSet();
        private final Long2ObjectLinkedOpenHashMap<Direction> tracked = new Long2ObjectLinkedOpenHashMap<>();

        void tick(LongFunction<Direction> east, LongPredicate powered, Consumer<Row> apply) {
            // Some tools rotate a block in place without replacing its block entity.
            int checks = Math.min(32, (tracked.size() + 7) / 8);
            for (int i = 0; i < checks; i++) {
                long pos = tracked.firstLongKey();
                if (tracked.getAndMoveToLast(pos) != east.apply(pos)) {
                    edits.add(pos);
                }
            }
            if (!edits.isEmpty()) {
                settle(east, powered, apply);
            }
            // The first wiring sample may fall on the next world tick. Avoid briefly closing a
            // saved open door before that sample, with a fallback for same-position reloads.
            if (!arrivals.isEmpty()) {
                edits.addAll(arrivals);
                arrivals.clear();
            }
        }

        private void settle(LongFunction<Direction> east, LongPredicate powered, Consumer<Row> apply) {
            LongLinkedOpenHashSet dirty = new LongLinkedOpenHashSet();
            // A row can encounter a newly loaded or turned neighbour before its own event.
            // Remember every observed direction so the next removal splits the right row.
            LongFunction<Direction> observe = pos -> {
                Direction now = east.apply(pos);
                Direction old = now == null ? tracked.remove(pos) : tracked.put(pos, now);
                if (old != null && old != now) {
                    dirty.add(BlockPos.offset(pos, old));
                    dirty.add(BlockPos.offset(pos, old.opposite()));
                    if (now != null) {
                        dirty.add(pos);
                    }
                }
                return now;
            };
            while (!edits.isEmpty()) {
                long pos = edits.removeFirstLong();
                arrivals.remove(pos);
                if (observe.apply(pos) != null) {
                    dirty.add(pos);
                }
            }
            // Coalesce simultaneous input changes and whole chunks arriving in one tick.
            while (!dirty.isEmpty()) {
                Row row = Row.find(dirty.removeFirstLong(), observe, powered);
                if (row == null) {
                    continue;
                }
                for (long p = row.first; ; p = BlockPos.offset(p, row.step)) {
                    dirty.remove(p);
                    if (p == row.last) {
                        break;
                    }
                }
                apply.accept(row);
            }
        }
    }

    private static void apply(World world, Row row) {
        boolean moved = false;
        for (long pos = row.first; ; pos = BlockPos.offset(pos, row.step)) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            String current = Blocks.state(world, x, y, z);
            String next = row.state(pos, current);
            if (!current.equals(next) && Blocks.setState(world, x, y, z, next)) {
                moved |= current.endsWith("Open") != row.open;
            }
            if (pos == row.last) {
                break;
            }
        }
        // Solo states have their original interaction sound. Joined panels share one motor.
        if (moved && row.first != row.last) {
            int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_Door", -1);
            if (sound >= 0) {
                SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX,
                    (BlockPos.x(row.first) + BlockPos.x(row.last) + 1) * .5, BlockPos.y(row.first) + 1,
                    (BlockPos.z(row.first) + BlockPos.z(row.last) + 1) * .5, world.getEntityStore().getStore());
            }
        }
    }

    /** Both legacy doors and new placements carry the existing light marker. Defer reads until after ECS edits. */
    private static final class Changes extends RefSystem<ChunkStore> {
        private final Query<ChunkStore> query;

        Changes(Query<ChunkStore> fixtures) {
            this.query = fixtures;
        }

        @Override
        @Nonnull
        public Query<ChunkStore> getQuery() { return query; }

        private void queue(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> buffer, boolean loaded) {
            var pos = BlockEntities.position(ref, buffer);
            if (pos != null) {
                Rows rows = rows(buffer.getExternalData().getWorld());
                var queue = loaded && SignalInputs.hasDriver() ? rows.arrivals : rows.edits;
                queue.add(BlockPos.pack(pos.x, pos.y, pos.z));
            }
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                  @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            queue(ref, buffer, reason == AddReason.LOAD);
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                   @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            queue(ref, buffer, false);
        }
    }
}
