package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.server.core.inventory.ItemStack;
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

/** The default extraction path is always read-only. A locked plot has its own bounded survey. */
final class MiningTargets {
    static final int RANGE = 128;
    static final int BORDER = 16;

    record Site(long pos, String metal, boolean quarry, int index, int count, String product, boolean node) {}
    record Search(@Nullable Site site, Status status, boolean quarry, boolean covered) {
        Search(@Nullable Site site, Status status, boolean quarry) { this(site, status, quarry, false); }
    }

    private MiningTargets() {}

    static Search find(World world, long controller, Direction front, MiningMachine machine, @Nullable Vector3dc aperture) {
        WorkArea area = machine.kind() == Kind.LASER ? WorkArea.find(world, controller, front, 1, BORDER) : null;
        if (area != null && machine.locked()) {
            return QuarryWork.find(world, controller, front, machine, area, aperture);
        }
        return select(controller, front, machine, area, aperture, p -> Deposits.read(world, p),
            item -> machine.output().canAddItemStack(new ItemStack(item), false, true));
    }

    static Search select(long controller, Direction front, MiningMachine machine, @Nullable WorkArea area,
                         @Nullable Vector3dc aperture, LongFunction<String> read, Predicate<String> fits) {
        boolean drill = machine.kind() == Kind.DRILL;
        if (!drill && (area == null || !area.present())) {
            return straight(controller, front, read, fits);
        }
        if (!drill && (!area.valid() || aperture == null)) {
            return new Search(null, area.unloaded() ? Status.UNLOADED : Status.BLOCKED, true);
        }
        int count = drill ? 9 : area.count();
        Status stop = Status.NO_NODE;
        boolean covered = false;
        // Continue a partly paid stroke at the same site. Only advance the cursor on delivery.
        for (int n = 0; n < count; n++) {
            int index = (machine.cursor % count + n) % count;
            long column = drill ? drillCell(controller, front, index) : area.cell(index);
            for (int depth = drill ? 1 : 0; depth <= 3; depth++) {
                long pos = BlockPos.offset(column, 0, -depth, 0);
                String id = read.apply(pos);
                if (id == null) {
                    return new Search(null, Status.UNLOADED, !drill);
                }
                if (id.isEmpty()) {
                    continue;
                }
                var match = Deposits.check(read, pos, id);
                if (match == Deposits.Match.UNLOADED) {
                    return new Search(null, Status.UNLOADED, !drill);
                }
                if (match != Deposits.Match.DEPOSIT) {
                    if (!drill && !covered && QuarryWork.buried(pos, id, BlockPos.y(column) - 3, "", read) != null) {
                        covered = true;
                    }
                    break; // Only the first exposed block in each column can be worked.
                }
                if (!drill) {
                    Status sight = MiningRay.sight(aperture, pos, read);
                    if (sight == Status.UNLOADED) {
                        return new Search(null, sight, true);
                    }
                    if (sight == Status.BLOCKED) {
                        if (stop != Status.FULL) {
                            stop = sight;
                        }
                        break;
                    }
                }
                String metal = Deposits.candidate(id);
                var product = product(metal, drill);
                if (fits.test(product)) {
                    var site = new Site(pos, metal, !drill, index, count, product, id.startsWith(Deposits.NODE));
                    return new Search(site, Status.WORKING, !drill);
                }
                if (machine.paid() && machine.matches(pos, metal, !drill)) {
                    return new Search(null, Status.FULL, !drill);
                }
                stop = Status.FULL;
                break;
            }
        }
        if (covered && stop == Status.BLOCKED) stop = Status.NO_NODE;
        return new Search(null, stop, !drill, covered);
    }

    /** The controller is the middle of the front row. Its own column is included. */
    private static long drillCell(long pos, Direction front, int index) {
        int across = index % 3 - 1, back = index / 3;
        return BlockPos.offset(pos, front.dz * across - front.dx * back, 0, -front.dx * across - front.dz * back);
    }

    private static Search straight(long pos, Direction front, LongFunction<String> read, Predicate<String> fits) {
        for (int n = 1; n <= RANGE; n++) {
            pos = BlockPos.offset(pos, front);
            String id = read.apply(pos);
            if (id == null) {
                return new Search(null, Status.UNLOADED, false);
            }
            if (id.isEmpty()) {
                continue;
            }
            var match = Deposits.check(read, pos, id);
            if (match != Deposits.Match.DEPOSIT) {
                return new Search(null, match == Deposits.Match.UNLOADED ? Status.UNLOADED : Status.BLOCKED, false);
            }
            String metal = Deposits.candidate(id);
            var product = product(metal, false);
            return fits.test(product)
                ? new Search(new Site(pos, metal, false, 0, 1, product, id.startsWith(Deposits.NODE)), Status.WORKING, false)
                : new Search(null, Status.FULL, false);
        }
        return new Search(null, Status.NO_NODE, false);
    }

    private static String product(String metal, boolean drill) {
        return (drill ? "Ore_" : "Circuitry_Dust_Small_") + metal;
    }
}
