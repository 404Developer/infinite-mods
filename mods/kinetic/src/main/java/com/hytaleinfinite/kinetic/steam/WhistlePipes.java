package com.hytaleinfinite.kinetic.steam;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The brass mouth is local up, including when a whistle lies sideways on the top of a boiler. */
final class WhistlePipes {
    private static final String SHORT = "Short";
    private static final int LIMIT = 6;
    private WhistlePipes() {}

    static boolean piece(World world, int x, int y, int z) {
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        return block != null && SteamPower.EXTENSION.equals(block.getId());
    }

    @Nullable
    static RotationTuple align(World world, Vector3i at, @Nullable Direction clicked) {
        RotationTuple pending = null;
        for (var side : Direction.ALL) {
            int x = at.x - side.dx, y = at.y - side.dy, z = at.z - side.dz;
            var block = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (block == null || !(SteamPower.WHISTLE.equals(block.getId())
                    || SteamPower.EXTENSION.equals(block.getId()) && !SHORT.equals(Blocks.state(world, x, y, z)))) continue;
            var rotation = Blocks.rotation(world, x, y, z);
            if (Direction.of(Blocks.rotate(rotation, 0, 1, 0)) != side) continue;
            if (side == clicked) return rotation;
            if (pending == null) pending = rotation;
        }
        return pending;
    }

    static String adjust(World world, int x, int y, int z) {
        Direction d = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
        boolean extend = SHORT.equals(Blocks.state(world, x, y, z));
        if (!extend && d != null && piece(world, x + d.dx, y + d.dy, z + d.dz)) {
            return "Whistle Extension · Shorten the last section first";
        }
        if (!Blocks.setState(world, x, y, z, extend ? Blocks.DEFAULT_STATE : SHORT)) return "Whistle Extension · Unchanged";
        return extend ? "Whistle Extension · Full length" : "Whistle Extension · Half length";
    }

    static void listen(World world, int x, int y, int z, SteamPart.Whistle whistle) {
        Direction axis = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
        int units = 0;
        for (int i = 0; i < LIMIT && axis != null; i++) {
            x += axis.dx;
            y += axis.dy;
            z += axis.dz;
            if (!piece(world, x, y, z) || Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0)) != axis) break;
            if (SHORT.equals(Blocks.state(world, x, y, z))) {
                units++;
                break;
            }
            units += 2;
        }
        if (units != whistle.length) whistle.soundDelay = 0;
        whistle.length = units;
        whistle.axis = axis;
    }
}
