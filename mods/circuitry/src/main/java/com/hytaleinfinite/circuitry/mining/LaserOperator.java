package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/** Use the operator identity for each contact. No network session, player inventory or chunk tickets. */
final class LaserOperator {
    private LaserOperator() {}

    static boolean allowed(World world, MiningMachine machine, long pos, Kind kind, String product) {
        var plan = machine.plan;
        var run = plan.run;
        if (plan.owner == null || run == null) return false;
        if (!MachinePermissions.registered()) return true;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var target = Blocks.type(world, x, y, z);
        return target != null && MachinePermissions.check(new MachinePermissions.Contact(world, plan.owner, x, y, z,
            plan.locked() ? com.hytaleinfinite.api.world.Direction.DOWN : run.front(), kind, MiningMachines.LASER,
            target, new ItemStack(MiningMachines.LASER), product)) != MachinePermissions.Decision.DENY;
    }

    /** Check a saved Start in its own world before allowing a new survey or transfer. A policy
     * or native Use listener may have changed while the section was away. Every actual contact
     * still goes through the regular per-stroke checks. */
    static Status resume(World world, long pos, Direction front, MiningMachine machine) {
        var plan = machine.plan;
        var run = plan.run;
        var area = WorkArea.find(world, pos, front, 2, MiningTargets.BORDER);
        if (area.unloaded()) return Status.UNLOADED;
        if (run == null || !plan.authorized(world.getWorldConfig().getUuid(), pos, front, area)) return Status.BORDER_CHANGED;
        long hit = BlockPos.offset(pos, BlockPos.x(plan.aim), BlockPos.y(plan.aim), BlockPos.z(plan.aim));
        var receiver = run.receiver();
        if (receiver != null) {
            var status = receiver.check(world, hit);
            if (status != Status.WORKING) return status;
        }
        if (!consult(world, machine, player -> use(world, machine, player, pos)
                && (receiver == null || use(world, machine, player, hit)
                    && (receiver.base() == hit || use(world, machine, player, receiver.base()))))) {
            return Status.PROTECTED;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (machine.plan.run != run || MiningMachines.at(world, x, y, z) != machine
                || !Assemblies.isReady(world, x, y, z) || !run.matches(plan) || !machine.stillFitted(world, pos)
                || front != Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1))) {
            return Status.BORDER_CHANGED;
        }
        return SignalInputs.level(world, x, y, z) == 0 ? Status.WORKING : Status.PAUSED;
    }

    static boolean supports(World world, MiningMachine machine, MiningTargets.Site site) {
        if (site.fixture() == null) return false;
        for (long pos : site.fixture().supports()) {
            if (!allowed(world, machine, pos, Kind.USE, site.product())) return false;
        }
        return true;
    }

    /** Bind the first survey of a fixture. Only the owner may write an installation
     * marker and only after checking the entire footprint. The final cut has its own vetoes. */
    @Nullable
    static LaserRun.Receiver fixture(World world, MiningMachine machine, MiningTargets.Site site) {
        var run = machine.plan.run;
        var before = site.fixture();
        if (run == null || before == null || !before.source().isValid() || !supports(world, machine, site)) return null;
        for (long cell : before.spaces()) {
            if (!allowed(world, machine, cell, Kind.BREAK, site.product())) return null;
        }
        if (!consult(world, machine, player -> {
                for (long pos : before.supports()) if (!use(world, machine, player, pos, site.product())) return false;
                long origin = before.spaces().getFirst();
                return use(world, machine, player, site.pos(), site.product())
                    && (origin == site.pos() || use(world, machine, player, origin, site.product()));
            }) || !supports(world, machine, site)
                || machine.plan.run != run || MiningMachines.at(world, BlockPos.x(run.pos()), BlockPos.y(run.pos()),
                    BlockPos.z(run.pos())) != machine || !before.source().isValid()) return null;
        for (long cell : before.spaces()) {
            if (!allowed(world, machine, cell, Kind.BREAK, site.product())) return null;
        }
        // The last policy may also stop, replace or pause the head. Never bind a stale shot.
        if (!LaserTools.active(world, run.pos(), run.front(), machine, run)) return null;
        var current = LaserBreaks.preview(world, site.pos(), machine);
        if (current == null || !before.same(current.fixture()) || !current.fits()) return null;
        return LaserRun.Receiver.read(world, site.pos(), before.installed());
    }

    private static boolean use(World world, MiningMachine machine, PlayerRef player, long pos) {
        return use(world, machine, player, pos, "Resume");
    }

    private static boolean use(World world, MiningMachine machine, PlayerRef player, long pos, String product) {
        return allowed(world, machine, pos, Kind.USE, product)
            && MachineActor.use(world, player.getReference(), pos, InteractionType.Use, new ItemStack(MiningMachines.LASER))
            && allowed(world, machine, pos, Kind.USE, product);
    }

    /** Break listeners query PlayerRef on the target world's entity store. Never borrow another
     * player's identity or use the real owner's entity on a foreign world thread. */
    static boolean consult(World world, MiningMachine machine, Predicate<PlayerRef> action) {
        return machine.plan.run != null && MachineActor.consult(world, machine.plan.owner, "Mining Laser", action);
    }
}
