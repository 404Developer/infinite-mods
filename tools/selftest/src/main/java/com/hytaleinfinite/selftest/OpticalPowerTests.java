package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningBeam;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3i;

/** A visible receiver can be selected at Start. Neither a changed preview nor a new receiver can hijack a beam. */
record OpticalPowerTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CELL = "Circuitry_High_Capacity_Battery";
    private static final String SOCKET = "Circuitry_Acceptor_Module";
    private static final int SEND = 3, REPLACE = 8, DENY = 13, BLOCKED = 18, STALE = 23;
    private static final List<Integer> RIGS = List.of(SEND, REPLACE, DENY, BLOCKED, STALE);
    private static final int HIT = 7;

    private MiningMachine lens(int dx) { return MiningMachines.at(world, x + dx, y, z); }
    private long stored(int dx) { return EnergyLookup.find(world, x + dx, y, z + HIT, null).getAmount(); }
    private void open(int dx, PretendPlayer player) {
        player.stand(x + dx + .5, y, z - 1.5);
        player.open(MiningPage.laser(player.ref(), world, new Vector3i(x + dx, y, z)));
    }
    private void replace(int dx) {
        test.place(x + dx, y, z + HIT, "air", Direction.UP);
        test.place(x + dx, y, z + HIT, CELL, Direction.UP);
    }

    void run(PretendPlayer owner, PretendPlayer witness, Runnable next) {
        for (int dx : RIGS) {
            test.place(x + dx, y, z, MiningMachines.LASER, Direction.UP);
            test.place(x + dx, y, z + HIT, CELL, Direction.UP);
        }
        test.place(x + SEND, y, z + 4, "Kinetic_Clear_Glass", Direction.UP);
        test.place(x + BLOCKED, y, z + 4, "Rock_Stone", Direction.UP);
        test.later(6, () -> {
            for (int dx : RIGS) test.place(x + dx, y, z + 1, Cores.FRAME, Direction.UP);
        });
        test.later(world.getTps(), () -> test.when(() -> RIGS.stream().allMatch(dx -> Assemblies.isReady(world, x + dx, y, z)),
            world.getTps() * 8, () -> arm(owner, witness, next)));
    }

    private void arm(PretendPlayer owner, PretendPlayer witness, Runnable next) {
        var denied = new AtomicInteger();
        var policy = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.USE && c.x() == x + DENY
                    && c.y() == y && c.z() == z + HIT && MiningMachines.LASER.equals(c.action())) {
                denied.incrementAndGet();
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        for (int dx : List.of(REPLACE, DENY, BLOCKED)) {
            owner.stand(x + dx + .5, y, z - 1.5);
            boolean armed = QuarryWork.configure(world, x + dx, y, z, owner.ref(), QuarryWork.Action.START);
            test.expect(armed == (dx != DENY) && lens(dx).transmitting() == (dx == REPLACE),
                "the first unobstructed authorized contact selects the mode at " + dx);
        }
        test.expect(denied.get() > 0 && lens(DENY).aim() == 0 && !lens(DENY).running()
                && lens(DENY).permits(witness.ref().getUuid()),
            "a veto at the receiver leaves both aim and ownership unclaimed");
        replace(REPLACE);
        open(STALE, owner);
        test.later(5, () -> {
            test.expect("Send power".equals(owner.text("ExcavateLabel")), "the lens warns the owner about the prospective transfer");
            replace(STALE);
            owner.click("Excavate");
        });
        test.later(10, () -> {
            test.expect(!lens(STALE).running() && lens(STALE).aim() == 0, "an identical replacement invalidates an open power preview");
            owner.dismiss();
            test.later(3, () -> open(SEND, owner));
        });
        test.later(19, () -> {
            test.expect(owner.hasPage() && "Send power".equals(owner.text("ExcavateLabel")), "clear glass preserves the first power contact");
            owner.click("Excavate");
        });
        test.later(26, () -> {
            owner.dismiss();
            test.expect(lens(SEND).running() && lens(SEND).transmitting() && lens(SEND).aim() == BlockPos.pack(0, 0, HIT),
                "Start binds the exact receiver as an ordinary persistent power job " + lens(SEND).status()
                    + " aim " + lens(SEND).aim() + " visible " + owner.text("Advisory"));
            witness.stand(x + SEND + .5, y, z - 1.5);
            test.expect(!QuarryWork.configure(world, x + SEND, y, z, witness.ref(), QuarryWork.Action.STOP),
                "a bystander cannot release a beam chosen at Start");
            for (int dx : RIGS) lens(dx).setEnergy(973);
        });
        test.later(26 + world.getTps() * 2, () -> {
            policy.close();
            test.expect(stored(SEND) == 973 && lens(SEND).getAmount() == 0
                    && "Kinetic_Clear_Glass".equals(Blocks.type(world, x + SEND, y, z + 4).getId()),
                "deliver one 973 E payment without cutting the glass");
            for (int dx : List.of(DENY, STALE, REPLACE)) {
                test.expect(stored(dx) == 0 && lens(dx).getAmount() == 973 && !lens(dx).running() && lens(dx).output().isEmpty(),
                    "an unauthorized or changed receiver gets no transfer or cut at " + dx);
            }
            test.expect(stored(BLOCKED) == 0 && lens(BLOCKED).aim() == 0 && !lens(BLOCKED).transmitting(),
                "a solid barrier never grants a receiver behind it permission");
            owner.stand(x + SEND + .5, y, z - 1.5);
            test.expect(QuarryWork.configure(world, x + SEND, y, z, owner.ref(), QuarryWork.Action.STOP)
                    && QuarryWork.configure(world, x + SEND, y, z, owner.ref(), QuarryWork.Action.RESET)
                    && !lens(SEND).transmitting() && lens(SEND).aim() == 0, "Stop and Reset release the straight link");
            var moved = new AtomicInteger();
            var interruption = MachinePermissions.register(c -> {
                if (c.world() == world && c.kind() == MachinePermissions.Kind.USE && c.x() == x + STALE
                        && c.y() == y && c.z() == z + HIT && MiningMachines.LASER.equals(c.action())
                        && moved.incrementAndGet() == 1) owner.stand(x + SEND + .5, y, z - 1.5);
                return MachinePermissions.Decision.PASS;
            });
            owner.stand(x + STALE + .5, y, z - 1.5);
            boolean started = QuarryWork.configure(world, x + STALE, y, z, owner.ref(), QuarryWork.Action.START);
            interruption.close();
            test.expect(moved.get() > 0 && !started && !lens(STALE).running() && lens(STALE).aim() == 0
                    && !lens(STALE).transmitting() && lens(STALE).permits(witness.ref().getUuid()),
                "an operator moved away during receiver checks cannot bind a new power job");
            test.later(world.getTps(), () -> {
                test.expect(stored(STALE) == 0 && lens(STALE).getAmount() == 973,
                    "the interrupted Start keeps the entire payment unspent");
                test.expect(Blocks.place(world, x + SEND, y, z + HIT - 1, SOCKET, ModulePlacement.rotation(Direction.SOUTH)),
                    "fit an Acceptor between the lens and the battery");
                test.later(8, () -> socket(owner, 1, () -> socket(owner, 2, () -> socket(owner, 0, () ->
                    new MiningOutputTests(test, world, x + 6, y, z + 14).run(owner, witness, next)))));
            });
        });
    }

    /** A fitted port checks its own claim both when advertising input and when committing it. */
    private void socket(PretendPlayer owner, int interrupt, Runnable next) {
        owner.stand(x + SEND + .5, y, z - 1.5);
        var head = lens(SEND);
        long before = stored(SEND);
        test.expect(QuarryWork.configure(world, x + SEND, y, z, owner.ref(), QuarryWork.Action.START)
                && head.transmitting() && head.aim() == BlockPos.pack(0, 0, HIT - 1), "aim at the fitted Acceptor");
        var calls = new AtomicInteger();
        var guard = MachinePermissions.register(c -> {
            if (c.world() == world && SOCKET.equals(c.action()) && c.x() == x + SEND && c.y() == y
                    && c.z() == z + HIT - 1 && calls.incrementAndGet() == interrupt) {
                QuarryWork.configure(world, x + SEND, y, z, owner.ref(), QuarryWork.Action.STOP);
            }
            return MachinePermissions.Decision.PASS;
        });
        head.setEnergy(127);
        test.when(() -> interrupt == 0 ? stored(SEND) > before : calls.get() >= interrupt, 90, () -> {
            guard.close();
            if (interrupt == 0) {
                test.expect(head.running() && stored(SEND) == before + 127 && head.getAmount() == 0,
                    "restart delivers the whole 127 E payment exactly once");
                var beam = MiningBeam.inspect(world, x + SEND, y, z);
                int rz = z + HIT - 1;
                test.expect(beam != null && beam.deposit() == BlockPos.pack(x + SEND, y, rz)
                    && beam.target().z() > rz + .5 && beam.target().z() < rz + .75
                    && Arrays.stream(Blocks.boxes(world, x + SEND, y, rz)).anyMatch(b ->
                        b.containsPosition(beam.target().x() - x - SEND, beam.target().y() - y, beam.target().z() - rz)),
                    "networked power beam touches the mounted Acceptor through glass, got " + beam);
            } else {
                test.expect(calls.get() == interrupt && !head.running() && !head.working()
                        && stored(SEND) == before && head.getAmount() == 127,
                    "Stop in Acceptor check " + interrupt + " cancels the transfer, got " + calls.get()
                        + " checks, " + (stored(SEND) - before) + " delivered and " + head.getAmount() + " retained");
                test.expect(MiningBeam.inspect(world, x + SEND, y, z) == null,
                    "interrupted power link leaves no visible beam");
            }
            if (head.running()) QuarryWork.configure(world, x + SEND, y, z, owner.ref(), QuarryWork.Action.STOP);
            head.setEnergy(0);
            next.run();
        });
    }
}
