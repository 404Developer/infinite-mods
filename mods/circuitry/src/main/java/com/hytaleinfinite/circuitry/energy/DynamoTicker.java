package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;

/** Each tick: every dynamo makes energy from its speed and hands it to its neighbours. */
public final class DynamoTicker {
    private final ComponentType<ChunkStore, Dynamo> type;
    private final BlockTracker dynamos;

    public DynamoTicker(ComponentType<ChunkStore, Dynamo> type, BlockTracker dynamos) {
        this.type = type;
        this.dynamos = dynamos;
    }

    public void tick(World world) {
        long[] positions = dynamos.positions(world);
        if (positions.length == 0) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Dynamo dynamo = BlockEntities.get(type, world, x, y, z);
            if (dynamo == null) {
                continue;
            }
            boolean changed = dynamo.generate(Math.abs(networks.speed(x, y, z)));
            long offer = Math.min(dynamo.getAmount(), dynamo.maxOutput());
            if (offer > 0) {
                long taken = EnergyLookup.pushToNeighbours(world, x, y, z, offer);
                if (taken > 0) {
                    dynamo.extract(taken, false);
                    changed = true;
                }
            }
            if (changed) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
    }
}
