package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Immutable geometry, in blocks from the centre of the rail at the height of its base. */
final class RailPlatformShape {
    private static final Box CART = new Box(-.25, .125, -9.0 / 32, .25, .75, 9.0 / 32);
    private static final Box EMPTY = new Box(-.25, .125, -10.0 / 32, .25, .5, 10.0 / 32);
    private static final Box LOADED = new Box(-.25, .125, -10.0 / 32, .25, .75, 10.0 / 32);
    // Stop at the cushion. The dashboard and backrest must leave the native mount and Use target clear.
    static final Box SEAT = new Box(-10.0 / 32, 1, -.25, 10.0 / 32, 1.375, .25);
    static final Box FEET = footrest(SEAT);
    private static final int SIDE = 5;
    private static final Map<WagonBody, RailPlatformShape> CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    final List<Box> built;
    final List<Box> travel;
    final Map<Integer, Cushion> seats;

    record Cushion(WagonBody.Part part, Box feet) {}

    private RailPlatformShape(WagonBody body) {
        var boxes = new ArrayList<Box>();
        var chairs = new HashMap<Integer, Cushion>();
        int[] layers = new int[4];
        for (var part : body.parts()) {
            if (!WagonBody.inside(part.dx(), part.dy(), part.dz())) continue;
            if (RailRiders.isSeat(part.id())) {
                Box seat = turn(SEAT, RotationTuple.get(part.rotation()).yaw().getDegrees() / 90);
                seat.offset(part.dx(), part.dy() - 1, part.dz());
                chairs.put(boxes.size(), new Cushion(part, footrest(seat)));
                boxes.add(seat);
                continue;
            }
            BlockType block = BlockType.getAssetMap().getAsset(part.id());
            if (block == null || block.isUnknown() || block.getMaterial() == BlockMaterial.Empty) continue;
            var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
            var variant = hit == null ? null : hit.get(part.rotation());
            var details = variant != null && variant.hasDetailBoxes() ? variant.getDetailBoxes() : null;
            // Cap the cost of intricate decorative blocks at their enclosing collider.
            if (details != null && details.length > 1 && details.length <= 8) {
                for (var piece : details) add(boxes, part, piece);
                continue;
            }
            var outer = variant == null ? Box.UNIT : variant.getBoundingBox();
            if (details != null && details.length == 1) outer = details[0];
            if (outer.min.equals(Box.UNIT.min) && outer.max.equals(Box.UNIT.max)) {
                layers[part.dy() - 1] |= 1 << ((part.dz() + 2) * SIDE + part.dx() + 2);
            } else {
                add(boxes, part, outer);
            }
        }
        for (int i = 0; i < layers.length; i++) rectangles(boxes, layers[i], i + 1);
        built = List.copyOf(boxes);
        seats = Map.copyOf(chairs);
        int turns = body.turns(Direction.SOUTH);
        travel = turns == 0 ? built : boxes.stream().map(box -> turn(box, turns)).toList();
    }

    static RailPlatformShape of(WagonBody body) {
        return CACHE.computeIfAbsent(body, RailPlatformShape::new);
    }

    static Box chassis(Wagon wagon) {
        if (CartWorks.rolling(wagon)) return CART;
        return wagon.body == null && wagon.fitting == null && wagon.cargo != null ? LOADED : EMPTY;
    }

    /** The native mount locates a seated actor's feet at the base of the fitting. */
    private static Box footrest(Box seat) {
        return new Box(seat.min.x, seat.min.y - .125, seat.min.z, seat.max.x, seat.min.y, seat.max.z);
    }

    private static void add(List<Box> out, WagonBody.Part part, Box box) {
        if (box.min.x < box.max.x && box.min.y < box.max.y && box.min.z < box.max.z) {
            out.add(new Box(box).offset(part.dx() - .5, part.dy(), part.dz() - .5));
        }
    }

    /** One anchor for a continuous floor. Holes, windows and the space under a roof stay open. */
    static void rectangles(List<Box> out, int mask, int height) {
        while (mask != 0) {
            int bit = Integer.numberOfTrailingZeros(mask);
            int col = bit % SIDE, row = bit / SIDE;
            int width = 1, depth = 1;
            while (col + width < SIDE && (mask & (1 << (bit + width))) != 0) width++;
            int stripe = ((1 << width) - 1) << bit;
            mask &= ~stripe;
            while (row + depth < SIDE && (mask & (stripe << SIDE)) == (stripe << SIDE)) {
                stripe <<= SIDE;
                mask &= ~stripe;
                depth++;
            }
            out.add(new Box(col - 2.5, height, row - 2.5, col - 2.5 + width, height + 1, row - 2.5 + depth));
        }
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
