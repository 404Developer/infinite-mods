package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.workshop.CopperWork;
import javax.annotation.Nullable;

/** A clear drop of at most two blocks. A growing crop can stand between the nozzle and its bed. */
record SpoutTarget(int y, BlockType type, Kind kind, int amount) {
    enum Kind { WATER, MUD, BASIN, POT, COPPER }

    @Nullable
    static SpoutTarget find(World world, int x, int head, int z, Spout source) {
        if (source.amount() < 100 || head <= 1) return null;
        int y = head - 1;
        var above = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (above == null || above.isUnknown()) return null;
        boolean crop = above.getId().startsWith("Plant_Crop_");
        if (crop || Blocks.isClear(above)) {
            if (y <= 1 || Fluids.fluid(world, x, y, z) != null) return null;
            y--;
        }
        var type = Blocks.type(world, x, y, z);
        if (type == null || type.isUnknown() || Blocks.base(world, x, y, z) != BlockPos.pack(x, y, z)) return null;
        if (!crop && source.amount() >= 250 && basin(world, x, y, z, source.fluid()) != null) {
            return new SpoutTarget(y, type, Kind.BASIN, 250);
        }
        if (!crop && source.amount() >= 250 && pot(world, x, y, z, source.fluid()) != null) {
            return new SpoutTarget(y, type, Kind.POT, 250);
        }
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!"Water".equals(source.fluid()) || !rules.isBlockPlacementAllowed()) return null;
        if (!crop && source.amount() >= 250 && CopperWork.next(world, x, y, z, source.fluid()) != null) {
            return new SpoutTarget(y, type, Kind.COPPER, 250);
        }
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
        var pos = BlockPos.pack(x, y, z);
        if (soil == null && (crop || source.amount() < 250 || !"Soil_Dirt".equals(type.getId())
                || !rules.isBlockBreakingAllowed(type) || Bonds.group(world, pos).length > 1)) return null;
        if (Fluids.fluid(world, x, y, z) != null || BlockMotion.occupied(world, pos)
                || KineticNetworks.of(world).isSwept(x, y, z)) return null;
        if (soil == null) return new SpoutTarget(y, type, Kind.MUD, 250);
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        if (soil.hasExternalWater() || soil.getWateredUntil() != null && soil.getWateredUntil().isAfter(now)) return null;
        return new SpoutTarget(y, type, Kind.WATER, 100);
    }

    @Nullable
    private static FluidPort pot(World world, int x, int y, int z, String liquid) {
        var vessel = GardenVessel.at(world, x, y, z);
        if (vessel == null) return null;
        var port = vessel.fluidPort(Direction.UP);
        return port.insert(liquid, 250, true) == 250 ? port : null;
    }

    @Nullable
    private static FluidPort basin(World world, int x, int y, int z, String liquid) {
        var basin = Basins.at(world, x, y, z);
        if (basin == null) return null;
        for (var port : basin.fluidPorts(Direction.UP)) {
            if (port.insert(liquid, 250, true) == 250) return port;
        }
        return null;
    }

    boolean apply(World world, int x, int head, int z, Spout source) {
        if (kind != Kind.BASIN && !MachineOwners.permitUse(world, source.owner(), x, y, z, type)) return false;
        // A protection listener can move or replace either end before it returns.
        if (Spout.at(world, x, head, z) != source || !equals(find(world, x, head, z, source))) return false;
        if (kind == Kind.BASIN || kind == Kind.POT) {
            var port = kind == Kind.POT ? pot(world, x, y, z, source.fluid()) : basin(world, x, y, z, source.fluid());
            if (port == null || port.insert(source.fluid(), amount, false) != amount) return false;
            BlockEntities.markChanged(world, x, y, z);
        } else if (kind == Kind.COPPER) {
            String next = CopperWork.next(world, x, y, z, source.fluid());
            if (!CopperWork.apply(world, x, y, z, source.fluid(), next)) return false;
        } else if (kind == Kind.MUD) {
            if (!Blocks.place(world, x, y, z, "Soil_Mud", Direction.UP)) return false;
        } else {
            var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
            if (soil == null) return false;
            var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
            soil.setWateredUntil(now.plusSeconds(WorldTimeResource.SECONDS_PER_DAY));
            BlockEntities.markChanged(world, x, y, z);
        }
        source.extract(source.fluid(), amount, false);
        return true;
    }
}
