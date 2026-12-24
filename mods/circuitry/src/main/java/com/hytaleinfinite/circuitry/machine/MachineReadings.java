package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import javax.annotation.Nullable;

/** SignalReadings resolves a built machine's parts to its controller before calling these providers. */
public final class MachineReadings {
    private MachineReadings() {}

    public static void setup() {
        SignalReadings.register("Circuitry_Powered_Furnace", MachineReadings::machine);
        SignalReadings.register("Circuitry_Pulverizer", MachineReadings::machine);
        SignalReadings.register("Circuitry_Grinder", MachineReadings::machine);
        SignalReadings.register("Circuitry_Assembler", MachineReadings::machine);
        SignalReadings.register("Circuitry_Foundry", MachineReadings::machine);
        SignalReadings.register(PoweredMachine.CENTRIFUGE, MachineReadings::machine);
        SignalReadings.register(PoweredMachine.SPLICER, MachineReadings::machine);
        SignalReadings.register(Batteries.LARGE, MachineReadings::battery, Kind.ENERGY);
        SignalReadings.register(Batteries.HIGH_CAPACITY, MachineReadings::battery, Kind.ENERGY);
        SignalReadings.register("Circuitry_Fuel_Generator", MachineReadings::generator);
        SignalReadings.register("Circuitry_Large_Generator", MachineReadings::generator);
        SignalReadings.register("Circuitry_Fluid_Pump", MachineReadings::pump);
    }

    @Nullable
    private static Reading machine(World world, int x, int y, int z, Kind kind) {
        if (kind != Kind.ITEMS && kind != Kind.ACTIVITY && kind != Kind.PROGRESS) {
            return null;
        }
        PoweredMachine machine = PoweredMachines.at(world, x, y, z);
        if (machine == null) {
            return null;
        }
        if (kind == Kind.ACTIVITY) {
            return activity(machine.status() == PoweredMachine.Status.WORKING);
        }
        if (kind == Kind.PROGRESS) return progress(machine.progressShare());
        int inputs = machine.inputSlots(), outputs = machine.outputSlots();
        double used = SignalReadings.filledSlots(machine.input(), inputs) + SignalReadings.filledSlots(machine.output(), outputs);
        return new Reading(kind, used, inputs + outputs);
    }

    @Nullable
    private static Reading generator(World world, int x, int y, int z, Kind kind) {
        if (kind != Kind.ITEMS && kind != Kind.ACTIVITY && kind != Kind.PROGRESS) {
            return null;
        }
        Generator generator = Generators.at(world, x, y, z);
        if (generator == null) {
            return null;
        }
        if (kind == Kind.ACTIVITY) {
            return activity(generator.generatedLastTick());
        }
        if (kind == Kind.PROGRESS) return burnProgress(generator.burningShare());
        int slots = generator.fuelSlots();
        double amount = SignalReadings.filledSlots(generator.fuel(), slots);
        if (generator.large()) amount += SignalReadings.filledSlots(generator.returns(), 1);
        return new Reading(kind, amount, slots + (generator.large() ? 1 : 0));
    }

    @Nullable
    private static Reading pump(World world, int x, int y, int z, Kind kind) {
        if (kind != Kind.ACTIVITY) {
            return null;
        }
        FluidPump pump = FluidPump.at(world, x, y, z);
        return pump == null ? null : activity(pump.isPumping());
    }

    @Nullable
    private static Reading battery(World world, int x, int y, int z, Kind kind) {
        if (kind != Kind.ITEMS && kind != Kind.ACTIVITY && kind != Kind.PROGRESS) return null;
        var bank = Batteries.at(world, x, y, z);
        if (bank == null || !bank.expandable()) return null;
        if (kind == Kind.ITEMS) return SignalReadings.inventory(bank.socket());
        return kind == Kind.ACTIVITY ? activity(true) : progress(0);
    }

    /** Work advances from zero. An empty firebox has no running cycle. */
    static Reading burnProgress(double remaining) { return progress(remaining > 0 ? 1 - remaining : 0); }

    public static Reading progress(double share) {
        double fraction = Double.isFinite(share) ? Math.clamp(share, 0, 1) : 0;
        return new Reading(Kind.PROGRESS, fraction, 1, (int) (fraction * com.hytaleinfinite.api.signal.SignalInputs.MAX));
    }

    private static Reading activity(boolean working) {
        return new Reading(Kind.ACTIVITY, working ? 1 : 0, 1);
    }

}
