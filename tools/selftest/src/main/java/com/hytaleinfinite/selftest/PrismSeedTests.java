package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.mining.BeamMaterials;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3i;

/** Real crystal growth and separate optical collection, with conflicting policy and event callbacks. */
record PrismSeedTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SEED = "Circuitry_Prism_Seed";
    private static final String SMALL = "Rock_Crystal_Purple_Small";
    private static final String MEDIUM = "Rock_Crystal_Purple_Medium";
    private static final String LARGE = "Rock_Crystal_Purple_Large";
    private static final String GLASS = "Kinetic_Clear_Glass";
    private static final String STAINED = "Kinetic_Stained_Blue_Glass";
    private static final int STAGE = 16_384;
    private static final int LENS = 4, PASSIVE = 11, CIRCLE = 18, CANCEL = 24;

    private long target(int dx) { return BlockPos.pack(x + dx, y, z + 10); }
    private long source(int dx) { return BlockPos.pack(x + dx, y, z + 4); }
    private MiningMachine lens(int dy) { return MiningMachines.at(world, x + LENS, y + dy, z + 4); }

    private String crystal(int dx, Direction face) {
        var block = Blocks.type(world, x + dx + face.dx, y + face.dy, z + 10 + face.dz);
        return block == null ? "unloaded" : block.getId();
    }

    private long charge(int dx, UUID owner, long offer) {
        return BeamMaterials.energize(world, source(dx), target(dx), owner, offer, MiningMachines.LASER);
    }

    void run(PretendPlayer player, Runnable next) {
        for (int dy = 0; dy < 2; dy++) {
            test.place(x + LENS, y + dy, z + 4, MiningMachines.LASER, Direction.UP);
            for (int dx = 0; dx < 2; dx++) test.place(x + LENS + dx, y + dy, z + 7, dy == 0 ? GLASS : STAINED, Direction.UP);
        }
        test.place(x + LENS, y, z + 9, GLASS, Direction.UP);
        for (var face : List.of(Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN)) {
            test.place(x + LENS + face.dx, y + face.dy, z + 10 + face.dz, "Rock_Stone", Direction.UP);
        }
        for (int dx : List.of(LENS, CIRCLE, CANCEL)) test.place(x + dx, y, z + 10, SEED, Direction.UP);
        player.stand(x + PASSIVE + .5, y, z + 7.5);
        var pos = new Vector3i(x + PASSIVE, y, z + 10);
        test.expect(player.place(new ItemStack(SEED), pos, RotationTuple.NONE),
            "bind passive growth to the player who planted a Prism Seed");
        test.later(6, () -> {
            for (int dy = 0; dy < 2; dy++) test.place(x + LENS, y + dy, z + 5, Cores.FRAME, Direction.UP);
            var owner = player.ref().getUuid();
            test.expect(Inspector.inspect(world, x + PASSIVE, y, z + 10).stream().anyMatch(s -> s.contains("Passive or beam"))
                && Inspector.inspect(world, x + LENS, y, z + 10).stream().anyMatch(s -> s.contains("Needs a beam")),
                "only a seed with a confirmed builder gets passive work");
            test.expect(charge(PASSIVE, owner, STAGE - 1024) == STAGE - 1024, "leave one passive tick for the new crystal");
            protectedGrowth();
            for (int i = 0; i < 18; i++) {
                test.expect(charge(CIRCLE, owner, 2L * STAGE) == STAGE, "one pulse advances one face at stage " + i);
            }
            test.expect(charge(CIRCLE, owner, STAGE) == 0, "no charge or overwrite when all six faces are full");
        });
        test.when(() -> Assemblies.isReady(world, x + LENS, y, z + 4)
                && Assemblies.isReady(world, x + LENS, y + 1, z + 4), 6 * world.getTps(), () -> {
            test.expect(Assemblies.isReady(world, x + LENS, y, z + 4) && Assemblies.isReady(world, x + LENS, y + 1, z + 4),
                "both crystal heads finish unfolding before the operator binds them");
            for (var face : Direction.ALL) {
                test.expect(LARGE.equals(crystal(CIRCLE, face)) && Direction.UP.toWorld(Blocks.rotation(world,
                        x + CIRCLE + face.dx, y + face.dy, z + 10 + face.dz)) == face,
                    "attached " + face + " crystal survives support updates · " + crystal(CIRCLE, face));
            }
            test.expect(BeamMaterials.passes(Blocks.type(world, x + LENS, y, z + 7))
                    && BeamMaterials.passes(Blocks.type(world, x + LENS, y + 1, z + 7))
                    && !BeamMaterials.passes(BlockType.getAssetMap().getAsset("Circuitry_Glass_Item_Pipe")),
                "joined clear and stained panes pass beams, a glass transport pipe does not");
            player.stand(x + LENS + .5, y + 1, z + 2.5);
            test.expect(QuarryWork.aim(world, player.ref().getUuid(), lens(0), source(LENS), target(LENS))
                    && lens(0).transmitting() && QuarryWork.configure(world, x + LENS, y, z + 4, player.ref(), QuarryWork.Action.START),
                "link the growth head to a real substrate through glass");
            lens(0).setEnergy(STAGE);
            test.when(() -> lens(0).working() && lens(0).getAmount() > 0, 100, () -> {
                var distance = SignalReadings.read(world, x + LENS, y, z + 5, SignalReadings.Kind.PROGRESS);
                var progress = SignalReadings.read(world, x + LENS, y, z + 10, SignalReadings.Kind.PROGRESS);
                test.expect(distance != null && distance.amount() == 6 && distance.capacity() == 128
                        && progress != null && progress.capacity() == STAGE && progress.amount() + lens(0).getAmount() == STAGE,
                    "machine readers see the active beam length and exact crystal work from the assembly");
            });
            test.when(() -> SMALL.equals(crystal(LENS, Direction.UP)), 130, () -> step(player, next, 1));
        });
    }

    private void step(PretendPlayer player, Runnable next, int stage) {
        var expected = List.of(SMALL, MEDIUM, LARGE).get(stage - 1);
        var block = Blocks.type(world, x + LENS, y + 1, z + 10);
        test.expect(expected.equals(block.getId()) && BeamMaterials.passes(block) == (stage < 3)
                && lens(0).getAmount() == 0 && lens(0).running(),
            "laser stage " + stage + " spent exactly " + STAGE + " E · " + block.getId() + ", " + lens(0).status());
        if (stage == 1) {
            test.expect(charge(LENS, player.ref().getUuid(), STAGE - 1) == STAGE - 1,
                "leave one E of work for the growth head");
            var approvals = new AtomicInteger();
            var withdraw = MachinePermissions.register(c -> {
                if (c.world() == world && c.kind() == MachinePermissions.Kind.PLACE && c.x() == x + LENS
                        && c.y() == y + 1 && c.z() == z + 10 && MEDIUM.equals(c.product())
                        && approvals.incrementAndGet() == 2) lens(0).setEnergy(0);
                return MachinePermissions.Decision.PASS;
            });
            lens(0).setEnergy(1);
            test.when(() -> approvals.get() >= 2, 130, () -> {
                withdraw.close();
                var meter = SignalReadings.read(world, x + LENS, y, z + 10, SignalReadings.Kind.PROGRESS);
                test.expect(approvals.get() == 2 && SMALL.equals(crystal(LENS, Direction.UP)) && lens(0).getAmount() == 0
                        && meter != null && meter.amount() == STAGE - 1,
                    "power lost in final place approval keeps the old crystal and all prepaid work, got "
                        + crystal(LENS, Direction.UP) + " " + lens(0).getAmount() + " E " + meter);
                lens(0).setEnergy(SMALL.equals(crystal(LENS, Direction.UP)) ? 1 : 0);
                test.when(() -> MEDIUM.equals(crystal(LENS, Direction.UP)), 130, () -> step(player, next, 2));
            });
            return;
        }
        if (stage < 3) {
            lens(0).setEnergy(STAGE);
            test.when(() -> lens(0).getAmount() == 0, 130, () -> step(player, next, stage + 1));
            return;
        }
        lens(0).setEnergy(2048);
        test.later(world.getTps(), () -> {
            test.expect(lens(0).getAmount() == 2048 && lens(0).status() == MiningMachine.Status.FULL,
                "all growth faces occupied, energy remains in the laser");
            player.stand(x + LENS + .5, y + 1, z + 2.5);
            test.expect(QuarryWork.configure(world, x + LENS, y, z + 4, player.ref(), QuarryWork.Action.STOP)
                && QuarryWork.configure(world, x + LENS, y + 1, z + 4, player.ref(), QuarryWork.Action.START),
                "aim the separate collection line through a stained window");
            lens(1).setEnergy(MiningMachine.laserCost(LARGE));
            test.when(() -> !lens(1).output().isEmpty(), 220, () -> {
                var drops = Containers.stacks(lens(1).output());
                test.expect(drops.size() == 1 && "Circuitry_Prism_Dust".equals(drops.getFirst().getItemId())
                        && drops.getFirst().getQuantity() == 1 && lens(1).getAmount() == 0
                        && Blocks.type(world, x + LENS, y + 1, z + 10) == BlockType.EMPTY
                        && BeamMaterials.seed(Blocks.type(world, x + LENS, y, z + 10)),
                    "collect one refined product while preserving the seed · " + lens(1).status() + " " + drops);
                test.when(() -> SMALL.equals(crystal(PASSIVE, Direction.UP)), 9 * world.getTps(), () -> {
                    test.expect(SMALL.equals(crystal(PASSIVE, Direction.UP)), "natural light completed the planted seed");
                    next.run();
                });
            });
        });
    }

    private void protectedGrowth() {
        var offline = UUID.randomUUID();
        var checked = new AtomicBoolean();
        var policy = MachinePermissions.register(contact -> {
            if (contact.world() == world && contact.kind() == MachinePermissions.Kind.PLACE
                    && offline.equals(contact.builder()) && contact.product().equals(SMALL)) {
                checked.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        try {
            test.expect(charge(CANCEL, offline, STAGE) == 0 && checked.get(),
                "a denied offline placement accepts no work on any face");
        } finally {
            policy.close();
        }
        test.expect(charge(CANCEL, offline, STAGE) == STAGE && SMALL.equals(crystal(CANCEL, Direction.UP)),
            "the authorized offline identity can grow a first stage");
        var cell = new Vector3i(x + CANCEL, y + 1, z + 10);
        try (var guard = BreakGuard.protect(world, cell)) {
            test.expect(charge(CANCEL, offline, STAGE) == 0 && guard.denied() == 1 && offline.equals(guard.actor())
                    && SMALL.equals(crystal(CANCEL, Direction.UP)), "break veto protects existing crystal and work");
        }
        try (var guard = BreakGuard.observe(world, cell, () -> test.place(cell.x, cell.y, cell.z, "Rock_Stone", Direction.UP))) {
            test.expect(charge(CANCEL, offline, STAGE) == 0 && offline.equals(guard.actor())
                    && "Rock_Stone".equals(crystal(CANCEL, Direction.UP)), "a listener's replacement wins with no charge");
        }
        test.place(cell.x, cell.y, cell.z, "air", Direction.UP);
        long accepted = BeamMaterials.energize(world, source(CANCEL), target(CANCEL), offline, 71, MiningMachines.LASER, () -> {
            test.place(cell.x, cell.y, cell.z, "Rock_Stone", Direction.UP);
            return true;
        });
        var progress = SignalReadings.read(world, x + CANCEL, y, z + 10, SignalReadings.Kind.PROGRESS);
        test.expect(accepted == 0 && progress != null && progress.amount() == 0 && "Rock_Stone".equals(crystal(CANCEL, Direction.UP)),
            "a changed growth face cannot collect a partial pulse for a different site, got " + accepted);
    }
}
