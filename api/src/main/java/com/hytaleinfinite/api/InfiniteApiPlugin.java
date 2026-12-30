package com.hytaleinfinite.api;

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.command.InfiniteCommand;
import com.hytaleinfinite.api.energy.Energy;
import com.hytaleinfinite.api.fluid.CanisterUse;
import com.hytaleinfinite.api.inspect.InspectInteraction;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.Kinetics;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.WorldTickSystem;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.TreeGrowth;
import javax.annotation.Nonnull;

/**
 * Infinite API: the shared standard the Infinite mods are built on, open to any mod. It owns the
 * rotation networks, energy and the cables that carry it, what the sides of blocks do, machines
 * built from parts, the item lookup, machines' recipes, the probe, the wrench and the /infinite
 * command.
 */
public final class InfiniteApiPlugin extends JavaPlugin {
    public InfiniteApiPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        Kinetics.setup(this);
        Energy.setup(this);
        BlockSides.setup(this);
        SignalFittings.setup(this);
        SignalInputs.setup(this);
        Assemblies.setup(this);
        TreeGrowth.setup(this);
        Fluids.setup(this);
        ItemLookup.setup(this);
        MachineRecipes.setup(this);
        getCodecRegistry(Interaction.CODEC).register(CanisterUse.ID, CanisterUse.class, CanisterUse.CODEC);
        getCodecRegistry(Interaction.CODEC).register(InspectInteraction.ID, InspectInteraction.class, InspectInteraction.CODEC);
        getCommandRegistry().registerCommand(new InfiniteCommand());

        // Saved worlds can create and tick stores before plugin start. Finish their registries here.
        getChunkStoreRegistry().registerSystem(new WorldTickSystem());
        getChunkStoreRegistry().registerSystem(new BlockScreen.HubInput());
        getEntityStoreRegistry().registerSystem(new BlockBreaks());
        BlockDrops.start(this);
        SignalInputs.start();
        Kinetics.start(this);
        Assemblies.start(this);
        Energy.start(this);
        BlockFrames.start(this);
    }

    @Override
    protected void start() {
        BlockScreen.start();
    }

    @Override
    protected void shutdown() {
        BlockScreen.stop();
    }
}
