package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Two players and two worlds. No energy is supplied until the operator has crossed worlds. */
record AutomationTests(SelfTest test, World world, int x, int y, int z) {
    private static final int POWER = 4, PLOT = 11, DENIED = 18;
    private static final String STONE = "Rock_Stone";
    private static final String COBBLE = "Rock_Stone_Cobble";

    void run(Runnable finish) {
        var owner = new PretendPlayer(62);
        var witness = new PretendPlayer(63);
        test.step(2, this::build);
        test.step(9, this::assemble);
        test.step(20, () -> {
            owner.join();
            witness.join();
        });
        test.step(40, () -> test.when(() -> owner.hasJoined() && witness.hasJoined(), 600, () -> {
            var other = Universe.get().getWorld("farshore");
            if (!test.expect(owner.hasJoined() && witness.hasJoined() && other != null && other != world,
                    "join a laser owner and an independent observer in a two-world test")) {
                finish.run();
                return;
            }
            owner.keepUp(true);
            witness.keepUp(true);
            var ready = PeerWorld.prepare(other, x, y, z, () -> true);
            test.when(ready::isDone, 480, () -> {
                if (!test.expect(ready.getNow(false), "prepare the operator's destination")) finish.run();
                else test.later(4 * world.getTps(), () -> new FluidModuleAccessTests(test, world, x + 10, 166, z + 7)
                    .run(owner, () -> new FieldRetryTests(test, world, x, 298, z + 4)
                        .run(owner, () -> controlTests(owner, witness, other, finish))));
            });
        }));
    }

    private void controlTests(PretendPlayer owner, PretendPlayer witness, World other, Runnable finish) {
        new LineOwnerTests(test, world, x, 282, z + 18)
            .run(owner, witness, () -> new OpticalFixtureTests(test, world, x, 134, z + 4)
                .run(owner, witness, () -> new OpticalPowerTests(test, world, x, 182, z + 4)
                    .run(owner, witness, () -> start(owner, witness, other, finish))));
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private MiningMachine lens(int dx) { return MiningMachines.at(world, x + dx, y, z + 4); }

    private void build() {
        for (int dx : List.of(POWER, PLOT, DENIED)) put(dx, 0, 4, MiningMachines.LASER);
        put(POWER, 0, 10, AtomicForges.ID);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 || Math.abs(dz) == 2) put(PLOT + dx, 0, 8 + dz, WorkArea.MARKER);
            }
        }
        put(PLOT, -1, 8, STONE);
        put(PLOT, -2, 8, STONE);
        put(DENIED, 0, 8, STONE);
        hunter().build();
        sweeps().build();
    }

    private FieldContactTests contacts() { return new FieldContactTests(test, world, x, 258, z + 4); }

    private LaserSweepTests sweeps() { return new LaserSweepTests(test, world, x, y + 24, z + 4); }

    private HunterTests hunter() { return new HunterTests(test, world, x + 24, y, z + 4); }

    private void assemble() {
        hunter().assemble();
        sweeps().assemble();
        for (int dx : List.of(POWER, PLOT, DENIED)) put(dx, 0, 5, Cores.FRAME);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) put(POWER + dx, 0, 10 + dz, Cores.FRAME);
            }
        }
    }

    private void start(PretendPlayer owner, PretendPlayer witness, World other, Runnable finish) {
        contacts().install(owner);
        witness.stand(x + PLOT + .5, y + 2, z + 2.5);
        owner.stand(x + POWER + .5, y + 1, z + 4.5);
        test.expect(QuarryWork.aim(world, owner.ref().getUuid(), lens(POWER), BlockPos.pack(x + POWER, y, z + 4),
            BlockPos.pack(x + POWER, y, z + 9)), "link the unattended transmitter to the near frame of an empty forge");
        for (int dx : List.of(POWER, PLOT, DENIED)) {
            owner.stand(x + dx + .5, y + 1, z + 4.5);
            test.expect(QuarryWork.configure(world, x + dx, y, z + 4, owner.ref(), QuarryWork.Action.START),
                "start the unloaded-power rig at " + dx);
        }
        test.expect(lens(PLOT).locked() && !QuarryWork.configure(world, x + PLOT, y, z + 4, witness.ref(),
            QuarryWork.Action.STOP), "the observer cannot take over the owner's marked quarry");
        sweeps().start(owner, () -> hunter().profiles(owner, () -> transfer(owner, witness, other, finish)));
    }

    private void transfer(PretendPlayer owner, PretendPlayer witness, World other, Runnable finish) {
        hunter().start(owner);
        var ref = owner.ref().getReference();
        var store = ref.getStore();
        var facing = store.getComponent(ref, TransformComponent.getComponentType()).getRotation();
        owner.nextWorld();
        store.putComponent(ref, Teleport.getComponentType(),
            Teleport.createForPlayer(other, new Vector3d(x + .5, y + 1, z + .5), facing));
        var id = other.getWorldConfig().getUuid();
        test.when(() -> owner.arrived(id), 420, () -> {
            if (!test.expect(owner.arrived(id) && world.getPlayerRefs().contains(witness.ref())
                    && !world.getPlayerRefs().contains(owner.ref()), "owner changes worlds while the observer stays")) {
                finish.run();
                return;
            }
            test.later(10, () -> supply(owner, witness, finish));
        });
    }

    private void supply(PretendPlayer owner, PretendPlayer witness, Runnable finish) {
        var id = owner.ref().getUuid();
        var checked = new AtomicBoolean();
        var veto = BreakGuard.protect(world, new Vector3i(x + PLOT, y - 2, z + 8));
        var policy = MachinePermissions.register(contact -> {
            if (contact.world() != world || contact.kind() != MachinePermissions.Kind.BREAK
                    || !contact.action().equals(MiningMachines.LASER)) return MachinePermissions.Decision.PASS;
            if (!id.equals(contact.builder())) return MachinePermissions.Decision.DENY;
            if (contact.x() == x + DENIED) {
                checked.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        int cost = MiningMachine.laserCost(STONE);
        lens(POWER).setEnergy(4096);
        lens(PLOT).setEnergy(2L * cost);
        lens(DENIED).setEnergy(cost);
        test.later(4 * world.getTps(), () -> {
            policy.close();
            veto.close();
            var forge = AtomicForges.at(world, x + POWER, y, z + 10);
            test.expect(forge != null && forge.getAmount() == 4096 && lens(POWER).getAmount() == 0
                && lens(POWER).running(), "all 4096 E reach the forge after the operator changes worlds");
            var cleared = Blocks.type(world, x + PLOT, y - 1, z + 8);
            var drops = Containers.stacks(lens(PLOT).output());
            test.expect(cleared == BlockType.EMPTY && lens(PLOT).getAmount() == cost && drops.size() == 1
                && drops.getFirst().getItemId().equals(COBBLE) && drops.getFirst().getQuantity() == 1,
                "a permitted unattended quarry cuts exactly one stone for one charge, got " + lens(PLOT).status() + " " + drops);
            test.expect(veto.denied() == 1 && id.equals(veto.actor()) && STONE.equals(Blocks.type(world, x + PLOT, y - 2, z + 8).getId())
                && lens(PLOT).status() == MiningMachine.Status.PROTECTED, "the normal break listener vetoes the second offline cut");
            test.expect(checked.get() && lens(DENIED).getAmount() == cost && lens(DENIED).output().isEmpty()
                && STONE.equals(Blocks.type(world, x + DENIED, y, z + 8).getId()),
                "an owner-aware machine claim veto leaves the target, power and output intact");
            test.expect(world.getPlayerRefs().size() == 1 && world.getPlayerRefs().contains(witness.ref())
                && !lens(PLOT).permits(witness.ref().getUuid()), "no temporary actor or transferred ownership remains");
            var player = owner.ref();
            var destination = Universe.get().getWorld("farshore");
            destination.execute(() -> Universe.get().removePlayer(player));
            test.when(() -> Universe.get().getPlayer(id) == null, 300, () -> {
                test.expect(Universe.get().getPlayer(id) == null, "the laser owner logs out completely");
                lens(POWER).setEnergy(3072);
                sweeps().supply();
                hunter().verify(id, witness, () -> {
                    test.expect(forge.getAmount() == 7168 && lens(POWER).getAmount() == 0 && lens(POWER).running(),
                        "a second pulse reaches the forge after full logout without a new Start");
                    sweeps().check(witness, () -> new HarvestTests(test, world, x, y + 8, z).run(witness,
                        () -> new LaserCropTests(test, world, x, 244, z).run(witness,
                            () -> new PrismSeedTests(test, world, x, 272, z).run(witness,
                                () -> contacts().run(witness, id, finish)))));
                });
            });
        });
    }
}
