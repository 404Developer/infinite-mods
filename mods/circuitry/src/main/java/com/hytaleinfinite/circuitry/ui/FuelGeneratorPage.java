package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The current burn, remaining fuel and live power readings on both generator towers. */
public final class FuelGeneratorPage extends EnergyScreen<CompactGenerator> {
    public static final String BIO = CompactGenerators.BIO;
    public static final String LAVA = CompactGenerators.LAVA;
    private static final int BURN_STEPS = 10;
    private static final int TANK_ROWS = 12;

    private FuelGeneratorPage(PlayerRef player, World world, Vector3i block, boolean lava) {
        super(player, world, block, lava ? LAVA : BIO, 6, (w, x, y, z) -> {
            // A different tower rebuilt on this spot needs its own layout and slot bindings.
            CompactGenerator generator = CompactGenerators.at(w, x, y, z);
            return generator != null && generator.lava() == lava ? generator : null;
        });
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
        return generator.lava() ? List.of()
            : List.of(new Slot("Fuel", generator.fuel(), (short) 0, stack -> CompactGenerator.burnTime(stack) > 0));
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        if (block().lava()) {
            view.text("#Dose", CompactGenerator.LAVA_BATCH + " mB / " + time(CompactGenerator.LAVA_SECONDS));
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        CompactGenerator generator = block();
        showTop(view, generator.generating() ? driveFrame() : 0);
        showRate(view, "#Made", generator.madePerTick());
        showRate(view, "#Out", generator.outPerTick());
        showLit(view, "#Burn", BURN_STEPS, (int) Math.ceil(generator.burningShare() * BURN_STEPS));
        view.text("#BurnTime", time(generator.burning()));
        if (generator.lava()) {
            int amount = generator.fluidAmount();
            int capacity = generator.fluidCapacity();
            // The first drop lights one row and only a full tank lights the last.
            int rows = amount >= capacity ? TANK_ROWS : Math.min(TANK_ROWS - 1, Math.ceilDiv(amount * TANK_ROWS, capacity));
            showLit(view, "#Tank", TANK_ROWS, rows);
            view.text("#TankAmount", Format.number(amount) + " / " + Format.number(capacity) + " mB");
        }
        view.text("#Status", status(generator));
    }

    private String status(CompactGenerator generator) {
        if (generator.paused()) {
            return words("machine.paused");
        }
        if (generator.isFull()) {
            return words("generator.full");
        }
        double remaining = generator.fuelLeft();
        if (remaining <= 0) {
            return words(generator.lava() ? "lavaGenerator.empty" : "bioGenerator.empty");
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
