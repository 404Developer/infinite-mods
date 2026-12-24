package com.hytaleinfinite.signals;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/**
 * Keeps the loaded half of an interrupted circuit on its last clock step. A vacant cell at
 * the edge of the loaded world is common. Only a known connection, an observer target or
 * a required wire support can suspend a circuit.
 * Each end remembers the crossing so either section can be the first one back after a save.
 */
public final class SignalBoundary {
    static final String PAUSED = "Paused · Waiting for the rest of the circuit";
    private static final int ALL = 63;
    private static final Ports RECEIVER = new Ports(ALL, 0, 0);
    private static final Ports PROVIDER = new Ports(0, ALL, 0);
    private static final Ports BOTH = new Ports(ALL, ALL, 0);

    public static void setup(JavaPlugin plugin) {
        SignalHistory.setup(plugin);
    }

    /** The live network owns its contacts. A new instance can evaluate a detached circuit. */
    public static boolean paused(World world, int x, int y, int z) {
        return SignalNetwork.of(world).boundary.sleeping(pack(x, y, z));
    }

    // Contact only governs which clocks to hold. Strength and channel isolation still belong
    // to the wire solver. A crossing or a bundle pauses as one physical piece.
    public enum Line { PLAIN, ROUTED, BUNDLE, SELECTOR, BUNDLED_GATE }

    public record Ports(int input, int output, int strong, int mounts, int colour, int required, int watched, Line line) {
        public Ports(int input, int output, int strong, int mounts, int colour, int required, int watched) {
            this(input, output, strong, mounts, colour, required, watched, Line.PLAIN);
        }

        public Ports(int input, int output, int strong, int mounts, int colour, int required) {
            this(input, output, strong, mounts, colour, required, 0);
        }

        public Ports(int input, int output, int strong) {
            this(input, output, strong, 0, 0, 0);
        }

        boolean wire() { return mounts != 0; }

        boolean routed() { return line == Line.ROUTED || line == Line.SELECTOR || line == Line.BUNDLED_GATE; }

        /** A bundle has no scalar terminal. Its tap accepts a bundle only at the back. */
        boolean accepts(Ports other, Direction side) {
            return switch (line) {
                case BUNDLE -> other.colour > 0 || other.line == Line.BUNDLE
                    || other.line == Line.SELECTOR || other.line == Line.BUNDLED_GATE;
                case BUNDLED_GATE -> other.line == Line.BUNDLE;
                case SELECTOR -> (input & bit(side)) != 0 ? other.line == Line.BUNDLE
                    : other.colour == 0 && (other.line == Line.PLAIN || other.line == Line.ROUTED);
                default -> true;
            };
        }
    }

    private static int bit(Direction d) {
        return 1 << d.ordinal();
    }

    /** Read the physical ports of a placed block without accessing or changing its circuit. */
    @Nullable
    public static Ports ports(World world, long pos) {
        return ports(world, pos, Blocks.type(world, x(pos), y(pos), z(pos)));
    }

    @Nullable
    private static Ports ports(World world, long pos, @Nullable BlockType type) {
        SignalLogic logic = Blocks.template(type, SignalLogic.type);
        SignalPart part = SignalPart.of(type);
        if (logic == null && part == null) {
            if (Blocks.template(type, SignalSensor.type) != null) {
                SignalSensor sensor = SignalSensor.at(world, pos);
                int support = sensor != null && sensor.mounted ? bit(Direction.DOWN) : 0;
                var kind = Sensors.kind(world, pos);
                if (kind != null && (kind.wire() || kind == Sensors.Kind.READER)) {
                    Direction front = Sensors.front(world, pos);
                    int back = bit(front.opposite());
                    // The reader monitors an ordinary container. It has no signal input port.
                    return kind.wire() ? new Ports(back, bit(front), 0, 0, 0, support)
                        : new Ports(0, bit(front), bit(Direction.DOWN), 0, 0, support | back, back);
                }
                return new Ports(0, ALL, bit(Direction.DOWN), 0, 0, support);
            }
            var receiver = SignalInputs.receiver(type);
            boolean output = SignalOutputs.source(type) != null;
            if (receiver instanceof SignalInputs.Directional directional) {
                Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x(pos), y(pos), z(pos)), 0, 0, 1));
                int input = 0;
                for (Direction face : Direction.ALL) {
                    if (directional.accepts(front, face)) input |= bit(face);
                }
                return new Ports(input, output ? ALL : 0, 0);
            }
            return receiver != null ? output ? BOTH : RECEIVER : output ? PROVIDER : null;
        }
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        Direction normal = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
        int support = bit(normal.opposite());
        SignalPart saved = part == null ? null : BlockEntities.get(SignalPart.type, world, x(pos), y(pos), z(pos));
        SignalLogic control = logic == null ? null : SignalLogic.at(world, x(pos), y(pos), z(pos));
        int required = saved != null && saved.mounted || control != null && control.mounted ? support : 0;
        if (part != null && part.source() || logic != null && logic.kind == SignalLogic.Kind.PLATE) {
            return new Ports(0, ALL, support, 0, 0, required);
        }
        Direction front = Direction.of(Blocks.rotate(rotation, 0, 0, 1));
        int back = bit(front.opposite());
        if (part != null) {
            if (part.selector()) {
                return new Ports(back, part.tap ? bit(front) : 0, 0, support, 0, required, 0, Line.SELECTOR);
            }
            if (!part.routed()) {
                int mounts = SurfaceWires.ITEM.equals(Blocks.withoutState(type).getId())
                    ? SurfaceWires.installed(world, x(pos), y(pos), z(pos)) : 0;
                return new Ports(ALL, ALL, 0, mounts == 0 ? support : mounts, part.channel, mounts == 0 ? required : mounts,
                    0, part.bundled ? Line.BUNDLE : Line.PLAIN);
            }
            int open = 0;
            for (int i = 0; i < SignalPart.LOCAL.length; i++) {
                Direction d = SignalPart.LOCAL[i];
                if (!part.junction || saved == null || (saved.closed & 1 << i) == 0) {
                    open |= bit(Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz)));
                }
            }
            return new Ports(open, open, 0, support, 0, required, 0, Line.ROUTED);
        }
        if (logic.kind == SignalLogic.Kind.TORCH) {
            return new Ports(support, ALL ^ support, bit(Direction.UP), 0, 0, required);
        }
        if (logic.kind == SignalLogic.Kind.OBSERVER) {
            return new Ports(bit(normal), support, support, 0, 0, bit(normal), bit(normal));
        }
        if (logic.kind == SignalLogic.Kind.DAYLIGHT) {
            return new Ports(0, ALL, 0, 0, 0, required);
        }
        int input = logic.gateRear() || logic.repeaterOrComparator() ? back : 0;
        if (logic.gateSides() || logic.repeaterOrComparator()) {
            input |= ALL & ~(back | bit(front) | support | bit(normal));
        }
        int output = logic.kind == SignalLogic.Kind.LATCH ? bit(front) | back : bit(front);
        return logic.kind == SignalLogic.Kind.BUNDLED_GATE
            ? new Ports(input, output, 0, support, 0, required, 0, Line.BUNDLED_GATE)
            : new Ports(input, output, output, 0, 0, required);
    }

    private static final int MASK = ChunkUtil.SIZE_MASK;
    private static boolean nearEdge(int coordinate) {
        int local = coordinate & MASK;
        return local <= 1 || local >= MASK - 1;
    }

    static long section(long pos) {
        return pack(x(pos) & ~MASK, y(pos) & ~MASK, z(pos) & ~MASK);
    }

    /** Stable save order: six adjacent cells, six through a solid, twelve around a corner. */
    private record Link(Direction first, @Nullable Direction second) {
        long end(long pos) {
            long at = offset(pos, first);
            return second == null ? at : offset(at, second);
        }

        boolean joins(Grid grid, long from, Ports a, Ports b) {
            // An observer depends on a changing lamp or wire even if that face never emits power.
            if (second == null && ((a.watched & bit(first)) != 0 || (b.watched & bit(first.opposite())) != 0)) {
                return true;
            }
            if (a.wire() && b.wire()) {
                if (a.colour != 0 && b.colour != 0 && a.colour != b.colour) {
                    return false;
                }
                int shared = a.mounts & b.mounts;
                int axis = bit(first) | bit(first.opposite());
                if (second == null) {
                    if ((shared & ~axis) == 0) {
                        return false;
                    }
                } else {
                    // Two coplanar parallel lines a block apart are never diagonally joined.
                    if (first == second) {
                        return false;
                    }
                    return bend(grid, from, a, b, first, second)
                        || bend(grid, from, a, b, second, first);
                }
            }
            if (second == null) {
                return terminal(a, b, first);
            }
            if (a.line == Line.BUNDLE || b.line == Line.BUNDLE
                    || a.line == Line.BUNDLED_GATE || b.line == Line.BUNDLED_GATE) return false;
            return through(grid, from, a, b, first, second)
                || first != second && through(grid, from, a, b, second, first);
        }

        // The two intermediate cells are the support of the higher wire and the space
        // above the lower wire. A diagonal shortcut through a roof is not a circuit.
        private static boolean bend(Grid grid, long from, Ports a, Ports b, Direction base, Direction above) {
            long support = offset(from, base), outer = offset(from, above);
            int shared = a.mounts & b.mounts;
            if (!a.routed() && (shared & bit(above.opposite())) != 0 && stepEnds(a, b, base)
                    || !b.routed() && (shared & bit(base)) != 0 && stepEnds(a, b, above)) {
                if (grid.step(support, outer)) return true;
            }
            // Around the outside of the same cube, both strips must reach a clear elbow.
            return !a.routed() && !b.routed() && a.accepts(b, above) && b.accepts(a, base.opposite())
                && (a.mounts & bit(base)) != 0 && (b.mounts & bit(above.opposite())) != 0
                && (a.output & bit(above)) != 0 && (b.output & bit(base.opposite())) != 0
                && grid.clear(outer);
        }

        /** A fitted inner face uses this end. Only its real outer corner can cross a section. */
        private static boolean stepEnds(Ports a, Ports b, Direction side) {
            return (a.mounts & bit(side)) == 0 && (b.mounts & bit(side.opposite())) == 0 && terminal(a, b, side);
        }

        private static boolean terminal(Ports a, Ports b, Direction side) {
            if (!a.accepts(b, side) || !b.accepts(a, side.opposite())) return false;
            return (a.output & bit(side)) != 0 && (b.input & bit(side.opposite())) != 0
                || (b.output & bit(side.opposite())) != 0 && (a.input & bit(side)) != 0;
        }

        private static boolean through(Grid grid, long from, Ports a, Ports b, Direction out, Direction in) {
            int left = bit(out), right = bit(in.opposite());
            // A wire can power a receiver through a solid, but never a second wire.
            boolean forward = b.line != Line.SELECTOR && (b.input & right) != 0 && ((a.strong & left) != 0
                || a.wire() && !b.wire() && (a.output & left) != 0);
            boolean reverse = a.line != Line.SELECTOR && (a.input & left) != 0 && ((b.strong & right) != 0
                || b.wire() && !a.wire() && (b.output & right) != 0);
            return (forward || reverse) && grid.conducts(offset(from, out));
        }
    }

    private static final Link[] LINKS = links();

    private static Link[] links() {
        Link[] links = new Link[24];
        int n = 0;
        for (Direction face : Direction.ALL) {
            links[n++] = new Link(face, null);
        }
        for (Direction face : Direction.ALL) {
            links[n++] = new Link(face, face);
        }
        for (Direction a : Direction.ALL) {
            for (Direction b : Direction.ALL) {
                if (a.axis() < b.axis()) {
                    links[n++] = new Link(a, b);
                }
            }
        }
        return links;
    }

    public interface Grid {
        boolean loaded(long pos);
        default boolean awaiting(long pos) { return false; }
        boolean conducts(long pos);
        /** Detached graphs without terrain describe unobstructed wire steps. */
        default boolean step(long support, long overhead) { return true; }
        default boolean clear(long pos) { return !conducts(pos); }
        void save(long pos, int mask);
    }

    private final Long2ObjectOpenHashMap<Ports> contacts = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap edges = new Long2IntOpenHashMap();
    private final LongOpenHashSet watched = new LongOpenHashSet();
    private final LongOpenHashSet missing = new LongOpenHashSet();
    private final LongOpenHashSet paused = new LongOpenHashSet();
    // Positions that stopped or resumed at the last refresh. Their circuits need solving again.
    final LongOpenHashSet flipped = new LongOpenHashSet();
    private final LongOpenHashSet deferred = new LongOpenHashSet();
    private final LongArrayList queue = new LongArrayList();
    private final SignalTerrain terrain = new SignalTerrain();

    // Section availability is independent of block-entity registration. Keep a short list of
    // components which were readable as blocks before their saved data became available.
    private final LongOpenHashSet pending = new LongOpenHashSet();
    private final LongOpenHashSet retry = new LongOpenHashSet();
    private final LongOpenHashSet removals = new LongOpenHashSet();
    private final Long2IntOpenHashMap held = new Long2IntOpenHashMap();
    private final Long2ObjectOpenHashMap<LongOpenHashSet> sections = new Long2ObjectOpenHashMap<>();

    /** Sections close enough to a source or a wire to hold something it powers, with how many. */
    private final Long2IntOpenHashMap near = new Long2IntOpenHashMap();
    private final PlainReceivers plain = new PlainReceivers();

    private void surround(long pos, int change) {
        int r = PlainReceivers.REACH;
        var around = new LongOpenHashSet(8);
        for (int i = 0; i < 8; i++) {
            around.add(section(offset(pos, (i & 1) == 0 ? -r : r, (i & 2) == 0 ? -r : r, (i & 4) == 0 ? -r : r)));
        }
        for (long key : around) {
            if (near.addTo(key, change) + change == 0) near.remove(key);
        }
    }

    /** Doors and the like that came or went beside the wiring. Follows {@link #refresh}. */
    void findPlain(World world, LongOpenHashSet edits) { plain.refresh(world, near, edits); }

    boolean ignores(BlockType type, long pos) { return plain.ignores(type, pos); }

    void removed(long pos) {
        // Resource writes wait for the normal world tick, outside chunk-store processing.
        removals.add(pos);
    }

    boolean awaiting(long pos) {
        return pending.contains(pos);
    }

    private static boolean ready(World world, long pos, BlockType type) {
        int x = x(pos), y = y(pos), z = z(pos);
        if (SignalPart.of(type) != null) {
            if (BlockEntities.get(SignalPart.type, world, x, y, z) == null) return false;
            if (SurfaceWires.ITEM.equals(Blocks.withoutState(type).getId()) && SurfaceWires.at(world, x, y, z) == null) {
                return false;
            }
        }
        if (Blocks.template(type, SignalLogic.type) != null && SignalLogic.at(world, x, y, z) == null) return false;
        if (Blocks.template(type, SignalTimer.type) != null && SignalTimer.at(world, x, y, z) == null) return false;
        if (Blocks.template(type, SignalSensor.type) != null && SignalSensor.at(world, pos) == null) return false;
        if (type.getBlockEntity() == null) return true;
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        return ref != null && ref.isValid();
    }

    /** Called before releases and due control outputs. Idle circuits do no graph walks. */
    boolean refresh(World world, LongOpenHashSet edits, boolean terrainChanged) {
        // A peer seen by awaiting() can be replaced with air before its first edit.
        // In that case update(null) has no old contact to remove, but the line must wake.
        boolean changed = !retry.isEmpty() || terrainChanged && (!edges.isEmpty() || !paused.isEmpty());
        flipped.clear();
        edits.addAll(pending);
        edits.addAll(retry);
        retry.clear();
        // An unloading section can already have lost its parent pointer by the time the
        // entity removal is delivered. Check once per inhabited section, never per wire.
        var occupied = sections.long2ObjectEntrySet().fastIterator();
        while (occupied.hasNext()) {
            var entry = occupied.next();
            if (!loaded(world, entry.getLongKey())) edits.addAll(entry.getValue());
        }
        if (!edits.isEmpty()) {
            SignalHistory history = SignalHistory.of(world);
            for (var it = edits.iterator(); it.hasNext();) {
                long pos = it.nextLong();
                BlockType type = Blocks.type(world, x(pos), y(pos), z(pos));
                Ports now = ports(world, pos, type);
                if (now == RECEIVER && ignores(type, pos)) now = null;
                if (removals.contains(pos)) {
                    history.forget(pos);
                    held.remove(pos);
                    deferred.remove(pos);
                }
                int mask = 0;
                if (now != null && !ready(world, pos, type)) {
                    changed |= pending.add(pos);
                    mask = edges.get(pos);
                } else {
                    changed |= pending.remove(pos);
                    if (now != null) {
                        SignalTimer timer = SignalTimer.at(world, x(pos), y(pos), z(pos));
                        boolean own = timer != null || SignalPart.of(type) != null || Blocks.template(type, SignalLogic.type) != null;
                        SignalHistory.Entry row = own ? null : history.restore(world, pos, type);
                        if (own) history.forget(pos);
                        if (timer != null) SignalTimer.rejoin(world, pos);
                        int faces = timer != null ? timer.faces : row == null ? 0 : row.faces();
                        if (faces == 0) held.remove(pos);
                        else held.put(pos, faces);
                        if (rim(pos)) mask = own ? read(world, pos, type) : row == null ? 0 : row.links();
                    } else {
                        held.remove(pos);
                        if (type != null) history.forget(pos);
                    }
                }
                changed |= update(pos, now, mask);
            }
            removals.clear();
        }
        if (!changed) {
            var it = watched.iterator();
            while (it.hasNext()) {
                long pos = it.nextLong();
                if (loaded(world, pos) == missing.contains(pos)) {
                    changed = true;
                    break;
                }
            }
        }
        if (!changed || edges.isEmpty() && watched.isEmpty() && paused.isEmpty() && pending.isEmpty()) {
            return false;
        }
        terrain.clear();
        return rebuild(new Grid() {
            public boolean loaded(long pos) {
                return SignalBoundary.loaded(world, pos);
            }

            public boolean awaiting(long pos) {
                // A block may precede its entity. Recheck even if it is replaced with
                // ordinary terrain before it ever delivers an entity-added event.
                if (ports(world, pos) == null) return false;
                retry.add(pos);
                return true;
            }

            public boolean conducts(long pos) {
                return terrain.conducts(world, pos);
            }

            public boolean step(long support, long overhead) {
                return terrain.step(world, support, overhead) != SignalTerrain.Cell.OPEN;
            }

            public boolean clear(long pos) {
                return Blocks.isClear(Blocks.type(world, x(pos), y(pos), z(pos)));
            }

            public void save(long pos, int mask) {
                if (!pending.contains(pos)) write(world, pos, mask);
            }
        });
    }

    private static boolean loaded(World world, long pos) {
        // Outside the build limits there is no section that could wake up later.
        return y(pos) < 0 || !world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x(pos)),
                ChunkUtil.chunkCoordinate(y(pos)), ChunkUtil.chunkCoordinate(z(pos)))
            || Blocks.sectionRef(world, x(pos), y(pos), z(pos)) != null;
    }

    private static boolean rim(long pos) {
        return nearEdge(x(pos)) || nearEdge(y(pos)) || nearEdge(z(pos));
    }

    /** Add or remove a placed contact. The mask belongs to this endpoint in its last complete solve. */
    public boolean update(long pos, @Nullable Ports ports, int mask) {
        if (ports == null) {
            edges.remove(pos);
            deferred.remove(pos);
            Ports gone = contacts.remove(pos);
            if (gone == null) return false;
            if (gone.output != 0) surround(pos, -1);
            long key = section(pos);
            var occupied = sections.get(key);
            occupied.remove(pos);
            if (occupied.isEmpty()) sections.remove(key);
            return true;
        }
        Ports old = contacts.put(pos, ports);
        if ((old != null && old.output != 0) != (ports.output != 0)) surround(pos, ports.output != 0 ? 1 : -1);
        if (old == null) sections.computeIfAbsent(section(pos), ignored -> new LongOpenHashSet()).add(pos);
        boolean changed = !ports.equals(old);
        if (rim(pos)) {
            changed |= edges.put(pos, mask) != mask;
        }
        return changed;
    }

    /** Reconcile known crossings and hold all remaining pieces of an interrupted line. */
    public boolean rebuild(Grid grid) {
        boolean sleepingBefore = !paused.isEmpty();
        flipped.addAll(paused);
        watched.clear();
        missing.clear();
        paused.clear();
        queue.clear();
        for (long pos : pending) pause(pos);
        var it = edges.long2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            long pos = entry.getLongKey();
            Ports here = contacts.get(pos);
            int previous = entry.getIntValue();
            int mask = 0;
            for (int i = 0; i < LINKS.length; i++) {
                Link link = LINKS[i];
                long next = link.end(pos);
                if (section(pos) == section(next)) {
                    continue;
                }
                Ports peer = contacts.get(next);
                boolean known = (previous & 1 << i) != 0 && (link.second != null
                    || ((here.input | here.output) & bit(link.first)) != 0);
                boolean required = link.second == null && (here.required & bit(link.first)) != 0;
                if (!known && !required && peer == null) {
                    continue;
                }
                // A support and an observer target can be ordinary terrain. They have
                // no entity to announce a change of section availability.
                if (required || known) {
                    watched.add(section(next));
                }
                if (!grid.loaded(next)) {
                    if (!known && !required) {
                        continue;
                    }
                    if (known) {
                        mask |= 1 << i;
                    }
                    watched.add(section(next));
                    missing.add(section(next));
                    pause(pos);
                } else if (known && peer == null && grid.awaiting(next)) {
                    mask |= 1 << i;
                    pause(pos);
                } else if (peer != null && link.joins(grid, pos, here, peer)) {
                    mask |= 1 << i;
                    if (link.second != null && link.first != link.second) {
                        // One side of the elbow can still conduct when the unused
                        // alternative is unloaded. Watch both without stalling that path.
                        available(grid, offset(pos, link.first));
                        available(grid, offset(pos, link.second));
                    }
                } else if (peer != null && known && link.second != null && link.first != link.second
                        && cornerMissing(grid, pos, link)) {
                    // At a two-axis seam the wires can both be loaded without the tread,
                    // outer elbow or powered cube that actually carries their connection.
                    mask |= 1 << i;
                    pause(pos);
                    pause(next);
                }
            }
            if (mask != previous) {
                entry.setValue(mask);
                grid.save(pos, mask);
            }
        }
        // Only follow attached lines. Each cell is enqueued at most once, including lossless
        // feedback loops and circuits interrupted at several borders.
        for (int index = 0; index < queue.size(); index++) {
            long pos = queue.getLong(index);
            Ports here = contacts.get(pos);
            for (Link link : LINKS) {
                long next = link.end(pos);
                Ports peer = contacts.get(next);
                if (peer != null && !paused.contains(next) && link.joins(grid, pos, here, peer)) {
                    pause(next);
                }
            }
        }
        for (long pos : paused) {
            if (!flipped.remove(pos)) flipped.add(pos);
        }
        return sleepingBefore || !paused.isEmpty();
    }

    private boolean cornerMissing(Grid grid, long pos, Link link) {
        long first = offset(pos, link.first), second = offset(pos, link.second);
        return !available(grid, first) | !available(grid, second);
    }

    private boolean available(Grid grid, long pos) {
        watched.add(section(pos));
        if (grid.loaded(pos)) return true;
        missing.add(section(pos));
        return false;
    }

    private void pause(long pos) {
        if (paused.add(pos)) {
            queue.add(pos);
        }
    }

    public boolean sleeping(long pos) {
        return !paused.isEmpty() && paused.contains(pos);
    }

    /** Called for a fresh receiver before providers sample the previous circuit.
     * Only a matching saved fixture can contribute a prior level here. */
    void restoreInput(long pos, Long2IntOpenHashMap inputs) {
        int faces = held.get(pos);
        if (faces == 0) inputs.remove(pos);
        else inputs.put(pos, faces);
    }

    /** Preserve the maximum and every face. On waking, even a low receiver needs its
     * initial callback if the first solve after load was held back. */
    boolean defer(long pos, Long2IntOpenHashMap inputs, LongOpenHashSet fresh) {
        // A cold restore can arrive all at once or one section at a time. A receiver
        // gets its saved prior level either way, so a steady high never looks like a rise.
        if (!inputs.containsKey(pos) && held.containsKey(pos)) inputs.put(pos, held.get(pos));
        if (sleeping(pos)) {
            if (fresh.remove(pos)) {
                deferred.add(pos);
            }
            return true;
        }
        if (!deferred.isEmpty() && deferred.remove(pos)) {
            fresh.add(pos);
        }
        return false;
    }

    /** Only persist changes, including handoffs that preserve the maximum input. */
    void remember(World world, long pos, int faces) {
        if (held.get(pos) == faces) return;
        if (faces == 0) held.remove(pos);
        else held.put(pos, faces);
        SignalTimer timer = SignalTimer.at(world, x(pos), y(pos), z(pos));
        if (timer == null) {
            SignalHistory.of(world).remember(world, pos, edges.get(pos), faces);
        } else {
            timer.faces = faces;
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        }
    }

    private int read(World world, long pos, BlockType type) {
        int x = x(pos), y = y(pos), z = z(pos);
        if (SignalPart.of(type) != null) {
            SignalPart part = BlockEntities.get(SignalPart.type, world, x, y, z);
            return part == null ? 0 : part.boundary;
        }
        if (Blocks.template(type, SignalLogic.type) != null) {
            SignalLogic logic = SignalLogic.at(world, x, y, z);
            return logic == null ? 0 : logic.boundary;
        }
        SignalTimer timer = SignalTimer.at(world, x, y, z);
        return timer == null ? 0 : timer.boundary;
    }

    private void write(World world, long pos, int mask) {
        int x = x(pos), y = y(pos), z = z(pos);
        SignalPart part = BlockEntities.get(SignalPart.type, world, x, y, z);
        if (part != null) {
            part.boundary = mask;
        } else {
            SignalLogic logic = SignalLogic.at(world, x, y, z);
            if (logic != null) {
                logic.boundary = mask;
            } else {
                SignalTimer timer = SignalTimer.at(world, x, y, z);
                if (timer == null) {
                    SignalHistory.of(world).remember(world, pos, mask, held.get(pos));
                    return;
                }
                timer.boundary = mask;
            }
        }
        BlockEntities.markChanged(world, x, y, z);
    }
}
