package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.beam.BeamComponent;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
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
    private static final int X = 12, Y = 8, Z = 5, SHAFT = 11;
    private static final String ORE = "Ore_Iron_Stone";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final HashSet<Integer> effects = new HashSet<>();
    private int activeTicks;
    private int mirror = -1, primed = -1;
    private boolean folded, crossing, first, transfer, second, rise, retract;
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
                for (int dz = Z + 2; dz <= Z + 8; dz++) {
                    if (dx == X - 2 || dx == X + 2 || dz == Z + 2 || dz == Z + 8) put(dx, Y, dz, WorkArea.MARKER);
                }
            }
            put(X, Y - 3, SHAFT, ORE);
            put(X, Y - 3, SHAFT + 1, ORE);
        });
        test.step(12, () -> put(X, Y, Z + 1, "Circuitry_Machine_Frame"));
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

    private int ore() {
        return Containers.stacks(machine().output()).stream()
            .filter(s -> "Ore_Iron".equals(s.getItemId())).mapToInt(s -> s.getQuantity()).sum();
    }

    private BlockType target(int shaft) {
        return Blocks.type(world, x + X, y + Y - 3, z + shaft);
    }

    private boolean start(PretendPlayer visitor) {
        return QuarryWork.configure(world, x + X, y + Y, z + Z, visitor.ref(), QuarryWork.Action.START);
    }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + X + .5, y + Y, z + Z - 1.5);
        if (!test.expect(QuarryWork.configure(world, x + X, y + Y, z + Z, visitor.ref(), QuarryWork.Action.LOCK)
                && !machine().running() && start(visitor),
                "lock the flight fixture, then explicitly authorize mining as its owner")) {
            clear();
            then.run();
            return;
        }
        var machine = machine();
        int cost = MiningMachine.laserCost(ORE);
        int finish = Math.ceilDiv(2 * Math.ceilDiv(cost, 128) * world.getTps(), 20) + 22;
        machine.setEnergy(2L * cost);
        for (int i = 1; i < finish; i++) test.later(i, this::observe);
        test.later(finish, () -> {
            test.expect(phase == Phase.RETURN && folded && crossing && rise && retract && effects.size() == 3 && gone(),
                "one mirror and two continuous rays complete the reverse sequence and dock at zero charge, last " + phase);
            test.expect(first && transfer && second, "the lit vertical ray follows the mirror between both paid shafts");
            test.expect(machine.getAmount() == 0 && !machine.running() && machine.status() == MiningMachine.Status.COMPLETE && ore() == 2
                && target(SHAFT) == BlockType.EMPTY && target(SHAFT + 1) == BlockType.EMPTY,
                "two full payments remove both iron ore blocks and collect each exactly once");
            put(X, Y - 3, SHAFT, ORE);
            machine.setEnergy(cost);
            test.expect(start(visitor), "a completed plot requires a new start after replacing ore");
        });
        test.later(finish + 4, () -> {
            var head = prism();
            test.expect(head != null && head.moving() && head.down() == null && ray() == null,
                "a short power pulse launches a dark mirror");
            remember(head, ray());
            machine.setEnergy(0);
        });
        test.later(finish + 15, () -> {
            test.expect(gone() && ore() == 2 && ORE.equals(target(SHAFT).getId()),
                "an interrupted launch docks without lighting the shaft or taking the block");
            test.expect(QuarryWork.configure(world, x + X, y + Y, z + Z, visitor.ref(), QuarryWork.Action.STOP)
                && start(visitor), "a fresh run after cancellation starts a new cycle");
            machine.setEnergy(2L * cost);
            // Block the horizontal path on the first downward frame, before the block can be taken.
            test.when(this::lit, 16, () -> obstruct(visitor, then));
        });
    }

    private boolean lit() {
        var head = prism();
        return head != null && head.down() != null && ray() != null && machine().working();
    }

    private void obstruct(PretendPlayer visitor, Runnable then) {
        test.expect(lit(), "power restored after docking starts a fresh flight");
        remember(prism(), ray());
        put(X, Y, Z + 4, "Circuitry_Machine_Frame");
        test.later(4, () -> {
            test.expect(gone() && !machine().working() && !machine().running() && machine().getAmount() == 2L * MiningMachine.laserCost(ORE)
                && ore() == 2 && ORE.equals(target(SHAFT).getId()),
                "a protected obstruction closes both shutters and stops the run before payment");
            put(X, Y, Z + 4, "air");
            test.expect(start(visitor), "the owner may start again on the cleared path");
            test.when(this::lit, 16, () -> {
                test.expect(lit(), "the cleared optical path launches again");
                remember(prism(), ray());
                put(X, Y, Z + 1, "air");
                test.later(6, () -> {
                    test.expect(gone() && machine().getAmount() == 2L * MiningMachine.laserCost(ORE) && ore() == 2 && ORE.equals(target(SHAFT).getId()),
                        "breaking the housing removes every transient optical entity and retains both goods and energy");
                    machine().output().clear();
                    clear();
                    then.run();
                });
            });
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

    /** Look at the attached beam itself. A hidden shaft has no visible trace to inspect yet. */
    private void checkPrimer(double outletX, double outletY, double outletZ) {
        Query<EntityStore> query = Query.and(TransformComponent.getComponentType(), BeamComponent.getComponentType(),
            NetworkId.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var transform = chunk.getComponent(i, TransformComponent.getComponentType());
                var from = transform.getPosition();
                if (from.distanceSquared(outletX, outletY, outletZ) > 1e-10) continue;
                var beams = chunk.getComponent(i, BeamComponent.getComponentType()).getBeams();
                if (beams.size() != 1) continue;
                var beam = beams.getFirst();
                var to = beam.targetPosition();
                if (test.expect(Math.abs(transform.getRotation().pitch() + Math.PI / 2) < 1e-5
                        && beam.sourceScale() == 0 && beam.targetScale() == 0 && to != null
                        && to.x() == from.x && to.z() == from.z && to.y() < from.y,
                        "the zero-width shaft already points down before its first visible frame")) {
                    primed = chunk.getComponent(i, NetworkId.getComponentType()).getId();
                    effects.add(primed);
                }
            }
        });
    }

    /** The first working frame includes step one. Keep the fractional tick between adjacent cells. */
    private void checkPayment() {
        var machine = machine();
        int price = MiningMachine.laserCost(ORE);
        int rate = world.getTps();
        int elapsed = Math.ceilDiv(rate, 20) + activeTicks++;
        int steps = elapsed * 20 / rate;
        int perBlock = Math.ceilDiv(price, 128);
        int removed = steps / perBlock;
        test.expect(machine.cost() == price && machine.progressShare() == (steps % perBlock) / (float) perBlock
            && ore() == removed && machine.getAmount() == (2 - removed) * (long) price
            && (target(SHAFT) == BlockType.EMPTY) == (removed >= 1)
            && (target(SHAFT + 1) == BlockType.EMPTY) == (removed >= 2),
            "quarry step " + steps + " at " + rate + " ticks/s spends " + price + " E only on a completed block");
    }

    private void observe() {
        var head = prism();
        var upper = ray();
        if (machine().working()) checkPayment();
        if (head == null) {
            test.expect(!machine().working() && upper == null && (phase == Phase.IDLE || phase == Phase.RETURN),
                "only docked mirrors disappear");
            return;
        }
        remember(head, upper);
        if (mirror < 0) mirror = head.networkId();
        var ref = world.getEntityStore().getRefFromNetworkId(mirror);
        if (!test.expect(head.networkId() == mirror && ref != null && ref.isValid(), "one mirror through both shafts")) return;
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        var scale = ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType());
        if (!test.expect(pose != null && scale != null, "mirror publishes scale and position")) return;
        var p = pose.getPosition();
        var lower = head.down();
        boolean on = machine().working();
        double dock = z + Z + 1.5 + 6.15 / 32;
        double near = z + SHAFT + .5, far = near + 1;
        if (phase == Phase.MINING && !second) {
            test.expect(on, "the first extraction keeps the authorized run active through the handoff");
        }
        if (phase == Phase.MINING && on) {
            test.expect(upper != null && lower != null && effects.size() == 3,
                "neither beam blinks or changes entity while the clear plot advances");
        }
        if (head.moving() && (!on || phase != Phase.MINING)) {
            test.expect(upper == null && lower == null && p.z >= dock - 1e-6 && p.z <= far,
                "launch and return move the mirror with both shutters closed");
            if (on) {
                enter(Phase.FLIGHT);
                folded |= p.z < dock + .05 && scale.getScale() < 1;
                crossing |= p.z > dock + .2 && p.z < near - .2;
            } else {
                enter(Phase.RETURN);
                retract |= p.z < far - .2 && scale.getScale() < 2;
            }
            return;
        }

        test.expect(scale.getScale() == 2 && p.x == x + X + .5 && p.z >= near && p.z <= far,
            "the deployed mirror remains above the two adjacent shafts");
        if (on && primed < 0 && lower == null) checkPrimer(p.x, p.y - 12.0 / 32, p.z);
        if (upper == null) {
            test.expect(lower == null, "the lower path needs a powered inlet");
            return;
        }
        long a = BlockPos.pack(x + X, y + Y - 3, z + SHAFT);
        long b = BlockPos.pack(x + X, y + Y - 3, z + SHAFT + 1);
        double lens = p.z - 12.0 / 32;
        test.expect(upper.quarry() && (upper.deposit() == a || upper.deposit() == b)
            && upper.source().z < upper.target().z && upper.target().z <= lens + 1e-6,
            "the upper beam grows from the machine up to the mirror");
        if (lower == null) {
            if (upper.target().z < lens - .01) enter(on ? Phase.EXTEND : Phase.SHORTEN);
            return;
        }
        double hit = y + Y - 2;
        var from = lower.source();
        var to = lower.target();
        test.expect(lower.quarry() && lower.deposit() == upper.deposit() && lower.networkId() == primed
            && Math.abs(upper.target().z - lens) < 1e-6 && Math.abs(upper.target().y - p.y) < 1e-6
            && from.distanceSquared(p.x, p.y - 12.0 / 32, p.z) < 1e-10
            && from.x == to.x && from.z == to.z && to.y < from.y && to.y >= hit - 1e-6,
            "every visible ray points straight down from the moving outlet, including the first frame");
        if (to.y > hit + .01) {
            enter(on ? Phase.LOWER : Phase.LIFT);
            rise |= !on;
        } else {
            enter(Phase.MINING);
            first |= !head.moving() && p.z == near && lower.deposit() == a;
            transfer |= head.moving() && p.z > near && p.z < far && lower.deposit() == b;
            second |= !head.moving() && p.z == far && lower.deposit() == b;
        }
    }
}
