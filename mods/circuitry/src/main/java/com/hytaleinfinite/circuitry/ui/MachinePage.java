package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * The screen of a machine that works by recipes: it has a slot for what it's to work on, some for
 * what it has made, and says how it's getting on.
 */
abstract class MachinePage extends EnergyScreen<PoweredMachine> {
    /** Which of the mod's texts are this machine's own. */
    private final String texts;
    private final boolean oneStrokePerBatch;

    MachinePage(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block, @Nonnull String layout,
                @Nonnull String texts, boolean oneStrokePerBatch) {
        super(player, world, block, layout, 6, PoweredMachines::at);
        this.texts = texts + ".";
        this.oneStrokePerBatch = oneStrokePerBatch;
    }

    /** Number any further slots on each side starting at two. */
    @Nonnull
    @Override
    protected final List<Slot> slots() {
        PoweredMachine machine = block();
        List<Slot> slots = new ArrayList<>();
        for (short slot = 0; slot < machine.inputSlots(); slot++) {
            slots.add(new Slot(slot == 0 ? "Input" : "Input" + (slot + 1), machine.input(), slot, machine::takes));
        }
        for (int slot = 0; slot < machine.outputSlots(); slot++) {
            slots.add(Slot.output(slot == 0 ? "Output" : "Output" + (slot + 1), machine.output(), slot));
        }
        return slots;
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        showRate(view, "#In", block().inPerTick());
        showRate(view, "#Used", block().usedPerTick());
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        PoweredMachine machine = block();
        // A completed job clears progress on its last working tick. Finish the stroke before parking.
        int frame = 0;
        if (machine.status() == PoweredMachine.Status.WORKING) {
            frame = oneStrokePerBatch ? (int) Math.ceil(machine.progressShare() * TOP_FRAMES) : driveFrame();
            if (frame == 0) {
                frame = TOP_FRAMES;
            }
        }
        showTop(view, frame);
        view.text("#Status", switch (machine.status()) {
            case IDLE -> words(texts + (machine.washOnly() ? "wetInput" : "empty"));
            case TOO_FEW -> words(texts + "tooFew").replace("{count}", Integer.toString(machine.worksOn()));
            case FULL -> words("machine.full");
            case NO_ENERGY -> words("machine.noEnergy");
            case NO_WATER -> words(texts + "noWater");
            case PAUSED -> words("machine.paused");
            case WORKING -> words(texts + (machine.washing() ? "washing" : "working"))
                .replace("{seconds}", Integer.toString((int) Math.ceil(machine.secondsLeft())));
        });
    }
}
