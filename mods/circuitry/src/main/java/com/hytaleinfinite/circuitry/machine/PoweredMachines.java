package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.fluid.FluidTransport;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Each tick: every powered machine works. It's in its state {@value #WORKING} while it does. */
public final class PoweredMachines {
    public static final String WORKING = "Working";

    private static ComponentType<ChunkStore, PoweredMachine> type;

    private final BlockTracker machines;
    private final BlockTracker modules;

    public PoweredMachines(@Nonnull ComponentType<ChunkStore, PoweredMachine> componentType, @Nonnull BlockTracker machines, @Nonnull BlockTracker modules) {
        type = componentType;
        this.machines = machines;
        this.modules = modules;
    }

    /** The machine at a block, or null if there's none. */
    @Nullable
    public static PoweredMachine at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public void tick(@Nonnull World world) {
        float seconds = 1f / Math.max(1, world.getTps());
        long[] controllers = machines.positions(world);
        Arrays.sort(controllers);
        for (long pos : controllers) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            PoweredMachine machine = at(world, x, y, z);
            if (machine != null) {
                machine.clearModules(Cores.bonusSlots(world, x, y, z));
            }
        }
        MachineModule.assign(world, modules.positions(world));
        for (long pos : controllers) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            PoweredMachine machine = at(world, x, y, z);
            String idle = Assemblies.idleState(world, x, y, z);
            if (machine == null || idle == null) {
                continue;
            }
            if (machine.isCentrifuge() && machine.plumbingChanged()) {
                for (long space : Blocks.spaces(world, x, y, z)) FluidTransport.portsChanged(world, space);
            }
            boolean direct = SignalInputs.level(world, x, y, z) > 0;
            if (machine.gated() || direct) {
                machine.pause(direct);
            } else {
                var feed = machine.isCentrifuge() && !machine.input().isEmpty() ? machine.feed(world, x, y, z) : null;
                machine.work(seconds, feed);
            }
            if (machine.splicer() && machine.rackSignal != null) {
                SplicerRack.pulse(world, pos, machine, direct);
                if (at(world, x, y, z) != machine) continue;
            }
            boolean changed = machine.recharge(seconds);
            machine.finishControl(world);
            if (changed || machine.status() == PoweredMachine.Status.WORKING) {
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, machine.isLit() ? machine.workingState() : idle);
            if (machine.rollers != null) machine.rollers.tick(world, pos, machine);
        }
    }

    /** What the probe says of a machine. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        PoweredMachine machine = at(world, x, y, z);
        if (machine != null && Assemblies.isReady(world, x, y, z)) {
            machine.inspect(lines, world.getTps());
            if (machine.pulverizer()) {
                lines.add(RollerGuard.exposed(world, BlockPos.pack(x, y, z), machine)
                    ? "Rollers exposed · standing on top during grinding hurts"
                    : "Rollers guarded · the builder can open the guard on the machine screen");
            }
            if (machine.isCentrifuge()) {
                var feed = machine.feed(world, x, y, z);
                String water = feed == null ? "No attachment" : Format.number(feed.inlet().amount()) + " mB of " + feed.inlet().fluid();
                lines.add((machine.washOnly() ? "Wash only" : "Auto") + " · " + water);
            }
        }
    }
}
