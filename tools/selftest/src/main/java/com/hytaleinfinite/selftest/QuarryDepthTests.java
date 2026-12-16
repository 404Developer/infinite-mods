package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.OreGeneration;
import com.hytaleinfinite.circuitry.mining.Prospector;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.joml.Vector3i;

/** A closed quarry and a detachable, one-cell sample of new ground. No edits outside this pad. */
record QuarryDepthTests(SelfTest test, World world, int x, int y, int z) {
    private static final int X = 10, Y = 11, Z = 6;
    private static final String SEAM = "Circuitry_Seam_Iron";
    private static final String STONE = "Rock_Stone";

    int schedule() {
        test.step(2, this::geology);
        test.step(5, this::build);
        test.step(13, () -> put(X, Y, Z - 1, "Circuitry_Machine_Frame"));
        int ready = 4 * world.getTps() + 50;
        test.step(ready, this::ready);
        return ready + 1;
    }

    private void geology() {
        // Exercise the same native section palette, generated-host mask and block IDs as fresh terrain.
        // This section has no world or store and cannot modify a test neighbour.
        var sample = new BlockSection();
        var assets = BlockType.getAssetMap();
        int rock = assets.getIndex(STONE);
        int built = assets.getIndex("Rock_Stone_Cobble");
        for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) {
            sample.set(i, i % 7 == 0 ? built : rock, 0, 0);
        }
        var profile = QuarryGround.profile(4120, -5, 0, 2, sample, null, null);
        boolean pristine = !profile.ground().get(0) && profile.ground().get(1) && !profile.deposits().isEmpty();
        for (var cell : profile.deposits()) {
            int id = assets.getIndexOrDefault(cell.id(), -1);
            pristine &= sample.get(cell.index()) == rock && profile.ground().get(cell.index())
                && id > BlockType.EMPTY_ID && sample.set(cell.index(), id, 0, 0) && sample.get(cell.index()) == id;
        }
        test.expect(pristine && sample.get(0) == built,
            "a detached fresh section accepts natural veins and leaves dressed stone outside the ground mask");
        var ids = new HashSet<String>();
        boolean valid = true;
        for (int section = -12; section < 12; section++) {
            var bodies = OreGeneration.plan(4120, section, 0, -3, i -> i % 7 != 0);
            var used = new BitSet();
            for (var site : bodies) {
                ids.add(site.id());
                valid &= site.index() >= 0 && site.index() < ChunkUtil.SIZE_BLOCKS && site.index() % 7 != 0
                    && !used.get(site.index()) && Item.getAssetMap().getAsset(site.id()) != null
                    && BlockType.getAssetMap().getAsset(site.id()) != null;
                used.set(site.index());
            }
            valid &= bodies.equals(OreGeneration.plan(4120, section, 0, -3, i -> i % 7 != 0));
        }
        test.expect(valid && ids.stream().anyMatch(id -> id.startsWith("Circuitry_Resource_Node_"))
            && ids.containsAll(List.of(SEAM, "Circuitry_Seam_Copper", "Circuitry_Seam_Gold", "Circuitry_Seam_Cobalt"))
            && OreGeneration.plan(4120, 0, 0, -3, i -> false).isEmpty(),
            "seeded mineral pockets use all four registered ores, never overlap, and respect excluded rock");
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private long pos(int dx, int dy, int dz) { return BlockPos.pack(x + dx, y + dy, z + dz); }

    private boolean is(int dx, int dy, int dz, String id) {
        var block = Blocks.type(world, x + dx, y + dy, z + dz);
        return block != null && id.equals(block.getId());
    }

    private MiningMachine machine() { return MiningMachines.at(world, x + X, y + Y, z + Z); }

    private void build() {
        put(X, Y, Z, MiningMachines.LASER);
        for (int dx = 8; dx <= 12; dx++) {
            for (int dz = 7; dz <= 11; dz++) {
                if (dx == 8 || dx == 12 || dz == 7 || dz == 11) {
                    put(dx, Y, dz, WorkArea.MARKER);
                }
            }
        }
        for (int dx = 9; dx <= 11; dx++) {
            put(dx, 2, 9, SEAM);
        }
        put(10, 3, 9, STONE); // Only this one block will receive the synthetic survey.
        put(9, 4, 8, STONE);
        put(11, 1, 10, "Circuitry_Resource_Node_Gold");
        put(10, 2, 12, "Circuitry_Resource_Node_Iron");
        put(10, 10, 4, STONE);
    }

    private void ready() {
        var finding = Prospector.below(world, x + X, y + Y, z + 9, "Iron");
        test.expect(finding != null && finding.x() == x + X && finding.y() == y + 2 && finding.z() == z + 9
            && !finding.crafted(), "a Prospector sounding locates the deep iron seam through stone");
        test.expect(Inspector.inspect(world, x + X, y + 2, z + 9).stream().anyMatch(s -> s.contains("Iron deposit")),
            "the Probe and Prospector agree about a generated seam");
        test.expect(Assemblies.isReady(world, x + X, y + Y, z + Z) && machine() != null
            && !machine().locked() && machine().getAmount() == 0 && machine().output().isEmpty(),
            "a new laser never begins excavation by itself");
    }

    /** Give just the test rock a fresh-terrain bit, without modifying a world generator or a neighbour. */
    private boolean sample() {
        int bx = x + X, by = y + 3, bz = z + 9;
        var ref = Blocks.sectionRef(world, bx, by, bz);
        var type = QuarryGround.getComponentType();
        var store = world.getChunkStore().getStore();
        if (ref == null) {
            return false;
        }
        var bits = new BitSet();
        var existing = store.getComponent(ref, type);
        if (existing != null) {
            var saved = QuarryGround.CODEC.encode(existing, new ExtraInfo()).asDocument();
            bits.or(BitSet.valueOf(Codec.LONG_ARRAY.decode(saved.get("Ground"), new ExtraInfo())));
        }
        bits.set(ChunkUtil.indexBlock(bx, by, bz));
        var bitsTag = Codec.LONG_ARRAY.encode(bits.toLongArray(), new ExtraInfo());
        var survey = QuarryGround.CODEC.decode(new BsonDocument("Ground", bitsTag), new ExtraInfo());
        store.putComponent(ref, type, survey);
        return true;
    }

    private int count(String id) {
        return Containers.stacks(machine().output()).stream().filter(s -> id.equals(s.getItemId()))
            .mapToInt(s -> s.getQuantity()).sum();
    }

    private String readings() {
        var m = machine();
        long p = pos(10, 3, 9);
        int bx = BlockPos.x(p), by = BlockPos.y(p), bz = BlockPos.z(p);
        var block = Blocks.type(world, bx, by, bz);
        var drop = block == null || block.getGathering() == null ? null : block.getGathering().getBreaking();
        var rules = world.getGameplayConfig().getWorldConfig();
        var neighbours = new StringBuilder();
        for (var face : Direction.ALL) {
            var neighbour = Blocks.type(world, bx + face.dx, by + face.dy, bz + face.dz);
            if (neighbour != BlockType.EMPTY) {
                neighbours.append(' ').append(face).append('=').append(neighbour == null ? "absent" : neighbour.getId());
            }
        }
        return " [" + m.status() + ", " + m.getAmount() + " E, " + m.target() + " " + m.progressShare()
            + ", cutting " + m.cutting() + ", depth " + m.depth() + ", filter " + m.filter() + ", trays "
            + Containers.stacks(m.output()).stream().map(s -> s.getItemId() + " x" + s.getQuantity()).toList()
            + ", natural " + QuarryGround.natural(world, p)
            + ", guarded " + is(9, 4, 8, STONE) + ", seam " + is(10, 2, 9, SEAM)
            + (block == null ? ", absent" : ", cap " + block.getId() + ", cube " + block.isCubeDrawType()
                + ", hardness " + BlockBreaking.hardness(block) + ", rules " + rules.isBlockGatheringAllowed()
                + "/" + rules.isBlockBreakingAllowed(block) + ", entity " + (BlockModule.getBlockEntity(world, bx, by, bz) != null))
            + (drop == null ? "" : ", drops " + drop.getItemId() + " x" + drop.getQuantity() + " list " + drop.getDropListId())
            + ", occupied " + (BlockMotion.occupied(world, p) || BlockMotion.occupied(world, BlockPos.offset(p, Direction.UP)))
            + ", wet " + (Fluids.fluid(world, bx, by, bz) != null) + neighbours + "]";
    }

    private static MiningMachine restored(MiningMachine machine) {
        return MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(machine, new ExtraInfo()), new ExtraInfo());
    }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + X + .5, y + Y, z + 4.5);
        var pos = new Vector3i(x + X, y + Y, z + Z);
        var page = MiningPage.laser(visitor.ref(), world, pos);
        if (!test.expect(page != null && sample(), "quarry has a fitted screen and an isolated fresh-rock fixture")) {
            then.run();
            return;
        }
        var machine = machine();
        visitor.open(page);
        test.later(4, () -> visitor.click("Perimeter"));
        test.later(8, () -> visitor.click("Reach"));
        test.later(12, () -> {
            var copy = restored(machine);
            test.expect(copy.locked() && copy.depth() == 8 && copy.width() == 3 && copy.length() == 3
                && copy.permits(visitor.ref().getUuid()) && !copy.permits(UUID.randomUUID()) && !copy.cutting(),
                "locking the inner 3 by 3 and selecting eight down persists the owner, dimensions and safe mode");
            test.expect(!QuarryWork.configure(world, pos.x, pos.y, pos.z, InstrumentSnapshot.viewer(),
                QuarryWork.Action.UNLOCK), "a second viewer cannot release another player's border");
            machine.setEnergy(2048);
            visitor.click("Excavate");
        });
        test.later(17, () -> {
            test.expect(!machine.cutting() && machine.getAmount() == 2048 && is(10, 3, 9, STONE)
                && visitor.text("PerimeterLabel").contains("Confirm"), "a separate confirmation is required for excavation");
            visitor.click("Perimeter");
        });
        test.later(21, () -> test.expect(machine.cutting() && machine.getAmount() == 2048 && !restored(machine).cutting(),
            "an unfinished cut takes no charge and a save never rearms it" + readings()));
        test.later(46, () -> {
            test.expect(machine.getAmount() == 1024 && count("Rock_Stone_Cobble") == 1 && is(10, 3, 9, BlockType.EMPTY_KEY)
                && is(9, 4, 8, STONE) && is(10, 2, 9, SEAM) && !QuarryGround.natural(world, pos(10, 3, 9)),
                "one paid cut leaves a player's identical stone and underlying rich seam intact" + readings());
            if (machine.cutting()) {
                visitor.click("Excavate");
            }
        });
        test.later(51, () -> visitor.click("Mineral"));
        test.later(55, () -> {
            test.expect(machine.depth() == 8 && "Iron".equals(machine.filter()) && count("Circuitry_Dust_Small_Iron") == 0,
                "a locked depth of eight cannot reach the ninth block");
            visitor.click("Reach");
        });
        test.later(82, () -> {
            test.expect(machine.getAmount() == 0 && machine.depth() == 16 && count("Circuitry_Dust_Small_Iron") == 1
                && count("Circuitry_Dust_Small_Gold") == 0 && is(10, 2, 9, SEAM) && is(10, 2, 12, "Circuitry_Resource_Node_Iron"),
                "a deeper pass samples the filtered seam once, preserving other deposits and excluded columns" + readings());
            put(X, Y, Z + 1, "air");
            machine.setEnergy(1024);
        });
        test.later(96, () -> {
            test.expect(machine.getAmount() == 1024 && machine.locked() && machine.status() == MiningMachine.Status.BORDER_CHANGED,
                "missing front marker cannot redirect a locked laser into straight mode");
            put(X, Y, Z + 1, WorkArea.MARKER);
            machine.setEnergy(0);
            BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
            visitor.click(BlockScreen.CLOSE);
            if (is(10, 3, 9, STONE)) {
                put(10, 3, 9, "air"); // Revoke the single sample bit even after an earlier failed cut.
            }
        });
        test.later(100, then);
    }
}
