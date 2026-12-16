package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;

/** Immutable geometry, in blocks from the centre of the rail at the height of its base. */
final class RailPlatformShape {
    private static final Box CART = new Box(-.25, .125, -9.0 / 32, .25, .75, 9.0 / 32);
    private static final Box EMPTY = new Box(-.25, .125, -10.0 / 32, .25, .5, 10.0 / 32);
    private static final Box LOADED = new Box(-.25, .125, -10.0 / 32, .25, .75, 10.0 / 32);
    private static final Box WIDE_CART = new Box(-1.125, .125, -.5, 1.125, .875, .5);
    private static final Box WIDE_EMPTY = new Box(-1.125, .125, -15.0 / 32, 1.125, .5, 15.0 / 32);
    private static final Box WIDE_LOADED = new Box(-1.125, .125, -15.0 / 32, 1.125, .875, 15.0 / 32);
    private static final Box WIDE_CAB = new Box(-1.125, .125, -.5, 1.125, .75, .5);
    private static final double FOOT_CLEARANCE = .25;
    // Bound each contact's reach from its tracking origin on the longest trains.
    private static final int SPAN = 16;
    private static final Map<WagonBody, RailPlatformShape> CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    final List<Box> built;
    final List<Box> travel;
    private final boolean lowSeat;

    record Cell(int x, int y, int z) {
        static final Comparator<Cell> ORDER = Comparator.comparingInt(Cell::y)
            .thenComparingInt(Cell::z).thenComparingInt(Cell::x);
    }

    private RailPlatformShape(WagonBody body) {
        var boxes = new ArrayList<Box>();
        var feet = new HashSet<Cell>();
        boolean low = false;
        for (var part : body.parts()) {
            if (!RailRiders.isSeat(part.id())) continue;
            feet.add(new Cell(part.dx(), part.dy() - 1, part.dz()));
            if (part.dy() == 1 && Math.abs(part.dx()) <= 1 && Math.abs(part.dz()) <= 1) low = true;
        }
        lowSeat = low;
        var cubes = new TreeSet<>(Cell.ORDER);
        for (var part : body.parts()) {
            // A moving hard seat anchors a mounted player a second time. Keep the cavity open
            // through boarding, dismount and reversal so no passenger can inherit a stale anchor.
            if (RailRiders.isSeat(part.id()) || !WagonBody.inside(part.dx(), part.dy(), part.dz())) continue;
            BlockType block = BlockType.getAssetMap().getAsset(part.id());
            if (block == null || block.isUnknown() || block.getMaterial() == BlockMaterial.Empty) continue;
            var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
            var variant = hit == null ? null : hit.get(part.rotation());
            var cell = new Cell(part.dx(), part.dy(), part.dz());
            boolean underSeat = feet.contains(cell);
            var details = variant != null && variant.hasDetailBoxes() ? variant.getDetailBoxes() : null;
            // Cap the cost of intricate decorative blocks at their enclosing collider.
            if (details != null && details.length > 1 && details.length <= 8) {
                for (var piece : details) add(boxes, part, piece, underSeat);
                continue;
            }
            var outer = variant == null ? Box.UNIT : variant.getBoundingBox();
            if (details != null && details.length == 1) outer = details[0];
            if (!underSeat && outer.min.equals(Box.UNIT.min) && outer.max.equals(Box.UNIT.max)) {
                cubes.add(cell);
            } else {
                add(boxes, part, outer, underSeat);
            }
        }
        rectangles(boxes, cubes);
        built = List.copyOf(boxes);
        int turns = body.turns(Direction.SOUTH);
        travel = turns == 0 ? built : boxes.stream().map(box -> turn(box, turns)).toList();
    }

    static RailPlatformShape of(WagonBody body) {
        return CACHE.computeIfAbsent(body, RailPlatformShape::new);
    }

    static Box chassis(Wagon wagon, boolean wide) {
        if (CartWorks.rolling(wagon)) {
            if (!wide) return CART;
            // The far bogie can also be directly under a chair on its partner's body.
            boolean seat = wagon.fitting != null || (wagon.body == null ? wagon.buddy != 0 : of(wagon.body).lowSeat);
            return seat ? WIDE_CAB : WIDE_CART;
        }
        boolean loaded = wagon.body == null && wagon.fitting == null && wagon.buddy == 0 && wagon.cargo != null;
        if (wide) return loaded ? WIDE_LOADED : WIDE_EMPTY;
        return loaded ? LOADED : EMPTY;
    }

    private static void add(List<Box> out, WagonBody.Part part, Box box, boolean underSeat) {
        double top = underSeat ? Math.min(box.max.y, 1 - FOOT_CLEARANCE) : box.max.y;
        if (box.min.x < box.max.x && box.min.y < top && box.min.z < box.max.z) {
            var clipped = new Box(box);
            clipped.max.y = top;
            out.add(clipped.offset(part.dx() - .5, part.dy(), part.dz() - .5));
        }
    }

    /** Sweep only occupied cells. A long sparse body never allocates its entire enclosing volume. */
    static void rectangles(List<Box> out, TreeSet<Cell> cubes) {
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

    static Box turn(Box box, int turns) {
        var a = box.min;
        var b = box.max;
        return switch (Math.floorMod(turns, 4)) {
            case 1 -> new Box(a.z, a.y, -b.x, b.z, b.y, -a.x);
            case 2 -> new Box(-b.x, a.y, -b.z, -a.x, b.y, -a.z);
            case 3 -> new Box(-b.z, a.y, a.x, -a.z, b.y, b.x);
            default -> new Box(box);
        };
    }
}
