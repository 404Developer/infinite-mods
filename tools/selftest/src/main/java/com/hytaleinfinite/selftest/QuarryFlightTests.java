package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningBeam;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.HashSet;

/** Watch the actual network poses over one paid run, a cancelled launch and a blocked route. */
final class QuarryFlightTests {
    private static final int X = 12, Y = 8, Z = 6, SHAFT = 11;
    private static final String NODE = "Circuitry_Resource_Node_Iron";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final HashSet<Integer> effects = new HashSet<>();
    private long held;
    private int mirror = -1;
    private boolean folded, crossing, rise, retract;
    private Phase phase = Phase.IDLE;

    private enum Phase { IDLE, FLIGHT, EXTEND, LOWER, MINING, LIFT, SHORTEN, RETURN }

    QuarryFlightTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(4, () -> {
            put(X, Y, Z, MiningMachines.LASER);
            for (int dx = X - 2; dx <= X + 2; dx++) {
                for (int dz = Z + 1; dz <= Z + 7; dz++) {
                    if (dx == X - 2 || dx == X + 2 || dz == Z + 1 || dz == Z + 7) put(dx, Y, dz, WorkArea.MARKER);
                }
            }
            put(X, Y - 3, SHAFT, NODE);
        });
        test.step(12, () -> put(X, Y, Z - 1, "Circuitry_Machine_Frame"));
        int ready = 4 * world.getTps() + 40;
        test.step(ready, () -> test.expect(Assemblies.isReady(world, x + X, y + Y, z + Z) && gone(),
            "an unpowered quarry has no mirror or light"));
        return ready + 1;
    }

    private void clear() {
        for (int dx = 9; dx <= 15; dx++) {
            for (int dz = 3; dz <= 14; dz++) {
                for (int dy = 4; dy <= 10; dy++) {
                    if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private MiningMachine machine() { return MiningMachines.at(world, x + X, y + Y, z + Z); }
    private MiningBeam.Optics prism() { return MiningBeam.inspectPrism(world, x + X, y + Y, z + Z); }
    private MiningBeam.Trace ray() { return MiningBeam.inspect(world, x + X, y + Y, z + Z); }

    private boolean gone() {
        return prism() == null && ray() == null && effects.stream().noneMatch(id -> {
            var ref = world.getEntityStore().getRefFromNetworkId(id);
            return ref != null && ref.isValid();
        });
    }

    private int dust() {
        return Containers.stacks(machine().output()).stream()
            .filter(s -> "Circuitry_Dust_Small_Iron".equals(s.getItemId())).mapToInt(s -> s.getQuantity()).sum();
    }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + X + .5, y + Y, z + Z - 1.5);
        if (!test.expect(QuarryWork.configure(world, x + X, y + Y, z + Z, visitor.ref(), QuarryWork.Action.LOCK),
                "lock the flight fixture through the owner's normal perimeter control")) {
            clear();
            then.run();
            return;
        }
        var machine = machine();
        machine.setEnergy(2048);
        for (int i = 1; i <= 44; i++) test.later(i, this::observe);
        test.later(45, () -> {
            test.expect(phase == Phase.RETURN && folded && crossing && rise && retract && effects.size() == 3 && gone(),
                "one mirror and two continuous rays complete the reverse sequence and dock at zero charge, last " + phase);
            test.expect(machine.getAmount() == 0 && dust() == 2 && NODE.equals(Blocks.type(world, x + X, y + Y - 3,
                z + SHAFT).getId()), "two paid samples leave the test node intact");
            machine.setEnergy(1024);
        });
        test.later(49, () -> {
            var head = prism();
            test.expect(head != null && head.moving() && head.down() == null && ray() == null,
                "a short power pulse launches a dark mirror");
            if (head != null) effects.add(head.networkId());
            machine.setEnergy(0);
        });
        test.later(60, () -> {
            test.expect(gone() && dust() == 2, "an interrupted launch docks without lighting the shaft or finishing a sample");
            machine.setEnergy(4096);
        });
        test.later(78, () -> {
            var head = prism();
            test.expect(head != null && head.down() != null && ray() != null && machine.working(),
                "power restored after docking starts a fresh flight");
            remember(head, ray());
            put(X, Y, Z + 3, "Rock_Stone");
            held = machine.getAmount();
        });
        test.later(82, () -> {
            test.expect(gone() && !machine.working() && held == machine.getAmount(),
                "a new wall closes both shutters immediately without any more paid work");
            put(X, Y, Z + 3, "air");
        });
        test.later(104, () -> {
            var head = prism();
            test.expect(head != null && head.down() != null && ray() != null,
                "the clear optical path can launch again");
            remember(head, ray());
            put(X, Y, Z - 1, "air");
        });
        test.later(110, () -> {
            test.expect(gone(), "breaking the housing removes every transient optical entity");
            machine.output().clear();
            clear();
            then.run();
        });
    }

    private void remember(MiningBeam.Optics head, MiningBeam.Trace upper) {
        if (upper != null) effects.add(upper.networkId());
        if (head != null) {
            effects.add(head.networkId());
            if (head.down() != null) effects.add(head.down().networkId());
        }
    }

    private void enter(Phase next) {
        if (next == phase) return;
        test.expect(next.ordinal() == phase.ordinal() + 1, "quarry flight sequence from " + phase + " to " + next);
        phase = next;
    }

    private void observe() {
        var head = prism();
        var upper = ray();
        if (head == null) {
            test.expect(upper == null && (phase == Phase.IDLE || phase == Phase.RETURN), "only docked mirrors disappear");
            return;
        }
        remember(head, upper);
        if (mirror < 0) mirror = head.networkId();
        var ref = world.getEntityStore().getRefFromNetworkId(mirror);
        if (!test.expect(head.networkId() == mirror && ref != null && ref.isValid(), "one mirror through the entire stroke")) return;
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        var scale = ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType());
        if (!test.expect(pose != null && scale != null, "mirror publishes scale and position")) return;
        var p = pose.getPosition();
        var lower = head.down();
        boolean on = machine().working();
        double dock = z + Z + .5 + 6.15 / 32, goal = z + SHAFT + .5;
        if (head.moving()) {
            test.expect(upper == null && lower == null && p.z >= dock - 1e-6 && p.z <= goal,
                "the travelling mirror cannot sweep either beam across the plot");
            if (on) {
                enter(Phase.FLIGHT);
                folded |= p.z < dock + .05 && scale.getScale() < 1;
                crossing |= p.z > dock + .2 && p.z < goal - .2;
            } else {
                enter(Phase.RETURN);
                retract |= p.z < goal - .2 && scale.getScale() < 2;
            }
            return;
        }
        test.expect(scale.getScale() == 2 && Math.abs(p.z - goal) < 1e-6 && p.x == x + X + .5,
            "the mirror unfolds over the right column before emitting");
        if (upper == null) {
            test.expect(lower == null, "the lower path needs a powered inlet");
            return;
        }
        long deposit = BlockPos.pack(x + X, y + Y - 3, z + SHAFT);
        double lens = goal - 12.0 / 32;
        test.expect(upper.deposit() == deposit && upper.source().z < upper.target().z && upper.target().z <= lens + 1e-6,
            "the upper beam grows from the machine up to the mirror");
        if (lower == null) {
            if (upper.target().z < lens - .01) enter(on ? Phase.EXTEND : Phase.SHORTEN);
            return;
        }
        double hit = y + Y - 3 + 31.0 / 32;
        test.expect(lower.deposit() == deposit && Math.abs(upper.target().z - lens) < 1e-6
            && lower.target().y >= hit && lower.target().y < lower.source().y && lower.target().z == goal,
            "only a connected mirror can extend down the shaft");
        if (lower.target().y > hit + .01) {
            enter(on ? Phase.LOWER : Phase.LIFT);
            rise |= !on;
        } else {
            enter(Phase.MINING);
        }
    }
}
