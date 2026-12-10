package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.kinetic.power.CrankInteraction;
import com.hytaleinfinite.kinetic.power.Dynamo;
import com.hytaleinfinite.kinetic.power.DynamoTicker;
import com.hytaleinfinite.kinetic.power.HandCrank;
import com.hytaleinfinite.kinetic.power.HandCranks;
import com.hytaleinfinite.kinetic.power.WaterWheel;
import com.hytaleinfinite.kinetic.power.WaterWheels;
import com.hytaleinfinite.kinetic.ui.MotorSpeedPage;
import javax.annotation.Nonnull;

/**
 * Infinite Kinetic: rotational power. Its shafts, cogwheels, gearboxes and motors are plain block
 * data on the Infinite API's rotation networks; blocks with behaviour of their own register here:
 * the dynamo, which turns rotation into the API's energy for any mod's machines; the hand crank and
 * the water wheel, which set their own speed; and the motor's speed screen.
 */
public final class KineticPlugin extends JavaPlugin {
    private ComponentType<ChunkStore, Dynamo> dynamoType;
    private ComponentType<ChunkStore, HandCrank> crankType;
    private ComponentType<ChunkStore, WaterWheel> wheelType;

    public KineticPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        dynamoType = getChunkStoreRegistry().registerComponent(Dynamo.class, Dynamo.ID, Dynamo.CODEC);
        EnergyLookup.registerComponent(dynamoType);
        crankType = getChunkStoreRegistry().registerComponent(HandCrank.class, HandCrank.ID, HandCrank.CODEC);
        wheelType = getChunkStoreRegistry().registerComponent(WaterWheel.class, WaterWheel.ID, WaterWheel.CODEC);
        getCodecRegistry(Interaction.CODEC).register(CrankInteraction.ID, CrankInteraction.class, CrankInteraction.CODEC);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, MotorSpeedPage.class, MotorSpeedPage.ID, MotorSpeedPage::open);
    }

    @Override
    protected void start() {
        // One subclass per system: the server registers systems by class.
        BlockTracker dynamos = new BlockTracker(dynamoType) {};
        getChunkStoreRegistry().registerSystem(dynamos);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(dynamoType) {});
        DynamoTicker ticker = new DynamoTicker(dynamoType, dynamos);
        WorldTicks.register(ticker::tick);

        BlockTracker cranks = new BlockTracker(crankType) {};
        getChunkStoreRegistry().registerSystem(cranks);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(crankType) {});
        HandCranks handCranks = new HandCranks(crankType, cranks);
        WorldTicks.register(handCranks::tick);

        BlockTracker wheels = new BlockTracker(wheelType) {};
        getChunkStoreRegistry().registerSystem(wheels);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(wheelType) {});
        WaterWheels waterWheels = new WaterWheels(wheelType, wheels);
        WorldTicks.register(waterWheels::tick);
    }
}
