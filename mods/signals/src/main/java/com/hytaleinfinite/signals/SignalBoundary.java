package com.hytaleinfinite.signals;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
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
final class SignalBoundary {
    static final String PAUSED = "Paused · Waiting for the rest of the circuit";
    private static final int ALL = 63;
    private static final Ports RECEIVER = new Ports(ALL, 0, 0);
    private static final Ports PROVIDER = new Ports(0, ALL, 0);
    private static final Ports BOTH = new Ports(ALL, ALL, 0);

    // Contact only governs which clocks to hold. Strength and channel isolation still belong
    // to the wire solver. A crossing or a bundle pauses as one physical piece.
    record Ports(int input, int output, int strong, int mounts, int colour, int required) {
        Ports(int input, int output, int strong) {
            this(input, output, strong, 0, 0, 0);
        }

        boolean wire() { return mounts != 0; }
    }

    private static int bit(Direction d) {
        return 1 << d.ordinal();
    }

    @Nullable
    private static Ports ports(World world, long pos, @Nullable BlockType type) {
        SignalLogic logic = Blocks.template(type, SignalLogic.type);
        SignalPart part = SignalPart.of(type);
        if (logic == null && part == null) {
            boolean input = SignalInputs.receiver(type) != null;
            boolean output = SignalOutputs.source(type) != null;
            return input ? output ? BOTH : RECEIVER : output ? PROVIDER : null;
        }
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        Direction normal = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
        int support = bit(normal.opposite());
        if (part != null && part.source() || logic != null && logic.kind == SignalLogic.Kind.PLATE) {
            return new Ports(0, ALL, support);
        }
        Direction front = Direction.of(Blocks.rotate(rotation, 0, 0, 1));
        int back = bit(front.opposite());
        if (part != null) {
            if (part.selector()) {
                return new Ports(back, part.tap ? bit(front) : 0, 0, support, 0, 0);
            }
            if (!part.junction) {
                int mounts = SurfaceWires.ITEM.equals(Blocks.withoutState(type).getId())
                    ? SurfaceWires.installed(world, x(pos), y(pos), z(pos)) : 0;
                return new Ports(ALL, ALL, 0, mounts == 0 ? support : mounts, part.channel, mounts);
            }
            SignalPart saved = BlockEntities.get(SignalPart.type, world, x(pos), y(pos), z(pos));
            int open = 0;
            for (int i = 0; i < SignalPart.LOCAL.length; i++) {
                Direction d = SignalPart.LOCAL[i];
                if (saved == null || (saved.closed & 1 << i) == 0) {
                    open |= bit(Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz)));
                }
            }
            return new Ports(open, open, 0, support, 0, 0);
        }
        if (logic.kind == SignalLogic.Kind.TORCH) {
            return new Ports(support, ALL ^ support, bit(Direction.UP));
        }
        if (logic.kind == SignalLogic.Kind.OBSERVER) {
            return new Ports(bit(normal), support, support, 0, 0, bit(normal));
        }
        if (logic.kind == SignalLogic.Kind.DAYLIGHT) {
            return PROVIDER;
        }
        int input = logic.gateRear() || logic.repeaterOrComparator() ? back : 0;
        if (logic.gateSides() || logic.repeaterOrComparator()) {
            input |= ALL & ~(back | bit(front) | support | bit(normal));
        }
        int output = logic.kind == SignalLogic.Kind.LATCH ? bit(front) | back : bit(front);
        return new Ports(input, output, logic.kind == SignalLogic.Kind.BUNDLED_GATE ? 0 : output);
    }

    private static final int MASK = ChunkUtil.SIZE_MASK;
    private static boolean nearEdge(int coordinate) {
        int local = coordinate & MASK;
        return local <= 1 || local >= MASK - 1;
    }

    private static long section(long pos) {
        return pack(x(pos) & ~MASK, y(pos) & ~MASK, z(pos) & ~MASK);
    }

    /** Stable save order: six adjacent cells, six through a solid, twelve around a corner. */
    private record Link(Direction first, @Nullable Direction second) {
        long end(long pos) {
            long at = offset(pos, first);
            return second == null ? at : offset(at, second);
        }

        boolean joins(Grid grid, long from, Ports a, Ports b) {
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
                    int rise = axis | bit(second) | bit(second.opposite());
                    return (shared & rise) != 0
                        || (a.mounts & bit(first)) != 0 && (b.mounts & bit(second.opposite())) != 0
                        || (a.mounts & bit(second)) != 0 && (b.mounts & bit(first.opposite())) != 0;
                }
            }
            if (second == null) {
                return (a.output & bit(first)) != 0 && (b.input & bit(first.opposite())) != 0
                    || (b.output & bit(first.opposite())) != 0 && (a.input & bit(first)) != 0;
            }
            return through(grid, from, a, b, first, second)
                || first != second && through(grid, from, a, b, second, first);
        }

        private static boolean through(Grid grid, long from, Ports a, Ports b, Direction out, Direction in) {
            int left = bit(out), right = bit(in.opposite());
            // A wire can power a receiver through a solid, but never a second wire.
            boolean forward = (b.input & right) != 0 && ((a.strong & left) != 0
                || a.wire() && !b.wire() && (a.output & left) != 0);
            boolean reverse = (a.input & left) != 0 && ((b.strong & right) != 0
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

    interface Grid {
        boolean loaded(long pos);
        default boolean awaiting(long pos) { return false; }
        boolean conducts(long pos);
        void save(long pos, int mask);
    }

    private final Long2ObjectOpenHashMap<Ports> contacts = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap edges = new Long2IntOpenHashMap();
    private final LongOpenHashSet watched = new LongOpenHashSet();
    private final LongOpenHashSet missing = new LongOpenHashSet();
    private final LongOpenHashSet paused = new LongOpenHashSet();
    private final LongOpenHashSet deferred = new LongOpenHashSet();
    private final LongArrayList queue = new LongArrayList();
    private final SignalTerrain terrain = new SignalTerrain();

    /** Called before releases and due control outputs. Idle circuits do no graph walks. */
    boolean refresh(World world, LongOpenHashSet edits, boolean terrainChanged) {
        boolean changed = terrainChanged && !edges.isEmpty();
        if (!edits.isEmpty()) {
            var it = edits.iterator();
            while (it.hasNext()) {
                long pos = it.nextLong();
                BlockType type = Blocks.type(world, x(pos), y(pos), z(pos));
                if (Blocks.template(type, SignalTimer.type) != null) {
                    SignalTimer.rejoin(world, pos);
                }
                Ports now = ports(world, pos, type);
                int mask = 0;
                if (now != null && rim(pos)) {
                    mask = read(world, pos, type);
                }
                changed |= update(pos, now, mask);
            }
        }
        if (!changed && !watched.isEmpty()) {
            var it = watched.iterator();
            while (it.hasNext()) {
                long pos = it.nextLong();
                if (loaded(world, pos) == missing.contains(pos)) {
                    changed = true;
                    break;
                }
            }
        }
        if (!changed || edges.isEmpty() && watched.isEmpty() && paused.isEmpty()) {
            return false;
        }
        terrain.clear();
        return rebuild(new Grid() {
            public boolean loaded(long pos) {
                return SignalBoundary.loaded(world, pos);
            }

            public boolean awaiting(long pos) {
                // Section blocks can be readable a step before their entities join the
                // network. A real removal leaves an empty or unrelated block instead.
                return ports(world, pos, Blocks.type(world, x(pos), y(pos), z(pos))) != null;
            }

            public boolean conducts(long pos) {
                return terrain.conducts(world, pos);
            }

            public void save(long pos, int mask) {
                write(world, pos, mask);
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

    boolean update(long pos, @Nullable Ports ports, int mask) {
        if (ports == null) {
            edges.remove(pos);
            deferred.remove(pos);
            return contacts.remove(pos) != null;
        }
        boolean changed = !ports.equals(contacts.put(pos, ports));
        if (rim(pos)) {
            changed |= edges.put(pos, mask) != mask;
        }
        return changed;
    }

    boolean rebuild(Grid grid) {
        boolean sleepingBefore = !paused.isEmpty();
        watched.clear();
        missing.clear();
        paused.clear();
        queue.clear();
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
                if (required) {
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
        return sleepingBefore || !paused.isEmpty();
    }

    private void pause(long pos) {
        if (paused.add(pos)) {
            queue.add(pos);
        }
    }

    boolean sleeping(long pos) {
        return !paused.isEmpty() && paused.contains(pos);
    }

    /** Preserve the maximum and every face. On waking, even a low receiver needs its
     * initial callback if the first solve after load was held back. */
    boolean defer(long pos, Long2IntOpenHashMap inputs, Long2IntOpenHashMap next, LongOpenHashSet fresh) {
        if (sleeping(pos)) {
            if (inputs.containsKey(pos)) {
                next.put(pos, inputs.get(pos));
            }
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
        // Receivers supplied by another mod have their own save format.
        return timer == null ? edges.get(pos) : timer.boundary;
    }

    private static void write(World world, long pos, int mask) {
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
                    return;
                }
                timer.boundary = mask;
            }
        }
        BlockEntities.markChanged(world, x, y, z);
    }
}
