package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import javax.annotation.Nullable;

/** A view of the installed trays. Never expose inactive backing slots or a station's in-flight cargo. */
public record MachineSlots(long base, EnergyStorage device, SimpleItemContainer input, int inputs,
                           SimpleItemContainer output, int outputs) {
    @Nullable
    static MachineSlots at(World world, long base) {
        int x = BlockPos.x(base), y = BlockPos.y(base), z = BlockPos.z(base);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null) return null;
        EnergyStorage device = switch (block.getId()) {
            case "Circuitry_Block_Breaker", "Circuitry_Block_Placer", "Circuitry_Fertilizer" -> FieldMachines.at(world, x, y, z);
            case "Circuitry_Mining_Laser" -> MiningMachines.at(world, x, y, z);
            case "Circuitry_Drone_Station" -> Transmission.at(world, x, y, z);
            case FluidProcessors.CHILLER -> FluidProcessors.direct(world, x, y, z);
            case "Circuitry_Large_Generator" -> Generators.at(world, x, y, z);
            case CompactGenerators.BIO, CompactGenerators.LAVA -> CompactGenerators.at(world, x, y, z);
            case Batteries.LARGE, Batteries.HIGH_CAPACITY -> Batteries.at(world, x, y, z);
            default -> PoweredMachines.at(world, x, y, z);
        };
        return switch (device) {
            case PoweredMachine p -> new MachineSlots(base, p, p.input(), p.inputSlots(), p.output(), p.outputSlots());
            case FieldMachine f when f.kind() != FieldMachine.Kind.CUTTER ->
                new MachineSlots(base, f, f.input(), f.inputSlots(), f.output(), f.outputSlots());
            case MiningMachine m when m.kind() == MiningMachine.Kind.LASER ->
                new MachineSlots(base, m, null, 0, m.output(), m.outputSlots());
            case DroneStation d -> new MachineSlots(base, d, d.input(), DroneStation.SLOTS, d.output(), DroneStation.SLOTS);
            case FluidProcessor p when p.chiller() -> new MachineSlots(base, p, null, 0, p.output(), 1);
            case Generator g when g.large() -> new MachineSlots(base, g, g.fuel(), g.fuelSlots(), g.returns(), 1);
            case CompactGenerator g -> new MachineSlots(base, g, g.fuel(), 1, g.returns(), g.lava() ? 1 : 0);
            case Battery b when b.expandable() -> new MachineSlots(base, b, b.socket(), 1, null, 0);
            case null, default -> null;
        };
    }

    public boolean drone() { return device instanceof DroneStation; }
    public boolean exchangeable() { return !drone() && !(device instanceof Battery); }
    public boolean acceptsPulse() { return device instanceof PoweredMachine; }
    public int size() { return inputs + outputs; }
    public boolean valid(int index) { return index >= 0 && index < size(); }
    public boolean input(int index) { return index < inputs; }
    public short slot(int index) { return (short) (input(index) ? index : index - inputs); }
    SimpleItemContainer tray(int index) { return input(index) ? input : output; }

    public ItemStack sample(int index) {
        if (!valid(index)) return ItemStack.EMPTY;
        var stack = tray(index).getItemStack(slot(index));
        return ItemStack.isEmpty(stack) ? ItemStack.EMPTY : stack;
    }

    /** These two stations have extra admission, capacity and reservation rules of their own. */
    @Nullable
    ItemPort restricted(int index) {
        return switch (device) {
            case DroneStation d -> d.slotPort(slot(index), input(index));
            case Battery b -> b.port(null);
            default -> null;
        };
    }

    public int level(World world, ControlMode mode, boolean includeLiquid) {
        if (!mode.meter() || !mode.available(this)) return 0;
        if (device instanceof PoweredMachine machine) return mode.level(machine);
        if (mode.individual()) {
            var stack = sample(mode.index(this));
            int level = ItemStack.isEmpty(stack) ? 0 : new SignalReadings.Reading(Kind.ITEMS,
                stack.getQuantity(), Math.max(1, stack.getItem().getMaxStack())).level();
            if (includeLiquid && device instanceof DroneStation d && d.fluidEnabled()) {
                var tank = mode.input() ? d.sendTank() : d.takeTank();
                level = Math.max(level, new SignalReadings.Reading(Kind.FLUID, tank.amount(), tank.capacity()).level());
            }
            return level;
        }
        if (mode == ControlMode.CHARGE) {
            return new SignalReadings.Reading(Kind.ENERGY, device.getAmount(), device.getCapacity()).level();
        }
        if (mode == ControlMode.ACTIVE && device instanceof Battery) return SignalInputs.MAX;
        var kind = switch (mode) {
            case ACTIVE -> Kind.ACTIVITY;
            case PROGRESS -> Kind.PROGRESS;
            default -> Kind.ITEMS;
        };
        var reading = SignalReadings.read(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base), kind);
        return reading == null ? 0 : reading.level();
    }
}
