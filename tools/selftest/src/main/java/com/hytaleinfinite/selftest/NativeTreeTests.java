package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.TreeSurvey;
import org.joml.Vector3i;

/** Exercise the installed tree's real branch rotations, drops, support and trunk below the cut. */
final class NativeTreeTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z, stage, variant;
    private int logs;
    private int expected;
    private int branches;

    NativeTreeTests(SelfTest test, World world, int x, int y, int z, int stage) {
        this(test, world, x, y, z, stage, 1);
    }

    NativeTreeTests(SelfTest test, World world, int x, int y, int z, int stage, int variant) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.stage = stage;
        this.variant = variant;
    }

    int schedule() {
        test.step(10, this::plant);
        test.step(40, this::inspect);
        int end = 40 + 12 * world.getTps();
        for (int tick = 41; tick < end; tick += 10) test.step(tick, this::unload);
        test.step(end, this::finish);
        return end + 1;
    }

    private void plant() {
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int dy = 16; dy >= -4; dy--) {
                    Blocks.place(world, x + dx, y + dy, z + dz, dy < 0 ? "Soil_Dirt" : "air", Direction.UP);
                }
            }
        }
        var name = "Trees/Oak/Stage_" + stage + "/Oak_Stage" + stage + "_00" + variant + ".prefab.json";
        var tree = PrefabStore.get().getAssetPrefab(name);
        if (!test.expect(tree != null, "read the installed oak at stage " + stage + " variant " + variant)) return;
        tree.forEachBlock((dx, dy, dz, cell) -> {
            var type = BlockType.getAssetMap().getAsset(cell.blockId());
            if (type == null || type == BlockType.EMPTY) return;
            int height = dy - tree.getAnchorY();
            if (height >= 0 && TreeSurvey.trunk(type.getId())) expected++;
            if (height >= 0 && type.getId().startsWith("Wood_Oak_Branch_") && !type.getId().endsWith("_Deco")) branches++;
            Blocks.place(world, x + dx - tree.getAnchorX(), y + height, z + dz - tree.getAnchorZ(),
                type.getId(), RotationTuple.VALUES[cell.rotation()]);
        });
    }

    private void inspect() {
        var tool = EquipmentTests.item(Equipment.FORESTRY, 10_000);
        var target = new Vector3i(x, y, z);
        var single = EquipmentWork.preview(world, tool, target);
        var plan = EquipmentWork.preview(world, Equipment.toggle(tool), target);
        test.expect(expected > 2 && plan.blocks() > expected + branches,
            "the Forestry Tool recognizes the installed stage " + stage + " oak variant " + variant + " with " + expected
                + " trunk blocks, " + branches + " branches and " + plan.blocks() + " planned cuts");
        test.expect(single.blocks() == 1 && plan.cost() == single.cost() + 5L * (expected + branches - 1),
            "the Forestry Tool charges only the root and extra timber on oak " + stage + "/" + variant);
        // Survey with the hand tool before mounting the machine against the trunk.
        test.place(x, y, z - 1, FieldMachines.CUTTER, Direction.UP);
    }

    private void unload() {
        var cutter = FieldMachines.at(world, x, y, z - 1);
        cutter.insert(4000, false);
        logs += Containers.stacks(cutter.output()).stream().filter(s -> TreeSurvey.trunk(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
        cutter.output().clear();
    }

    private void finish() {
        unload();
        test.expect(logs == expected && expected > 2 && Blocks.type(world, x, y, z) == BlockType.EMPTY
            && TreeSurvey.trunk(Blocks.type(world, x, y - 1, z).getId()),
            "the cutter keeps the buried root and collects " + logs + " of " + expected
                + " trunk blocks from the installed stage " + stage + " oak variant " + variant);
    }
}
