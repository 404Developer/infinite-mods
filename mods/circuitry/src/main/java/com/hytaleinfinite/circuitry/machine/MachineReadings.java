package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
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
        SignalReadings.register("Circuitry_Fuel_Generator", MachineReadings::generator);
        SignalReadings.register("Circuitry_Large_Generator", MachineReadings::generator);
        SignalReadings.register("Circuitry_Fluid_Pump", MachineReadings::pump);
    }

    @Nullable
    private static Reading machine(World world, int x, int y, int z, Kind kind) {
        if (kind != Kind.ITEMS && kind != Kind.ACTIVITY) {
            return null;
        }
        PoweredMachine machine = PoweredMachines.at(world, x, y, z);
        if (machine == null) {
            return null;
        }
        if (kind == Kind.ACTIVITY) {
            return activity(machine.status() == PoweredMachine.Status.WORKING);
        }
        int inputs = machine.inputSlots(), outputs = machine.outputSlots();
        double used = SignalReadings.filledSlots(machine.input(), inputs) + SignalReadings.filledSlots(machine.output(), outputs);
        return new Reading(kind, used, inputs + outputs);
    }

    @Nullable
    private static Reading generator(World world, int x, int y, int z, Kind kind) {
        if (kind != Kind.ITEMS && kind != Kind.ACTIVITY) {
            return null;
        }
        Generator generator = Generators.at(world, x, y, z);
        if (generator == null) {
            return null;
        }
        if (kind == Kind.ACTIVITY) {
            return activity(generator.generatedLastTick());
        }
        int slots = generator.fuelSlots();
        return new Reading(kind, SignalReadings.filledSlots(generator.fuel(), slots), slots);
    }

    @Nullable
    private static Reading pump(World world, int x, int y, int z, Kind kind) {
        if (kind != Kind.ACTIVITY) {
            return null;
        }
        FluidPump pump = FluidPump.at(world, x, y, z);
        return pump == null ? null : activity(pump.isPumping());
    }

    private static Reading activity(boolean working) {
        return new Reading(Kind.ACTIVITY, working ? 1 : 0, 1);
    }

}
