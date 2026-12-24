package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Kind;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Only the drill works a renewable source. A laser site always names a real, exposed block. */
final class MiningTargets {
    static final int RANGE = 128;
    static final int BORDER = WorkArea.STANDARD;

    record Site(long pos, String metal, boolean quarry, int index, int count, String product, boolean node,
                @Nullable FieldFixtures.Fixture fixture) {
        Site(long pos, String metal, boolean quarry, int index, int count, String product, boolean node) {
            this(pos, metal, quarry, index, count, product, node, null);
        }
    }
    record Search(@Nullable Site site, Status status, boolean quarry) {}
    /** A display label and space for the entire drop table, including item metadata. */
    record Preview(String product, boolean fits, @Nullable FieldFixtures.Fixture fixture) {
        Preview(String product, boolean fits) { this(product, fits, null); }
        static final Preview GROWING = new Preview("", false);
    }

    private MiningTargets() {}

    static Search find(World world, long controller, Direction front, MiningMachine machine, @Nullable Vector3dc aperture) {
        if (machine.kind() == Kind.DRILL) {
            return drill(controller, front, machine, p -> Deposits.read(world, p), machine::canCollect);
        }
        return QuarryWork.find(world, controller, front, machine, aperture);
    }

    /** One topmost deposit in this column, shared by manual surveys and powered extraction. */
    static Search bore(long controller, Direction front, int index, LongFunction<String> read) {
        int across = index % 3 - 1, back = index / 3;
        long column = BlockPos.offset(controller, front.dz * across - front.dx * back, 0,
            -front.dx * across - front.dz * back);
        for (int depth = 1; depth <= 3; depth++) {
            long pos = BlockPos.offset(column, 0, -depth, 0);
            String id = read.apply(pos);
            if (id == null) return new Search(null, Status.UNLOADED, false);
            if (id.isEmpty()) continue;
            var match = Deposits.check(read, pos, id);
            if (match == Deposits.Match.UNLOADED) return new Search(null, Status.UNLOADED, false);
            if (match != Deposits.Match.DEPOSIT) break;
            String metal = Deposits.candidate(id);
            return new Search(new Site(pos, metal, false, index, 9, Deposits.product(metal), id.startsWith(Deposits.NODE)),
                Status.WORKING, false);
        }
        return new Search(null, Status.NO_NODE, false);
    }

    /** The controller sits in the middle of the front row. Each column stops at its first solid. */
    static Search drill(long controller, Direction front, MiningMachine machine, LongFunction<String> read, Predicate<String> fits) {
        Status stop = Status.NO_NODE;
        for (int n = 0; n < 9; n++) {
            var result = bore(controller, front, (machine.cursor % 9 + n) % 9, read);
            if (result.status() == Status.UNLOADED) return result;
            var site = result.site();
            if (site == null) continue;
            if (fits.test(site.product())) return result;
            if (machine.paid() && machine.matches(site.pos(), site.metal(), false)) return new Search(null, Status.FULL, false);
            stop = Status.FULL;
        }
        return new Search(null, stop, false);
    }

    /** Never look through a non-mineable obstruction, even to reach a selected void product. */
    static Search straight(long controller, Direction front, LongFunction<String> read,
                           LongFunction<Preview> drops) {
        long pos = controller;
        for (int n = 1; n <= RANGE; n++) {
            pos = BlockPos.offset(pos, front);
            String id = read.apply(pos);
            if (id == null) return new Search(null, Status.UNLOADED, false);
            if (id.isEmpty()) continue;
            return lineTarget(pos, id, drops);
        }
        return new Search(null, Status.COMPLETE, false);
    }

    /** The selected direction is fixed. Also check the actual moving lens to the exposed face. */
    static Search aimed(long controller, long aim, Vector3dc aperture, LongFunction<String> read,
                        LongFunction<Preview> drops) {
        var from = new Vector3d(BlockPos.x(controller) + .5, BlockPos.y(controller) + .5, BlockPos.z(controller) + .5);
        var end = new Vector3d(BlockPos.x(aim), BlockPos.y(aim), BlockPos.z(aim)).normalize(RANGE).add(from);
        long[] hit = {controller};
        boolean clear = MiningRay.clearPath(from, end, pos -> {
            if (pos == controller || "".equals(read.apply(pos))) return true;
            hit[0] = pos;
            return false;
        });
        if (clear) return new Search(null, Status.COMPLETE, false);
        long pos = hit[0];
        int dx = BlockPos.x(pos) - BlockPos.x(controller), dy = BlockPos.y(pos) - BlockPos.y(controller);
        int dz = BlockPos.z(pos) - BlockPos.z(controller);
        if (dx * dx + dy * dy + dz * dz > RANGE * RANGE) return new Search(null, Status.COMPLETE, false);
        String id = read.apply(pos);
        if (id == null) return new Search(null, Status.UNLOADED, false);
        var contact = MiningRay.contact(aperture, pos, false, id.startsWith(Deposits.NODE));
        if (!MiningRay.clearPath(aperture, contact, p -> p == controller || p == pos || "".equals(read.apply(p)))) {
            return new Search(null, Status.BLOCKED, false);
        }
        return lineTarget(pos, id, drops);
    }

    private static Search lineTarget(long pos, String id, LongFunction<Preview> drops) {
        if (BeamMaterials.TARGET.equals(id)) return new Search(null, Status.COMPLETE, false);
        var drop = drops.apply(pos);
        if (drop == null) return new Search(null, Status.BLOCKED, false);
        if (drop == Preview.GROWING) return new Search(null, Status.GROWING, false);
        if (!drop.fits()) return new Search(null, Status.FULL, false);
        return new Search(new Site(pos, id, false, 0, 1, drop.product(), id.startsWith(Deposits.NODE), drop.fixture()),
            Status.WORKING, false);
    }

    /** Sweep near to far. Each pass starts after the last delivery and exposes one layer at a time. */
    static Search survey(MiningMachine machine, WorkArea area, Vector3dc aperture, LongFunction<String> read,
                         LongFunction<Preview> drops) {
        var plan = machine.plan;
        int count = area.count();
        int depth = Math.max(0, Math.min(plan.depth, BlockPos.y(area.first()) - 1));
        int budget = Math.max(1, Math.min(32, 768 / (depth + 1)));
        int start = machine.cursor % count;
        while (plan.searched < count && budget-- > 0) {
            int index = (start + plan.searched) % count;
            long column = area.cell(index);
            Status sight = MiningRay.sight(aperture, column, read);
            if (sight == Status.UNLOADED) return new Search(null, sight, true);
            if (sight == Status.BLOCKED) {
                skip(plan, sight);
                continue;
            }
            Status reason = Status.COMPLETE;
            for (int d = 0; d <= depth; d++) {
                long pos = BlockPos.offset(column, 0, -d, 0);
                String id = read.apply(pos);
                if (id == null) return new Search(null, Status.UNLOADED, true);
                if (id.isEmpty()) continue;
                var drop = drops.apply(pos);
                if (drop == null || drop == Preview.GROWING) {
                    reason = drop == null ? Status.PROTECTED : Status.GROWING;
                    break;
                }
                if (!drop.fits()) {
                    reason = Status.FULL;
                    break;
                }
                plan.resetSearch();
                return new Search(new Site(pos, id, true, index, count, drop.product(), id.startsWith(Deposits.NODE), drop.fixture()),
                    Status.WORKING, true);
            }
            skip(plan, reason);
        }
        if (plan.searched < count) return new Search(null, Status.SCANNING, true);
        var end = plan.skipped;
        plan.resetSearch();
        return new Search(null, end, true);
    }

    private static void skip(QuarryPlan plan, Status reason) {
        plan.searched++;
        if (reason == Status.FULL || plan.skipped == Status.COMPLETE
                || plan.skipped == Status.GROWING && reason != Status.COMPLETE
                || reason == Status.PROTECTED && plan.skipped == Status.BLOCKED) {
            plan.skipped = reason;
        }
    }
}
