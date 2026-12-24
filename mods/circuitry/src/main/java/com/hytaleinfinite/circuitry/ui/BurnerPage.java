package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.fluid.FluidTransport;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import java.util.ArrayList;
import java.util.Collection;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** In boiler mode the electrical ratings give way to the two jacket gauges. */
abstract class BurnerPage<T extends EnergyStorage> extends EnergyScreen<T> {
    private final boolean large, liquid;

    BurnerPage(PlayerRef player, World world, Vector3i pos, String layout, int digits, Finder<T> finder) {
        super(player, world, pos, layout, digits, finder);
        large = LargeGeneratorPage.ID.equals(layout);
        liquid = large || FuelGeneratorPage.LAVA.equals(layout);
    }

    @Override @Nonnull protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        if (liquid) buttons.add("CollectFuel");
        if (liquid && !large) {
            buttons.add("CollectFuelAmount");
            buttons.add("FuelValve");
        }
        buttons.add("CollectWater");
        buttons.add("CollectSteam");
        return buttons;
    }

    private FluidPort shownWater, shownSteam;

    @Override protected void click(@Nonnull String button) {
        if (liquid && !large && "FuelValve".equals(button)) {
            var heater = (CompactGenerator) block();
            heater.setFuelDrain(!heater.fuelDrain());
            BlockEntities.markChanged(world, x, y, z);
            for (long pos : Blocks.spaces(world, x, y, z)) {
                FluidTransport.portsChanged(world, pos);
            }
        } else if (liquid && ("CollectFuel".equals(button) || !large && "CollectFuelAmount".equals(button))) {
            var source = block() instanceof Generator g ? g.liquid() : ((CompactGenerator) block()).fuelReturn();
            if (exchangeGauge(button, source, () -> block() instanceof Generator g ? g.liquid()
                    : ((CompactGenerator) block()).fluidPort(null))) BlockEntities.markChanged(world, x, y, z);
        } else if ("CollectWater".equals(button) || "CollectSteam".equals(button)) {
            boolean steam = "CollectSteam".equals(button);
            var shown = steam ? shownSteam : shownWater;
            if (shown != null) exchangeGauge(button, shown, () -> SteamTurbines.boilerFeed(shown, playerRef.getUuid(), steam));
        } else super.click(button);
    }

    protected final void showRatings(View view, boolean boiling, float rate, long transfer) {
        FluidPort water = boiling ? SteamTurbines.boilerReturn(world, x, y, z, large, false) : null;
        FluidPort steam = boiling ? SteamTurbines.boilerReturn(world, x, y, z, large, true) : null;
        showGauge();
        shownWater = water;
        shownSteam = steam;
        view.visible("#CollectWater", water != null);
        view.visible("#CollectSteam", steam != null);
        view.text("#RateLabel", words(water == null ? "generator.rate" : "transfer.water"));
        view.text("#TransferLabel", words(steam == null ? "generator.transfer" : "transfer.steam"));
        view.text("#Rate", water == null ? Format.number(rate) + " E/t" : Format.number(water.amount()) + " mB");
        view.text("#Transfer", steam == null ? Format.number(transfer) + " E/t" : Format.number(steam.amount()) + " mB");
    }
}
