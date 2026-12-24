package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
    private final DecimalFormat multiplier = new DecimalFormat("0.###×", DecimalFormatSymbols.getInstance(Locale.ROOT));

    MachinePage(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block, @Nonnull String layout,
                @Nonnull String texts, boolean oneStrokePerBatch) {
        super(player, world, block, layout, 6, connected(world, block, PoweredMachines::at));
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

    /** A capacitor can take the stored charge past the six digits on the original display. */
    private void showEnergy(View view, PoweredMachine machine) {
        long amount = machine.getAmount();
        boolean fits = amount < 1_000_000;
        view.visible("#Digits", fits);
        view.visible("#Stored", !fits);
        if (fits) {
            super.showLive(view);
        } else {
            view.text("#Stored", Format.number(amount));
        }
        String capacity = Format.number(machine.fittedCapacity()) + " E";
        view.text("#Capacity", "/ " + capacity);

        boolean graded = coreQuality() > 0;
        view.visible("#SlotGauge", graded);
        if (graded) {
            view.text("#CoreSlots", words("core.slots").replace("{used}", Integer.toString(machine.slotsUsed()))
                .replace("{limit}", Integer.toString(machine.moduleLimit())));
        }

        boolean expanded = machine.moduleLimit() > MachineModule.LIMIT || machine.processingModules() + machine.yieldModules()
            + machine.inventoryModules() + machine.splicedModules() + machine.controlModules() + machine.fluidModules() > 0;
        boolean fitted = machine.moduleCount() > 0 || expanded;
        view.visible("#Upgrades", fitted);
        if (fitted) {
            // Keep the rate and cost next to their active upgrades. Capacity is also on the main meter.
            boolean parallel = machine.processingModules() > 0;
            boolean spliced = machine.splicedModules() > 0 && machine.moduleCount() == machine.splicedModules();
            badge(view, "SpeedModules", parallel ? "extra" : spliced ? "spliced" : "speed",
                parallel ? machine.processingModules() : spliced ? machine.splicedModules() : machine.speedModules());
            boolean recovery = machine.yieldModules() > 0;
            badge(view, "EfficiencyModules", recovery ? "yield" : "efficiency",
                recovery ? machine.yieldModules() : machine.efficiencyModules());
            int ports = machine.inventoryModules() + machine.fluidModules() + machine.controlModules();
            String label = ports > 0 ? "ports" : "capacitors";
            if (ports == 1 && machine.control() != null) {
                label = switch (machine.control()) {
                    case HIGH -> "high";
                    case LOW -> "low";
                    case PULSE_ON, PULSE_OFF -> "pulse";
                    case METER -> "meter";
                };
            }
            badge(view, "Capacitors", label, ports > 0 ? ports : machine.capacitors());
            view.text("#SpeedFactor", multiplier.format(machine.speedFactor()));
            // The cost of a working tick includes speed upgrades even while the machine is idle.
            view.text("#WorkCost", Format.number(PowerClock.average(machine.workCost(), world.getTps())) + " E/t");
            view.text("#ModuleCapacity", expanded ? machine.slotsUsed() + "/" + machine.moduleLimit()
                + " " + words("upgrades.slots") : capacity);
        }
    }

    private void badge(View view, String element, String label, int count) {
        view.text("#" + element + "Label", words("upgrades." + label));
        view.text("#" + element, Integer.toString(count));
    }

    @Override
    protected void showLive(@Nonnull View view) {
        PoweredMachine machine = block();
        showEnergy(view, machine);
        // A completed job clears progress on its last working tick. Finish the stroke before parking.
        int frame = 0;
        if (machine.status() == PoweredMachine.Status.WORKING) {
            frame = oneStrokePerBatch ? (int) Math.ceil(machine.progressShare() * TOP_FRAMES) : driveFrame();
            if (frame == 0) {
                frame = TOP_FRAMES;
            }
        }
        showTop(view, frame);
        view.text("#Status", statusText(machine));
    }

    protected String statusText(PoweredMachine machine) {
        return switch (machine.status()) {
            case IDLE -> machine.outlet().isEmpty() ? words(texts + (machine.washOnly() ? "wetInput" : "empty"))
                : words("centrifuge.outlet").replace("{fluid}", machine.outlet());
            case TOO_FEW -> words(texts + "tooFew").replace("{count}", Integer.toString(machine.worksOn()));
            case FULL -> words("machine.full");
            case NO_ENERGY -> words("machine.noEnergy");
            case NO_WATER -> machine.reagentHint();
            case DRAIN_OUTPUT -> words("centrifuge.drain").replace("{fluid}", machine.outlet());
            case PAUSED -> pauseHint(machine);
            case WORKING -> words(texts + (machine.washing() ? "washing" : "working"))
                .replace("{seconds}", Integer.toString((int) Math.ceil(machine.secondsLeft())));
        };
    }

    private String pauseHint(PoweredMachine machine) {
        String key = machine.pausedBySignal() ? "direct" : switch (machine.control()) {
            case HIGH -> "high";
            case LOW -> "low";
            case PULSE_ON -> "pulseOn";
            case PULSE_OFF -> "pulseOff";
            case null, default -> "direct";
        };
        // The Centrifuge has its mode controls on the same line as the status.
        return words((machine.isCentrifuge() ? "machine.control.short." : "machine.control.") + key);
    }
}
