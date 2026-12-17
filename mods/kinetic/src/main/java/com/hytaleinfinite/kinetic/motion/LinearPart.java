package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** Generated stem, line or head. Only its own drive may shorten it or change its section. */
public final class LinearPart implements Component<ChunkStore> {
    static final String ID = "KineticLinearPart";
    static ComponentType<ChunkStore, LinearPart> type;
    public static final BuilderCodec<LinearPart> CODEC = BuilderCodec.builder(LinearPart.class, LinearPart::new)
        .append(new KeyedCodec<>("Owner", Codec.LONG), (p, v) -> p.owner = v, p -> p.owner)
        .documentation("Position of the piston or drum.").add()
        .append(new KeyedCodec<>("Index", Codec.INTEGER), (p, v) -> p.index = Math.clamp(v, 0, LinearDrive.MAX_ROPE), p -> p.index)
        .documentation("Distance from the drive in cells.").add()
        .build();

    long owner;
    int index;

    @Nullable
    public static LinearPart at(World world, long pos) {
        return BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    public long owner() { return owner; }
    public int index() { return index; }

    static boolean matches(World world, long pos, long base, int distance, String name, Direction face) {
        LinearPart part = at(world, pos);
        return part != null && part.owner == base && part.index == distance && name.equals(id(world, pos))
            && facing(world, pos) == face;
    }

    /** Install into an empty cell, or replace exactly the section previously checked at this index. */
    static boolean write(World world, long base, Direction face, int distance, @Nullable String old, @Nullable String next) {
        long pos = offset(base, face, distance);
        boolean cable = HOOK.equals(old) || ROPE.equals(old) || HOOK.equals(next) || ROPE.equals(next);
        if (old != null ? !matches(world, pos, base, distance, old, face)
                : cable ? !empty(world, pos) || !BlockMotion.path(world, pos) : !BlockMotion.clear(world, pos)) {
            return false;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var water = cable ? Fluids.fluid(world, x, y, z) : null;
        int level = water == null ? 0 : Fluids.level(world, x, y, z);
        if (!Blocks.place(world, x, y, z, next == null ? "air" : next, face)) {
            return false;
        }
        // A winding cable may cross water, but it never transports a source to another cell.
        if (water != null && (Fluids.fluid(world, x, y, z) != water || Fluids.level(world, x, y, z) != level)) {
            Fluids.set(world, x, y, z, water.getId(), level);
        }
        if (next == null) {
            return true;
        }
        LinearPart part = at(world, pos);
        if (part == null || !next.equals(id(world, pos))) {
            return false;
        }
        part.owner = base;
        part.index = distance;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** Deferred until the owner is loaded, even when only half a long arm is in view. */
    static void removeOrphan(World world, long pos) {
        LinearPart part = at(world, pos);
        // The back of the rack is a player's own stock, even while its model is hidden.
        if (part == null || POLE.equals(id(world, pos)) || part.index > 0 && !loaded(world, part.owner)) {
            return;
        }
        String name = id(world, part.owner);
        if (part.index > 0 && isActuator(name)) {
            LinearDrive drive = LinearDrive.at(world, part.owner);
            if (drive == null) {
                return;
            }
            Direction face = travel(world, part.owner, name);
            if (part.index <= drive.length && pos == offset(part.owner, face, part.index)) {
                return;
            }
        }
        if (isPart(id(world, pos))) {
            Blocks.place(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), "air", Direction.UP);
        }
    }

    @Override
    public LinearPart clone() {
        LinearPart copy = new LinearPart();
        copy.owner = owner;
        copy.index = index;
        return copy;
    }
}
