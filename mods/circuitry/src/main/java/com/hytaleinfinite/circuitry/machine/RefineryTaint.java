package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

/** One spent crucible can change one idle refinery. Each travelling front shares its originating charge's ledger. */
public final class RefineryTaint {
    private static final BooleanSupplier PROTECTED = () -> true;
    private static final ItemStack PRODUCT = new ItemStack(FluidProcessors.TAINTED);
    private final UUID operator;
    private final long origin;
    private final int reach;
    private final Set<Long> protectedCells = new HashSet<>();

    public RefineryTaint(@Nullable UUID operator, long origin, int reach) {
        this.operator = operator;
        this.origin = origin;
        this.reach = reach;
    }

    private static int distanceSquared(long a, long b) {
        int dx = BlockPos.x(a) - BlockPos.x(b), dy = BlockPos.y(a) - BlockPos.y(b), dz = BlockPos.z(a) - BlockPos.z(b);
        if (Math.abs(dx) > 6 || Math.abs(dy) > 5 || Math.abs(dz) > 6) return Integer.MAX_VALUE;
        return dx * dx + dy * dy + dz * dz;
    }

    private static Cell cell(World world, long pos) {
        return Cell.read(world, pos, FieldWork.block(world, pos));
    }

    @Nullable
    private static Cell nearestRefinery(World world, long from, int radius) {
        long nearest = Long.MAX_VALUE;
        int best = radius * radius;
        for (long pos : FluidProcessors.positions(world)) {
            int d = distanceSquared(from, pos);
            if (d > best || d == best && pos >= nearest) continue;
            var block = Blocks.withoutState(FieldWork.block(world, pos));
            if (block != null && FluidProcessors.REFINERY.equals(block.getId())) {
                nearest = pos;
                best = d;
            }
        }
        return nearest == Long.MAX_VALUE ? null : cell(world, nearest);
    }

    /** This crucible has already paid for the blast. Never light a second one from the overload. */
    public static void overload(World world, long source, int radius, @Nullable UUID owner) {
        if (owner == null) return;
        var at = nearestRefinery(world, source, radius);
        if (at == null) return;
        var processor = FluidProcessors.direct(world, at.x(), at.y(), at.z());
        if (processor != null) new RefineryTaint(owner, source, radius).convert(world, at, processor, null);
    }

    private record Catalyst(Cell at, SoulMachine machine, int souls) {
        boolean available(World world, UUID owner) {
            return machine.owner(owner) && machine.souls() == souls && souls > 0 && !machine.running()
                && machine.progress() == 0 && machine.overloadTicks() == 0 && machine.getAmount() == 0
                && machine.input().isEmpty() && machine.output().isEmpty() && at.fluid() == null && at.unchanged(world)
                && SoulMachines.at(world, at.x(), at.y(), at.z()) == machine
                && !BlockScreen.viewedAt(world, at.x(), at.y(), at.z())
                && SignalInputs.level(world, at.x(), at.y(), at.z()) == 0;
        }
    }

    @Nullable
    private Catalyst nearestCatalyst(World world, long from) {
        Catalyst found = null;
        int best = Integer.MAX_VALUE;
        for (long pos : SoulMachines.positions(world)) {
            int d = distanceSquared(from, pos);
            if (d == Integer.MAX_VALUE || d > best || d == best && found != null && pos >= found.at.pos()) continue;
            var station = SoulMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (station != null && station.kind() == SoulMachine.Kind.CRUCIBLE && station.souls() > 0) {
                best = d;
                found = new Catalyst(cell(world, pos), station, station.souls());
            }
        }
        return found;
    }

    /** Snapshot before any blast listeners run. On a normal terrain hit there is nothing extra to check. */
    @Nullable
    public BooleanSupplier contact(World world, int x, int y, int z, BlockType block) {
        long pos = BlockPos.pack(x, y, z);
        if (protectedCells.contains(pos)) return PROTECTED;
        String id = Blocks.withoutState(block).getId();
        if (SoulMachine.CRUCIBLE.equals(id)) {
            var machine = SoulMachines.at(world, x, y, z);
            // The nearer cell can be hit before its matching controller.
            if (machine != null && machine.souls() > 0 && nearestRefinery(world, pos, 10) != null) return PROTECTED;
            return null;
        }
        if (!FluidProcessors.REFINERY.equals(id) && !FluidProcessors.TAINTED.equals(id)) return null;
        var processor = FluidProcessors.direct(world, x, y, z);
        var at = cell(world, pos);
        if (!idle(world, at, processor)) return PROTECTED;
        var catalyst = processor.tainted() ? null : nearestCatalyst(world, pos);
        if (catalyst == null) return () -> !idle(world, at, processor);
        int dx = catalyst.at.x() - BlockPos.x(origin), dy = catalyst.at.y() - BlockPos.y(origin);
        int dz = catalyst.at.z() - BlockPos.z(origin);
        if (dx * dx + dy * dy + dz * dz > reach * reach) return PROTECTED;
        return () -> {
            protectedCells.add(pos);
            protectedCells.add(catalyst.at.pos());
            if (operator != null) convert(world, at, processor, catalyst);
            return true;
        };
    }

    private boolean idle(World world, Cell at, FluidProcessor machine) {
        return machine != null && !machine.working() && at.source() != null && at.fluid() == null && at.unchanged(world)
            && FluidProcessors.direct(world, at.x(), at.y(), at.z()) == machine
            && !BlockScreen.viewedAt(world, at.x(), at.y(), at.z())
            && MachineFixtures.pristine(world, at, at.source(), operator, false, false);
    }

    private boolean permits(World world, Cell at, Kind kind) {
        return MachinePermissions.check(new MachinePermissions.Contact(world, operator, at.x(), at.y(), at.z(),
            Direction.DOWN, kind, SoulMachine.CRUCIBLE, at.block(), PRODUCT, FluidProcessors.TAINTED))
            != MachinePermissions.Decision.DENY;
    }

    private boolean allowed(World world, List<Cell> spaces, Cell target, @Nullable Catalyst catalyst) {
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockPlacementAllowed()) return false;
        for (var cell : spaces) {
            if (!cell.unchanged(world) || !rules.isBlockBreakingAllowed(cell.block())
                    || !permits(world, cell, Kind.USE) || !permits(world, cell, Kind.BREAK)) return false;
        }
        return permits(world, target, Kind.PLACE) && (catalyst == null || rules.isBlockBreakingAllowed(catalyst.at.block())
            && permits(world, catalyst.at, Kind.USE) && permits(world, catalyst.at, Kind.BREAK));
    }

    private void convert(World world, Cell target, FluidProcessor machine, @Nullable Catalyst catalyst) {
        if (machine.tainted() || machine.chiller() || !idle(world, target, machine)
                || catalyst != null && !catalyst.available(world, operator)) return;
        int x = target.x(), y = target.y(), z = target.z();
        String finish = Blocks.finish(world, x, y, z);
        var result = BlockType.getAssetMap().getAsset(FluidProcessors.TAINTED);
        if (result == null || result.isUnknown() || BlockBreaking.hardness(target.block()) < 0
                || catalyst != null && BlockBreaking.hardness(catalyst.at.block()) < 0
                || !finish.isEmpty() && result.getBlockForState(Blocks.finished(Blocks.DEFAULT_STATE, finish)) == null) return;
        var positions = Blocks.spaces(world, x, y, z);
        var spaces = new ArrayList<Cell>();
        for (long pos : positions) {
            var space = cell(world, pos);
            if (space.block() == null || space.block().isUnknown()) return;
            spaces.add(space);
        }
        var installed = new ArrayList<Runnable>();
        if (!allowed(world, spaces, target, catalyst)
                || !MachineActor.consult(world, operator, "Refinery", actor -> {
                    var ref = actor.getReference();
                    if (ref == null || !ref.isValid()) return false;
                    for (var part : spaces) {
                        if (!MachineActor.use(world, ref, part.pos(), InteractionType.Use, PRODUCT)
                                || !FieldContacts.breakAllowed(world, ref, PRODUCT, part)) return false;
                    }
                    if (catalyst != null && (!MachineActor.use(world, ref, catalyst.at.pos(), InteractionType.Use, PRODUCT)
                            || !FieldContacts.breakAllowed(world, ref, PRODUCT, catalyst.at))) return false;
                    return FieldContacts.placeAllowed(world, ref, PRODUCT, target, target.rotation(), true, installed)
                        && ref.isValid() && ref == actor.getReference();
                }) || !allowed(world, spaces, target, catalyst)
                || !idle(world, target, machine) || catalyst != null && !catalyst.available(world, operator)
                || !Arrays.equals(positions, Blocks.spaces(world, x, y, z))) return;
        for (var part : spaces) if (!part.unchanged(world)) return;
        // Only the controller changes. Leave the empty chambers and all reusable frame pieces in place.
        if (!Blocks.place(world, x, y, z, FluidProcessors.TAINTED, target.rotation())) return;
        if (!finish.isEmpty() && !Blocks.setFinish(world, x, y, z, finish)
                || catalyst != null && (!catalyst.available(world, operator)
                    || !Blocks.place(world, catalyst.at.x(), catalyst.at.y(), catalyst.at.z(), "air", Direction.UP))) {
            var current = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (current == result && Blocks.place(world, x, y, z, FluidProcessors.REFINERY, target.rotation())
                    && !finish.isEmpty()) Blocks.setFinish(world, x, y, z, finish);
            return;
        }
        installed.forEach(world::execute);
    }
}
