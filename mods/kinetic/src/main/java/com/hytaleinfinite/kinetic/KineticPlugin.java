package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.kinetic.power.Dynamo;
import com.hytaleinfinite.kinetic.power.DynamoTicker;
import javax.annotation.Nonnull;

/**
 * Infinite Kinetic: rotational power. Its shafts, cogwheels and motors are plain block data on the
 * Infinite API's rotation networks; machines with behaviour of their own register here, like the
 * dynamo, which turns rotation into the API's energy for any mod's machines.
 */
public final class KineticPlugin extends JavaPlugin {
    private ComponentType<ChunkStore, Dynamo> dynamoType;

    public KineticPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        dynamoType = getChunkStoreRegistry().registerComponent(Dynamo.class, Dynamo.ID, Dynamo.CODEC);
        EnergyLookup.registerComponent(dynamoType);
    }

    @Override
    protected void start() {
        // One subclass per system: the server registers systems by class.
        BlockTracker dynamos = new BlockTracker(dynamoType) {};
        getChunkStoreRegistry().registerSystem(dynamos);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(dynamoType) {});
        DynamoTicker ticker = new DynamoTicker(dynamoType, dynamos);
        WorldTicks.register(ticker::tick);
    }
}
