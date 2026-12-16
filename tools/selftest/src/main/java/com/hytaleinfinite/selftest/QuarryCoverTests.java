package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import org.joml.Vector3i;

/** Ordinary placed cover needs both a real deposit and a live, owner-confirmed cut. */
record QuarryCoverTests(SelfTest test, World world, int x, int y, int z) {
    private static final int X = 8, Y = 8, Z = 5;
    private static final String COBBLE = "Rock_Stone_Cobble";
    private static final String NODE = "Circuitry_Resource_Node_Iron";

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(14, () -> put(X, Y, Z - 1, "Circuitry_Machine_Frame"));
        int ready = 4 * world.getTps() + 50;
        test.step(ready, () -> machine().setEnergy(2048));
        test.step(ready + 22, () -> {
            var machine = machine();
            test.expect(machine.quarry() && !machine.locked() && machine.covered()
                && machine.status() == MiningMachine.Status.NO_NODE && machine.getAmount() == 2048
                && machine.output().isEmpty() && is(X, 7, 8, COBBLE) && is(X, 6, 8, NODE)
                && !QuarryGround.natural(world, BlockPos.pack(x + X, y + 7, z + 8)),
                "an unlocked sampling laser reports buried ore without moving cover or using power" + reading());
            test.expect(Inspector.inspect(world, x + X, y + Y, z + Z).stream().anyMatch(line ->
                line.contains("Covered ore") && line.contains("lock")), "the Probe explains the covered quarry");
            machine.setEnergy(0);
        });
        return ready + 23;
    }

    private void clear() {
        for (int dy = 11; dy >= 4; dy--) {
            for (int dx = 5; dx <= 11; dx++) {
                for (int dz = 2; dz <= 12; dz++) {
                    var block = Blocks.type(world, x + dx, y + dy, z + dz);
                    if (block != null && block != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private boolean is(int dx, int dy, int dz, String id) {
        var block = Blocks.type(world, x + dx, y + dy, z + dz);
        return block != null && id.equals(block.getId());
    }

    private MiningMachine machine() { return MiningMachines.at(world, x + X, y + Y, z + Z); }

    private int count(String id) {
        return Containers.stacks(machine().output()).stream().filter(s -> id.equals(s.getItemId()))
            .mapToInt(s -> s.getQuantity()).sum();
    }

    private String reading() {
        var m = machine();
        return " [" + m.status() + ", " + m.getAmount() + " E, cutting " + m.cutting() + ", "
            + count(COBBLE) + " cobble, " + count("Circuitry_Dust_Small_Iron") + " dust]";
    }

    private void build() {
        put(X, Y, Z, MiningMachines.LASER);
        for (int dx = 6; dx <= 10; dx++) {
            for (int dz = 6; dz <= 10; dz++) {
                if (dx == 6 || dx == 10 || dz == 6 || dz == 10) put(dx, Y, dz, WorkArea.MARKER);
            }
        }
        put(X, 6, 8, NODE);
        put(X, 7, 8, COBBLE);
        put(7, 7, 8, COBBLE); // A contiguous pit lid includes a cell with no mineral below.
        put(9, 7, 8, "Rock_Stone");
        put(9, 6, 9, NODE);
        put(9, 7, 9, COBBLE);
        put(X, 6, 11, NODE);
        put(X, 7, 11, COBBLE);
        put(X, 7, 3, "Rock_Stone");
    }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + X + .5, y + Y, z + 3.5);
        var pos = new Vector3i(x + X, y + Y, z + Z);
        var page = MiningPage.laser(visitor.ref(), world, pos);
        if (!test.expect(page != null, "the quarry owner can inspect a covered plot")) {
            clear();
            then.run();
            return;
        }
        var m = machine();
        m.setEnergy(2048);
        visitor.open(page);
        test.later(4, () -> visitor.click("Perimeter"));
        test.later(14, () -> {
            test.expect(m.locked() && m.depth() == 3 && m.covered() && !m.cutting() && m.getAmount() == 2048
                && visitor.text("Status").contains("Covered"), "the locked survey explains how to clear the cap" + reading());
            test.expect(!QuarryWork.configure(world, pos.x, pos.y, pos.z, InstrumentSnapshot.viewer(), QuarryWork.Action.CUT),
                "a different viewer cannot approve a cut");
            visitor.click("Excavate");
        });
        test.later(18, () -> {
            test.expect(visitor.text("Status").contains("placed") && visitor.text("PerimeterLabel").contains("Confirm")
                && !m.cutting() && is(X, 7, 8, COBBLE), "the first click warns about placed cover");
            visitor.click("Excavate");
        });
        test.later(22, () -> {
            test.expect(!m.cutting() && m.getAmount() == 2048 && m.output().isEmpty(), "cancel spends nothing");
            visitor.click("Excavate");
        });
        test.later(26, () -> visitor.click("Perimeter"));
        test.later(30, () -> {
            var saved = MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(m, new ExtraInfo()), new ExtraInfo());
            test.expect(m.cutting() && !saved.cutting() && saved.locked() && m.getAmount() == 2048,
                "cut permission expires on load and no power is spent before completion" + reading());
            // Change two other columns while the first is in progress.
            put(9, 7, 9, "air");
            put(9, 7, 9, COBBLE);
            put(7, 6, 9, NODE);
            put(7, 7, 9, COBBLE);
            test.when(() -> count(COBBLE) > 0, Math.max(18, world.getTps()), () ->
                test.expect(m.getAmount() == 1024 && count(COBBLE) == 1 && count("Circuitry_Dust_Small_Iron") == 0
                    && is(X, 7, 8, BlockType.EMPTY_KEY) && is(X, 6, 8, NODE) && is(9, 7, 9, COBBLE),
                    "the accepted break removes only the approved cap and pays once before sampling" + reading()));
        });
        int done = 30 + Math.max(48, world.getTps() * 2);
        test.later(done, () -> {
            test.expect(!m.cutting() && m.getAmount() == 0 && count(COBBLE) == 1
                && count("Circuitry_Dust_Small_Iron") == 1 && is(X, 7, 8, BlockType.EMPTY_KEY) && is(X, 6, 8, NODE),
                "one approved cobble goes to the tray, then the exposed node supplies exactly one sample" + reading());
            test.expect(is(7, 7, 8, COBBLE) && is(9, 7, 8, "Rock_Stone") && is(X, 7, 11, COBBLE)
                && is(9, 7, 9, COBBLE) && is(7, 7, 9, COBBLE) && is(9, 6, 9, NODE) && is(7, 6, 9, NODE),
                "ordinary walls, outside cover, a replacement of the same type and a new cap stay intact");
            visitor.click(BlockScreen.CLOSE);
        });
        test.later(done + 5, () -> {
            m.output().clear();
            m.setEnergy(0);
            put(X, Y, Z, "air");
        });
        test.later(done + 10, () -> {
            clear();
            then.run();
        });
    }
}
