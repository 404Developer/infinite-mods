package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Search;
import com.hytaleinfinite.circuitry.mining.MiningTargets.Site;
import java.util.function.LongFunction;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Optical transfers and bounded laser passes. These never load chunks or bypass a block's removal event. */
final class LaserTools {
    private LaserTools() {}

    static boolean receiver(World world, long controller, long target) {
        int x = BlockPos.x(target), y = BlockPos.y(target), z = BlockPos.z(target);
        return Blocks.base(world, x, y, z) != controller && (BeamMaterials.seed(Blocks.type(world, x, y, z))
            || AtomicForges.at(world, x, y, z) != null
            || EnergyLookup.find(world, x, y, z, null) != null || ArcaneMachines.laser(world, x, y, z, 1, true) > 0);
    }

    private static long centre(long controller, Direction front, MiningMachine m) {
        long aim = m.aim();
        if (aim == 0) return BlockPos.offset(controller, (2 + m.radius()) * front.dx, 0, (2 + m.radius()) * front.dz);
        return BlockPos.offset(controller, BlockPos.x(aim), BlockPos.y(aim), BlockPos.z(aim));
    }

    static boolean visible(long controller, long target, Vector3dc aperture, LongFunction<String> read) {
        var contact = MiningRay.contact(aperture, target, false, false);
        return MiningRay.clearPath(aperture, contact, p -> p == controller || p == target || "".equals(read.apply(p)));
    }

    /** Permission policies can change either the controller or its surroundings before contact. */
    static boolean active(World world, long controller, Direction front, MiningMachine m, LaserRun run) {
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        return m.plan.run == run && MiningMachines.at(world, x, y, z) == m
            && Assemblies.isReady(world, x, y, z) && m.stillFitted(world, controller)
            && front == Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1))
            && SignalInputs.level(world, x, y, z) == 0
            && m.plan.authorized(world.getWorldConfig().getUuid(), controller, front,
                com.hytaleinfinite.circuitry.machine.WorkArea.find(world, controller, front, 2, MiningTargets.BORDER));
    }

    private static boolean connected(World world, long controller, Direction front, MiningMachine m,
                                     LaserRun run, long target, Vector3dc aperture) {
        return m.transmitting() && active(world, controller, front, m, run)
            && run.receiver().check(world, target) == Status.WORKING
            && visible(controller, target, aperture, new QuarryWork.Sight(world, BlockPos.offset(controller, front)));
    }

    static void transmit(World world, long controller, Direction front, MiningMachine m, Vector3d aperture, MiningBeam beams) {
        long target = centre(controller, front, m);
        var sight = new QuarryWork.Sight(world, BlockPos.offset(controller, front));
        int x = BlockPos.x(target), y = BlockPos.y(target), z = BlockPos.z(target);
        var run = m.plan.run;
        var receiver = run.receiver();
        Status state = receiver == null ? Status.BORDER_CHANGED : receiver.check(world, target);
        if (state == Status.UNLOADED) {
            m.status = state;
            return;
        }
        if (state != Status.WORKING || receiver.base() == controller) {
            m.stop(world, controller, Status.BORDER_CHANGED);
            return;
        }
        long base = receiver.base();
        if (!visible(controller, target, aperture, sight)) {
            m.status = Status.BLOCKED;
            return;
        }
        long amount = Math.min(m.getAmount(), m.transmissionLimit());
        if (amount <= 0) {
            m.status = Status.NO_ENERGY;
            return;
        }
        boolean policy = MachinePermissions.registered();
        if (!LaserOperator.allowed(world, m, target, MachinePermissions.Kind.USE, "Power")
                || base != target && !LaserOperator.allowed(world, m, base, MachinePermissions.Kind.USE, "Power")) {
            if (m.plan.run == run) m.stop(world, controller, Status.PROTECTED);
            return;
        }
        if (m.plan.run != run || m.getAmount() < amount) return;
        // Re-read both ends after external callbacks, including a same-type replacement.
        if (policy && !connected(world, controller, front, m, run, target, aperture)) {
            m.stop(world, controller, Status.BORDER_CHANGED);
            return;
        }
        boolean growing = BeamMaterials.seed(Blocks.type(world, x, y, z));
        long accepted;
        if (growing) {
            var seed = PrismSeed.at(world, target);
            accepted = seed == null ? 0 : seed.advance(world, controller, target, m.plan.owner, amount, MiningMachines.LASER,
                () -> LaserOperator.allowed(world, m, target, MachinePermissions.Kind.USE, "Power")
                    && m.getAmount() >= amount && connected(world, controller, front, m, run, target, aperture), m);
        } else {
            var forge = AtomicForges.at(world, x, y, z);
            accepted = m.pulse(amount, () -> forge == null
                ? ArcaneMachines.laser(world, x, y, z, amount, false) : forge.laser(amount, false));
            if (accepted == 0 && forge == null && m.current(world, controller, run)) {
                var store = EnergyLookup.find(world, x, y, z, null);
                if (store != null && store.canInsert()) {
                    accepted = m.pulse(amount, () -> UpgradeRack.guardedInsert(store, amount,
                        () -> connected(world, controller, front, m, run, target, aperture)));
                }
            }
        }
        if (accepted > 0) BlockEntities.markChanged(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        if (!m.current(world, controller, run)) return;
        if (accepted <= 0) {
            m.status = Status.FULL;
            return;
        }
        m.beam(growing ? "Crystal growth" : "Power", target);
        beams.aim(world, controller, aperture, new Site(target, "Power", false, 0, 1, "", false), false, false);
    }

    static Search cube(World world, long controller, Direction front, MiningMachine m, Vector3dc aperture,
                       LongFunction<String> read) {
        var plan = m.plan;
        long center = centre(controller, front, m);
        int radius = plan.radius;
        if (m.follow()) {
            // Keep the current cube while its centre is being removed. Only a completed sweep
            // can acquire a farther point along the same authorized ray.
            if (plan.focus == 0) {
                var hit = QuarryWork.line(world, controller, front, m, aperture, read);
                if (hit.site() == null) return hit;
                plan.focus = hit.site().pos();
            }
            center = plan.focus;
            radius = Math.min(radius, Math.max(0, (int) distance(controller, center) - 2));
        }
        int size = radius * 2 + 1, count = size * size * size;
        // Visit the contact first, then walk the volume without allocating a list of all its cells.
        // A paid target keeps the same index until the cut commits. Never force a chunk to load.
        for (int n = 0; n < Math.min(128, count); n++) {
            int index = (m.scanCursor + count / 2) % count;
            long pos = BlockPos.offset(center, index % size - radius, radius - index / (size * size), index / size % size - radius);
            int height = BlockPos.y(pos);
            if (height >= 1 && height < ChunkUtil.HEIGHT && pos != controller
                    && distance(controller, pos) <= MiningTargets.RANGE) {
                String id = read.apply(pos);
                if (id == null) {
                    plan.skipped = Status.UNLOADED;
                } else if (!id.isEmpty() && visible(controller, pos, aperture, read)) {
                    var drop = LaserBreaks.preview(world, pos, m);
                    if (drop == MiningTargets.Preview.GROWING) {
                        if (plan.skipped == Status.COMPLETE) plan.skipped = Status.GROWING;
                    } else if (drop != null) {
                        if (!drop.fits()) return new Search(null, Status.FULL, false);
                        return new Search(new Site(pos, id, false, index, count, drop.product(), id.startsWith(Deposits.NODE),
                            drop.fixture()),
                            Status.WORKING, false);
                    }
                }
            }
            m.scanCursor = (m.scanCursor + 1) % count;
            if (++plan.searched >= count) {
                var status = plan.skipped;
                plan.resetSearch();
                m.scanCursor = 0;
                if (status == Status.COMPLETE && m.follow()) {
                    plan.focus = 0;
                    status = Status.SCANNING;
                }
                return new Search(null, status, false);
            }
        }
        return new Search(null, Status.SCANNING, false);
    }

    /** Whole fixtures must fit the same volume that acquired their origin. */
    static boolean inCube(long controller, Direction front, MiningMachine machine, long contact, long pos) {
        var plan = machine.plan;
        // The first line survey tests the contacted fixture before the sweep records its focus.
        long center = machine.follow() ? (plan.focus == 0 ? contact : plan.focus) : centre(controller, front, machine);
        int radius = machine.follow() ? Math.min(plan.radius, Math.max(0, (int) distance(controller, center) - 2))
            : plan.radius;
        return Math.abs(BlockPos.x(pos) - BlockPos.x(center)) <= radius
            && Math.abs(BlockPos.y(pos) - BlockPos.y(center)) <= radius && Math.abs(BlockPos.z(pos) - BlockPos.z(center)) <= radius;
    }

    private static double distance(long a, long b) {
        double x = BlockPos.x(a) - BlockPos.x(b), y = BlockPos.y(a) - BlockPos.y(b), z = BlockPos.z(a) - BlockPos.z(b);
        return Math.sqrt(x * x + y * y + z * z);
    }
}
