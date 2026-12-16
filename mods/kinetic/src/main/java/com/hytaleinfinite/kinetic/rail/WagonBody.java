package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The paid building blocks of one wagon, kept in the axes in which the player built them. */
public final class WagonBody {
    static final int LIMIT = 32;

    public record Part(int dx, int dy, int dz, String id, int rotation, ItemStack item) {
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
    final List<Part> layout;
    private final int[] edges;
    // Normally zero. Even if a rollback itself failed, a block still in the world is never paid out twice.
    final int standing;

    WagonBody(Direction forward, List<Part> layout, int[] edges, int standing) {
        this.forward = forward;
        this.layout = List.copyOf(layout);
        this.edges = edges.clone();
        this.standing = standing;
        if (standing == 0) carried = this.layout;
        else {
            var stored = new ArrayList<Part>();
            for (int i = 0; i < layout.size(); i++) {
                if ((standing & (1 << i)) == 0) stored.add(layout.get(i));
            }
            carried = List.copyOf(stored);
        }
    }

    /** Use glue on the rail under a parked wagon. Returns a count, zero for no wagon, or a refusal code. */
    public static int attach(World world, long railPos, boolean release) {
        return WagonAssembly.apply(world, railPos, release);
    }

    public List<Part> parts() { return carried; }
    public Direction forward() { return forward; }
    int[] bonds() { return edges.clone(); }

    /** Changing which end leads cannot turn the physical body around. */
    WagonBody reversed() {
        return new WagonBody(forward.opposite(), layout, edges, standing);
    }

    int turns(Direction travel) {
        if (travel == forward) return 0;
        if (travel == forward.opposite()) return 2;
        return forward.dz * travel.dx - forward.dx * travel.dz > 0 ? 1 : 3;
    }

    static boolean inside(int x, int y, int z) {
        return x >= -2 && x <= 2 && z >= -2 && z <= 2 && y >= 1 && y <= 4;
    }

    /** A disconnected, incomplete or duplicated graph must never be lifted. */
    boolean complete() {
        int count = layout.size();
        if (count < 2 || count > LIMIT || forward.dy != 0 || edges.length < (count - 1) * 2
                || edges.length > count * 6 || edges.length % 2 != 0) return false;
        var cells = new HashSet<Long>();
        for (var p : layout) {
            if (!inside(p.dx, p.dy, p.dz) || !cells.add(pack(p.dx, p.dy, p.dz))
                    || p.rotation < 0 || p.rotation >= RotationTuple.VALUES.length) return false;
        }
        if (!cells.contains(pack(0, 1, 0))) return false;
        int[] adjacent = new int[count];
        for (int i = 0; i < edges.length; i += 2) {
            int a = edges[i], b = edges[i + 1];
            if (a < 0 || b < 0 || a >= count || b >= count || (adjacent[a] & (1 << b)) != 0) return false;
            Part u = layout.get(a), v = layout.get(b);
            if (Math.abs(u.dx - v.dx) + Math.abs(u.dy - v.dy) + Math.abs(u.dz - v.dz) != 1) return false;
            adjacent[a] |= 1 << b;
            adjacent[b] |= 1 << a;
        }
        int visited = 0, next = 1;
        while (next != 0) {
            int node = Integer.numberOfTrailingZeros(next);
            visited |= 1 << node;
            next = (next | adjacent[node]) & ~visited;
        }
        return Integer.bitCount(visited) == count && (standing & ~visited) == 0;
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
            .documentation("Slots already in the world during interrupted restoration.").add()
            .build();

        int forward = -1, standing;
        int[] cells = {}, edges = {};
        String[] names = {};

        Saved() {}

        Saved(WagonBody body) {
            forward = body.forward.ordinal();
            standing = body.standing;
            edges = body.edges;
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
                    || cells.length > 4 * LIMIT || names.length != cells.length / 2) {
                throw new IllegalArgumentException("Invalid wagon body dimensions");
            }
            var parts = new ArrayList<Part>();
            for (int i = 0; i < cells.length; i += 4) {
                parts.add(new Part(cells[i], cells[i + 1], cells[i + 2], names[i / 2], cells[i + 3],
                    new ItemStack(names[i / 2 + 1], 1)));
            }
            var body = new WagonBody(Direction.ALL[forward], parts, edges, standing);
            if (!body.complete()) throw new IllegalArgumentException("Invalid wagon body layout");
            return body;
        }
    }
}
