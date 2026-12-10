package com.hytaleinfinite.api;

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hytaleinfinite.api.command.InfiniteCommand;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.inspect.InspectInteraction;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.Kinetics;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.tick.WorldTickSystem;
import javax.annotation.Nonnull;

/**
 * Infinite API: the shared standard the Infinite mods are built on, open to any mod. It owns the
 * rotation networks, the energy and item lookups, machines' recipes, the probe and the /infinite
 * command.
 */
public final class InfiniteApiPlugin extends JavaPlugin {
    public InfiniteApiPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        Kinetics.setup(this);
        ItemLookup.setup(this);
        MachineRecipes.setup(this);
        getCodecRegistry(Interaction.CODEC).register(InspectInteraction.ID, InspectInteraction.class, InspectInteraction.CODEC);
        getCommandRegistry().registerCommand(new InfiniteCommand());
        Inspector.register((world, x, y, z, lines) -> {
            EnergyStorage storage = EnergyLookup.find(world, x, y, z, null);
            if (storage != null) {
                lines.add("Energy: " + Format.number(storage.getAmount()) + " / " + Format.number(storage.getCapacity()) + " E");
            }
        });
    }

    @Override
    protected void start() {
        getChunkStoreRegistry().registerSystem(new WorldTickSystem());
        Kinetics.start(this);
    }
}
