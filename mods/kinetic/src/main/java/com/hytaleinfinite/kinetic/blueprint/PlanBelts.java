package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.belt.Belt;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.BeltChange;
import com.hytaleinfinite.kinetic.belt.BeltPath;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.blueprint.BlueprintPlan.Cell;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Store only paid shafts and the order in which a single connector joins them. */
final class PlanBelts {
    private PlanBelts() {}

    static final String ITEM = BeltBuilder.ITEM;
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String PREFIX = "B:";
    private static final int MAX_SPAN = 256;

    static boolean marked(String id, String note) { return SHAFT.equals(id) && note.startsWith(PREFIX); }
    static boolean marked(Cell cell) { return marked(cell.item(), cell.settings()); }

    static final class Capture {
        private final Map<BeltPath, int[]> lines = new HashMap<>();
        private int positions;
        int discarded;
        long firstDiscard;

        boolean add(World world, List<Cell> cells, Belt belt, int x, int y, int z, int dx, int dy, int dz) {
            var path = belt.path(world, x, y, z);
            int i = belt.index();
            if (path == null || path.length() > MAX_SPAN || i < 0 || i >= path.length()
                    || path.block(i) != BlockPos.pack(x, y, z)
                    || (belt.kind() == Belt.Kind.START) != (i == 0)
                    || (belt.kind() == Belt.Kind.END) != (i == path.length() - 1)
                    || !BlockMotion.intact(world, path.block(i))) return false;
            int[] parts = lines.get(path);
            if (parts == null) {
                positions += path.length();
                if (positions > BlueprintPlan.MAX_BLOCKS) return false;
                parts = new int[path.length()];
                Arrays.fill(parts, -1);
                lines.put(path, parts);
            }
            if (parts[i] != -1) return false;
            parts[i] = belt.kind().hasShaft() ? cells.size() : -2;
            if (parts[i] >= 0) cells.add(new Cell(dx, dy, dz, SHAFT, RotationTuple.get(Blocks.rotationFacing(path.shaft()))));
            return true;
        }

        /** Missing parts include both clipped endpoints and a gap in the middle. */
        int finish(List<Cell> cells, Set<String> palette) {
            if (positions > BlueprintPlan.MAX_BLOCKS) return -1;
            // Drop a damaged strand as a unit. Compact shaft indexes before writing the remaining notes.
            var removed = new BitSet();
            for (var it = lines.entrySet().iterator(); it.hasNext();) {
                var entry = it.next();
                if (Arrays.stream(entry.getValue()).noneMatch(p -> p == -1)) continue;
                for (int p : entry.getValue()) {
                    if (p >= 0) removed.set(p);
                    if (p != -1 && discarded++ == 0) firstDiscard = entry.getKey().block(0);
                }
                it.remove();
            }
            if (!removed.isEmpty()) {
                int[] newIndex = new int[cells.size()];
                int end = 0;
                for (int i = 0; i < cells.size(); i++) {
                    if (removed.get(i)) continue;
                    newIndex[i] = end;
                    cells.set(end++, cells.get(i));
                }
                cells.subList(end, cells.size()).clear();
                for (var line : lines.values()) {
                    for (int i = 0; i < line.length; i++) if (line[i] >= 0) line[i] = newIndex[line[i]];
                }
            }
            if (lines.isEmpty()) return 0;
            palette.add(SHAFT);
            palette.add(ITEM);
            int bytes = 0;
            for (var line : lines.values()) {
                if (line[0] < 0 || line[line.length - 1] < 0) return -1;
                var note = new StringJoiner(",", PREFIX, "");
                for (int i = 1; i < line.length; i++) {
                    if (line[i] == -1) return -1;
                    if (line[i] >= 0) note.add(Integer.toString(line[i]));
                }
                var c = cells.get(line[0]);
                cells.set(line[0], new Cell(c.x(), c.y(), c.z(), SHAFT, c.rotation(), note.toString()));
                bytes += note.length();
            }
            return bytes;
        }
    }

    private static Direction axis(Cell cell) {
        return Direction.of(Blocks.rotate(cell.rotation(), 0, 1, 0).absolute());
    }

    /** Run after rotation and reflection. A layout interleaves the copies at each source index. */
    static boolean expand(List<Cell> cells, int copies) {
        int anchors = cells.size();
        int positions = 0;
        for (int first = 0; first < anchors; first++) {
            var start = cells.get(first);
            if (!marked(start)) continue;
            var numbers = start.settings().substring(PREFIX.length()).split(",", -1);
            if (numbers.length >= MAX_SPAN) return false;
            int[] indexes = new int[numbers.length + 1];
            indexes[0] = first;
            for (int i = 0; i < numbers.length; i++) {
                int index;
                try {
                    index = Integer.parseInt(numbers[i]);
                } catch (NumberFormatException malformed) {
                    return false;
                }
                if (index < 0 || index >= anchors / copies) return false;
                indexes[i + 1] = index * copies + first % copies;
            }
            var end = cells.get(indexes[indexes.length - 1]);
            var delta = new Vector3i(end.x() - start.x(), end.y() - start.y(), end.z() - start.z());
            int length = Math.max(Math.abs(delta.x), Math.max(Math.abs(delta.y), Math.abs(delta.z)));
            var shaft = axis(start);
            if (shaft == null || length == 0 || length >= MAX_SPAN || delta.get(shaft.axis()) != 0 || delta.y < 0
                    || delta.x % length != 0 || delta.y % length != 0 || delta.z % length != 0
                    || shaft == Direction.UP && delta.x != 0 && delta.z != 0) return false;
            positions += length + 1;
            if (positions > BlueprintPlan.MAX_BLOCKS * copies || cells.size() >= BlueprintPlan.MAX_BLOCKS * copies) return false;
            var path = new BeltPath(start.x(), start.y(), start.z(), delta.x / length, delta.y / length,
                delta.z / length, length + 1, shaft);
            var rotation = BeltBuilder.rotation(path);
            if (rotation == null) return false;
            var pulleys = new BitSet();
            int previous = -1;
            for (int index : indexes) {
                var c = cells.get(index);
                if (!SHAFT.equals(c.item()) || c.belt() != null || index != first && !c.settings().isEmpty()
                        || axis(c) != shaft) return false;
                int i = Math.max(Math.abs(c.x() - start.x()), Math.max(Math.abs(c.y() - start.y()), Math.abs(c.z() - start.z())));
                if (i <= previous || i > length || c.x() != start.x() + i * path.dx()
                        || c.y() != start.y() + i * path.dy() || c.z() != start.z() + i * path.dz()) return false;
                pulleys.set(i);
                cells.set(index, new Cell(c.x(), c.y(), c.z(), SHAFT, c.rotation(), "", new Part(path, pulleys, i)));
                previous = i;
            }
            // Schedule the connector after all shafts, including those later in the drawing.
            cells.add(new Cell(start.x(), start.y(), start.z(), ITEM, rotation, "", new Part(path, pulleys, -1)));
        }
        return true;
    }

    record Part(BeltPath path, BitSet pulleys, int index) {
        boolean connector() { return index < 0; }

        String model(int i) {
            var kind = i == 0 ? Belt.Kind.START : i == path.length() - 1 ? Belt.Kind.END
                : pulleys.get(i) ? Belt.Kind.PULLEY : Belt.Kind.MIDDLE;
            return BeltBuilder.id(path, kind);
        }

        boolean reserve(LongSet used, int width, int depth) {
            for (int i = 1; i < path.length() - 1; i++) {
                if (pulleys.get(i)) continue;
                long y = path.y() + i * path.dy();
                long z = path.z() + i * path.dz();
                if (!used.add((y * depth + z) * width + path.x() + i * path.dx())) return false;
            }
            return true;
        }

        private BeltPath worldPath(Vector3i at) {
            int i = Math.max(0, index);
            return new BeltPath(at.x - i * path.dx(), at.y - i * path.dy(), at.z - i * path.dz(),
                path.dx(), path.dy(), path.dz(), path.length(), path.shaft());
        }

        private Vector3i point(BeltPath run, int i) {
            return new Vector3i(run.x() + i * run.dx(), run.y() + i * run.dy(), run.z() + i * run.dz());
        }

        private boolean segment(World world, BeltPath run, int i) {
            var p = point(run, i);
            if (!BlueprintPlan.loaded(world, p.x, p.y, p.z)) return false;
            var mounted = Belts.at(world, p.x, p.y, p.z);
            return mounted != null && mounted.index() == i && mounted.kind().hasShaft() == pulleys.get(i)
                && run.equals(mounted.path(world, p.x, p.y, p.z));
        }

        boolean matches(World world, Vector3i at) {
            var run = worldPath(at);
            if (!connector()) return BeltBuilder.shaft(world, at) == path.shaft() || segment(world, run, index);
            for (int i = 0; i < path.length(); i++) if (!segment(world, run, i)) return false;
            return true;
        }

        boolean clear(World world, Vector3i at, boolean preview) {
            var run = worldPath(at);
            int limit = BeltBuilder.longest();
            if (run.length() > limit || at.distanceSquared(point(run, run.length() - 1)) >= (long) limit * limit) return false;
            for (int i = 0; i < path.length(); i++) {
                var p = point(run, i);
                if (!BlueprintPlan.loaded(world, p.x, p.y, p.z) || Fluids.fluid(world, p.x, p.y, p.z) != null
                        || !preview && BlockMotion.occupied(world, run.block(i))) return false;
                if (pulleys.get(i) && BeltBuilder.shaft(world, p) == path.shaft() && BlockMotion.intact(world, run.block(i))) continue;
                if (!preview && pulleys.get(i) || Blocks.type(world, p.x, p.y, p.z) != BlockType.EMPTY) return false;
            }
            return true;
        }

        /** Each pulley has its own paid shaft cell before this connector. Even for a future
         * shaft, the hook must explicitly allow converting that shaft at that coordinate. */
        boolean review(World world, Ref<EntityStore> actor, Vector3i at, int i) {
            var run = worldPath(at);
            var p = point(run, i);
            if (!connector() || !BlueprintPlan.loaded(world, p.x, p.y, p.z)
                    || Fluids.fluid(world, p.x, p.y, p.z) != null) return false;
            var type = Blocks.type(world, p.x, p.y, p.z);
            if (type != BlockType.EMPTY && (!pulleys.get(i) || BeltBuilder.shaft(world, p) != path.shaft()
                    || !BlockMotion.intact(world, run.block(i)))) return false;
            BlockType shaft = null;
            if (pulleys.get(i)) {
                shaft = type == BlockType.EMPTY ? BlockType.getAssetMap().getAsset(SHAFT) : type;
                if (shaft == null || shaft.isUnknown()) return false;
            }
            return permitCell(world, actor, new ItemStack(ITEM), p, shaft, BeltBuilder.rotation(run), true);
        }

        @Nullable BeltChange prepare(World world, Vector3i at) {
            if (!clear(world, at, false)) return null;
            var change = BeltChange.connect(world, worldPath(at), pulleys);
            return change.refusal() == null ? change : null;
        }
    }

    /** Every shaft is being converted in place. Ask for both old and new block permissions. */
    static boolean permit(World world, Ref<EntityStore> player, ItemStack unit, BeltChange change) {
        for (var entry : change.after().entrySet()) {
            long pos = entry.getKey();
            var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            BlockType before = null;
            if (!change.before().get(pos).empty()) {
                before = Blocks.type(world, at.x, at.y, at.z);
                if (before == null) return false;
            }
            if (!permitCell(world, player, unit, at, before, entry.getValue().rotation(), false)) return false;
        }
        return true;
    }

    private static boolean permitCell(World world, Ref<EntityStore> player, ItemStack unit, Vector3i at,
                                      @Nullable BlockType shaft, RotationTuple rotation, boolean preview) {
        if (!player.isValid() || rotation == null) return false;
        if (shaft != null) {
            var broken = new BreakBlockEvent(world.getChunkStore(), unit, new Vector3i(at), shaft);
            try {
                player.getStore().invoke(player, broken);
                if (!player.isValid() || broken.isCancelled() || !at.equals(broken.getTargetBlock())
                        || broken.getBlockType() != shaft || !unit.equals(broken.getItemInHand())) return false;
            } finally {
                if (preview) broken.setCancelled(true);
            }
        }
        var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(at), rotation);
        try {
            LiveMirror.generated(player, event);
            return player.isValid() && !event.isCancelled() && at.equals(event.getTargetBlock())
                && rotation.equals(event.getRotation()) && unit.equals(event.getItemInHand());
        } finally {
            if (preview) event.setCancelled(true);
        }
    }
}
