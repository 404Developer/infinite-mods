package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.reactor.CrystalReactor;
import com.hytaleinfinite.circuitry.reactor.Reactors;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One console for the entire stack, even when reached through an upper prism ring. */
public final class PlantPage extends AdvancedPage<CrystalReactor> {
    public static final String ID = Reactors.REACTOR;
    private static final List<String> ACTIONS = List.of("Run", "Stop", "Reset", "Service",
        "Power25", "Power50", "Power75", "Power100");

    private boolean repairShown;

    private PlantPage(PlayerRef player, World world, Vector3i pos, CrystalReactor plant) {
        super(player, world, pos, ID, plant, Reactors::at, ACTIONS, List.of(
            new Slot("Fuel", plant.fuel(), (short) 0, CrystalReactor::acceptsFuel),
            Slot.output("Spent", plant.spent(), 0),
            new Slot("Repair", plant.repair(), (short) 0, CrystalReactor::acceptsRepair)));
    }

    public static void setup(@Nonnull JavaPlugin plugin) {
        BlockScreen.register(ID, PlantPage::open);
        BlockScreen.register(ResearchPage.ID, ResearchPage::open);
        BlockScreen.register(AcceleratorPage.ID, AcceleratorPage::open);
        BlockScreen.register(ReclaimerPage.ID, ReclaimerPage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, AcceleratorPage.class,
            AcceleratorPage.ID, AcceleratorPage::placed);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, ReclaimerPage.class,
            ReclaimerPage.ID, ReclaimerPage::placed);
    }

    @Nullable
    public static PlantPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        Vector3i base = Reactors.controller(world, pos.x, pos.y, pos.z);
        if (base == null) return null;
        CrystalReactor plant = Reactors.at(world, base.x, base.y, base.z);
        if (plant == null) return null;
        PlantPage page = new PlantPage(player, world, base, plant);
        return page.isThere() ? page : null;
    }

    @Override
    protected boolean requiresCurrentView(@Nonnull String button) {
        // Only an acknowledged view may spend a spare rod.
        return "Service".equals(button) || "Reset".equals(button) && repairShown;
    }

    @Override
    protected void click(@Nonnull String button) {
        CrystalReactor plant = block();
        clearNotice();
        switch (button) {
            case "Power25" -> plant.setPower(25);
            case "Power50" -> plant.setPower(50);
            case "Power75" -> plant.setPower(75);
            case "Power100" -> plant.setPower(100);
            case "Run" -> {
                if (!plant.setEnabled(true)) tell(tripAdvice(plant));
            }
            case "Stop" -> plant.setEnabled(false);
            case "Reset" -> {
                // The regular reset is free. Never let that click consume a newly required rod.
                if (repairShown != plant.fault()) {
                    tell("panel.updated");
                } else if (!plant.tripped()) {
                    tell("prism.notTripped");
                } else if (plant.reset()) {
                    tell(repairShown ? "prism.repaired" : "prism.resetDone");
                } else {
                    tell(tripAdvice(plant));
                }
            }
            case "Service" -> {
                if (plant.tripped()) tell(tripAdvice(plant));
                else if (plant.strain() == 0) tell("prism.healthy");
                else if (plant.enabled()) tell("prism.idleOnly");
                else if (plant.heat() > 25) tell("prism.cool");
                else tell(plant.service() ? "prism.repaired" : "prism.maintain");
            }
            default -> super.click(button);
        }
    }

    private static String tripAdvice(CrystalReactor plant) {
        if (plant.heat() > 25) return "prism.cool";
        return plant.fault() ? "prism.replace" : "prism.ready";
    }

    private static String advice(CrystalReactor plant) {
        return switch (plant.status()) {
            case IDLE -> plant.strain() > 0 ? "prism.maintain"
                : plant.remaining() == 0 && plant.fuel().isEmpty() ? "prism.load" : "prism.press";
            case PAUSED -> "prism.signal";
            case NO_CELL -> "prism.load";
            case RUNNING -> "prism.supply";
            case WARNING -> "prism.reduce";
            case FULL -> "prism.drain";
            case WASTE_FULL -> "prism.collect";
            case FAULT, TRIPPED -> tripAdvice(plant);
            case INCOMPLETE -> "prism.fix";
        };
    }

    @Override
    protected void showLive(@Nonnull View view) {
        CrystalReactor plant = block();
        String status = switch (plant.status()) {
            case IDLE -> "idle";
            case RUNNING -> "running";
            case WARNING -> "warning";
            case PAUSED -> "paused";
            case NO_CELL -> "noCell";
            case FULL -> "full";
            case WASTE_FULL -> "waste";
            case FAULT -> "fault";
            case TRIPPED -> "tripped";
            case INCOMPLETE -> "incomplete";
        };
        instruments(view, plant.working(), plant.warning(), words("prism." + status), words(advice(plant)));
        switchState(view, plant.enabled());
        repairShown = plant.fault();
        view.text("#ResetText", words(repairShown ? "prism.repair" : "prism.reset"));
        view.text("#Rods", words("prism.rods") + " · " + plant.power() + "%");
        for (int power = 25; power <= 100; power += 25) {
            view.visible("#Power" + power + "Lit", plant.power() == power);
            view.text("#Power" + power + "Text", power + "%");
        }
        view.text("#Limit", words("charger.limit").replace("{rate}", Format.number(plant.outputLimit())));
        view.text("#Made", Format.number(plant.madePerTick()) + " E/t");
        view.text("#Out", Format.number(plant.outPerTick()) + " E/t");
        view.text("#Heat", plant.heat() + "%");
        meter(view, "#Thermal", 20, plant.heat() / 100d);
        view.text("#Strain", plant.strain() + " / 3");
        view.text("#Layers", plant.layers() + " / 4");
        view.text("#Rated", words("prism.rated").replace("{rate}", Format.number(plant.ratedPower())));
        String kind = plant.remaining() > 0 ? words(plant.resonant() ? "prism.resonant" : "prism.fresh") + " · " : "";
        view.text("#Remaining", kind + words("prism.sparks").replace("{count}", Format.number(plant.remaining())));
        meter(view, "#Life", 12, plant.remainingShare());
        tank(view, "#Water", plant.water(), plant.coolantPerTick());
        tank(view, "#Steam", plant.steam(), plant.coolantPerTick());
    }

    private static void tank(View view, String name, FluidPort port, int rate) {
        meter(view, name, 12, (double) port.amount() / port.capacity());
        view.text(name + "Amount", Format.number(port.amount()) + " / " + Format.number(port.capacity()) + " mB");
        view.text(name + "Rate", Format.number(rate) + " mB/t");
    }
}
