package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldRift;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.joml.Vector3i;

/** Load a mature hole on the live collapsed gate, then let it earn and deliver the next two pulls. */
record RiftGrowthTests(SelfTest test, World world, long pos, UUID owner) {
    private void put(long at, String block) {
        test.place(BlockPos.x(at), BlockPos.y(at), BlockPos.z(at), block, Direction.UP);
    }

    private boolean gone(long at) {
        return Blocks.type(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at)) == BlockType.EMPTY;
    }

    private BsonDocument save() {
        return FieldRift.CODEC.encode(Accelerators.rift(world, pos), new ExtraInfo()).asDocument();
    }

    @SuppressWarnings("unchecked")
    private void load(BsonDocument saved) {
        var type = (ComponentType<ChunkStore, FieldRift>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryFieldRift");
        var block = BlockModule.getBlockEntity(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        block.getStore().putComponent(block, type, FieldRift.CODEC.decode(saved, new ExtraInfo()).clone());
    }

    void run(Runnable done) {
        var signal = BlockPos.offset(pos, 1, 0, 0);
        var first = BlockPos.offset(pos, 0, 0, -4);
        var second = BlockPos.offset(pos, 1, 0, -4);
        var absorber = Accelerators.power(world, BlockPos.offset(pos, 0, 0, 1));
        var shield = MachinePermissions.register(contact -> {
            if (contact.world() != world || contact.kind() != Kind.BREAK || !Accelerators.RIFT.equals(contact.action())) {
                return Decision.PASS;
            }
            long target = BlockPos.pack(contact.x(), contact.y(), contact.z());
            return (target == first || target == second) && owner.equals(contact.builder()) ? Decision.ALLOW : Decision.DENY;
        });
        var mature = save();
        mature.put("Growth", new BsonInt32(100));
        mature.put("Delay", new BsonInt32(0));
        mature.put("Pull", new BsonInt64(Long.MIN_VALUE));
        mature.remove("Pulls");
        load(mature);
        absorber.setEnergy(0);
        put(first, "Rock_Stone");
        put(second, "Rock_Stone");
        put(signal, "air");
        test.when(() -> gone(first) && gone(second), 4 * world.getTps(), () -> {
            test.expect(gone(first) && gone(second) && absorber.getAmount() == 0,
                "growth 100 pulls a second stone before the first reaches the hole · " + absorber.getAmount());
            put(signal, "Signals_Constant");
            test.later(6, () -> {
                var paused = save();
                load(paused);
                test.later(2 * world.getTps(), () -> {
                    test.expect(absorber.getAmount() == 0 && save().equals(paused),
                        "a high signal holds both pending emissions across save, load and clone");
                    put(signal, "air");
                    test.later(4 * world.getTps(), () -> {
                        test.expect(absorber.getAmount() == 500_000 && Accelerators.rift(world, pos).growth() == 100,
                            "two completed pulls deliver five rays each once and only once · " + absorber.getAmount());
                        put(first, "Rock_Stone");
                        // A fresh block can arrive just after a scan passed its cell. Allow the entire
                        // extended 33³ search at 128 cells/tick plus the idle second and one safety second.
                        test.when(() -> gone(first), 282 + 2 * world.getTps(), () -> {
                            put(signal, "Signals_Constant");
                            test.later(5, () -> {
                                test.expect(gone(first) && absorber.getAmount() == 500_000 && save().containsKey("Pulls"),
                                    "pause a third paid pull and leave it in flight for the next server");
                                shield.close();
                                done.run();
                            });
                        });
                    });
                });
            });
        });
    }

    static void resume(SelfTest test, World world, long pos, Runnable done) {
        var hole = Accelerators.rift(world, pos);
        var absorber = Accelerators.power(world, BlockPos.offset(pos, 0, 0, 1));
        var signal = BlockPos.offset(pos, 1, 0, 0);
        if (!test.expect(hole != null && hole.collapsed() && hole.growth() == 100 && absorber != null
                && absorber.getAmount() == 500_000 && FieldRift.CODEC.encode(hole, new ExtraInfo()).asDocument().containsKey("Pulls"),
                "the saved hole and absorber reload with two receipts and one paid pull")) {
            done.run();
            return;
        }
        test.expect(world.getPlayerCount() == 0 && Inspector.inspect(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))
                .stream().anyMatch(line -> line.contains("Lethal contact armed")),
            "the same collapsed gate retains its confirmed contact warning through a process restart");
        new RiftGrowthTests(test, world, pos, new UUID(0, 1)).offline(signal, done);
    }

    private void offline(long signal, Runnable done) {
        var hole = Accelerators.rift(world, pos);
        var absorber = Accelerators.power(world, BlockPos.offset(pos, 0, 0, 1));
        long target = BlockPos.offset(pos, 0, 0, -4), protectedCell = BlockPos.offset(pos, 1, 0, -2);
        var where = new Vector3i(BlockPos.x(target), BlockPos.y(target), BlockPos.z(target));
        boolean[] claimed = {false}, locked = {false}, consulted = {false};
        var shield = MachinePermissions.register(c -> {
            if (c.world() != world || !Accelerators.RIFT.equals(c.action())) return Decision.PASS;
            long p = BlockPos.pack(c.x(), c.y(), c.z());
            if (c.kind() == Kind.USE && p == pos) {
                consulted[0] = owner.equals(c.builder());
                return consulted[0] ? Decision.ALLOW : Decision.DENY;
            }
            if (c.kind() != Kind.BREAK) return Decision.PASS;
            if (p == protectedCell) claimed[0] = owner.equals(c.builder());
            return p == target && owner.equals(c.builder()) && !locked[0] ? Decision.ALLOW : Decision.DENY;
        });
        test.expect(RiftPullPermitTests.running(world, pos), "the original permit reloads on the approved hole");
        put(target, "Rock_Stone");
        put(protectedCell, "Rock_Stone");
        CanisterTests.FORBID.set(new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        put(signal, "air");
        test.later(3 * world.getTps(), () -> {
            CanisterTests.FORBID.remove();
            test.expect(world.getPlayerCount() == 0 && absorber.getAmount() == 750_000
                    && !FieldRift.CODEC.encode(hole, new ExtraInfo()).asDocument().containsKey("Pulls"),
                "only the unfinished pull pays after restart with no operator online");
            test.expect(consulted[0] && claimed[0] && !gone(target) && !gone(protectedCell),
                "the owner's gate Use and target Break checks protect new material even with an unattended permit");
            int sweep = 282 + 3 * world.getTps();
            var veto = BreakGuard.protect(world, where);
            test.when(() -> veto.denied() > 0, sweep, () -> {
                veto.close();
                test.expect(owner.equals(veto.actor()) && veto.denied() == 1 && !gone(target) && !save().containsKey("Pulls"),
                    "an offline native Break veto sees the original operator and prevents a new pull");
                var late = BreakGuard.observe(world, where, () -> locked[0] = true);
                test.when(() -> locked[0], sweep, () -> {
                    late.close();
                    test.expect(owner.equals(late.actor()) && locked[0] && !gone(target) && !save().containsKey("Pulls"),
                        "revoking a claim inside the callback keeps both the stone and the unused flight slot");
                    locked[0] = false;
                    test.when(() -> gone(target), sweep, () -> test.later(3 * world.getTps(), () -> {
                        put(signal, "Signals_Constant");
                        shield.close();
                        test.expect(gone(target) && !gone(protectedCell) && absorber.getAmount() == 1_000_000
                                && !save().containsKey("Pulls") && world.getPlayerCount() == 0,
                            "one authorized new pull delivers another 250,000 E while the owner remains away");
                        done.run();
                    }));
                });
            });
        });
    }
}
