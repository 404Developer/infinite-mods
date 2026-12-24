package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.TreeSurvey;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.machine.TreeFelling;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.joml.Vector3i;

/** Load every installed tree onto the same isolated patch. Read the real planners before moving on. */
final class TreeCorpusTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Set<String> saplings = new HashSet<>();
    private final BlockSection[] sections = new BlockSection[20];
    private final int dirt = BlockType.getAssetMap().getIndex("Soil_Dirt");
    private final int empty = BlockType.getAssetMap().getIndex(BlockType.EMPTY.getId());
    private List<String> names;
    private int total, grown, cutters, tools, saws, sawnSaplings, largest;

    TreeCorpusTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void run(Runnable finish) {
        var dir = PrefabStore.get().getAssetPrefabsPath();
        var pattern = Pattern.compile("\"Path\"\\s*:\\s*\"(Trees/[^\"]+\\.prefab\\.json)\"");
        try (var prefabs = Files.walk(dir.resolve("Trees"));
             var items = Files.walk(dir.getParent().resolve("Item/Items"))) {
            names = prefabs.filter(p -> p.toString().endsWith(".prefab.json"))
                .map(p -> dir.relativize(p).toString().replace('\\', '/')).sorted().toList();
            for (var item : items.filter(p -> p.getFileName().toString().startsWith("Plant_Sapling_")
                    && p.toString().endsWith(".json")).toList()) {
                pattern.matcher(Files.readString(item)).results().forEach(m -> saplings.add(m.group(1)));
            }
        } catch (IOException e) {
            test.fail("read installed tree data " + e);
            finish.run();
            return;
        }
        load(0, finish);
    }

    private void load(int i, Runnable finish) {
        if (i == sections.length) {
            test.later(2, () -> trial(0, finish));
            return;
        }
        int a = x + ((i & 1) == 0 ? -32 : 0);
        int b = z + ((i & 2) == 0 ? -32 : 0);
        int h = y + (i / 4 - 1) * 32;
        var chunks = world.getChunkStore();
        chunks.getChunkSectionReferenceAtBlockAsync(a, h, b).whenComplete((ref, error) -> world.execute(() -> {
            if (error != null || ref == null) {
                test.fail("load isolated tree trial area " + a + "," + h + "," + b + " " + error);
                finish.run();
                return;
            }
            var chunk = chunks.getChunkComponent(ChunkUtil.indexChunkFromBlock(a, b), WorldChunk.getComponentType());
            if (chunk != null) chunk.addKeepLoaded();
            chunks.getStore().getComponent(ref, ChunkSection.getComponentType()).addKeepLoaded();
            sections[i] = chunks.getStore().getComponent(ref, BlockSection.getComponentType());
            load(i + 1, finish);
        }));
    }

    private void trial(int at, Runnable finish) {
        if (at == 0) {
            // No plant ticking, physics, loot or world-generator writes during a survey.
            for (var section : sections) for (int i = 0; i < 32768; i++) section.set(i, empty, 0, 0);
            test.expect(KineticSettings.current().treeLimit() == 8192, "use the maximum permitted saw survey");
        }
        int end = Math.min(names.size(), at + 6);
        for (int i = at; i < end; i++) inspect(names.get(i));
        if (end < names.size()) {
            test.later(1, () -> trial(end, finish));
            return;
        }
        test.expect(total >= 760 && grown >= 267 && cutters == total,
            "Circuitry covers " + cutters + "/" + total + " layouts including " + grown + " saplings");
        test.expect(tools == total, "whole-tree Forestry Tool estimates for " + tools + "/" + total + " layouts");
        test.expect(saws == total && sawnSaplings == grown,
            "saw covers " + saws + "/" + total + " layouts including " + sawnSaplings + "/" + grown
                + " saplings, largest plan " + largest);
        wake();
        test.later(2, () -> powered(finish));
    }

    /** The data survey needs only loaded sections. A mounted, powered tool also needs
     * the sections on both sides of each chunk boundary to tick in this empty world. */
    private void wake() {
        var store = world.getChunkStore().getStore();
        var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
        for (int dx : new int[]{-1, 0}) for (int dz : new int[]{-1, 0}) for (int dy : new int[]{-1, 0}) {
            var ref = Blocks.sectionRef(world, x + dx, y + dy, z + dz);
            store.getComponent(ref, ChunkSection.getComponentType()).resetActiveTimer();
            if (store.getComponent(ref, sleeping) != null) store.tryRemoveComponent(ref, sleeping);
        }
    }

    /** Reproduce the saw's omitted buried corner and carry a turned birch bough
     * through successive paid strokes. The third rig has a veto on the fruit itself. */
    private void powered(Runnable finish) {
        beam();
        var oak = plant(x, "Trees/Oak/Stage_3/Oak_Stage3_001.prefab.json");
        var birch = plant(x + 14, "Trees/Birch/Stage_1/Birch_Stage1_002.prefab.json");
        test.place(x, y, z - 2, "Kinetic_Creative_Motor", Direction.SOUTH);
        test.place(x, y, z - 1, "Kinetic_Mechanical_Saw", Direction.SOUTH);
        test.place(x + 14, y, z - 1, FieldMachines.CUTTER, Direction.UP);

        int trunk = x - 12;
        String bush = "*Plant_Crop_Berry_Winter_Block_State_Definitions_StageFinal";
        test.place(trunk, y - 1, z, "Soil_Dirt", Direction.UP);
        for (int i = 0; i < 3; i++) test.place(trunk, y + i, z, "Wood_Crystal_Trunk", Direction.UP);
        test.place(trunk, y + 3, z, "Plant_Leaves_Crystal", Direction.UP);
        test.place(trunk + 1, y + 1, z, "Wood_Crystal_Trunk", Direction.UP);
        test.place(trunk + 1, y + 2, z, bush, Direction.UP);
        test.place(trunk, y, z - 1, FieldMachines.CUTTER, Direction.UP);
        boolean[] vetoed = {false};
        var guard = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.BREAK
                    && c.x() == trunk + 1 && c.y() == y + 2 && c.z() == z) {
                vetoed[0] = true;
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(10, () -> {
            wake();
            var plan = TreeFelling.plan(world, BlockPos.pack(x, y, z));
            test.expect(oak.size() == 22 && oak.stream().allMatch(p -> Arrays.stream(plan).anyMatch(q -> q == p)),
                "mounted saw reaches every exposed oak trunk, including the isolated buried corner");
            test.expect(KineticSource.set(world, x, y, z - 2, 256), "power the saw at 256 RPM");
            var crystal = FieldMachines.at(world, trunk, y, z - 1);
            if (!test.expect(crystal != null && FieldMachines.at(world, x + 14, y, z - 1) != null,
                    "both mounted cutters are ticking")) {
                guard.close();
                finish.run();
                return;
            }
            crystal.setEnergy(1000);
            test.later(2 * world.getTps(), () -> {
                guard.close();
                test.expect(vetoed[0] && crystal.getAmount() == 1000 && crystal.output().isEmpty()
                        && Blocks.type(world, trunk + 1, y + 2, z).getId().equals(bush)
                        && TreeSurvey.trunk(Blocks.type(world, trunk + 1, y + 1, z).getId()),
                    "a denied winter bush holds the cut with no drops, timber loss or charge");
            });
            pump(oak, birch, 15 * world.getTps(), finish);
        });
    }

    /** One leaf on a beam must not turn a player's construction into a tree. */
    private void beam() {
        int a = x + 22;
        var turn = Arrays.stream(RotationTuple.VALUES).filter(r -> Blocks.rotate(r, 0, 1, 0).y == 0)
            .findFirst().orElseThrow();
        test.place(a, y - 1, z, "Soil_Dirt", Direction.UP);
        for (int dy = 0; dy <= 2; dy++) test.place(a, y + dy, z, "Wood_Oak_Trunk", Direction.UP);
        Blocks.place(world, a + 1, y + 2, z, "Wood_Oak_Trunk", turn);
        test.place(a + 1, y + 3, z, "Plant_Leaves_Oak", Direction.UP);
        var tool = EquipmentTests.item(Equipment.FORESTRY, Equipment.FORESTRY.capacity());
        var group = EquipmentWork.preview(world, Equipment.toggle(tool), new Vector3i(a, y, z));
        var single = EquipmentWork.preview(world, tool, new Vector3i(a + 1, y + 2, z));
        test.expect(Blocks.rotate(Blocks.rotation(world, a + 1, y + 2, z), 0, 1, 0).y == 0
                && group.blocks() == 0 && group.cost() == 0 && single.blocks() == 1,
            "a sideways beam with one leaf needs a deliberate single cut");
    }

    private Set<Long> plant(int center, String name) {
        var logs = new HashSet<Long>();
        var prefab = PrefabStore.get().getAssetPrefab(name);
        for (int i = -5; i <= 5; i++) for (int j = -5; j <= 5; j++) {
            test.place(center + i, y - 1, z + j, "Soil_Dirt", Direction.UP);
        }
        prefab.forEachBlock((dx, dy, dz, cell) -> {
            var type = BlockType.getAssetMap().getAsset(cell.blockId());
            if (type == null || type == BlockType.EMPTY) return;
            int a = center + dx - prefab.getAnchorX(), b = y + dy - prefab.getAnchorY(), c = z + dz - prefab.getAnchorZ();
            if (b >= y && TreeSurvey.trunk(type.getId())) logs.add(BlockPos.pack(a, b, c));
            Blocks.place(world, a, b, c, type.getId(), RotationTuple.VALUES[cell.rotation()]);
        });
        return logs;
    }

    private boolean gone(long p) {
        return Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)) == BlockType.EMPTY;
    }

    private void pump(Set<Long> oak, Set<Long> birch, int remaining, Runnable finish) {
        wake();
        var head = FieldMachines.at(world, x + 14, y, z - 1);
        var crystal = FieldMachines.at(world, x - 12, y, z - 1);
        if (remaining > 0) {
            head.insert(4000, false);
            head.output().clear();
            test.later(5, () -> pump(oak, birch, remaining - 5, finish));
            return;
        }
        test.expect(oak.stream().allMatch(this::gone) && TreeSurvey.trunk(Blocks.type(world, x, y - 1, z).getId()),
            "running saw leaves the buried root and removes the 22 exposed oak logs");
        test.expect(birch.size() == 10 && birch.stream().allMatch(this::gone)
                && TreeSurvey.trunk(Blocks.type(world, x + 14, y - 1, z).getId()),
            "several cutter strokes finish the installed birch with a turned log");
        test.expect(crystal.getAmount() == 580 && !crystal.output().isEmpty()
                && gone(BlockPos.pack(x - 11, y + 2, z)) && gone(BlockPos.pack(x - 11, y + 1, z)),
            "four logs, one leaf and an authorized winter bush cost 420 E, left " + crystal.getAmount());
        finish.run();
    }

    private BlockSection section(int a, int b, int c) {
        if (Math.floorDiv(a, 32) < -1 || a >= 32 || c < -32 || c >= 32 || b < -32 || b >= 128) {
            throw new IllegalArgumentException("tree outside the trial pad at " + a + "," + b + "," + c);
        }
        return sections[(Math.floorDiv(b, 32) + 1) * 4 + (a >= 0 ? 1 : 0) + (c >= 0 ? 2 : 0)];
    }

    private void set(long pos, int id) {
        set(pos, id, 0);
    }

    private void set(long pos, int id, int rotation) {
        int a = BlockPos.x(pos), b = BlockPos.y(pos), c = BlockPos.z(pos);
        section(a - x, b - y, c - z).set(a, b, c, id, rotation, 0);
    }

    private void inspect(String name) {
        var prefab = PrefabStore.get().getAssetPrefab(name);
        var blocks = new LinkedHashMap<Long, Integer>();
        var rotations = new LinkedHashMap<Long, Integer>();
        prefab.forEachBlock((dx, dy, dz, cell) -> {
            var type = BlockType.getAssetMap().getAsset(cell.blockId());
            if (type != null && type != BlockType.EMPTY) {
                long p = BlockPos.pack(x + dx - prefab.getAnchorX(), y + dy - prefab.getAnchorY(), z + dz - prefab.getAnchorZ());
                blocks.put(p, cell.blockId());
                rotations.put(p, cell.rotation());
            }
        });
        boolean leaves = false;
        var wood = new HashSet<Long>();
        long stem = 0;
        int best = Integer.MAX_VALUE;
        for (var entry : blocks.entrySet()) {
            var id = BlockType.getAssetMap().getAsset(entry.getValue()).getId();
            if (id.startsWith("Plant_Leaves_")) leaves = true;
            if (!TreeSurvey.trunk(id)) continue;
            long p = entry.getKey();
            wood.add(p);
            int dx = BlockPos.x(p) - x, dz = BlockPos.z(p) - z;
            int distance = Math.abs(BlockPos.y(p) - y) * 10_000 + dx * dx + dz * dz;
            if (distance < best) {
                stem = p;
                best = distance;
            }
        }
        if (!leaves || wood.isEmpty()) return;
        total++;
        boolean sapling = saplings.contains(name);
        if (sapling) grown++;
        int height = BlockPos.y(stem);
        wood.removeIf(p -> BlockPos.y(p) < height);
        var floor = new HashSet<Long>();
        for (long pos : blocks.keySet()) {
            long below = BlockPos.pack(BlockPos.x(pos), height - 1, BlockPos.z(pos));
            if (!blocks.containsKey(below) && floor.add(below)) set(below, dirt);
        }
        blocks.forEach((p, id) -> set(p, id, rotations.get(p)));
        var survey = TreeSurvey.scan(stem, stem, pos -> {
            var block = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (block == null) return null;
            return block == BlockType.EMPTY ? "" : block.getId();
        });
        if (test.expect(survey != null && !survey.foliage().isEmpty() && new HashSet<>(survey.wood()).containsAll(wood),
            "cutter and handheld include all " + wood.size() + " exposed trunks of " + name)) cutters++;
        var tool = EquipmentTests.item(Equipment.FORESTRY, Equipment.FORESTRY.capacity());
        var target = new Vector3i(BlockPos.x(stem), height, BlockPos.z(stem));
        var single = EquipmentWork.preview(world, tool, target);
        var group = EquipmentWork.preview(world, Equipment.toggle(tool), target);
        if (test.expect(survey != null && single.blocks() == 1 && group.blocks() >= survey.wood().size()
                && group.cost() == single.cost() + 5L * (survey.wood().size() - 1)
                && group.cost() <= Equipment.FORESTRY.capacity(), "forestry tool estimates " + group.blocks()
                + " blocks at " + group.cost() + " E on " + name)) tools++;
        long[] plan = TreeFelling.plan(world, stem);
        var cells = new HashSet<Long>();
        Arrays.stream(plan).forEach(cells::add);
        largest = Math.max(largest, plan.length);
        if (test.expect(plan.length > 1 && plan.length <= KineticSettings.current().treeLimit() && plan[plan.length - 1] == stem
                && plan.length == cells.size() && cells.containsAll(wood) && blocks.keySet().containsAll(cells),
                "saw includes " + wood.stream().filter(cells::contains).count() + "/" + wood.size()
                    + " exposed trunks of " + name + " in " + plan.length + " blocks")) {
            saws++;
            if (sapling) sawnSaplings++;
        }
        for (long p : blocks.keySet()) set(p, empty);
        for (long p : floor) set(p, empty);
    }
}
