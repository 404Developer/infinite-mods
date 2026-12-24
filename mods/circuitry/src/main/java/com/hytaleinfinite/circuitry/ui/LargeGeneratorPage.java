package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Solid fuel, liquid fuel and the current burn of a large generator. */
public final class LargeGeneratorPage extends BurnerPage<Generator> {
    public static final String ID = "Circuitry_Large_Generator";
    /** How many slots for fuel the screen has. */
    private static final int FUEL_SLOTS = 3;
    /** How many pictures there are of its pistons through one stroke, each shown for this long, in ticks. */
    private static final int STROKES = 8;
    private static final int STROKE_TICKS = 3;
    /** How many looks its fire has, each shown for this long, in ticks. */
    private static final int FIRES = 2;
    private static final int FIRE_TICKS = 6;
    private static final int STEPS = 12;

    private LargeGeneratorPage(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, ID, 7, connected(world, block, (w, x, y, z) -> {
            Generator generator = Generators.at(w, x, y, z);
            return generator != null && generator.large() ? generator : null;
        }));
    }

    /** The screen of a block, or null if it's no generator. */
    @Nullable
    public static LargeGeneratorPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        LargeGeneratorPage page = new LargeGeneratorPage(player, world, block);
        return page.isThere() ? page : null;
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        Generator generator = block();
        List<Slot> slots = new ArrayList<>(FUEL_SLOTS + 1);
        for (int slot = 0; slot < Math.min(FUEL_SLOTS, generator.fuelSlots()); slot++) {
            slots.add(new Slot("Fuel" + (slot + 1), generator.fuel(), (short) slot, generator::acceptsFuel));
        }
        slots.add(Slot.output("CanisterOut", generator.returns(), 0));
        return slots;
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        Generator generator = block();
        view.text("#Capacity", "/ " + Format.number(generator.fittedCapacity()) + " E");
        showRate(view, "#Made", generator.madePerTick());
        showRate(view, "#Out", generator.outPerTick());
        showRatings(view, generator.boiling(), PowerClock.average(generator.generationRate(), world.getTps()), generator.outputLimit());
        showModules(view, generator);
        showFuel(view, generator);
        boolean runs = generator.boiling() ? generator.generatedLastTick()
            : generator.isLit() && !generator.paused() && !generator.isFull();
        long now = world.getTick();
        showOne(view, "#Stroke", STROKES, runs ? (int) (now / STROKE_TICKS % STROKES) + 1 : 1);
        showOne(view, "#Fire", FIRES, runs ? (int) (now / FIRE_TICKS % FIRES) + 1 : 0);
        view.visible("#Lamps", runs);
        view.text("#Status", status(generator));
    }

    private void showModules(View view, Generator generator) {
        int speed = generator.speedModules();
        int efficiency = speed + generator.efficiencyModules();
        int fitted = efficiency + generator.capacitors();
        for (int i = 1; i <= 2; i++) {
            view.visible("#Speed" + i, i <= speed);
            view.visible("#Efficiency" + i, i > speed && i <= efficiency);
            view.visible("#Capacitor" + i, i > efficiency && i <= fitted);
            view.text("#Upgrade" + i, words(i <= speed ? "upgrades.speed" : i <= efficiency ? "upgrades.efficiency"
                : i <= fitted ? "generator.capacitor"
                : i <= fitted + generator.boilerCount() ? "generator.boiler" : "generator.vacant"));
        }
    }

    private void showFuel(View view, Generator generator) {
        FluidPort tank = generator.liquid();
        int amount = tank.amount();
        int capacity = tank.capacity();
        int rows = capacity <= 0 ? 0 : amount >= capacity ? STEPS : Math.min(STEPS - 1, Math.ceilDiv(amount * STEPS, capacity));
        showLit(view, "#Tank", STEPS, rows);
        showLit(view, "#Burn", STEPS, (int) Math.ceil(generator.burningShare() * STEPS));
        view.text("#Liquid", amount > 0 ? FluidContainers.name(tank.fluid()) : words("generator.vacant"));
        view.text("#TankAmount", Format.number(amount) + " / " + Format.number(capacity) + " mB");

        // The current charge can outlast the contents of the tank or differ from a refill.
        String fluid = generator.burningFluid();
        if (fluid.isEmpty() && generator.burning() > 0) {
            view.text("#Dose", words("generator.burnLeft") + " " + time((int) Math.ceil(generator.burning())));
        } else {
            if (fluid.isEmpty()) {
                fluid = tank.fluid();
            }
            float seconds = (float) (Generator.liquidSeconds(fluid) * generator.burnFactor());
            String duration = words("time.seconds").replace("{seconds}", Format.number(seconds));
            view.text("#Dose", fluid.isEmpty() ? words("largeGenerator.liquid")
                : FluidContainers.name(fluid) + " · " + duration + " / " + Generator.LIQUID_BATCH + " mB");
        }
    }

    private String status(Generator generator) {
        if (generator.paused()) {
            return words("machine.paused");
        }
        if (!generator.boiling() && generator.isFull()) {
            return words("generator.full");
        }
        double seconds = generator.fuelLeft();
        if (seconds <= 0) {
            return words("largeGenerator.empty").replace("{amount}", Integer.toString(Generator.LIQUID_BATCH));
        }
        if (generator.boiling()) {
            return words(generator.generatedLastTick() ? "generator.steam" : "generator.dry");
        }
        return words("largeGenerator.running").replace("{time}", time((int) Math.ceil(seconds)));
    }

    /** A time as "45 s", or "2 min 5 s". */
    private String time(int seconds) {
        if (seconds < 60) {
            return words("time.seconds").replace("{seconds}", Integer.toString(seconds));
        }
        return words("time.minutes").replace("{minutes}", Integer.toString(seconds / 60)).replace("{seconds}", Integer.toString(seconds % 60));
    }
}
