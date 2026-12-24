package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A physical press for the branch pointing out of the back of the controller. */
public final class SplicerRack {
    public static final long COST = 50_000_000;
    private static final ItemStack TOOL = new ItemStack(PoweredMachine.SPLICER);

    private SplicerRack() {}

    static final class Signal {
        UUID operator, world;
        long base;
        boolean high;
        long armedAt = Long.MIN_VALUE;

        Signal snapshot() {
            var copy = new Signal();
            copy.operator = operator;
            copy.world = world;
            copy.base = base;
            copy.high = high;
            return copy;
        }

        static final BuilderCodec<Signal> CODEC = BuilderCodec.builder(Signal.class, Signal::new)
            .append(new KeyedCodec<>("Operator", Codec.UUID_STRING), (s, v) -> s.operator = v, s -> s.operator).add()
            .append(new KeyedCodec<>("World", Codec.UUID_STRING), (s, v) -> s.world = v, s -> s.world).add()
            .append(new KeyedCodec<>("Base", Codec.LONG), (s, v) -> s.base = v, s -> s.base).add()
            .append(new KeyedCodec<>("High", Codec.BOOLEAN), (s, v) -> s.high = v, s -> s.high).add()
            .build();
    }

    private record Pad(long support, Direction out) {}
    private record Fitting(Cell cell, MachineModule module, String id) {}

    public static final class Preview {
        private final List<Fitting> parts;
        private final ItemStack result;

        private Preview(List<Fitting> parts) {
            this.parts = parts;
            result = Splicing.job(parts.stream().map(Fitting::id).toList(), true, new int[0]).result();
        }

        public ItemStack stack() { return result; }
        public int count() { return parts.size(); }
    }

    private static boolean ready(World world, long base, PoweredMachine machine) {
        int x = BlockPos.x(base), y = BlockPos.y(base), z = BlockPos.z(base);
        return world.isInThread() && machine != null && machine.splicer() && PoweredMachines.at(world, x, y, z) == machine
            && Assemblies.isReady(world, x, y, z);
    }

    public static Preview inspect(World world, long base, PoweredMachine machine) {
        if (!ready(world, base, machine) || !machine.input().isEmpty() || machine.progressShare() > 0) return null;
        var turn = Blocks.rotation(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        var pending = new ArrayDeque<Pad>();
        pending.add(new Pad(base, Direction.NORTH.toWorld(turn)));
        var parts = new ArrayList<Fitting>();
        int supports = 0, leaves = 0;
        boolean useful = false;
        while (!pending.isEmpty()) {
            var pad = pending.remove();
            long pos = BlockPos.offset(pad.support, pad.out);
            var block = FieldWork.block(world, pos);
            if (block == null || block.isUnknown()) return null;
            String id = Blocks.withoutState(block).getId();
            var kind = MachineModule.kind(id);
            if (kind == null || MachineModule.outward(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != pad.out) continue;
            var cell = Cell.read(world, pos, block);
            var module = MachineModule.at(world, cell.x(), cell.y(), cell.z());
            if (module == null || cell.source() == null || cell.fluid() != null
                    || !MachineModule.canSplice(kind) && kind != MachineModule.Extra.EXTENDER) return null;
            if (UpgradeRack.extendsRack(kind)) {
                if (++supports > 7) return null;
                for (var out : Direction.ALL) if (out != pad.out.opposite()) pending.add(new Pad(pos, out));
            } else if (++leaves > Splicing.LIMIT) return null;
            useful |= kind != MachineModule.Extra.EXTENDER;
            parts.add(new Fitting(cell, module, id));
        }
        return useful ? new Preview(parts) : null;
    }

    private static boolean permit(World world, UUID operator, Cell cell, Kind kind) {
        return MachinePermissions.check(new MachinePermissions.Contact(world, operator, cell.x(), cell.y(), cell.z(),
            Direction.DOWN, kind, PoweredMachine.SPLICER, cell.block(), TOOL, Splicing.HEART)) != MachinePermissions.Decision.DENY;
    }

    private static boolean controls(PoweredMachine machine, UUID operator) {
        return operator != null && (machine.builder == null || operator.equals(machine.builder));
    }

    public static boolean enabled(PoweredMachine machine) { return machine.rackSignal != null; }

    public static boolean toggle(World world, long base, PoweredMachine machine, PlayerRef player) {
        if (!ready(world, base, machine) || machine.pressing || !controls(machine, player.getUuid())) return false;
        var ref = ChargeStations.live(world, player);
        var was = machine.rackSignal;
        var controller = Cell.read(world, base, FieldWork.block(world, base));
        if (ref == null || was != null && !player.getUuid().equals(was.operator)) return false;
        machine.pressing = true;
        try {
            if (!permit(world, player.getUuid(), controller, Kind.USE)
                    || !MachineActor.use(world, ref, base, InteractionType.Use, TOOL)
                    || !permit(world, player.getUuid(), controller, Kind.USE)
                    || !controller.unchanged(world) || !ready(world, base, machine)
                    || ChargeStations.live(world, player) != ref || !controls(machine, player.getUuid())) return false;
            if (was == null) {
                var signal = new Signal();
                signal.operator = player.getUuid();
                signal.world = world.getWorldConfig().getUuid();
                signal.base = base;
                // The wiring service publishes once per tick. A source placed this tick may still read low.
                signal.high = true;
                signal.armedAt = world.getTick();
                machine.rackSignal = signal;
            } else machine.rackSignal = null;
            BlockEntities.markChanged(world, controller.x(), controller.y(), controller.z());
            return true;
        } finally {
            machine.pressing = false;
        }
    }

    static void pulse(World world, long base, PoweredMachine machine, boolean high) {
        var s = machine.rackSignal;
        if (s == null || machine.pressing) return;
        if (s.base != base || !world.getWorldConfig().getUuid().equals(s.world) || !controls(machine, s.operator)) {
            machine.rackSignal = null;
        } else {
            // A newly loaded receiver can tick before the first sample at 20 Hz. Its provisional
            // zero is not a falling edge. Wait a full input period after both reload and arming.
            if (s.armedAt == Long.MIN_VALUE) s.armedAt = world.getTick();
            if (world.getTick() - s.armedAt < Math.ceilDiv(world.getTps(), 20) || s.high == high) return;
            s.high = high;
            if (high) press(world, base, machine, inspect(world, base, machine), s.operator, null);
        }
        BlockEntities.markChanged(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
    }

    public static boolean press(World world, long base, PoweredMachine machine, Preview shown, PlayerRef player) {
        return press(world, base, machine, shown, player.getUuid(), player);
    }

    private static boolean matches(World world, long base, PoweredMachine machine, Preview shown, UUID operator, PlayerRef player) {
        if (!ready(world, base, machine) || !controls(machine, operator) || machine.getAmount() < COST
                || machine.gated() || !machine.output().isEmpty()) return false;
        if (player == null) {
            var s = machine.rackSignal;
            if (s == null || !s.high || !operator.equals(s.operator)
                    || SignalInputs.level(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)) == 0) return false;
        } else if (ChargeStations.live(world, player) == null) return false;
        var current = inspect(world, base, machine);
        return current != null && shown.parts.equals(current.parts);
    }

    private static boolean valid(World world, long base, PoweredMachine machine, Preview shown, UUID operator, PlayerRef player) {
        if (!matches(world, base, machine, shown, operator, player)) return false;
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed()
                || !permit(world, operator, Cell.read(world, base, FieldWork.block(world, base)), Kind.USE)) return false;
        for (var part : shown.parts) {
            var cell = part.cell;
            if (!cell.unchanged(world) || !rules.isBlockBreakingAllowed(cell.block())
                    || !permit(world, operator, cell, Kind.USE) || !permit(world, operator, cell, Kind.BREAK)) return false;
        }
        // A permission callback can reload a component on the same block entity. Finish without
        // calling out again between verifying the preview, checking the saved contents and pressing.
        if (!matches(world, base, machine, shown, operator, player) || !rules.isBlockGatheringAllowed()) return false;
        for (var part : shown.parts) {
            var cell = part.cell;
            if (!rules.isBlockBreakingAllowed(cell.block())
                    || !MachineFixtures.empty(world, cell, cell.source(), operator, false)) return false;
        }
        return true;
    }

    private static boolean press(World world, long base, PoweredMachine machine, Preview shown, UUID operator, PlayerRef player) {
        if (shown == null || machine.pressing) return false;
        machine.pressing = true;
        try {
            if (!valid(world, base, machine, shown, operator, player)
                    || !MachineActor.consult(world, operator, "Module Splicer", actor -> {
                        var ref = actor.getReference();
                        if (player != null && actor != player || !MachineActor.use(world, ref, base, InteractionType.Use, TOOL)) return false;
                        for (var part : shown.parts) {
                            var cell = part.cell;
                            if (!cell.unchanged(world) || !MachineActor.use(world, ref, cell.pos(), InteractionType.Use, TOOL)
                                    || !FieldContacts.breakAllowed(world, ref, TOOL, cell)) return false;
                        }
                        return ref.isValid() && ref == actor.getReference();
                    }) || !valid(world, base, machine, shown, operator, player)) return false;

            // Take the leaves first. If a write is refused, restore the supports before their children.
            var removed = new ArrayList<Fitting>();
            for (var part : shown.parts.reversed()) {
                var cell = part.cell;
                if (!cell.unchanged(world) || !Blocks.place(world, cell.x(), cell.y(), cell.z(), "air", Direction.UP)) {
                    restore(world, removed, operator);
                    return false;
                }
                removed.add(part);
            }
            if (!ready(world, base, machine) || machine.getAmount() < COST || !machine.output().isEmpty()
                    || !machine.output().setItemStackForSlot((short) 0, shown.result, false).succeeded()) {
                restore(world, removed, operator);
                return false;
            }
            machine.payForRack();
            BlockEntities.markChanged(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
            return true;
        } finally {
            machine.pressing = false;
        }
    }

    private static void restore(World world, List<Fitting> removed, UUID operator) {
        for (var part : removed.reversed()) {
            var cell = part.cell;
            var stack = new ItemStack(part.id);
            var block = FieldWork.block(world, cell.pos());
            if (block == null || !Blocks.isClear(block)
                    || !PlacedBlockTracker.install(world, Cell.read(world, cell.pos(), block), part.id, stack, operator, cell.rotation())) {
                DroppedItems.drop(world, cell.x() + .5, cell.y() + .5, cell.z() + .5, stack);
            }
        }
    }
}
