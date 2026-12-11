package com.hytaleinfinite.circuitry;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.ui.BatteryPage;
import javax.annotation.Nonnull;

/** Infinite Circuitry: electric power. */
public final class CircuitryPlugin extends JavaPlugin {
    private static final String BATTERY = "Circuitry_Battery";

    private ComponentType<ChunkStore, Battery> batteryType;

    public CircuitryPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        batteryType = getChunkStoreRegistry().registerComponent(Battery.class, Battery.ID, Battery.CODEC);
        EnergyLookup.registerComponent(batteryType);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, BatteryPage.class, BatteryPage.ID, BatteryPage::open);
    }

    @Override
    protected void start() {
        // One subclass per system: the server registers systems by class.
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(batteryType) {});
        getChunkStoreRegistry().registerSystem(new KeepEnergy<>(batteryType, BATTERY, Battery::setEnergy) {});
        BlockTracker tracker = new BlockTracker(batteryType) {};
        getChunkStoreRegistry().registerSystem(tracker);
        Batteries batteries = new Batteries(batteryType, tracker);
        WorldTicks.register(batteries::tick);
    }
}
