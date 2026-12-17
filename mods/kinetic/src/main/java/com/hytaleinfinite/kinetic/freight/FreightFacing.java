package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The press face is local -Z. Its supply is always directly behind it. */
public final class FreightFacing {
    private FreightFacing() {}

    public static boolean press(String id) {
        return "Kinetic_Packager".equals(id) || "Kinetic_Repackager".equals(id);
    }

    static Direction front(RotationTuple pose) {
        return Direction.of(Blocks.rotate(pose, 0, 0, -1));
    }

    public static RotationTuple outward(Direction face) {
        for (var pose : RotationTuple.VALUES) {
            if (front(pose) == face && (face.dy != 0 ? Blocks.rotate(pose, 1, 0, 0).x == 1
                : Blocks.rotate(pose, 0, 1, 0).y == 1)) return pose;
        }
        throw new IllegalArgumentException("Unknown press direction " + face);
    }

    public static RotationTuple turn(RotationTuple pose, Direction side) {
        Direction front = front(pose);
        // A click on either end tips the press. Side clicks revolve around that side.
        Direction next = front.axis() == side.axis() ? (front.dy == 0 ? Direction.UP : Direction.NORTH)
            : AxialRotation.about(side).turn(front, 1);
        return outward(next);
    }

    @Nullable
    static RotationTuple align(World world, Vector3i target, @Nullable Vector3i clicked) {
        Direction chosen = null;
        int ports = 0;
        for (var side : Direction.ALL) {
            int x = target.x + side.dx, y = target.y + side.dy, z = target.z + side.dz;
            if (Blocks.sectionRef(world, x, y, z) == null) continue;
            Direction face = side.opposite();
            var port = ItemLookup.find(world, x, y, z, face);
            if (port == null || !port.canExtract() && !port.canInsert()) continue;
            if (clicked != null && clicked.equals(x, y, z)) return outward(face);
            chosen = face;
            ports++;
        }
        return ports == 1 ? outward(chosen) : null;
    }
}
