package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Up to six two-block panels per row. Matching rows stack in pairs and share one shutter. */
public final class IndustrialDoors {
    public static final String DOOR = "Circuitry_Industrial_Door";
    private static final int MAX_WIDTH = 6;
    private static final WorldCache<Rows> WORLDS = new WorldCache<>();
    private static final String[] MODES = {"High opens", "Low opens", "Pulse toggles", "Timed · four seconds"};
    private static ComponentType<ChunkStore, Access> accessType;

    private IndustrialDoors() {}

    public static void setup(JavaPlugin plugin, Query<ChunkStore> fixtures) {
        accessType = plugin.getChunkStoreRegistry().registerComponent(Access.class, "CircuitryDoorAccess", Access.CODEC);
        plugin.getChunkStoreRegistry().registerSystem(new Changes(fixtures));
        SignalInputs.register(DOOR, new SignalInputs.Tall(
            (world, x, y, z, before, after) -> rows(world).signal(BlockPos.pack(x, y, z))));
        Inspector.register((world, x, y, z, lines) -> {
            long pos = BlockPos.pack(x, y, z);
            Rows rows = WORLDS.get(world);
            Group group = rows == null ? null : rows.groups.get(pos);
            if (group == null) {
                return;
            }
            boolean open = Blocks.state(world, x, y, z).endsWith("Open");
            lines.add("Door · " + group.lower.width + " wide × " + (group.upper == null ? 2 : 4) + " high"
                + (open ? " · Open" : " · Closed"));
            var access = settings(world, group);
            if (access == null) {
                lines.add("Different owners · release each original lock separately");
                return;
            }
            lines.add(access.owner == null ? MODES[access.mode] : "Owner only · signals isolated");
            if (access.remaining > 0) lines.add("Closing in " + (int) Math.ceil(access.remaining) + " s");
            if (rows.obstructed.contains(group.at(0))) lines.add("Waiting for a clear doorway");
            if (access.owner == null && !SignalInputs.hasDriver()) lines.add("No signal provider installed");
            if (access.owner == null && access.mode == 0 && !open) lines.add("Power either half of any panel to open");
            lines.add("F operates · Wrench changes program · crouch + Wrench secures or releases");
        });
    }

    public static void start() {
        WorldTicks.register(world -> {
            Rows rows = WORLDS.get(world);
            if (rows != null) {
                rows.tick(p -> east(world, p), p -> powered(world, p), (group, open) -> apply(world, group, open));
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

    /** Cumulative number of motor cues emitted in this world, including single doors. */
    public static long motorSounds(World world) {
        Rows rows = WORLDS.get(world);
        return rows == null ? 0 : rows.motors;
    }

    private static long above(long pos) { return BlockPos.offset(pos, 0, 2, 0); }
    private static long below(long pos) { return BlockPos.offset(pos, 0, -2, 0); }

    /** The step points toward increasing world coordinates. Each end has its own local X. */
    record Row(long first, Direction step, int width, Direction firstEast, Direction lastEast) {
        long at(int column) {
            return BlockPos.offset(first, step.dx * column, 0, step.dz * column);
        }

        boolean matches(@Nullable Row other) {
            return other != null && other.width == width && other.step == step;
        }

        String role(int column) {
            if (width == 1) {
                return "Solo";
            }
            if (column == 0) {
                return firstEast == step ? "West" : "East";
            }
            if (column == width - 1) {
                return lastEast == step ? "East" : "West";
            }
            return "Middle";
        }
    }

    record Group(Row lower, @Nullable Row upper) {
        int size() { return upper == null ? lower.width : lower.width * 2; }

        long at(int index) {
            return index < lower.width ? lower.at(index) : upper.at(index - lower.width);
        }

        boolean powered(LongPredicate input) {
            return any(input);
        }

        boolean any(LongPredicate input) {
            for (int i = 0; i < size(); i++) {
                if (input.test(at(i))) {
                    return true;
                }
            }
            return false;
        }

        String state(int index, boolean open, String current) {
            String action = open ? "Open" : "Closed";
            if (upper != null) {
                return (index < lower.width ? "Lower" + lower.role(index) : "Upper" + upper.role(index - lower.width))
                    + action;
            }
            if (lower.width == 1) {
                return !open && Blocks.DEFAULT_STATE.equals(current) ? Blocks.DEFAULT_STATE : action;
            }
            return lower.role(index) + action;
        }
    }

    /** World thread only. Cache the geometry between edits so a signal visits at most twelve bases. */
    static final class Rows {
        final LongLinkedOpenHashSet edits = new LongLinkedOpenHashSet();
        final LongLinkedOpenHashSet arrivals = new LongLinkedOpenHashSet();
        private final Long2ObjectLinkedOpenHashMap<Direction> tracked = new Long2ObjectLinkedOpenHashMap<>();
        private final Long2ObjectOpenHashMap<Group> groups = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet obstructed = new LongOpenHashSet();
        private long motors;

        void signal(long pos) {
            // All receiver inputs have settled together. Include unpowered arrivals in the first
            // shape so a powered stack never briefly opens as several short shutters.
            if (arrivals.contains(pos)) {
                edits.addAll(arrivals);
                arrivals.clear();
            }
            edits.add(pos);
        }

        void tick(LongFunction<Direction> east, LongPredicate powered, BiConsumer<Group, Boolean> apply) {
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

        private void settle(LongFunction<Direction> east, LongPredicate powered, BiConsumer<Group, Boolean> apply) {
            // Read the old group too. A removal can coincide with a signal or precede a chunk event.
            LongOpenHashSet dirty = new LongOpenHashSet();
            while (!edits.isEmpty()) {
                long pos = edits.removeFirstLong();
                arrivals.remove(pos);
                dirty.add(pos);
                Group group = groups.get(pos);
                if (group != null) {
                    for (int i = 0; i < group.size(); i++) {
                        dirty.add(group.at(i));
                    }
                }
            }
            LongLinkedOpenHashSet rebuild = new LongLinkedOpenHashSet();
            for (long pos : dirty) {
                refresh(pos, east.apply(pos), rebuild);
            }
            if (!rebuild.isEmpty()) {
                regroup(rebuild, dirty, east);
            }
            // Simultaneous edges on several bases still produce one update and one motor cue.
            var affected = new LinkedHashSet<Group>();
            for (long pos : dirty) {
                Group group = groups.get(pos);
                if (group != null) {
                    affected.add(group);
                }
            }
            for (Group group : affected) {
                apply.accept(group, group.powered(powered));
            }
        }

        private void refresh(long pos, @Nullable Direction now, LongLinkedOpenHashSet pending) {
            Direction old = now == null ? tracked.remove(pos) : tracked.put(pos, now);
            if (old == now) {
                return;
            }
            groups.remove(pos);
            obstructed.remove(pos);
            if (old != null) {
                // A gap can shift every six-wide boundary and change the partners above and below.
                neighbours(pos, old, pending);
            }
            if (now != null) {
                pending.add(pos);
            }
        }

        private void neighbours(long pos, Direction side, LongLinkedOpenHashSet pending) {
            long left = BlockPos.offset(pos, side.opposite()), right = BlockPos.offset(pos, side);
            if (aligned(left, side)) pending.add(left);
            if (aligned(right, side)) pending.add(right);
            if (aligned(below(pos), side)) pending.add(below(pos));
            if (aligned(above(pos), side)) pending.add(above(pos));
        }

        private boolean aligned(long pos, Direction step) {
            Direction side = tracked.get(pos);
            return side != null && side.axis() == step.axis();
        }

        /** Visit only connected runs affected by a geometry change. Split left to right, then bottom to top. */
        private void regroup(LongLinkedOpenHashSet pending, LongOpenHashSet dirty, LongFunction<Direction> east) {
            var visited = new LongOpenHashSet();
            while (!pending.isEmpty()) {
                long pos = pending.removeFirstLong();
                if (!visited.add(pos)) {
                    continue;
                }
                // A remote member of the same run could have unloaded before its removal event.
                if (dirty.add(pos)) {
                    refresh(pos, east.apply(pos), pending);
                }
                Direction side = tracked.get(pos);
                if (side != null) {
                    neighbours(pos, side, pending);
                }
            }
            var spans = new Long2ObjectOpenHashMap<Row>();
            for (long pos : visited) {
                Direction side = tracked.get(pos);
                if (side == null) {
                    continue;
                }
                Direction step = side.sign() > 0 ? side : side.opposite();
                if (aligned(BlockPos.offset(pos, step.opposite()), step)) {
                    continue;
                }
                while (aligned(pos, step)) {
                    long first = pos;
                    long last = first;
                    int width = 0;
                    while (width < MAX_WIDTH && aligned(pos, step)) {
                        width++;
                        last = pos;
                        pos = BlockPos.offset(pos, step);
                    }
                    spans.put(first, new Row(first, step, width, tracked.get(first), tracked.get(last)));
                }
            }
            // Only equal spans pair. A partly built upper row stays usable as its own shutter.
            for (Row start : spans.values()) {
                if (start.matches(spans.get(below(start.first)))) {
                    continue;
                }
                Row lower = start;
                while (lower != null) {
                    Row upper = spans.get(above(lower.first));
                    if (!lower.matches(upper)) {
                        upper = null;
                    }
                    Group group = new Group(lower, upper);
                    for (int i = 0; i < group.size(); i++) {
                        groups.put(group.at(i), group);
                    }
                    Row next = upper == null ? null : spans.get(above(upper.first));
                    lower = start.matches(next) ? next : null;
                }
            }
        }
    }

    /** Each panel keeps the setting so a split, removed controller or unloaded neighbour cannot remove a lock. */
    public static final class Access implements Component<ChunkStore> {
        public static final BuilderCodec<Access> CODEC = BuilderCodec.builder(Access.class, Access::new)
            .append(new KeyedCodec<>("Program", Codec.INTEGER), (a, n) -> a.mode = Math.clamp(n, 0, 3), a -> a.mode)
            .documentation("Positive logic, negative logic, pulse toggle or timed entry.").add()
            .append(new KeyedCodec<>("Latched", Codec.BOOLEAN), (a, b) -> a.latched = b, a -> a.latched)
            .documentation("Manual or toggled opening.").add()
            .append(new KeyedCodec<>("High", Codec.BOOLEAN), (a, b) -> a.high = b, a -> a.high)
            .documentation("Previous settled input for edge detection.").add()
            .append(new KeyedCodec<>("Remaining", Codec.DOUBLE), (a, v) -> a.remaining = Math.clamp(v, 0, 4), a -> a.remaining)
            .documentation("Seconds left before closing in timed mode.").add()
            .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (a, id) -> a.owner = id, a -> a.owner)
            .documentation("If secured, only this player can open or configure the group.").add().build();

        private int mode;
        private boolean latched;
        private boolean high;
        private double remaining;
        @Nullable private UUID owner;

        public int mode() { return mode; }
        public boolean secured() { return owner != null; }

        private void reset(boolean powered) {
            latched = false;
            remaining = 0;
            high = powered;
        }

        private boolean evaluate(boolean powered, double dt) {
            if (secured()) return latched;
            if (mode < 2) return latched || powered == (mode == 0);
            if (powered && !high) {
                if (mode == 2) latched = !latched;
                else remaining = 4;
            }
            high = powered;
            if (mode == 2) return latched;
            remaining -= dt;
            if (remaining < 1e-8) remaining = 0;
            return remaining > 0;
        }

        private boolean copyFrom(Access a) {
            if (mode == a.mode && latched == a.latched && high == a.high && remaining == a.remaining
                    && Objects.equals(owner, a.owner)) return false;
            mode = a.mode;
            latched = a.latched;
            high = a.high;
            remaining = a.remaining;
            owner = a.owner;
            return true;
        }

        @Override
        public Access clone() {
            var copy = new Access();
            copy.copyFrom(this);
            return copy;
        }
    }

    @Nullable
    public static Access access(World world, long pos) {
        return BlockEntities.get(accessType, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static boolean canPaint(World world, long pos, @Nullable UUID actor) {
        var rows = WORLDS.get(world);
        var group = rows == null ? null : rows.groups.get(pos);
        var panel = group == null ? access(world, pos) : settings(world, group);
        return panel != null && (panel.owner == null || panel.owner.equals(actor));
    }

    /** An owner takes priority over public extensions. Never merge two different owners. */
    @Nullable
    private static Access settings(World world, Group group) {
        Access selected = null;
        for (int i = 0; i < group.size(); i++) {
            Access panel = access(world, group.at(i));
            if (panel == null) continue;
            if (selected == null || !selected.secured() && (panel.secured()
                    || selected.mode == 0 && !selected.latched && (panel.mode != 0 || panel.latched))) {
                selected = panel;
            } else if (panel.secured() && !panel.owner.equals(selected.owner)) {
                return null;
            }
        }
        return selected == null ? new Access() : selected.clone();
    }

    /** Older worlds have the light marker only. Add the optional control component on first use. */
    private static boolean ready(World w, Group group) {
        for (int i = 0; i < group.size(); i++) {
            long p = group.at(i);
            var dir = east(w, p);
            if (dir == null || dir.axis() != group.lower.step.axis()) return false;
            if (access(w, p) == null) {
                var ref = BlockModule.getBlockEntity(w, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
                if (ref == null || !ref.isValid()) return false;
                ref.getStore().ensureAndGetComponent(ref, accessType);
            }
        }
        return true;
    }

    private static void save(World w, Group group, Access next, @Nullable UUID releasing) {
        for (int i = 0; i < group.size(); i++) {
            long p = group.at(i);
            var target = access(w, p);
            if (target != null && (releasing == null || releasing.equals(target.owner)) && target.copyFrom(next)) {
                BlockEntities.markChanged(w, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
            }
        }
    }

    /** Caller supplies a nearby, authenticated operator and the resolved panel base. */
    public static String operate(World world, long pos, UUID actor, boolean wrench, boolean crouch) {
        if (!world.isInThread() || actor == null) return "unavailable";
        Rows rows = rows(world);
        Group group = rows.groups.get(pos);
        if (group == null || !ready(world, group)) return "unavailable";
        boolean powered = group.powered(p -> powered(world, p));
        var next = settings(world, group);
        if (next == null) {
            var own = access(world, pos);
            if (!wrench || !crouch || own == null || !actor.equals(own.owner)) return "denied";
            save(world, group, new Access(), actor);
            rows.edits.add(pos);
            return "public";
        }
        if (next.secured() && !actor.equals(next.owner)) return "denied";
        String message;
        if (wrench && crouch) {
            next.owner = next.secured() ? null : actor;
            next.reset(powered);
            message = next.secured() ? "private" : "public";
        } else if (wrench) {
            if (next.secured()) return "unlockFirst";
            next.mode = (next.mode + 1) % MODES.length;
            next.reset(powered);
            message = "door" + next.mode;
        } else if (!next.secured() && next.mode == 3) {
            next.remaining = 4;
            message = "timed";
        } else {
            if (!next.secured() && next.mode < 2 && powered == (next.mode == 0)) return "driven";
            next.latched = !next.latched;
            next.high = powered;
            message = next.latched ? "raised" : "lowered";
        }
        save(world, group, next, null);
        rows.edits.add(pos);
        return message;
    }

    private static boolean occupied(World world, Group group) {
        long p = group.at(0);
        boolean acrossX = group.lower.step.axis() == 0;
        double x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
        return !Creatures.touching(world, new Vector3d(x + (acrossX ? 0 : .35), y, z + (acrossX ? .35 : 0)),
            new Vector3d(x + (acrossX ? group.lower.width : .65), y + (group.upper == null ? 2 : 4),
                z + (acrossX ? .65 : group.lower.width))).isEmpty();
    }

    private static void apply(World world, Group group, boolean powered) {
        Rows rows = rows(world);
        var access = settings(world, group);
        boolean open = access != null && access.evaluate(powered, 1.0 / world.getTps());
        if (access != null) {
            save(world, group, access, null);
            if (access.remaining > 1e-8) rows.edits.add(group.at(0));
        }
        long firstBase = group.at(0);
        rows.obstructed.remove(firstBase);
        if (!open && group.any(p -> Blocks.state(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)).endsWith("Open"))
                && occupied(world, group)) {
            rows.obstructed.add(firstBase);
            rows.edits.add(firstBase);
            open = true;
        }
        if (moveTogether(world, rows, group, open)) {
            String motor = group.upper == null ? "SFX_Circuitry_Door" : "SFX_Circuitry_Door_Tall";
            int sound = SoundEvent.getAssetMap().getIndexOrDefault(motor, -1);
            if (sound >= 0) {
                long first = group.at(0), last = group.at(group.size() - 1);
                SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX,
                    (BlockPos.x(first) + BlockPos.x(last) + 1) * .5, (BlockPos.y(first) + BlockPos.y(last) + 2) * .5,
                    (BlockPos.z(first) + BlockPos.z(last) + 1) * .5, world.getEntityStore().getStore());
                rows.motors++;
            }
        }
    }

    /** The two rows share a curtain. Validate the full stroke before switching either row. */
    private static boolean moveTogether(World world, Rows rows, Group group, boolean open) {
        int count = group.size();
        String[] before = new String[count];
        String[] after = new String[count];
        boolean moved = false;
        for (int i = 0; i < count; i++) {
            long pos = group.at(i);
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            before[i] = Blocks.state(world, x, y, z);
            after[i] = group.state(i, open, before[i]);
            if (before[i].equals(after[i])) continue;
            BlockType type = Blocks.type(world, x, y, z);
            if (type == null || !DOOR.equals(Blocks.withoutState(type).getId()) || type.getBlockForState(after[i]) == null) {
                rows.edits.add(pos);
                return false;
            }
            moved |= before[i].endsWith("Open") != open;
        }
        for (int i = 0; i < count; i++) {
            if (before[i].equals(after[i])) continue;
            long pos = group.at(i);
            if (Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), after[i])) continue;
            // A panel became unavailable. Revert only our own changes and regroup on the next tick.
            rows.edits.add(pos);
            for (int j = i - 1; j >= 0; j--) {
                if (before[j].equals(after[j])) continue;
                long prior = group.at(j);
                int x = BlockPos.x(prior), y = BlockPos.y(prior), z = BlockPos.z(prior);
                if (east(world, prior) != null && after[j].equals(Blocks.state(world, x, y, z))) {
                    Blocks.setState(world, x, y, z, before[j]);
                }
                rows.edits.add(prior);
            }
            return false;
        }
        return moved;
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
