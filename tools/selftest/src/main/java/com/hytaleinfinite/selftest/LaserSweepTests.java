package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.Collections;
import java.util.List;
import org.joml.Vector3i;

/** Arm the empty plot through F, then put a new target in it only after the operator has logged out. */
record LaserSweepTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final String COBBLE = "Rock_Stone_Cobble";
    private static final String CRYSTAL = "Rock_Crystal_Purple_Large";
    private static final String URANITE = "Circuitry_Uranite_Crystal";
    private static final String QUARRY = "Circuitry_Quarry_Module";
    private static final int PLOT = 4, FOLLOW = 11, PURPLE = 17, GREEN = 23;

    private MiningMachine lens(int dx) { return MiningMachines.at(world, x + dx, y, z); }

    void build() {
        for (int dx : List.of(PLOT, FOLLOW, PURPLE, GREEN)) test.place(x + dx, y, z, MiningMachines.LASER, Direction.UP);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) == 2) {
                    test.place(x + PLOT + dx, y, z + 4 + dz, WorkArea.MARKER, Direction.UP);
                }
            }
        }
        test.place(x + FOLLOW, y, z + 5, STONE, Direction.UP);
        test.place(x + FOLLOW + 1, y, z + 5, STONE, Direction.UP);
        test.place(x + FOLLOW, y, z + 11, STONE, Direction.UP);
        test.place(x + PURPLE, y - 1, z + 5, STONE, Direction.UP);
        test.place(x + PURPLE, y, z + 5, CRYSTAL, Direction.UP);
        test.place(x + GREEN, y, z + 5, URANITE, Direction.UP);
    }

    void assemble() {
        for (int dx : List.of(PLOT, FOLLOW, PURPLE, GREEN)) test.place(x + dx, y, z + 1, Cores.FRAME, Direction.UP);
        test.later(4, () -> {
            test.expect(Blocks.place(world, x + FOLLOW, y, z - 1, QUARRY, ModulePlacement.rotation(Direction.SOUTH)),
                "fit a physical Quarry Module on the moving sweep");
            for (int dx : List.of(PURPLE, GREEN)) {
                test.expect(Blocks.place(world, x + dx, y, z - 1, "Circuitry_Yield_Module", ModulePlacement.rotation(Direction.SOUTH)),
                    "fit Yield for optical conversion at " + dx);
            }
        });
    }

    private void open(int dx, PretendPlayer player) {
        player.stand(x + dx + .5, y + 1, z - 2.5);
        player.open(MiningPage.laser(player.ref(), world, new Vector3i(x + dx, y, z)));
    }

    void start(PretendPlayer player, Runnable next) {
        open(PLOT, player);
        test.later(4, () -> {
            test.expect(player.seen().contains("#RunMode") && "One pass".equals(player.text("RunMode #Caption")),
                "fresh mining jobs still default to one pass");
            player.click("RunMode");
        });
        test.later(8, () -> {
            test.expect(lens(PLOT).repeat() && "Repeat".equals(player.text("RunMode #Caption")), "select repeated mining");
            player.click("Excavate");
        });
        test.later(14, () -> {
            var plot = lens(PLOT);
            test.expect(plot.locked() && plot.running() && !QuarryWork.configure(world, x + PLOT, y, z, player.ref(),
                QuarryWork.Action.REPEAT), "Start authorizes only the displayed repeat mode");
            var saved = MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(plot, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.repeat() && saved.locked() && saved.running() && !plot.clone().running()
                    && !plot.cloneSerializable().running(),
                "only the saved program resumes, both kinds of detached copies stay disarmed");
            open(FOLLOW, player);
        });
        test.later(19, () -> {
            test.expect(lens(FOLLOW).radius() == 2 && "Fixed cube".equals(player.text("PerimeterLabel"))
                && player.text("Advisory").contains("5"), "one fitting previews a fixed cube five blocks wide");
            player.click("Perimeter");
        });
        test.later(24, () -> {
            test.expect(lens(FOLLOW).follow() && "Follow beam".equals(player.text("PerimeterLabel")),
                "the owner can choose to follow the next beam contact");
            player.click("Excavate");
        });
        test.later(29, () -> {
            player.dismiss();
            test.expect(lens(FOLLOW).running() && lens(FOLLOW).clone().follow(), "the moving sweep keeps its selected behavior");
            for (int dx : List.of(PURPLE, GREEN)) {
                player.stand(x + dx + .5, y + 1, z - 2.5);
                test.expect(QuarryWork.configure(world, x + dx, y, z, player.ref(), QuarryWork.Action.START),
                    "start crystal processing at " + dx);
            }
            test.later(4, next);
        });
    }

    void supply() {
        test.expect(lens(PLOT).running() && lens(PLOT).status() == MiningMachine.Status.COMPLETE,
            "a cleared, authorized plot stays armed without spending energy");
        int cost = MiningMachine.laserCost(STONE);
        lens(PLOT).setEnergy(2L * cost);
        test.place(x + PLOT, y - 1, z + 4, STONE, Direction.UP);
        lens(FOLLOW).setEnergy(3L * cost);
        lens(PURPLE).setEnergy(MiningMachine.laserCost(CRYSTAL));
        lens(GREEN).setEnergy(MiningMachine.laserCost(URANITE));
    }

    void check(PretendPlayer witness, Runnable done) {
        expectLoot(PLOT, COBBLE, 1, MiningMachine.laserCost(STONE));
        expectLoot(FOLLOW, COBBLE, 3, 0);
        expectLoot(PURPLE, "Circuitry_Prism_Dust", 2, 0);
        expectLoot(GREEN, "Circuitry_Dust_Plutonium", 2, 0);
        test.expect(lens(PLOT).running() && Blocks.type(world, x + PLOT, y - 1, z + 4) == BlockType.EMPTY,
            "the new target was harvested after logout");
        test.place(x + PLOT, y - 1, z + 4, STONE, Direction.UP);
        // A changed fitting must invalidate the other laser's targeting authority.
        test.place(x + FOLLOW, y, z - 1, "air", Direction.UP);
        test.place(x + FOLLOW, y, z + 4, STONE, Direction.UP);
        lens(FOLLOW).setEnergy(20_000);
        var veto = BreakGuard.protect(world, new Vector3i(x + PLOT, y - 1, z + 4));
        test.later(world.getTps() * 4, () -> {
            veto.close();
            test.expect(veto.denied() == 1 && !lens(PLOT).running() && lens(PLOT).status() == MiningMachine.Status.PROTECTED
                && STONE.equals(Blocks.type(world, x + PLOT, y - 1, z + 4).getId()), "a live veto disarms even a repeating plot");
            expectLoot(PLOT, COBBLE, 1, MiningMachine.laserCost(STONE));
            test.expect(!lens(FOLLOW).running() && lens(FOLLOW).getAmount() == 20_000
                && STONE.equals(Blocks.type(world, x + FOLLOW, y, z + 4).getId()),
                "loss of a Quarry Module cannot silently turn a moving sweep into straight mining");
            wide(witness, done);
        });
    }

    private void expectLoot(int dx, String item, int count, long remaining) {
        var lens = lens(dx);
        var loot = Containers.stacks(lens.output());
        test.expect(loot.equals(List.of(new ItemStack(item, count))) && lens.getAmount() == remaining,
            dx + " yields " + count + " " + item + " in the correct mode, got " + loot + " " + lens.getAmount() + " " + lens.status());
    }

    private void wide(PretendPlayer witness, Runnable done) {
        var p = new Vector3i(x + FOLLOW, y, z - 1);
        witness.stand(p.x + .5, p.y + 1, p.z - 1.5);
        var stack = new ItemStack("Circuitry_Heart_Module")
            .withMetadata("CircuitryFittings", Codec.STRING, String.join(",", Collections.nCopies(29, QUARRY)));
        test.expect(witness.place(stack, p, RotationTuple.NONE),
            "install a full Heart containing 29 identical quarry fittings");
        test.later(6, () -> {
            test.expect(lens(FOLLOW).radius() == 33 && !lens(FOLLOW).running(),
                "a full Heart extends the potential width to 67 without authorizing a new run");
            done.run();
        });
    }
}
