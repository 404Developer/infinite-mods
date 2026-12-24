package com.hytaleinfinite.selftest;

import static com.hytaleinfinite.circuitry.mining.MiningMachine.laserCost;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningBeam;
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
import java.util.Set;
import java.util.UUID;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A closed quarry and a detachable, one-cell sample of new ground. No edits outside this pad. */
record QuarryDepthTests(SelfTest test, World world, int x, int y, int z) {
    private static final int X = 10, Y = 12, Z = 5;
    private static final int CAP = Y - 8, IRON = Y - 9, GOLD = Y - 10;
    private static final String COBBLE = "Rock_Stone_Cobble";
    private static final String NODE = "Circuitry_Resource_Node_Gold";
    private static final String SEAM = "Circuitry_Seam_Iron";
    private static final String STONE = "Rock_Stone";
    private static final String NATIVE = "Ore_Iron_Stone";

    private static int shallowBudget() { return 2 * laserCost(STONE) + laserCost(SEAM); }

    private static int deepBudget() { return 2 * laserCost(SEAM) + laserCost(NATIVE) + laserCost(NODE); }

    private int deadline(String... cells) {
        int steps = 0;
        for (String id : cells) steps += Math.ceilDiv(laserCost(id), 128);
        return Math.ceilDiv(world.getTps() * steps, 20) + Math.max(24, world.getTps());
    }

    int schedule() {
        test.step(2, this::geology);
        test.step(5, this::build);
        test.step(13, () -> put(X, Y, Z + 1, "Circuitry_Machine_Frame"));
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
        int built = assets.getIndex(COBBLE);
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
        // Frames are valid optical drops. Keep this sixteen-deep pass above an unbreakable floor.
        for (int dx = 9; dx <= 11; dx++) {
            for (int dz = 8; dz <= 10; dz++) put(dx, 0, dz, "Rock_Bedrock");
            put(dx, IRON, 9, dx == 11 ? NATIVE : SEAM);
        }
        put(9, 1, 9, SEAM); // An exposed fifth target must wait for more energy.
        put(X, CAP, 9, STONE);
        put(9, CAP + 1, 8, STONE);
        put(11, GOLD, 10, NODE);
        put(X, IRON, 12, "Circuitry_Resource_Node_Iron");
        put(X, Y - 1, 4, STONE);
    }

    private void ready() {
        for (String id : List.of(STONE, COBBLE, SEAM, NATIVE, NODE, "Circuitry_Resource_Node_Iron")) {
            float hardness = BlockBreaking.hardness(BlockType.getAssetMap().getAsset(id));
            int expected = Math.clamp((int) (1024 * Math.sqrt(hardness)), 1, 20_000);
            test.expect(hardness >= 0 && laserCost(id) == expected, id + " has a hardness-based price of " + expected);
        }
        var finding = Prospector.below(world, x + X, y + Y, z + 9, "Iron");
        test.expect(finding != null && finding.x() == x + X && finding.y() == y + IRON && finding.z() == z + 9
            && !finding.crafted(), "a Prospector sounding locates the deep iron seam through stone");
        test.expect(Inspector.inspect(world, x + X, y + IRON, z + 9).stream().anyMatch(s -> s.contains("Iron deposit")),
            "the Probe and Prospector agree about a generated seam");
        test.expect(Assemblies.isReady(world, x + X, y + Y, z + Z) && machine() != null
            && !machine().running() && !machine().locked() && machine().getAmount() == 0 && machine().output().isEmpty(),
            "a new laser never begins excavation by itself");
    }

    /** Give just the test rock a fresh-terrain bit, without modifying a world generator or a neighbour. */
    private boolean sample() {
        int bx = x + X, by = y + CAP, bz = z + 9;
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
        return QuarryGround.natural(world, pos(X, CAP, 9)) && !QuarryGround.natural(world, pos(9, CAP + 1, 8));
    }

    private int count(String id) {
        return Containers.stacks(machine().output()).stream().filter(s -> id.equals(s.getItemId()))
            .mapToInt(s -> s.getQuantity()).sum();
    }

    private String readings() {
        var m = machine();
        return " [" + m.status() + ", " + m.getAmount() + " E, " + m.target() + " " + m.progressShare()
            + ", running " + m.running() + ", depth " + m.depth() + ", trays "
            + Containers.stacks(m.output()).stream().map(s -> s.getItemId() + " x" + s.getQuantity()).toList()
            + ", natural " + QuarryGround.natural(world, pos(X, CAP, 9))
            + ", cap " + is(X, CAP, 9, STONE) + ", seam " + is(X, IRON, 9, SEAM) + "]";
    }

    private static MiningMachine restored(MiningMachine machine) {
        return MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(machine, new ExtraInfo()), new ExtraInfo());
    }

    private boolean command(PretendPlayer visitor, QuarryWork.Action action) {
        return QuarryWork.configure(world, x + X, y + Y, z + Z, visitor.ref(), action);
    }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + X + .5, y + Y, z + 4.5);
        var pos = new Vector3i(x + X, y + Y, z + Z);
        var page = MiningPage.laser(visitor.ref(), world, pos);
        if (!test.expect(page != null && sample(), "quarry has a fitted screen and an isolated fresh-rock fixture")) {
            clear();
            then.run();
            return;
        }
        visitor.open(page);
        test.later(4, () -> visitor.click("Perimeter"));
        test.later(8, () -> visitor.click("Reach"));
        test.later(13, () -> {
            var copy = restored(machine());
            test.expect(copy.locked() && copy.depth() == 8 && copy.width() == 3 && copy.length() == 3
                && copy.permits(visitor.ref().getUuid()) && !copy.permits(UUID.randomUUID()) && !copy.running(),
                "locking the inner 3 by 3 and selecting eight down persists the owner and dimensions");
            test.expect(!QuarryWork.configure(world, pos.x, pos.y, pos.z, InstrumentSnapshot.viewer(),
                QuarryWork.Action.UNLOCK), "a second viewer cannot release another player's border");
            machine().setEnergy(shallowBudget());
            visitor.click("Excavate");
            test.when(() -> machine().progressShare() > 0, 12, () -> stopEarly(visitor, then));
        });
    }

    private void stopEarly(PretendPlayer visitor, Runnable then) {
        var m = machine();
        var saved = restored(m);
        test.expect(m.running() && m.working() && m.cost() == laserCost(STONE)
            && Math.abs(m.progressShare() * Math.ceilDiv(laserCost(STONE), 128) - 1) < .0001
            && STONE.equals(m.target()) && COBBLE.equals(m.product())
            && m.getAmount() == shallowBudget() && m.output().isEmpty() && saved.locked() && saved.running()
            && saved.getAmount() == shallowBudget() && saved.progressShare() == 0 && saved.depth() == 8,
            "the authorized plot survives reload with the unpaid first stroke reset" + readings());
        visitor.click("Stop");
        test.later(5, () -> {
            test.expect(!machine().running() && machine().locked() && machine().progressShare() == 0
                && machine().getAmount() == shallowBudget() && machine().output().isEmpty()
                && is(9, CAP + 1, 8, STONE) && is(X, CAP, 9, STONE)
                && !command(visitor, QuarryWork.Action.STOP),
                "Stop cancels an unfinished stroke and a delayed Stop cannot restart it" + readings());
            visitor.click("Excavate");
            test.when(() -> machine().status() == MiningMachine.Status.COMPLETE, deadline(STONE, STONE),
                () -> atLimit(visitor, then));
        });
    }

    private void atLimit(PretendPlayer visitor, Runnable then) {
        var m = machine();
        test.expect(!m.running() && m.status() == MiningMachine.Status.COMPLETE && m.getAmount() == laserCost(SEAM)
            && count(COBBLE) == 2 && count("Ore_Iron") == 0 && is(X, CAP, 9, BlockType.EMPTY_KEY)
            && is(9, CAP + 1, 8, BlockType.EMPTY_KEY) && !QuarryGround.natural(world, pos(X, CAP, 9)),
            "a paid pass through depth eight mines both placed and natural stone and clears its ground bit" + readings());
        test.expect(m.depth() == 8 && depositsIntact(),
            "even with spare power a depth of eight cannot reach the ninth block or another column outside the border");
        visitor.click("Reach");
        test.later(5, () -> {
            var copy = restored(machine());
            test.expect(copy.depth() == 16 && copy.locked() && !copy.running() && copy.getAmount() == laserCost(SEAM)
                && Containers.stacks(copy.output()).stream().anyMatch(s -> COBBLE.equals(s.getItemId()) && s.getQuantity() == 2),
                "the extended depth, tray and remaining energy survive together without restarting the laser");
            test.expect(command(visitor, QuarryWork.Action.START), "the owner starts a deeper pass");
            test.when(() -> machine().progressShare() > 0, 12, () -> interruptBorder(visitor, then));
        });
    }

    private boolean depositsIntact() {
        return is(9, IRON, 9, SEAM) && is(X, IRON, 9, SEAM) && is(11, IRON, 9, NATIVE)
            && is(11, GOLD, 10, NODE) && is(X, IRON, 12, "Circuitry_Resource_Node_Iron");
    }

    private void interruptBorder(PretendPlayer visitor, Runnable then) {
        test.expect(machine().working() && machine().progressShare() > 0 && depositsIntact(),
            "the deeper beam begins on the still intact ninth layer" + readings());
        put(X, Y, Z + 2, "air");
        test.when(() -> !machine().running(), 15, () -> {
            var m = machine();
            test.expect(m.getAmount() == laserCost(SEAM) && m.locked() && !m.running()
                && m.status() == MiningMachine.Status.BORDER_CHANGED && depositsIntact()
                && !command(visitor, QuarryWork.Action.START),
                "losing a marker mid-stroke cancels the run and cannot redirect it into straight mode" + readings());
            put(X, Y, Z + 2, WorkArea.MARKER);
            visitor.click(BlockScreen.CLOSE);
            test.when(this::dark, Math.max(20, world.getTps()), () -> deepPass(visitor, then));
        });
    }

    private boolean dark() {
        return MiningBeam.inspectPrism(world, x + X, y + Y, z + Z) == null
            && MiningBeam.inspect(world, x + X, y + Y, z + Z) == null;
    }

    private void deepPass(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + 23.5, y + Y, z + 4.5);
        test.expect(dark() && !machine().running() && depositsIntact() && machine().getAmount() == laserCost(SEAM)
            && !command(visitor, QuarryWork.Action.START),
            "restoring the marker cannot rearm the laser and even the owner must be nearby to restart");
        visitor.stand(x + X + .5, y + Y, z + 4.5);
        machine().setEnergy(deepBudget());
        test.expect(command(visitor, QuarryWork.Action.START), "restart one four-block run with the restored border");
        var pass = new PrismPass();
        int end = deadline(SEAM, SEAM, NATIVE, NODE);
        for (int tick = 1; tick < end; tick++) test.later(tick, pass::observe);
        test.later(end, () -> {
            var m = machine();
            boolean sealed = true;
            for (int dx = 9; dx <= 11; dx++) {
                for (int dz = 8; dz <= 10; dz++) sealed &= is(dx, 0, dz, "Rock_Bedrock");
            }
            test.expect(sealed, "all nine quarry columns stop above the bedrock floor");
            test.expect(pass.coherent && pass.travel && pass.hits.equals(pass.sites),
                "one continuously lit moving prism meets three iron faces and an inset gold node"
                    + " [contacts " + pass.hits.size() + ", travel " + pass.travel + "]" + readings());
            test.expect(m.getAmount() == 0 && m.status() == MiningMachine.Status.NO_ENERGY && m.running()
                && SEAM.equals(m.target()) && m.cost() == laserCost(SEAM) && m.progressShare() == 0
                && count(COBBLE) == 3 && count("Ore_Iron") == 3 && count("Ore_Gold") == 1
                && is(9, IRON, 9, BlockType.EMPTY_KEY) && is(X, IRON, 9, BlockType.EMPTY_KEY)
                && is(11, IRON, 9, BlockType.EMPTY_KEY) && is(11, GOLD, 10, BlockType.EMPTY_KEY)
                && is(X, IRON, 12, "Circuitry_Resource_Node_Iron") && is(9, 1, 9, SEAM) && pass.gone(),
                "four removals cost " + deepBudget() + " E, deliver four ores plus the natural ore’s host rock and retire all three effects" + readings());
            test.expect(command(visitor, QuarryWork.Action.STOP), "stop a powered-down run before disassembly");
            m.output().clear();
            m.setEnergy(0);
            put(X, Y, Z, "air");
        });
        test.later(end + 7, () -> {
            clear();
            then.run();
        });
    }

    private void clear() {
        for (int dy = Y; dy >= 0; dy--) {
            for (int dx = 8; dx <= 12; dx++) {
                for (int dz = 4; dz <= 12; dz++) {
                    var block = Blocks.type(world, x + dx, y + dy, z + dz);
                    if (block != null && block != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    /** Observe networked entities throughout a move from a full stone face to an inset gold node. */
    private final class PrismPass {
        private final HashSet<Integer> effects = new HashSet<>();
        private int head = -1;
        private final Set<Long> sites = Set.of(pos(9, IRON, 9), pos(X, IRON, 9),
            pos(11, IRON, 9), pos(11, GOLD, 10));
        private final HashSet<Long> hits = new HashSet<>();
        private boolean travel;
        private boolean coherent = true;

        void observe() {
            var optics = MiningBeam.inspectPrism(world, x + X, y + Y, z + Z);
            var ray = MiningBeam.inspect(world, x + X, y + Y, z + Z);
            if (optics == null) {
                coherent &= !machine().working() && ray == null;
                return;
            }
            if (head == -1) {
                head = optics.networkId();
            }
            var ref = world.getEntityStore().getRefFromNetworkId(optics.networkId());
            if (ref == null || !ref.isValid() || optics.networkId() != head) {
                coherent = false;
                return;
            }
            effects.add(head);
            var store = ref.getStore();
            var model = store.getComponent(ref, ModelComponent.getComponentType());
            var scale = store.getComponent(ref, EntityScaleComponent.getComponentType());
            var pose = store.getComponent(ref, TransformComponent.getComponentType());
            var animation = store.getComponent(ref, ActiveAnimationComponent.getComponentType());
            if (pose == null || model == null || !"Circuitry_Quarry_Prism".equals(model.getModel().getModelAssetId())
                    || scale == null || !(scale.getScale() > 0 && scale.getScale() <= 2f) || animation == null
                    || !"Working".equals(animation.getActiveAnimations()[AnimationSlot.Action.getValue()])
                    || store.getComponent(ref, Intangible.getComponentType()) == null
                    || store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null) {
                coherent = false;
                return;
            }
            var center = pose.getPosition();
            var down = optics.down();
            if (ray == null) {
                // Only the first launch and the final return are dark.
                coherent &= down == null && (!machine().working() || hits.isEmpty());
                return;
            }
            effects.add(ray.networkId());
            var face = pose.getRotation().transform(new Vector3d(0, 0, 12.0 / 32));
            var toward = new Vector3d(ray.source()).sub(center).normalize(12.0 / 32);
            coherent &= scale.getScale() == 2f && ray.quarry() && sites.contains(ray.deposit())
                && face.equals(toward, 1e-6) && Math.abs(center.y - (y + Y + 22.0 / 32)) < 1e-6;
            var inlet = face.add(center);
            if (down == null) {
                double line = ray.source().distance(inlet);
                coherent &= (!machine().working() || hits.isEmpty()) && ray.source().distance(ray.target()) > 0
                    && Math.abs(ray.source().distance(ray.target()) + ray.target().distance(inlet) - line) < 1e-6;
                return;
            }
            effects.add(down.networkId());
            coherent &= down.quarry() && ray.deposit() == down.deposit() && ray.target().equals(inlet, 1e-6)
                && down.source().equals(new Vector3d(center).sub(0, 12.0 / 32, 0), 1e-6)
                && Math.abs(down.target().x - center.x) < 1e-6 && Math.abs(down.target().z - center.z) < 1e-6
                && down.target().y < down.source().y;
            if (optics.moving()) {
                // An adjacent hop keeps the shaft vertical under the moving lens.
                travel |= !hits.isEmpty() && center.x > x + 9.5 && center.x < x + 10.5
                    && Math.abs(center.z - (z + 9.5)) < 1e-6;
                return;
            }
            long deposit = ray.deposit();
            double hit = BlockPos.y(deposit) + (deposit == pos(11, GOLD, 10) ? 31.0 / 32 : 1);
            coherent &= Math.abs(center.x - (BlockPos.x(deposit) + .5)) < 1e-6
                && Math.abs(center.z - (BlockPos.z(deposit) + .5)) < 1e-6 && down.target().y >= hit - 1e-6;
            if (Math.abs(down.target().y - hit) < 1e-6) hits.add(deposit);
        }

        boolean gone() {
            return effects.size() == 3 && effects.stream().noneMatch(id -> {
                var ref = world.getEntityStore().getRefFromNetworkId(id);
                return ref != null && ref.isValid();
            }) && dark();
        }
    }
}
