package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import java.util.Map;
import java.util.Set;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;

/** An assembled belt travels as a unit. Its start owns the cargo and its other cells own the route. */
public final class CarriedBelt {
    private static final Set<String> PARTS = Set.of("Kinetic_Belt_Start", "Kinetic_Belt_Start_Bare",
        "Kinetic_Belt_Middle", "Kinetic_Belt_Pulley", "Kinetic_Belt_End", "Kinetic_Belt_End_Bare",
        "Kinetic_Belt_Slope_Low", "Kinetic_Belt_Slope_High", "Kinetic_Belt_Slope_Middle", "Kinetic_Belt_Slope_Pulley");

    private CarriedBelt() {}

    public static void setup(ComponentType<ChunkStore, Belt> type) {
        for (String id : PARTS) BlockMotion.registerFitting(id, (world, pos) -> capture(world, pos, type));
    }

    /** The assembly queue visits each cell once. Follow only the two neighbours on this strand. */
    public static boolean collect(World world, long pos, String id, LongPredicate add) {
        if (id == null || !PARTS.contains(id)) return true;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Belt block = Belts.at(world, x, y, z);
        if (block == null || block.gone || !Belts.belongs(world, x, y, z, block)) return false;
        return adjacent(block.path(), block.index(), add);
    }

    private static boolean adjacent(BeltPath path, int index, LongPredicate visit) {
        return (index == 0 || visit.test(path.block(index - 1)))
            && (index + 1 == path.length() || visit.test(path.block(index + 1)));
    }

    @Nullable
    private static BlockMotion.Settings capture(World world, long pos, ComponentType<ChunkStore, Belt> type) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Belt belt = Belts.at(world, x, y, z);
        if (belt == null || belt.gone || !Belts.belongs(world, x, y, z, belt)) return null;
        BeltPath path = belt.path();
        int index = belt.index();
        var saved = CarriedComponent.capture(world, pos, type, (copy, rotate) -> {
            for (BeltThing thing : copy.things) {
                if (thing.cameThrough != null) thing.cameThrough = rotate.apply(thing.cameThrough);
            }
        });
        if (saved == null) return null;

        return new BlockMotion.Settings() {
            @Override public boolean canMove(Map<Long, Long> destinations) {
                return adjacent(path, index, destinations::containsKey);
            }

            @Override public boolean restore(World target, long cell) {
                return saved.restore(target, cell);
            }

            @Override public boolean restoreMoved(World target, long cell, Map<Long, Long> destinations) {
                int tx = BlockPos.x(cell), ty = BlockPos.y(cell), tz = BlockPos.z(cell);
                var rotation = Blocks.rotation(target, tx, ty, tz);
                var next = BeltPath.of(tx, ty, tz, rotation, path.slopes(), index, path.length());
                if (next == null || next.carries() != path.carries() || next.slopes() != path.slopes()
                    || path.carries() && !Blocks.rotate(rotation, 0, 1, 0).equals(0, 1, 0)) return false;
                // A level platform can rotate differently from its neighbours. Reject a kink or a split.
                if (index > 0 && destinations.get(path.block(index - 1)) != next.block(index - 1)
                    || index + 1 < path.length() && destinations.get(path.block(index + 1)) != next.block(index + 1)) return false;
                return restore(target, cell);
            }
        };
    }
}
