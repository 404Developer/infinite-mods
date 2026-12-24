package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.machine.TreeSurvey;
import java.util.HashMap;
import java.util.HashSet;
import java.util.function.LongFunction;

/** Additional tree shapes from the installed game. These surveys never change the world. */
record TreeSurveyTests(SelfTest test) {
    private static final String OAK = "Wood_Oak_Trunk";
    private static final String CHEST = "Furniture_Crude_Chest_Small";

    void run() {
        installed("Amber/Stage_1/Amber_Stage1_001", 0, 0);
        installed("Wisteria/Stage_1/Wisteria_Stage1_006", 0, 0);
        installed("Crystal/Stage_3/Crystal_Stage3_008", -3, 0);
        installed("Jungle2/Boulder/Jungle2_Boulder_Stage0_001", 3, -3);
        installed("Burnt_Roots/Spider/Mushroom/Burnt_Roots_Spider_002", 1, -2);
        installed("Oak/Stage_7/Oak_Stage_7_001", -3, 5);
        installed("Zone5/Aqua/Small/Zone5Tree_Aqua_Small_001", 1, 6, 1);
        installed("Zone5/Aqua/Large/Zone5Tree_Aqua_Large_001", -14, 20, -7);
        sideRoots();
        looseTips();
        bridge();
    }

    private void installed(String name, int rootX, int rootZ) {
        installed(name, rootX, 0, rootZ);
    }

    private void installed(String name, int rootX, int rootY, int rootZ) {
        var prefab = PrefabStore.get().getAssetPrefab("Trees/" + name + ".prefab.json");
        if (!test.expect(prefab != null, "read the installed tree " + name)) return;
        var cells = new HashMap<Long, String>();
        prefab.forEachBlock((dx, dy, dz, cell) -> {
            var type = BlockType.getAssetMap().getAsset(cell.blockId());
            if (type != null && type != BlockType.EMPTY) {
                cells.put(BlockPos.pack(dx - prefab.getAnchorX(), dy - prefab.getAnchorY(), dz - prefab.getAnchorZ()), type.getId());
            }
        });
        var expected = new HashSet<Long>();
        cells.forEach((pos, id) -> {
            if (BlockPos.y(pos) >= rootY && TreeSurvey.trunk(id)) expected.add(pos);
        });
        long root = BlockPos.pack(rootX, rootY, rootZ);
        LongFunction<String> read = p -> cells.getOrDefault(p, BlockPos.y(p) < rootY && rootY == 0 ? "Soil_Dirt" : "");
        var tree = TreeSurvey.forCutter(root, root, read, "");
        if (!test.expect(tree != null && !expected.isEmpty() && tree.wood().size() > 1 && new HashSet<>(tree.wood()).containsAll(expected)
                && tree.wood().stream().allMatch(p -> BlockPos.y(p) >= rootY && read.apply(p).startsWith("Wood_")),
                "include all " + expected.size() + " exposed trunk blocks without taking soil or buried roots on " + name)) return;

        if (name.startsWith("Zone5/Aqua/Large/")) {
            long fixture = BlockPos.pack(rootX, rootY + 1, rootZ - 1);
            test.expect(TreeSurvey.forCutter(root, root, p -> p == fixture ? CHEST : read.apply(p), "") == null,
                "a chest beside the hanging ash branch prevents cutting the Azure fork");
        } else if (name.startsWith("Zone5/Aqua/Small/")) {
            LongFunction<String> bank = p -> BlockPos.y(p) == rootY && BlockPos.x(p) < rootX
                && read.apply(p).isEmpty() ? "Soil_Clay_Red" : read.apply(p);
            var throughBank = TreeSurvey.forCutter(root, root, bank, "");
            test.expect(throughBank == null, "the Azure cutter cannot follow the clay core out into a clay bank");
        }

        // Leave the last limb partly cut with every leaf gone and exactly one output slot filled.
        String paid = tree.remaining(1, read);
        tree.foliage().forEach(cells::remove);
        cells.remove(tree.wood().getLast());
        var resumed = TreeSurvey.forCutter(root, root, read, paid);
        test.expect(resumed != null && resumed.wood().equals(tree.wood().subList(0, tree.wood().size() - 1)),
            "resume with the exact remaining wood after a single-log stroke on " + name);
    }

    private void sideRoots() {
        long root = BlockPos.pack(0, 0, 0);
        var cells = new HashMap<Long, String>();
        LongFunction<String> read = p -> cells.getOrDefault(p, BlockPos.y(p) < 0 ? "Soil_Dirt" : "");
        for (int y = -1; y < 5; y++) cells.put(BlockPos.pack(0, y, 0), OAK);
        cells.put(BlockPos.pack(0, 5, 0), "Plant_Leaves_Oak");
        for (int y = -1; y <= 1; y++) cells.put(BlockPos.pack(1, y, 0), OAK);
        long foot = BlockPos.pack(2, 0, 1);
        long separate = BlockPos.pack(3, 0, 2);
        cells.put(foot, OAK + "_Full");
        cells.put(separate, OAK + "_Full");
        var tree = TreeSurvey.scan(root, root, read);
        test.expect(tree != null && tree.wood().contains(foot) && !tree.wood().contains(separate),
            "a short side root cannot lead down a diagonal chain of timber");
        cells.put(BlockPos.pack(2, 1, 1), "Plant_Leaves_Oak");
        tree = TreeSurvey.scan(root, root, read);
        test.expect(tree != null && !tree.wood().contains(foot), "a rooted neighbour with its own crown stays intact");
        cells.put(BlockPos.pack(2, -1, 1), OAK + "_Full");
        cells.put(BlockPos.pack(2, 1, 1), OAK + "_Full");
        tree = TreeSurvey.scan(root, root, read);
        test.expect(tree != null && !tree.wood().contains(foot), "a separate buried post beside a wide trunk stays intact");
        cells.put(BlockPos.pack(2, 1, 1), CHEST);
        tree = TreeSurvey.scan(root, root, read);
        test.expect(tree != null && !tree.wood().contains(foot), "a chest on the side root keeps it out of the cut");
        cells.remove(BlockPos.pack(2, -1, 1));
        cells.remove(BlockPos.pack(2, 1, 1));
        tree = TreeSurvey.scan(root, root, p -> p == BlockPos.pack(2, 1, 1) ? null : read.apply(p));
        test.expect(tree != null && !tree.wood().contains(foot), "an unloaded side of a root keeps the entire root out");
        cells.put(BlockPos.pack(1, -1, 0), CHEST);
        test.expect(TreeSurvey.scan(root, root, read) == null, "a chest under the main trunk prevents the cut");
    }

    private void looseTips() {
        long root = BlockPos.pack(0, 0, 0);
        var cells = new HashMap<Long, String>();
        LongFunction<String> read = p -> cells.getOrDefault(p, "");
        for (int y = -1; y <= 3; y++) cells.put(BlockPos.pack(0, y, 0), OAK);
        cells.put(BlockPos.pack(0, 4, 0), "Plant_Leaves_Oak");
        long tip = BlockPos.pack(0, 5, 0);
        cells.put(tip, OAK + "_Full");
        cells.put(BlockPos.pack(1, 5, 0), "Plant_Leaves_Oak");
        cells.put(BlockPos.pack(-1, 5, 0), "Plant_Leaves_Oak");
        var tree = TreeSurvey.scan(root, root, read);
        test.expect(tree != null && tree.wood().contains(tip), "a small suspended tip can cross one gap inside the crown");
        cells.put(BlockPos.pack(0, 6, 0), CHEST);
        tree = TreeSurvey.scan(root, root, read);
        test.expect(tree != null && !tree.wood().contains(tip), "a suspended chest support is never a loose tip");
        cells.remove(BlockPos.pack(0, 6, 0));
        for (int y = 0; y <= 5; y++) cells.put(BlockPos.pack(1, y, 1), "Wood_Ash_Trunk");
        tree = TreeSurvey.scan(root, root, read);
        test.expect(tree != null && !tree.wood().contains(tip), "a tip touching a different tree stays with that tree");
    }

    private void bridge() {
        long root = BlockPos.pack(0, 0, 0);
        var cells = new HashMap<Long, String>();
        for (int x : new int[]{0, 4}) {
            for (int y = -1; y <= 6; y++) {
                cells.put(BlockPos.pack(x, y, 0), "Wood_Crystal_Trunk");
                cells.put(BlockPos.pack(x, y, 1), "Rock_Shale");
            }
            cells.put(BlockPos.pack(x, 7, 0), "Plant_Leaves_Crystal");
        }
        for (int x = 1; x < 4; x++) cells.put(BlockPos.pack(x, 5, 0), "Wood_Crystal_Trunk_Full");
        test.expect(TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, "")) == null,
            "a rock wall cannot make a bridge between upright crystal trunks safe");
        test.expect(TreeSurvey.scan(root, root, p -> OAK) == null, "a continuous mass of timber ends the bounded survey");
    }
}
