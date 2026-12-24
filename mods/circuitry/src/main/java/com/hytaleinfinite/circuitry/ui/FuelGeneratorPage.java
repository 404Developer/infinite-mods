package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The current burn, remaining fuel and live power readings on both generator towers. */
public final class FuelGeneratorPage extends BurnerPage<CompactGenerator> {
    public static final String BIO = CompactGenerators.BIO;
    public static final String LAVA = CompactGenerators.LAVA;
    private static final int BURN_STEPS = 10;
    private static final int TANK_ROWS = 12;

    private FuelGeneratorPage(PlayerRef player, World world, Vector3i block, boolean lava) {
        super(player, world, block, lava ? LAVA : BIO, 6, connected(world, block, (w, x, y, z) -> {
            // A different tower rebuilt on this spot needs its own layout and slot bindings.
            CompactGenerator generator = CompactGenerators.at(w, x, y, z);
            return generator != null && generator.lava() == lava ? generator : null;
        }));
    }

    @Nullable
    public static FuelGeneratorPage openBio(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return openTower(player, world, block, false);
    }

    @Nullable
    public static FuelGeneratorPage openLava(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return openTower(player, world, block, true);
    }

    @Nullable
    private static FuelGeneratorPage openTower(PlayerRef player, World world, Vector3i block, boolean lava) {
        FuelGeneratorPage page = new FuelGeneratorPage(player, world, block, lava);
        return page.isThere() ? page : null;
    }

    @Override
    @Nonnull
    protected List<Slot> slots() {
        CompactGenerator generator = block();
        if (generator.lava()) {
            return List.of(
                new Slot("CanisterIn", generator.fuel(), (short) 0, CompactGenerator::acceptsLava),
                Slot.output("CanisterOut", generator.returns(), 0)
            );
        }
        return List.of(new Slot("Fuel", generator.fuel(), (short) 0, stack -> CompactGenerator.burnTime(stack) > 0));
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        if (block().lava()) {
            view.text("#Volume", Format.number(FluidContainers.VOLUME) + " mB");
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        CompactGenerator generator = block();
        showEnergy(view, generator);
        showUpgrades(view, generator);
        showTop(view, generator.generating() ? driveFrame() : 0);
        showRate(view, "#Made", generator.madePerTick());
        showRate(view, "#Out", generator.outPerTick());
        showLit(view, "#Burn", BURN_STEPS, (int) Math.ceil(generator.burningShare() * BURN_STEPS));
        view.text("#BurnTime", time(generator.burning()));
        if (generator.lava()) {
            float seconds = (float) (generator.doseSeconds() * generator.burnFactor());
            view.text("#FuelValve #Caption", words(generator.fuelDrain() ? "lavaGenerator.drain" : "lavaGenerator.fill"));
            String duration = words("time.seconds").replace("{seconds}", Format.number(seconds));
            view.text("#Dose", CompactGenerator.LAVA_BATCH + " mB / " + duration);
            int amount = generator.fluidAmount();
            int capacity = generator.fluidCapacity();
            // The first drop lights one row and only a full tank lights the last.
            int rows = amount >= capacity ? TANK_ROWS : Math.min(TANK_ROWS - 1, Math.ceilDiv(amount * TANK_ROWS, capacity));
            showLit(view, "#Tank", TANK_ROWS, rows);
            view.text("#FuelLabel", generator.sheol() ? generator.fuelName() : words("lavaGenerator.fuel"));
            view.text("#TankAmount", Format.number(amount) + " / " + Format.number(capacity) + " mB");
        }
        view.text("#Status", status(generator));
    }

    private void showEnergy(View view, CompactGenerator generator) {
        long amount = generator.getAmount();
        boolean fits = amount < 1_000_000;
        view.visible("#Digits", fits);
        view.visible("#Stored", !fits);
        if (fits) {
            super.showLive(view);
        } else {
            view.text("#Stored", Format.number(amount));
        }
        // A removed capacitor can leave more stored energy than the remaining modules can hold.
        view.text("#Capacity", "/ " + Format.number(generator.fittedCapacity()) + " E");
        showRatings(view, generator.boiling(), PowerClock.average(generator.generationRate(), world.getTps()), generator.outputLimit());
    }

    /** List the two fitted upgrades in a stable order, including duplicates. */
    private void showUpgrades(View view, CompactGenerator generator) {
        int speedEnd = generator.speedModules();
        int efficiencyEnd = speedEnd + generator.efficiencyModules();
        int fitted = efficiencyEnd + generator.capacitors();
        for (int slot = 1; slot <= 2; slot++) {
            boolean speed = slot <= speedEnd;
            boolean efficiency = slot > speedEnd && slot <= efficiencyEnd;
            boolean capacitor = slot > efficiencyEnd && slot <= fitted;
            view.visible("#Speed" + slot, speed);
            view.visible("#Efficiency" + slot, efficiency);
            view.visible("#Capacitor" + slot, capacitor);
            String key = speed ? "upgrades.speed" : efficiency ? "upgrades.efficiency"
                : capacitor ? "generator.capacitor"
                : slot <= fitted + generator.boilerCount() ? "generator.boiler" : "generator.vacant";
            view.text("#Upgrade" + slot, words(key));
        }
    }

    private String status(CompactGenerator generator) {
        if (generator.paused()) {
            return words("machine.paused");
        }
        if (!generator.boiling() && generator.isFull()) {
            return words("generator.full");
        }
        if (generator.lava()) {
            ItemStack input = generator.fuel().getItemStack((short) 0);
            if (CompactGenerator.acceptsLava(input)) {
                var dose = TankExchange.drain(input, Math.min(FluidContainers.VOLUME,
                    generator.fluidCapacity() - generator.fluidAmount()));
                if (dose == null) return words("lavaGenerator.space");
                if (!generator.returns().canAddItemStack(dose.result(), false, true)
                        || TankExchange.reservoir(input) && !generator.returns().isEmpty()) {
                    return words("lavaGenerator.collect");
                }
            }
        }
        double remaining = generator.fuelLeft();
        if (remaining <= 0) {
            return words(generator.lava() ? "lavaGenerator.empty" : "bioGenerator.empty");
        }
        if (generator.boiling()) {
            return words(generator.generating() ? "generator.steam" : "generator.dry");
        }
        return words("largeGenerator.running").replace("{time}", time(remaining));
    }

    private String time(double remaining) {
        int seconds = (int) Math.ceil(remaining);
        if (seconds < 60) {
            return words("time.seconds").replace("{seconds}", Integer.toString(seconds));
        }
        return words("time.minutes").replace("{minutes}", Integer.toString(seconds / 60))
            .replace("{seconds}", Integer.toString(seconds % 60));
    }
}
