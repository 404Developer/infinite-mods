package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.farm.FieldMaterials;
import com.hytaleinfinite.kinetic.rail.TrackLaying.Piece;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Fill empty space below the actual centreline. A second visit never repays an existing sleeper. */
record TrackPaving(List<Piece> pieces, @Nullable TrackLaying.Report issue) {
    private static final TrackPaving NONE = new TrackPaving(List.of(), null);
    private static final Set<String> BEAMS = Set.of("Kinetic_Riveted_Girder", "Kinetic_Steel_Girder",
        "Kinetic_Porcelain_Girder", "Kinetic_Lacquer_Girder", "Kinetic_Verdigris_Girder", "Kinetic_Gilt_Girder");

    @Nullable
    static String material(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !stack.isValid()) return null;
        String id = stack.getItemId();
        if (!id.equals(stack.getBlockKey()) || !stack.equals(new ItemStack(id, stack.getQuantity()))) return null;
        var block = BlockType.getAssetMap().getAsset(id);
        if (block == null || block.isUnknown() || block.isState() || block.getBlockEntity() != null
            || block.getFallingBlockSettings() != null) return null;
        if (BEAMS.contains(id) || FieldMaterials.paving(stack)) return id;
        if (!id.endsWith("_Half") || block.getDamageToEntities() > 0 || block.isTrigger()) return null;
        var base = new ItemStack(id.substring(0, id.length() - 5));
        return base.isValid() && FieldMaterials.paving(base) ? id : null;
    }

    private static RotationTuple turn(String material, Direction face) {
        if (BEAMS.contains(material)) return TrackLaying.rotation(face);
        if (material.endsWith("_Half")) {
            // Place the slab against the bottom of the rail, including each rising step.
            for (var r : RotationTuple.VALUES)
                if (Blocks.rotate(r, 0, 1, 0).y == -1 && Blocks.rotate(r, 0, 0, -1).z == -1) return r;
        }
        return RotationTuple.NONE;
    }

    private static TrackPaving blocked(String status, long pos) {
        return new TrackPaving(List.of(), new TrackLaying.Report(status, 0, pos));
    }

    static TrackPaving plan(World world, List<Piece> track, @Nullable String material) {
        if (material == null || track.isEmpty()) return NONE;
        if (!material.equals(material(new ItemStack(material)))) return blocked("blocked", track.getFirst().pos());
        var beam = BEAMS.contains(material);
        var places = new LinkedHashMap<Long, RotationTuple>();
        var route = new LongOpenHashSet();
        for (var piece : track) {
            long pos = piece.pos();
            route.add(pos);
            Direction face = Direction.of(Blocks.rotate(piece.rotation(), 0, 0, -1));
            var turn = turn(material, face);
            places.putIfAbsent(offset(pos, Direction.DOWN), turn);
            if (beam) continue;
            var span = piece.span();
            if (span == null) {
                for (int side : new int[] {-1, 1})
                    places.putIfAbsent(offset(pos, face.dz * side, -1, -face.dx * side), turn);
            } else {
                // Follow both shoulders between the logical cells, including the inside of a tight bend.
                for (int i = 0; i < 8; i++) {
                    var p = span.sample((i + .5) / 8);
                    for (int side = -1; side <= 1; side++) {
                        int x = (int) Math.floor(p.x() + side * p.dz());
                        int z = (int) Math.floor(p.z() - side * p.dx());
                        places.putIfAbsent(pack(x, y(pos) - 1, z), turn);
                    }
                }
            }
        }
        var pieces = new ArrayList<Piece>();
        var areas = new LongOpenHashSet();
        for (var e : places.entrySet()) {
            long pos = e.getKey();
            if (route.contains(pos)) continue;
            if (y(pos) < 0 || !Railways.loaded(world, pos)) return blocked("unloaded", pos);
            if (Blocks.type(world, x(pos), y(pos), z(pos)) != BlockType.EMPTY) continue;
            var surface = BlockMotion.surface(world, pos);
            if (surface == null || surface.covered() || !TrackLaying.clear(world, pos, false)
                || KineticNetworks.of(world).isSwept(x(pos), y(pos), z(pos))) return blocked("blocked", pos);
            areas.add(pos);
            pieces.add(new Piece(pos, material, e.getValue(), null, surface));
        }
        if (!areas.isEmpty() && Railways.intersects(world, LongSet.of(), areas)) return blocked("blocked", areas.iterator().nextLong());
        return new TrackPaving(List.copyOf(pieces), null);
    }

    int cost() { return pieces.size(); }

    boolean lay(World world, List<Piece> installed, java.util.function.BooleanSupplier live) {
        for (var p : pieces) {
            long pos = p.pos();
            if (!live.getAsBoolean() || !p.surface().clear(world)) return false;
            try {
                if (!Blocks.place(world, x(pos), y(pos), z(pos), p.id(), p.rotation())
                    || !p.installed(world) || !p.surface().preserveWater(world)) return false;
            } finally {
                if (p.installed(world)) installed.add(p);
            }
        }
        return true;
    }

    /** Never remove a replacement supplied by a different edit, or repay an installed block. */
    static int rollback(World world, List<Piece> installed) {
        int retained = 0;
        for (var p : installed.reversed()) {
            long pos = p.pos();
            if (!Railways.loaded(world, pos)) {
                retained++;
            } else if (p.installed(world)) {
                Blocks.place(world, x(pos), y(pos), z(pos), "air", RotationTuple.NONE);
                if (p.installed(world)) retained++;
                else p.surface().restore(world);
            }
        }
        return retained;
    }
}
