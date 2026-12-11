package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Circuitry_Large_Generator": the screen a large generator opens when used. It has slots for fuel,
 * over a firebox; and on top are its pistons, which pump for as long as it runs.
 */
public final class LargeGeneratorPage extends EnergyScreen<Generator> {
    public static final String ID = "Circuitry_Large_Generator";
    /** How many slots for fuel the screen has. */
    private static final int FUEL_SLOTS = 3;
    /** How many pictures there are of its pistons through one stroke, each shown for this long, in ticks. */
    private static final int STROKES = 8;
    private static final int STROKE_TICKS = 3;
    /** How many looks its fire has, each shown for this long, in ticks. */
    private static final int FIRES = 2;
    private static final int FIRE_TICKS = 6;

    private LargeGeneratorPage(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, ID, 7, Generators::at);
    }

    /** The screen of a block, or null if it's no generator. */
    @Nullable
    public static LargeGeneratorPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        return Generators.at(world, block.x, block.y, block.z) == null ? null : new LargeGeneratorPage(player, world, block);
    }

    @Nonnull
    @Override
    protected List<Slot> slots() {
        List<Slot> slots = new ArrayList<>(FUEL_SLOTS);
        for (int slot = 0; slot < Math.min(FUEL_SLOTS, block().fuelSlots()); slot++) {
            slots.add(new Slot("Fuel" + (slot + 1), block().fuel(), (short) slot, stack -> Generator.burnTime(stack) > 0));
        }
        return slots;
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        showRate(view, "#Made", block().madePerTick());
        showRate(view, "#Out", block().outPerTick());
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        Generator generator = block();
        boolean runs = generator.isLit();
        long now = world.getTick();
        showOne(view, "#Stroke", STROKES, runs ? (int) (now / STROKE_TICKS % STROKES) + 1 : 1);
        showOne(view, "#Fire", FIRES, runs ? (int) (now / FIRE_TICKS % FIRES) + 1 : 0);
        view.visible("#Lamps", runs);
        view.text("#Status", status(generator));
    }

    private String status(Generator generator) {
        if (generator.isFull()) {
            return words("generator.full");
        }
        double seconds = generator.fuelLeft();
        if (seconds <= 0) {
            return words("generator.empty");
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
