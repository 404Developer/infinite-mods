package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.List;
import org.bson.BsonInt64;

/** Pending cuts, changed receivers and a half-cleared moving sweep in the restart workshop. */
record LaserResumeTests(SelfTest test, World world, int x, int y, int z) {
    private static final int LINE = 4, POWER = 11, PLOT = 18, CUBE = 25;
    private static final int BOX = 7, DESK = 14, SWAP = 28, REPLAY = 21;
    private static final String CHEST = "Furniture_Crude_Chest_Small", BENCH = "Bench_WorkBench";
    private static final List<Integer> RIGS = List.of(LINE, POWER, PLOT, CUBE, BOX, DESK, SWAP, REPLAY);
    private static final String STONE = "Rock_Stone", COBBLE = "Rock_Stone_Cobble";

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private MiningMachine lens(int dx) { return MiningMachines.at(world, x + dx, y, z); }
    private long pos(int dx) { return BlockPos.pack(x + dx, y, z); }

    void build() {
        for (int dx : RIGS) put(dx, 0, 0, MiningMachines.LASER);
        for (int dx : List.of(BOX, DESK)) {
            put(dx, -1, 5, STONE);
            put(dx - 1, -1, 5, STONE);
            put(dx, 0, 5, dx == BOX ? CHEST : BENCH);
        }
        put(SWAP, 0, 5, Batteries.HIGH_CAPACITY);
        put(LINE, 0, 5, STONE);
        put(REPLAY, 0, 5, STONE);
        put(POWER, 0, 5, Batteries.HIGH_CAPACITY);
        put(PLOT, -2, 4, STONE);
        for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) {
            if (Math.max(Math.abs(i), Math.abs(j)) == 2) put(PLOT + i, 0, 4 + j, WorkArea.MARKER);
        }
        put(CUBE, 0, 5, STONE);
        put(CUBE + 1, 0, 5, STONE);
        test.later(6, () -> {
            for (int dx : RIGS) put(dx, 0, 1, Cores.FRAME);
            test.expect(Blocks.place(world, x + CUBE, y, z - 1, "Circuitry_Quarry_Module",
                ModulePlacement.rotation(Direction.SOUTH)), "mount the saved moving sweep");
        });
    }

    void arm(PretendPlayer owner) {
        for (int dx : RIGS) {
            owner.stand(x + dx + .5, y + 1, z - 1.5);
            if (dx == POWER || dx == SWAP) test.expect(QuarryWork.aim(world, owner.ref().getUuid(), lens(dx), pos(dx),
                BlockPos.offset(pos(dx), 0, 0, 5)), "bind the original high capacity battery");
            if (dx == CUBE) test.expect(QuarryWork.configure(world, x + dx, y, z, owner.ref(), QuarryWork.Action.FOLLOW),
                "follow the current contact until its cube is clear");
            test.expect(QuarryWork.configure(world, x + dx, y, z, owner.ref(), QuarryWork.Action.START),
                "start an interrupted job at " + dx);
            if (dx == REPLAY) {
                var previous = MiningMachine.CODEC.encode(lens(dx), new ExtraInfo()).asDocument();
                test.expect(QuarryWork.configure(world, x + dx, y, z, owner.ref(), QuarryWork.Action.STOP)
                        && CabinGlueTests.reload(world, pos(dx), ChunkStore.REGISTRY.getData().getComponentType(MiningMachine.ID), previous),
                    "replay the old machine data at the original position after the owner stopped it");
                lens(dx).setEnergy(MiningMachine.laserCost(STONE));
            }
        }
        lens(CUBE).setEnergy(MiningMachine.laserCost(STONE));
    }

    void saving() {
        stopped();
        test.expect(lens(LINE).status() == MiningMachine.Status.NO_ENERGY && lens(PLOT).status() == MiningMachine.Status.NO_ENERGY
                && STONE.equals(lens(LINE).target()) && STONE.equals(lens(PLOT).target()),
            "the unfunded jobs acquired real targets before the save");
        test.expect(lens(CUBE).running() && lens(CUBE).getAmount() == 0 && lens(CUBE).follow()
                && Containers.stacks(lens(CUBE).output()).equals(List.of(new ItemStack(COBBLE)))
                && Blocks.type(world, x + CUBE, y, z + 5) == BlockType.EMPTY,
            "the first cut cleared the moving sweep centre before saving");
        test.expect(lens(BOX).running() && lens(DESK).running() && CHEST.equals(lens(BOX).target())
            && BENCH.equals(lens(DESK).target()), "both empty fixtures were acquired before the save");
        var data = MiningMachine.CODEC.encode(lens(CUBE), new ExtraInfo()).asDocument();
        data.getDocument("Plot").put("Focus", new BsonInt64(BlockPos.pack(x + LINE, y, z + 5)));
        test.expect(!MiningMachine.CODEC.decode(data, new ExtraInfo()).running(),
            "an edited moving focus cannot approve a cube away from the original ray");
    }

    void replace() {
        // Replace between serialization and attachment, without an intervening work tick.
        for (int dx : List.of(LINE, POWER, PLOT, BOX)) {
            var saved = MiningMachine.CODEC.encode(lens(dx), new ExtraInfo()).asDocument();
            if (dx == LINE) put(dx, 0, 3, STONE);
            if (dx == PLOT) put(dx, -1, 4, STONE);
            if (dx == BOX) {
                put(dx, 0, 5, "air");
                put(dx, 0, 5, CHEST);
            }
            if (dx == POWER) {
                put(dx, 0, 5, "air");
                put(dx, 0, 5, Batteries.HIGH_CAPACITY);
            }
            test.expect(CabinGlueTests.reload(world, pos(dx), ChunkStore.REGISTRY.getData().getComponentType(MiningMachine.ID), saved),
                "reload the job with a new contact at " + dx);
        }
        for (int dx : RIGS) lens(dx).setEnergy(MiningMachine.laserCost(dx == BOX ? CHEST : dx == DESK ? BENCH : STONE));
    }

    boolean swap(int cx, int cy, int cz) {
        if (cx != x + SWAP || cy != y || cz != z + 5) return false;
        put(SWAP, 0, 5, "air");
        put(SWAP, 0, 5, Batteries.HIGH_CAPACITY);
        return true;
    }

    private void stopped() {
        test.expect(!lens(REPLAY).running() && lens(REPLAY).getAmount() == MiningMachine.laserCost(STONE)
                && lens(REPLAY).output().isEmpty() && STONE.equals(Blocks.type(world, x + REPLAY, y, z + 5).getId()),
            "a copied active component cannot undo a newer Stop even at the original position");
    }

    void check() {
        stopped();
        test.expect(!lens(BOX).running() && lens(BOX).output().isEmpty() && lens(BOX).getAmount() == MiningMachine.laserCost(CHEST)
                && CHEST.equals(Blocks.type(world, x + BOX, y, z + 5).getId()),
            "a replacement empty chest does not inherit a pending cut across reload");
        test.expect(lens(DESK).getAmount() == 0 && Blocks.type(world, x + DESK, y, z + 5) == BlockType.EMPTY
                && Containers.stacks(lens(DESK).output()).equals(List.of(new ItemStack(BENCH))),
            "the unchanged empty bench still yields one item after restart");
        test.expect(!lens(SWAP).running() && lens(SWAP).getAmount() == MiningMachine.laserCost(STONE)
                && Batteries.at(world, x + SWAP, y, z + 5).getAmount() == 0,
            "a replacement in the live power permission callback cannot receive or spend the first payment");
        for (int dx : List.of(LINE, POWER, PLOT)) test.expect(!lens(dx).running() && lens(dx).output().isEmpty()
                && lens(dx).getAmount() == MiningMachine.laserCost(STONE),
            "a changed contact cancels the old job at " + dx + " without payment, got " + lens(dx).status());
        test.expect(STONE.equals(Blocks.type(world, x + LINE, y, z + 3).getId())
            && STONE.equals(Blocks.type(world, x + LINE, y, z + 5).getId())
            && STONE.equals(Blocks.type(world, x + PLOT, y - 1, z + 4).getId())
            && STONE.equals(Blocks.type(world, x + PLOT, y - 2, z + 4).getId()),
            "an intervening ordinary block cannot steal the next saved cut on a line or in a shaft");
        test.expect(Batteries.at(world, x + POWER, y, z + 5).getAmount() == 0,
            "even a new identical receiver at the same coordinates requires authorization");
        test.expect(lens(CUBE).getAmount() == 0 && Blocks.type(world, x + CUBE + 1, y, z + 5) == BlockType.EMPTY
                && Containers.stacks(lens(CUBE).output()).equals(List.of(new ItemStack(COBBLE, 2))),
            "after a real restart finish the off-axis cell in the original moving cube exactly once");
    }
}
