package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.mobile.MovingFire;
import javax.annotation.Nullable;

/** Only a loose flame disappears. Switch off a light or stop a campfire at its own bench. */
final class OutletFire {
    private OutletFire() {}

    static boolean open(@Nullable BlockType block) {
        return WorldLiquids.permeable(block) || lit(block);
    }

    static boolean lit(@Nullable BlockType block) {
        if (block == null) return false;
        String id = Blocks.withoutState(block).getId();
        if ("Deco_Fire".equals(id)) return true;
        if ("Bench_Campfire".equals(id)) return MovingFire.lit(block);
        return (id.endsWith("_Candle") || id.endsWith("_Brazier")) && !"Off".equals(block.getCurrentInteractionState())
            && block.getBlockForState("Off") != null;
    }

    /** Water touching the block below needs a separate use check at that location. */
    static void below(World world, MachineOwners.Machine owner, int x, int y, int z) {
        if (y <= 0 || Blocks.sectionRef(world, x, y, z) == null) return;
        var block = Blocks.type(world, x, y, z);
        if (lit(block) && MachineOwners.permitUse(world, owner.owner(), x, y, z, block)
                && block == Blocks.type(world, x, y, z)) douse(world, x, y, z);
    }

    static boolean douse(World world, int x, int y, int z) {
        var block = Blocks.type(world, x, y, z);
        if (!lit(block) || KineticNetworks.of(world).isSwept(x, y, z)) return false;
        return switch (Blocks.withoutState(block).getId()) {
            case "Deco_Fire" -> world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
                && Blocks.place(world, x, y, z, "air", Direction.UP);
            case "Bench_Campfire" -> {
                var processor = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x, y, z);
                var bench = BlockEntities.get(BenchBlock.getComponentType(), world, x, y, z);
                var info = BlockEntities.get(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z);
                if (processor == null || bench == null || info == null) yield false;
                if (processor.isActive() && !processor.setActive(false, bench, info)) yield false;
                BlockEntities.markChanged(world, x, y, z);
                yield Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
            }
            default -> Blocks.setState(world, x, y, z, "Off");
        };
    }
}
