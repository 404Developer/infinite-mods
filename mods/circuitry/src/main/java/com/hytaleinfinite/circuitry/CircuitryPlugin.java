package com.hytaleinfinite.circuitry;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.energy.Dynamo;
import com.hytaleinfinite.circuitry.energy.DynamoTicker;
import javax.annotation.Nonnull;

/** Infinite Circuitry: electric power. */
public final class CircuitryPlugin extends JavaPlugin {
    private ComponentType<ChunkStore, Battery> batteryType;
    private ComponentType<ChunkStore, Dynamo> dynamoType;

    public CircuitryPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        batteryType = getChunkStoreRegistry().registerComponent(Battery.class, Battery.ID, Battery.CODEC);
        dynamoType = getChunkStoreRegistry().registerComponent(Dynamo.class, Dynamo.ID, Dynamo.CODEC);
        EnergyLookup.registerComponent(batteryType);
        EnergyLookup.registerComponent(dynamoType);
    }

    @Override
    protected void start() {
        // One subclass per system: the server registers systems by class.
        BlockTracker dynamos = new BlockTracker(dynamoType) {};
        getChunkStoreRegistry().registerSystem(dynamos);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(batteryType) {});
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(dynamoType) {});
        DynamoTicker ticker = new DynamoTicker(dynamoType, dynamos);
        WorldTicks.register(ticker::tick);
    }
}
