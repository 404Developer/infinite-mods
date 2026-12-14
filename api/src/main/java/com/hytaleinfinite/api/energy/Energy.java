package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.List;
import javax.annotation.Nonnull;

/** Wires energy, and the cables that carry it, into the server. Called by the API plugin only. */
public final class Energy {
    private Energy() {}

    /** From the plugin's setup: before block assets load, so blocks can name the component. */
    public static void setup(@Nonnull JavaPlugin plugin) {
        EnergyCable.setComponentType(
            plugin.getChunkStoreRegistry().registerComponent(EnergyCable.class, EnergyCable.ID, EnergyCable.CODEC)
        );
        EnergyLookup.registerProvider(EnergyNetworks::port);
        ItemMetadataValidation.registerCodec(ItemEnergy.KEY);
        Inspector.register(Energy::inspect);
    }

    /** From the plugin's start. */
    public static void start(@Nonnull JavaPlugin plugin) {
        plugin.getChunkStoreRegistry().registerSystem(new CableSystem());
        plugin.getEntityStoreRegistry().registerSystem(new KeepEnergy.PlacingSystem());
        WorldTicks.register(world -> EnergyNetworks.of(world).tick());
        WorldTicks.register(KeepEnergy::tick);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        EnergyStorage storage = EnergyLookup.find(world, x, y, z, null);
        if (storage != null && storage.getCapacity() > 0) {
            lines.add("Energy: " + Format.number(storage.getAmount()) + " / " + Format.number(storage.getCapacity()) + " E");
        }
        EnergyNetworks networks = EnergyNetworks.of(world);
        EnergyNetworks.Network network = networks.network(x, y, z);
        if (network == null) {
            return;
        }
        if (network.isTooLarge()) {
            lines.add("Network: too big to carry energy, at more than " + Format.number(EnergyNetworks.MAX_CABLES) + " cables");
            return;
        }
        lines.add("Network: " + count(network.size(), "cable") + ", joining " + count(network.joined(), "machine"));
        if (network.sharedCapacity() > 0) {
            lines.add("Shared: " + Format.number(network.shared()) + " / " + Format.number(network.sharedCapacity()) + " E");
        }
        float rate = networks.rate(network);
        lines.add(rate > 0 ? "Carrying: " + Format.number(rate) + " E per tick" : "Carrying: nothing");
        lines.add("Cable limit: " + Format.number(network.maxTransfer()) + " E per transfer");
    }

    private static String count(int number, String what) {
        return Format.number(number) + " " + what + (number == 1 ? "" : "s");
    }
}
