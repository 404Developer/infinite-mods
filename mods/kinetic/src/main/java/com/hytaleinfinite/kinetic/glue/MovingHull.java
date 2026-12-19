package com.hytaleinfinite.kinetic.glue;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntFunction;
import javax.annotation.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** One rigid assembly. Reuse its colliders and fitted rectangles throughout an interpolated step. */
public final class MovingHull {
    private static final int SPAN = 16;

    public record Cell(int x, int y, int z) {
        public static final Comparator<Cell> ORDER = Comparator.comparingInt(Cell::y)
            .thenComparingInt(Cell::z).thenComparingInt(Cell::x);
    }

    /** Sweep only occupied cells. A long sparse body never allocates its entire enclosing volume. */
    public static void rectangles(List<Box> out, TreeSet<Cell> cubes) {
        while (!cubes.isEmpty()) {
            var first = cubes.pollFirst();
            int x = first.x, y = first.y, z = first.z;
            int width = 1;
            while (width < SPAN && cubes.remove(new Cell(x + width, y, z))) width++;
            int depth = 1;
            while (depth < SPAN && fullRow(cubes, x, y, z + depth, width)) {
                for (int i = 0; i < width; i++) cubes.remove(new Cell(x + i, y, z + depth));
                depth++;
            }
            out.add(new Box(x - .5, y, z - .5, x - .5 + width, y + 1, z - .5 + depth));
        }
    }

    private static boolean fullRow(Set<Cell> cells, int x, int y, int z, int width) {
        for (int i = 0; i < width; i++) if (!cells.contains(new Cell(x + i, y, z))) return false;
        return true;
    }

    private record Surface(Box bounds, @Nullable Vector3d axle) {}

    private final List<Surface> surfaces = new ArrayList<>();
    private final List<MovingContact> contacts = new ArrayList<>();
    final List<MovingUse.Fitting> fittings = new ArrayList<>();
    private final LongOpenHashSet hidden = new LongOpenHashSet();
    private final Vector3d center = new Vector3d();
    private final Quaterniond angle = new Quaterniond();
    private long pivot;
    private long[] cells;
    private String[] names;
    private int[] rotations;
    private Map<Long, Long> levels;
    private boolean chairs;

    public List<Ref<EntityStore>> entities(World world) {
        var refs = new ArrayList<Ref<EntityStore>>();
        for (var contact : contacts) contact.collect(world, refs);
        return List.copyOf(refs);
    }

    boolean carries(long pos) { return hidden.contains(pos); }

    /** Inverse of the contact placement below. A level floor follows its axle without turning. */
    boolean obstructs(Vector3d eye, Vector3d ray, double distance) {
        var inverse = new Quaterniond(angle).conjugate();
        var relative = new Vector3d(eye).sub(center);
        var from = new Vector3d(relative).rotate(inverse).add(0, .5, 0);
        var look = new Vector3d(ray).rotate(inverse);
        for (var surface : surfaces) {
            var axle = surface.axle;
            if (axle == null) {
                if (MovingSight.entry(from, look, surface.bounds) < distance - .0001) return true;
            } else {
                var local = new Vector3d(relative).add(axle).sub(new Vector3d(axle).rotate(angle)).add(0, .5, 0);
                if (MovingSight.entry(local, ray, surface.bounds) < distance - .0001) return true;
            }
        }
        return false;
    }

    public void remove(World world) {
        MovingUse.of(world).release(this);
        hidden.clear();
        fittings.clear();
        for (var contact : contacts) contact.remove(world);
        contacts.clear();
        surfaces.clear();
        cells = null;
        names = null;
        rotations = null;
        levels = null;
    }

    private Vector3d offset(long pos) {
        return new Vector3d(BlockPos.x(pos) - BlockPos.x(pivot), BlockPos.y(pos) - BlockPos.y(pivot),
            BlockPos.z(pos) - BlockPos.z(pivot));
    }

    private void add(Box box, Vector3d delta, @Nullable Vector3d axle) {
        if (box.min.x < box.max.x && box.min.y < box.max.y && box.min.z < box.max.z)
            surfaces.add(new Surface(new Box(box).offset(delta.x - .5, delta.y, delta.z - .5), axle));
    }

    private boolean fit(World world) {
        surfaces.clear();
        chairs = false;
        var cubes = new TreeSet<>(Cell.ORDER);
        for (int i = 0; i < cells.length; i++) {
            var block = BlockType.getAssetMap().getAsset(names[i]);
            if (block == null || block.isUnknown()) return false;
            if (block.getMaterial() != BlockMaterial.Solid) continue;
            long source = cells[i];
            // A two-cell door has a single moving model and one full set of hitboxes.
            if (Blocks.origin(world, BlockPos.x(source), BlockPos.y(source), BlockPos.z(source)) != source) continue;
            if (names[i].startsWith("Kinetic_Seat")) {
                chairs = true;
                if (RailRiders.seated(world, source)) continue;
            }
            var delta = offset(source);
            var axle = levels.get(source);
            var hinge = axle == null ? null : offset(axle);
            var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
            var variant = hit == null ? null : hit.get(rotations[i]);
            var details = variant != null && variant.hasDetailBoxes() ? variant.getDetailBoxes() : null;
            // A passenger chair has nine pieces. Its overall box would seal the open front.
            if (details != null && details.length > 1 && details.length <= 10) {
                for (var detail : details) add(detail, delta, hinge);
                continue;
            }
            var box = variant == null ? Box.UNIT : variant.getBoundingBox();
            if (details != null && details.length == 1) box = details[0];
            if (hinge == null && box.min.equals(Box.UNIT.min) && box.max.equals(Box.UNIT.max))
                cubes.add(new Cell((int) delta.x, (int) delta.y, (int) delta.z));
            else add(box, delta, hinge);
        }
        var tiles = new ArrayList<Box>();
        rectangles(tiles, cubes);
        for (var tile : tiles) surfaces.add(new Surface(tile, null));
        while (contacts.size() > surfaces.size()) contacts.removeLast().remove(world);
        while (contacts.size() < surfaces.size()) contacts.add(new MovingContact());
        return true;
    }

    /** Origin and turn match the part models. A self-leveling platform translates around its own axle. */
    public boolean show(World world, long base, long[] sources, String[] ids, int[] turns, Vector3d origin,
                        Quaterniond turn, Map<Long, Long> platforms, IntFunction<Ref<EntityStore>> model) {
        if (cells == null || pivot != base || !Arrays.equals(cells, sources) || !Arrays.equals(names, ids)
                || !Arrays.equals(rotations, turns) || !levels.equals(platforms)) {
            pivot = base;
            cells = sources.clone();
            names = ids.clone();
            rotations = turns.clone();
            levels = Map.copyOf(platforms);
            hidden.clear();
            fittings.clear();
            for (int i = 0; i < cells.length; i++) {
                hidden.add(cells[i]);
                var block = BlockType.getAssetMap().getAsset(names[i]);
                if (block == null) continue;
                var part = MovingUse.fit(i, cells[i], block, rotations[i], levels.containsKey(cells[i]));
                if (part != null) fittings.add(part);
            }
            if (!fit(world)) {
                remove(world);
                return false;
            }
        } else if (chairs && !fit(world)) {
            remove(world);
            return false;
        }
        var rotation = new Rotation3f().premul(turn);
        for (int i = 0; i < surfaces.size(); i++) {
            var surface = surfaces.get(i);
            var box = surface.bounds;
            var at = new Vector3d((box.min.x + box.max.x) * .5, box.min.y - .5, (box.min.z + box.max.z) * .5);
            if (surface.axle == null) at.rotate(turn);
            else at.add(new Vector3d(surface.axle).rotate(turn).sub(surface.axle));
            at.add(origin);
            if (!contacts.get(i).move(world, at, surface.axle == null ? rotation : new Rotation3f(), box)) {
                remove(world);
                return false;
            }
        }
        center.set(origin);
        angle.set(turn);
        for (var part : fittings) part.show(world, model.apply(part.index), turn);
        MovingUse.of(world).show(this);
        return true;
    }
}
