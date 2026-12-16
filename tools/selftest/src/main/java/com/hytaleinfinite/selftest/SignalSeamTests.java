package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.SignalBoundary;
import com.hytaleinfinite.signals.SignalBoundary.Line;
import com.hytaleinfinite.signals.SignalBoundary.Ports;
import com.hytaleinfinite.signals.SignalHistory;
import com.hytaleinfinite.signals.SignalNetwork;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonString;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Replay section arrival orders and orientations independently of the running world's tick rate. */
final class SignalSeamTests {
    private static final int MASK = ChunkUtil.SIZE_MASK;
    private final SelfTest test;

    SignalSeamTests(SelfTest test) {
        this.test = test;
    }

    private static long section(long cell) {
        return pack(x(cell) & ~MASK, y(cell) & ~MASK, z(cell) & ~MASK);
    }

    private static final class Grid implements SignalBoundary.Grid {
        final Long2IntOpenHashMap saved = new Long2IntOpenHashMap();
        final LongOpenHashSet missing = new LongOpenHashSet();
        final LongOpenHashSet waiting = new LongOpenHashSet();
        final LongOpenHashSet cubes = new LongOpenHashSet();
        public boolean loaded(long pos) { return !missing.contains(section(pos)); }
        public boolean awaiting(long pos) { return waiting.contains(pos); }
        public boolean conducts(long pos) { return loaded(pos) && cubes.contains(pos); }
        public boolean clear(long pos) { return loaded(pos) && !cubes.contains(pos); }
        public boolean step(long support, long overhead) { return conducts(support) && clear(overhead); }
        public void save(long pos, int mask) { saved.put(pos, mask); }
    }

    private static int bit(Direction face) { return 1 << face.ordinal(); }

    void run() {
        for (Direction face : Direction.ALL) {
            for (int seam : new int[] {-64, 0, 96}) {
                int first = face.sign() > 0 ? seam - 1 : seam;
                long origin = pack(face.dx == 0 ? 10 : first, face.dy == 0 ? 73 : first, face.dz == 0 ? -20 : first);
                test.expect(path(origin, face), "both arrival orders and a real removal at " + face + " edge " + seam);
            }
            for (Direction up : Direction.ALL) {
                if (face.axis() != up.axis()) {
                    test.expect(bends(face, up), "a roof breaks only the climb and a blocked elbow stays isolated "
                        + face + " toward " + up);
                }
            }
            test.expect(channels(face), "coloured, plain, bundled and closed terminals stay isolated toward " + face);
        }
        test.expect(corner(), "a powered elbow can lose only its intermediate section and return as air");
        test.expect(longPath(), "two sleeping ends hold one long circuit without affecting an identical world");
        test.expect(history(), "saved external contacts retain valid faces and reject corrupt rows independently");
        test.expect(clock(), "a held countdown keeps its release sample over repeated rate changes and reloads");
    }

    private static long edge(Direction side) {
        return pack(16 + (side.dx > 0 ? 15 : side.dx * 16), 80 + (side.dy > 0 ? 15 : side.dy * 16),
            -16 + (side.dz > 0 ? 15 : side.dz * 16));
    }

    private static boolean bends(Direction side, Direction up) {
        long low = edge(side), tread = offset(low, side), high = offset(tread, up), roof = offset(low, up);
        var grid = new Grid();
        var graph = new SignalBoundary();
        var wire = new Ports(63, 63, 0, bit(up.opposite()), 0, 0);
        graph.update(low, wire, 0);
        graph.update(high, wire, 0);
        grid.cubes.add(tread);
        graph.rebuild(grid);
        if (grid.saved.get(low) == 0 || grid.saved.get(high) == 0) return false;
        grid.cubes.add(roof);
        graph.rebuild(grid);
        if (grid.saved.get(low) != 0 || grid.saved.get(high) != 0) return false;
        graph.update(high, null, 0);
        grid.missing.add(section(high));
        graph.rebuild(grid);
        if (graph.sleeping(low)) return false;
        grid.missing.clear();
        long other = offset(tread, up.opposite());
        graph.update(other, new Ports(63, 63, 0, bit(side.opposite()), 0, 0), 0);
        graph.rebuild(grid);
        if (grid.saved.get(low) != 0 || grid.saved.get(other) != 0) return false;
        grid.cubes.remove(tread);
        graph.rebuild(grid);
        return grid.saved.get(low) != 0 && grid.saved.get(other) != 0;
    }

    private static boolean channels(Direction side) {
        long a = edge(side), b = offset(a, side);
        int mount = bit(side.dy == 0 ? DOWN : WEST);
        Ports plain = new Ports(63, 63, 0, mount, 0, 0);
        Ports red = new Ports(63, 63, 0, mount, 15, 0);
        Ports blue = new Ports(63, 63, 0, mount, 12, 0);
        Ports bundle = new Ports(63, 63, 0, mount, 0, 0, 0, Line.BUNDLE);
        Ports tap = new Ports(bit(side.opposite()), bit(side), 0, mount, 0, 0, 0, Line.SELECTOR);
        Ports closed = new Ports(0, 0, 0, mount, 0, 0, 0, Line.ROUTED);
        return !crosses(a, b, red, blue) && !crosses(a, b, plain, bundle)
            && !crosses(a, b, plain, tap) && !crosses(a, b, tap, red) && !crosses(a, b, plain, closed)
            && crosses(a, b, red, red) && crosses(a, b, red, bundle) && crosses(a, b, bundle, tap)
            && crosses(a, b, tap, plain) && crosses(a, b, red, plain);
    }

    private static boolean crosses(long a, long b, Ports from, Ports to) {
        var grid = new Grid();
        var graph = new SignalBoundary();
        graph.update(a, from, 0);
        graph.update(b, to, 0);
        graph.rebuild(grid);
        return grid.saved.get(a) != 0 && grid.saved.get(b) != 0;
    }

    private static boolean path(long edge, Direction face) {
        long peer = offset(edge, face);
        long start = offset(edge, face.opposite());
        int mounting = bit(face.dy == 0 ? DOWN : SOUTH);
        Ports wire = new Ports(63, 63, 0, mounting, 0, 0);
        var grid = new Grid();
        var graph = new SignalBoundary();
        graph.update(start, wire, 0);
        graph.update(edge, wire, 0);
        graph.update(peer, wire, 0);
        graph.rebuild(grid);
        if (grid.saved.get(edge) != bit(face) || grid.saved.get(peer) != bit(face.opposite())) return false;
        var resumed = new SignalBoundary();
        grid.missing.add(section(edge));
        resumed.update(peer, wire, grid.saved.get(peer));
        resumed.rebuild(grid);
        if (!resumed.sleeping(peer)) return false;
        grid.missing.clear();
        grid.waiting.add(edge);
        resumed.rebuild(grid);
        if (!resumed.sleeping(peer)) return false;
        grid.waiting.clear();
        resumed.update(edge, wire, grid.saved.get(edge));
        resumed.rebuild(grid);
        if (resumed.sleeping(peer)) return false;
        grid.missing.add(section(peer));
        graph.update(peer, null, 0);
        graph.rebuild(grid);
        if (!graph.sleeping(start) || !graph.sleeping(edge)) return false;
        grid.missing.clear();
        graph.rebuild(grid);
        return !graph.sleeping(start) && !graph.sleeping(edge) && grid.saved.get(edge) == 0;
    }

    private static boolean corner() {
        var grid = new Grid();
        var graph = new SignalBoundary();
        long a = pack(-1, 77, -1), mid = offset(a, EAST), b = offset(mid, SOUTH);
        graph.update(a, new Ports(0, bit(EAST), bit(EAST)), 0);
        graph.update(b, new Ports(bit(NORTH), 0, 0), 0);
        grid.cubes.add(mid);
        graph.rebuild(grid);
        if (grid.saved.get(a) == 0 || grid.saved.get(b) == 0) return false;
        grid.missing.add(section(offset(a, SOUTH)));
        graph.rebuild(grid);
        if (graph.sleeping(a) || graph.sleeping(b)) return false;
        grid.missing.clear();
        grid.missing.add(section(mid));
        graph.rebuild(grid);
        if (!graph.sleeping(a) || !graph.sleeping(b)) return false;
        grid.cubes.clear();
        grid.missing.clear();
        graph.rebuild(grid);
        return !graph.sleeping(a) && !graph.sleeping(b) && grid.saved.get(a) == 0 && grid.saved.get(b) == 0;
    }

    private static boolean longPath() {
        var grid = new Grid();
        var a = new SignalBoundary();
        var b = new SignalBoundary();
        var wire = new Ports(63, 63, 0, bit(DOWN), 0, 0);
        long left = pack(-1025, 80, 80), right = pack(1024, 80, 80), center = pack(0, 80, 80);
        for (int i = -1025; i <= 1024; i++) {
            a.update(pack(i, 80, 80), wire, 0);
            b.update(pack(-i - 1, 80, 80), wire, 0);
        }
        a.rebuild(grid);
        b.rebuild(new Grid());
        grid.missing.add(section(left));
        grid.missing.add(section(right));
        a.update(left, null, 0);
        a.update(right, null, 0);
        a.rebuild(grid);
        if (!a.sleeping(center) || b.sleeping(center)) return false;
        grid.missing.remove(section(left));
        a.update(left, wire, grid.saved.get(left));
        a.rebuild(grid);
        if (!a.sleeping(center) || !a.sleeping(left)) return false;
        grid.missing.clear();
        a.update(right, wire, grid.saved.get(right));
        a.rebuild(grid);
        return !a.sleeping(center) && !a.sleeping(left) && !a.sleeping(right);
    }

    private static boolean history() {
        var row = new BsonString(pack(31, 95, -25) + ",0,1,255,Fixture");
        var data = new BsonDocument("Contacts", new BsonArray(List.of(row, new BsonString("bad"),
            new BsonString("5,0,1,15,InvalidFaces"), new BsonString("8,0,1,0,Old"), new BsonString("8,0,2,0,Duplicate"))));
        var copy = SignalHistory.CODEC.decode(data, new ExtraInfo()).clone();
        var rows = SignalHistory.CODEC.encode(copy, new ExtraInfo()).asDocument().getArray("Contacts");
        return rows.size() == 1 && rows.get(0).equals(row);
    }

    private static boolean clock() {
        var clock = new SignalNetwork.Clock();
        int[] rates = {10, 20, 24, 25, 30, 40, 50, 60};
        int elapsed = 0, active = 0, expected = 0;
        Grid grid = new Grid();
        SignalBoundary graph = new SignalBoundary();
        long a = pack(31, 100, 0), b = offset(a, EAST);
        Ports source = new Ports(0, bit(EAST), 0), receiver = new Ports(bit(WEST), 0, 0);
        graph.update(a, source, 0);
        graph.update(b, receiver, 0);
        graph.rebuild(grid);
        for (int tick = 0; tick < 240; tick++) {
            boolean pause = tick % 19 >= 12;
            if (pause) grid.missing.add(section(b));
            else grid.missing.clear();
            if (tick % 19 == 12) graph = new SignalBoundary();
            graph.update(a, source, grid.saved.get(a));
            graph.update(b, pause ? null : receiver, grid.saved.get(b));
            graph.rebuild(grid);
            int rate = rates[tick % rates.length];
            int prior = elapsed;
            elapsed += 600 / rate;
            int count = clock.advance(rate);
            if (!pause) expected += elapsed / 30 - prior / 30;
            if (!graph.sleeping(a)) active += count;
            if (active != expected || graph.sleeping(a) != pause) return false;
        }
        return active > 40;
    }
}
