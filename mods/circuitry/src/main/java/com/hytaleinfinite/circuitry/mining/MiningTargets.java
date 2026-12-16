package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Kind;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.joml.Vector3dc;

/** Only the drill works a renewable source. A laser site always names a real, exposed block. */
final class MiningTargets {
    static final int RANGE = 128;
    static final int BORDER = 16;

    record Site(long pos, String metal, boolean quarry, int index, int count, String product, boolean node) {}
    record Search(@Nullable Site site, Status status, boolean quarry) {}

    private MiningTargets() {}

    static Search find(World world, long controller, Direction front, MiningMachine machine, @Nullable Vector3dc aperture) {
        if (machine.kind() == Kind.DRILL) {
            return drill(controller, front, machine, p -> Deposits.read(world, p), machine::canCollect);
        }
        return QuarryWork.find(world, controller, front, machine, aperture);
    }

    /** The controller sits in the middle of the front row. Each column stops at its first solid. */
    static Search drill(long controller, Direction front, MiningMachine machine, LongFunction<String> read, Predicate<String> fits) {
        Status stop = Status.NO_NODE;
        for (int n = 0; n < 9; n++) {
            int index = (machine.cursor % 9 + n) % 9;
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
                String product = "Ore_" + metal;
                if (fits.test(product)) {
                    return new Search(new Site(pos, metal, false, index, 9, product, id.startsWith(Deposits.NODE)),
                        Status.WORKING, false);
                }
                if (machine.paid() && machine.matches(pos, metal, false)) return new Search(null, Status.FULL, false);
                stop = Status.FULL;
                break;
            }
        }
        return new Search(null, stop, false);
    }

    /** Never look through a non-mineable obstruction, even to reach a selected void product. */
    static Search straight(long controller, Direction front, LongFunction<String> read,
                           LongFunction<String> drops, Predicate<String> fits) {
        long pos = controller;
        for (int n = 1; n <= RANGE; n++) {
            pos = BlockPos.offset(pos, front);
            String id = read.apply(pos);
            if (id == null) return new Search(null, Status.UNLOADED, false);
            if (id.isEmpty()) continue;
            String product = drops.apply(pos);
            if (product == null) return new Search(null, Status.BLOCKED, false);
            if (!fits.test(product)) return new Search(null, Status.FULL, false);
            return new Search(new Site(pos, id, false, 0, 1, product, id.startsWith(Deposits.NODE)), Status.WORKING, false);
        }
        return new Search(null, Status.COMPLETE, false);
    }

    /** Sweep near to far. Each pass starts after the last delivery and exposes one layer at a time. */
    static Search survey(MiningMachine machine, WorkArea area, Vector3dc aperture, LongFunction<String> read,
                         LongFunction<String> drops, Predicate<String> fits) {
        var plan = machine.plan;
        int count = area.count();
        int drop = Math.max(0, Math.min(plan.depth, BlockPos.y(area.first()) - 1));
        int budget = Math.max(1, Math.min(32, 768 / (drop + 1)));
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
            for (int d = 0; d <= drop; d++) {
                long pos = BlockPos.offset(column, 0, -d, 0);
                String id = read.apply(pos);
                if (id == null) return new Search(null, Status.UNLOADED, true);
                if (id.isEmpty()) continue;
                String product = drops.apply(pos);
                if (product == null) {
                    reason = Status.PROTECTED;
                    break;
                }
                if (!fits.test(product)) {
                    reason = Status.FULL;
                    break;
                }
                plan.resetSearch();
                return new Search(new Site(pos, id, true, index, count, product, id.startsWith(Deposits.NODE)),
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
                || reason == Status.PROTECTED && plan.skipped == Status.BLOCKED) {
            plan.skipped = reason;
        }
    }
}
