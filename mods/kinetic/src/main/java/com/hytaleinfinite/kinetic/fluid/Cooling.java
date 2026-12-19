package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import javax.annotation.Nullable;

/** Resolve the stone formed at a meeting of two liquids. Only a stationary lava source yields cooled magma. */
final class Cooling {
    private Cooling() {}

    static final int MEASURE = 250;

    /** Build up pressure without reserving any liquid. Both supplies must remain present. */
    static final class Contacts {
        private record Contact(long a, long b, String first, String second, int amount, int step) {}
        private final Long2ObjectOpenHashMap<Contact> active = new Long2ObjectOpenHashMap<>();
        private int step;

        boolean press(long pos, long a, long b, String first, String second, int rate) {
            Contact old = active.get(pos);
            if (old != null && old.step == step) return false;
            boolean continued = old != null && old.a == a && old.b == b
                && first.equals(old.first) && second.equals(old.second);
            int next = rate + (continued ? old.amount : 0);
            active.put(pos, new Contact(a, b, first, second, next >= MEASURE ? 0 : next, step));
            return next >= MEASURE;
        }

        void finishStep() {
            if (!active.isEmpty()) active.values().removeIf(c -> c.step != step);
            step++;
        }
    }

    static boolean joint(World world, long pos) {
        var pipe = FluidPipe.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return pipe != null && pipe.buffered() == 0;
    }

    static boolean inside(World world, long at, @Nullable String product, FluidPort left, FluidPort right,
                          String first, String second) {
        int x = BlockPos.x(at), y = BlockPos.y(at), z = BlockPos.z(at);
        var rules = world.getGameplayConfig().getWorldConfig();
        var block = Blocks.type(world, x, y, z);
        var base = Blocks.withoutState(block);
        if (base == null || first.equals(second) || !FluidPipe.isPipe(base.getId()) || !rules.isBlockGatheringAllowed()
                || !rules.isBlockPlacementAllowed() || !rules.isBlockBreakingAllowed(block)) return false;
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null || !MachineOwners.permitUse(world, pipe.owner(), x, y, z, block)
                || block != Blocks.type(world, x, y, z) || pipe != FluidPipe.at(world, x, y, z)
                || !pipe.allowed().allows(first) || !pipe.allowed().allows(second) || pipe.buffered() != 0
                || BlockMotion.occupied(world, at) || Bonds.group(world, at).length > 1
                || left.extract(first, MEASURE, true) != MEASURE || right.extract(second, MEASURE, true) != MEASURE
                || !Blocks.place(world, x, y, z, product == null ? "air" : product, Direction.UP)) return false;
        left.extract(first, MEASURE, false);
        right.extract(second, MEASURE, false);
        // Direct block replacement skips ordinary mining drops. Keep the recovered pipe
        // out of the new stone when a neighbouring block has room.
        Direction release = Direction.UP;
        if (!Blocks.isClear(Blocks.type(world, x, y + 1, z))) {
            for (var side : Direction.ALL) {
                if (Blocks.isClear(Blocks.type(world, x + side.dx, y + side.dy, z + side.dz))) {
                    release = side;
                    break;
                }
            }
        }
        DroppedItems.drop(world, x + .5 + release.dx, y + .5 + release.dy, z + .5 + release.dz,
            new ItemStack(base.getId()));
        return true;
    }

    @Nullable
    static String product(String poured, String other, boolean source) {
        boolean intoLava = other.equals("Lava");
        if (!intoLava && !poured.equals("Lava")) return null;
        String stone = switch (intoLava ? poured : other) {
            case "Water" -> source ? "Rock_Stone" : "Rock_Stone_Cobble";
            case "Honey" -> "Rock_Calcite";
            case "Chocolate" -> "Rock_Volcanic";
            default -> null;
        };
        return stone != null && intoLava && source ? "Rock_Magma_Cooled" : stone;
    }

    @Nullable
    static String into(World world, long at, String liquid, @Nullable Fluid other) {
        if (other == null) return null;
        String product = product(liquid, WorldLiquids.liquid(other), WorldLiquids.source(other));
        if (product == null || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
                || BlockMotion.occupied(world, at)) return null;
        var block = Blocks.type(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at));
        return block != null && BlockType.EMPTY_KEY.equals(block.getId()) ? product : null;
    }

    static boolean place(World world, long at, String product, Fluid other) {
        int x = BlockPos.x(at), y = BlockPos.y(at), z = BlockPos.z(at);
        int level = Fluids.level(world, x, y, z);
        if (!Fluids.set(world, x, y, z, null, 0)) return false;
        if (Blocks.place(world, x, y, z, product, Direction.UP)) return true;
        Fluids.set(world, x, y, z, other.getId(), level);
        return false;
    }
}
