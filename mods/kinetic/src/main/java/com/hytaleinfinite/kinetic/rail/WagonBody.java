package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The paid building blocks of one wagon, kept in the axes in which the player built them. */
public final class WagonBody {
    static final int LIMIT = 2048;
    static final int SPAN = 128;

    public record Part(int dx, int dy, int dz, String id, int rotation, ItemStack item) {
        /** Stable across reversals, turns and partial set-downs that compact the carried list. */
        long local() { return pack(dx, dy, dz); }

        long at(long pivot, int turns) {
            return switch (turns) {
                case 1 -> offset(pivot, dz, dy, -dx);
                case 2 -> offset(pivot, -dx, dy, -dz);
                case 3 -> offset(pivot, -dz, dy, dx);
                default -> offset(pivot, dx, dy, dz);
            };
        }

        int turned(int turns) {
            if (turns == 0) return rotation;
            var r = RotationTuple.get(rotation);
            return RotationTuple.of(r.yaw().add(Rotation.ofDegrees(90 * turns)), r.pitch(), r.roll()).index();
        }
    }

    private final Direction forward;
    private final List<Part> carried;
    final List<Part> doors;
    private long[][] shapes, swings;
    private List<Part> crewPositions;
    final List<Part> layout;
    private final int[] edges;
    private final BitSet inWorld;
    // Count only. A part still in the world after an interrupted rollback must never be paid out twice.
    final int standing;

    WagonBody(Direction forward, List<Part> layout, int[] edges, int legacyMask) {
        this(forward, layout, edges, fromMask(legacyMask));
    }

    private static BitSet fromMask(int mask) {
        return BitSet.valueOf(new long[] {Integer.toUnsignedLong(mask)});
    }

    private WagonBody(Direction forward, List<Part> layout, int[] edges, BitSet standingCells) {
        this.forward = forward;
        this.layout = List.copyOf(layout);
        this.edges = edges.clone();
        this.inWorld = (BitSet) standingCells.clone();
        this.standing = inWorld.cardinality();
        if (standing == 0) carried = this.layout;
        else {
            var stored = new ArrayList<Part>(layout.size());
            for (int i = 0; i < layout.size(); i++) {
                if (!inWorld.get(i)) stored.add(layout.get(i));
            }
            carried = List.copyOf(stored);
        }
        doors = carried.stream().filter(p -> TrainDoors.panel(p.id())).toList();
    }

    long[] shape(int index, RailWorkshopCargo cargo) {
        var part = carried.get(index);
        return cargo != null && CoachFittings.projects(part.id) && cargo.active(part) ? swing(index) : shape(index);
    }

    long[] swing(int index) {
        if (swings == null) swings = new long[carried.size()][];
        var p = carried.get(index);
        if (swings[index] == null) swings[index] = WagonFurniture.swing(p.id, p.rotation);
        return swings[index];
    }

    long[] shape(int index) {
        if (shapes == null) shapes = new long[carried.size()][];
        if (shapes[index] == null) {
            Part part = carried.get(index);
            shapes[index] = WagonFurniture.shape(part.id, part.rotation);
        }
        return shapes[index];
    }

    /** Use glue on the rail under a parked wagon. Returns a count, zero for no wagon, or a refusal code. */
    public static int attach(World world, long railPos, boolean release) {
        return CartWorks.attach(world, railPos, release);
    }

    /** Local offsets survive a reversal, body rotation and a transfer to a different track. */
    List<Part> crewPositions() {
        if (crewPositions != null) return crewPositions;
        var behind = new java.util.HashSet<Long>();
        for (var part : carried) {
            if (!RailSeat.CAB.equals(part.id())) continue;
            var face = RailSeat.face(RotationTuple.get(part.rotation()));
            if (face.dy == 0) behind.add(offset(part.local(), face.opposite()));
        }
        crewPositions = behind.isEmpty() ? List.of() : carried.stream()
            .filter(p -> (RailRiders.isChair(p.id()) || RailWorkshopCargo.BURNER.equals(p.id()))
                && behind.contains(p.local())).toList();
        return crewPositions;
    }

    public List<Part> parts() { return carried; }
    public Direction forward() { return forward; }
    int[] bonds() { return edges.clone(); }

    /** Glued parts are first. Single fittings follow their support in parent-before-child order. */
    int glued() {
        // With no glue, only the pivot is structural. The remaining cells must be supported fittings.
        int n = 1;
        for (int index : edges) n = Math.max(n, index + 1);
        return n;
    }
    BitSet standingCells() { return (BitSet) inWorld.clone(); }

    WagonBody withStanding(BitSet cells) {
        return new WagonBody(forward, layout, edges, cells);
    }

    /** Changing which end leads cannot turn the physical body around. */
    WagonBody reversed() {
        return new WagonBody(forward.opposite(), layout, edges, inWorld);
    }

    int turns(Direction travel) {
        if (travel == forward) return 0;
        if (travel == forward.opposite()) return 2;
        return forward.dz * travel.dx - forward.dx * travel.dz > 0 ? 1 : 3;
    }

    static boolean inside(int x, int y, int z) {
        return x > -SPAN && x < SPAN && z > -SPAN && z < SPAN && y >= 1 && y <= SPAN;
    }

    /** Measure across both sides of the pivot, including structures made by joining smaller selections. */
    static final class Bounds {
        private int minX, maxX, minZ, maxZ;

        boolean include(int dx, int dy, int dz) {
            if (!inside(dx, dy, dz)) return false;
            minX = Math.min(minX, dx);
            maxX = Math.max(maxX, dx);
            minZ = Math.min(minZ, dz);
            maxZ = Math.max(maxZ, dz);
            return maxX - minX < SPAN && maxZ - minZ < SPAN;
        }
    }

    /** A disconnected, incomplete or duplicated graph must never be lifted. */
    boolean complete() {
        int count = layout.size();
        int bonded = glued();
        if (bonded > count || count > LIMIT || forward.dy != 0 || inWorld.length() > count
                || edges.length < (bonded - 1) * 2 || edges.length > bonded * 6 || edges.length % 2 != 0) return false;
        var cells = new LongOpenHashSet(count);
        var bounds = new Bounds();
        for (var p : layout) {
            if (!bounds.include(p.dx, p.dy, p.dz) || p.rotation < 0 || p.rotation >= RotationTuple.VALUES.length) return false;
            if (cells.size() >= bonded) {
                var type = BlockType.getAssetMap().getAsset(p.id);
                if (type == null || !BlockMotion.backed(type, RotationTuple.get(p.rotation), p.local(), cells::contains))
                    return false;
            }
            if (!cells.add(p.local())) return false;
        }
        if (!cells.contains(pack(0, 1, 0))) return false;

        // A cell has at most six face neighbours. Check each undirected edge once, including cycles.
        int[] adjacent = new int[count * 6], degree = new int[count];
        for (int i = 0; i < edges.length; i += 2) {
            int a = edges[i], b = edges[i + 1];
            if (a < 0 || b < 0 || a >= count || b >= count || degree[a] >= 6 || degree[b] >= 6) return false;
            Part u = layout.get(a), v = layout.get(b);
            if (Math.abs(u.dx - v.dx) + Math.abs(u.dy - v.dy) + Math.abs(u.dz - v.dz) != 1) return false;
            for (int j = 0; j < degree[a]; j++) if (adjacent[6 * a + j] == b) return false;
            adjacent[6 * a + degree[a]++] = b;
            adjacent[6 * b + degree[b]++] = a;
        }
        int[] queue = new int[count];
        var visited = new BitSet(count);
        visited.set(0);
        int reached = 1;
        for (int i = 0; i < reached; i++) {
            int node = queue[i];
            for (int j = 0; j < degree[node]; j++) {
                int neighbour = adjacent[6 * node + j];
                if (visited.get(neighbour)) continue;
                visited.set(neighbour);
                queue[reached++] = neighbour;
            }
        }
        return reached == bonded;
    }

    /** Registry names survive changing numeric asset indices. No world coordinates or entity refs are saved. */
    static final class Saved {
        static final BuilderCodec<Saved> CODEC = BuilderCodec.builder(Saved.class, Saved::new)
            .documentation("The structure carried by a freight wagon.")
            .append(new KeyedCodec<>("Forward", Codec.INTEGER), (s, v) -> s.forward = v, s -> s.forward)
            .documentation("The original direction corresponding to forward travel.").add()
            .append(new KeyedCodec<>("Cells", Codec.INT_ARRAY), (s, v) -> s.cells = v, s -> s.cells)
            .documentation("Offset X, Y, Z and block orientation per piece.").add()
            .append(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY), (s, v) -> s.names = v, s -> s.names)
            .documentation("Exact block and return item per piece.").add()
            .append(new KeyedCodec<>("Edges", Codec.INT_ARRAY), (s, v) -> s.edges = v, s -> s.edges)
            .documentation("Pairs of piece indices joined by glue.").add()
            .append(new KeyedCodec<>("Standing", Codec.INTEGER), (s, v) -> s.standing = v, s -> s.standing)
            .documentation("Original mask of the first 32 slots already in the world.").add()
            .append(new KeyedCodec<>("StandingSlots", Codec.INT_ARRAY), (s, v) -> s.slots = v, s -> s.slots)
            .documentation("Additional indices already placed during interrupted restoration.").add()
            .build();

        int forward = -1, standing;
        int[] cells = {}, edges = {}, slots = {};
        String[] names = {};

        Saved() {}

        Saved(WagonBody body) {
            forward = body.forward.ordinal();
            long[] words = body.inWorld.toLongArray();
            standing = words.length == 0 ? 0 : (int) words[0];
            slots = body.inWorld.stream().filter(i -> i >= Integer.SIZE).toArray();
            edges = body.bonds();
            cells = new int[4 * body.layout.size()];
            names = new String[2 * body.layout.size()];
            int i = 0, j = 0;
            for (Part part : body.layout) {
                cells[i++] = part.dx;
                cells[i++] = part.dy;
                cells[i++] = part.dz;
                cells[i++] = part.rotation;
                names[j++] = part.id;
                names[j++] = part.item.getItemId();
            }
        }

        WagonBody read() {
            if (forward < 0 || forward >= Direction.ALL.length || cells.length % 4 != 0
                    || cells.length > 4 * LIMIT || names.length != cells.length / 2
                    || edges.length > 6 * LIMIT || slots.length > LIMIT - Integer.SIZE) {
                throw new IllegalArgumentException("Invalid wagon body dimensions");
            }
            BitSet placed = fromMask(standing);
            for (int slot : slots) {
                if (slot < Integer.SIZE || slot >= cells.length / 4 || placed.get(slot)) {
                    throw new IllegalArgumentException("Invalid wagon restoration index");
                }
                placed.set(slot);
            }
            var parts = new ArrayList<Part>(cells.length / 4);
            for (int i = 0; i < cells.length; i += 4) {
                parts.add(new Part(cells[i], cells[i + 1], cells[i + 2], names[i / 2], cells[i + 3],
                    new ItemStack(names[i / 2 + 1], WagonAssembly.quantity(BlockType.getAssetMap().getAsset(names[i / 2])))));
            }
            var body = new WagonBody(Direction.ALL[forward], parts, edges, placed);
            if (!body.complete()) throw new IllegalArgumentException("Invalid wagon body layout");
            return body;
        }
    }
}
