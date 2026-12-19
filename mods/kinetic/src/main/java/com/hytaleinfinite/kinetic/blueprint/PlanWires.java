package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.BlueprintPlan.Cell;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One surveyed anchor, up to six independently paid faces. Save both masks in world axes. */
final class PlanWires {
    static final String SURFACE = "Signals_Surface_Wire";
    private static final String WIRE = "Signals_Wire", PREFIX = "W:";
    private PlanWires() {}

    @Nullable static String capture(World world, Vector3i at) {
        var provider = WireFaces.provider();
        var state = provider == null ? null : provider.read(world, at);
        return state == null || state.faces() == 0 ? null : note(state.faces(), state.ordinary());
    }

    private static String note(int faces, int ordinary) { return PREFIX + (faces | ordinary << 6); }
    private static int mask(String note) { return Integer.parseInt(note.substring(PREFIX.length())); }
    private static int bit(Direction side) { return 1 << side.ordinal(); }
    private static Direction side(Cell cell) { return Direction.DOWN.toWorld(cell.rotation()); }

    static boolean valid(String note) {
        if (note.length() < 3 || note.length() > 6 || !note.startsWith(PREFIX)) return false;
        try {
            int packed = mask(note), faces = packed & 63, plain = packed >>> 6;
            return faces != 0 && (plain & ~faces) == 0 && note.equals(note(faces, plain));
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    static String orient(String note, int turns, int axis) {
        int packed = mask(note);
        UnaryOperator<Direction> transform = d -> {
            for (int i = 0; i < turns; i++) d = Direction.of(d.dz, d.dy, -d.dx);
            return switch (axis) {
                case 1 -> Direction.of(-d.dx, d.dy, d.dz);
                case 2 -> Direction.of(d.dx, d.dy, -d.dz);
                case 3 -> Direction.of(d.dx, -d.dy, d.dz);
                default -> d;
            };
        };
        return note(Direction.turnMask(packed & 63, transform), Direction.turnMask(packed >>> 6, transform));
    }

    static boolean face(Cell cell) {
        return cell.mount() && (WIRE.equals(cell.item()) || SURFACE.equals(cell.item())) && cell.settings().startsWith(PREFIX);
    }

    static boolean first(Cell cell) {
        return face(cell) && Integer.lowestOneBit(mask(cell.settings()) & 63) == bit(side(cell));
    }

    static void count(Cell cell, Map<String, Integer> counts) {
        int packed = mask(cell.settings());
        int plain = Integer.bitCount(packed >>> 6), special = Integer.bitCount(packed & 63) - plain;
        if (plain > 0) counts.merge(WIRE, plain, Integer::sum);
        if (special > 0) counts.merge(SURFACE, special, Integer::sum);
    }

    /** Backing blocks can lie above or behind the anchor. Fit all wires after the supporting structure. */
    @Nullable static List<PlanBonds.Face> expand(List<Cell> cells, int copies, List<PlanBonds.Face> bonds) {
        if (cells.stream().noneMatch(c -> SURFACE.equals(c.item()) && !c.mount())) return bonds;
        int[] index = new int[cells.size()];
        var ordered = new ArrayList<Cell>(cells.size());
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (SURFACE.equals(cell.item()) && !cell.mount()) continue;
            index[i] = ordered.size();
            ordered.add(cell);
        }
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (!SURFACE.equals(cell.item()) || cell.mount()) continue;
            if (!valid(cell.settings())) return null;
            int packed = mask(cell.settings());
            if (ordered.size() + Integer.bitCount(packed & 63) > BlueprintPlan.MAX_BLOCKS * copies) return null;
            index[i] = ordered.size();
            for (Direction d : Direction.ALL) {
                if ((packed & bit(d)) == 0) continue;
                var item = ((packed >>> 6) & bit(d)) == 0 ? SURFACE : WIRE;
                var rotation = RotationTuple.get(Blocks.rotationFacing(d.opposite()));
                ordered.add(new Cell(cell.x(), cell.y(), cell.z(), item, rotation, cell.settings(), null, true));
            }
        }
        cells.clear();
        cells.addAll(ordered);
        if (bonds.isEmpty()) return bonds;
        var result = new ArrayList<PlanBonds.Face>(bonds.size());
        for (var pair : bonds) {
            int a = index[pair.a()], b = index[pair.b()];
            result.add(new PlanBonds.Face(Math.min(a, b), Math.max(a, b)));
        }
        return List.copyOf(result);
    }

    static boolean matches(World world, Cell cell, Vector3i at) {
        var provider = WireFaces.provider();
        var state = provider == null ? null : provider.read(world, at);
        int bit = bit(side(cell));
        return state != null && (state.faces() & bit) != 0 && ((state.ordinary() & bit) != 0) == WIRE.equals(cell.item());
    }

    static boolean clear(World world, Cell cell, Vector3i at, boolean preview) {
        var provider = WireFaces.provider();
        var state = provider == null ? null : provider.read(world, at);
        if (state == null) return false;
        int packed = mask(cell.settings()), existing = state.faces();
        if ((existing & ~packed) != 0 || (existing & (packed >>> 6)) != state.ordinary()
                || (existing & bit(side(cell))) != 0) return false;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (existing == 0 ? !BlockMotion.clear(world, pos) : !BlockMotion.intact(world, pos)) return false;
        return preview || provider.supported(world, at, side(cell));
    }

    static boolean fit(World world, Cell cell, Vector3i at) {
        var provider = WireFaces.provider();
        return provider != null && clear(world, cell, at, false) && provider.fit(world, at, side(cell), cell.item());
    }
}
