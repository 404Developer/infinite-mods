package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.TreeSurvey;
import java.util.ArrayList;
import org.joml.Vector3i;

/** Test the red-clay crown and the suspended ash fork with native rotations and physics. */
final class AzureTreeTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final boolean fork;
    private final ArrayList<Vector3i> clay = new ArrayList<>();
    private final ArrayList<Vector3i> trunks = new ArrayList<>();
    private final ArrayList<Integer> batches = new ArrayList<>();
    private int logs, target;
    private int lost;

    AzureTreeTests(SelfTest test, World world, int x, int y, int z, boolean fork) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.fork = fork;
    }

    int schedule() {
        test.step(20, this::plant);
        test.step(55, this::inspect);
        int end = 55 + 30 * world.getTps();
        for (int t = 56; t < end; t += 8) test.step(t, this::collect);
        test.step(end, () -> {
            collect();
            long left = trunks.stream().filter(p -> TreeSurvey.trunk(Blocks.type(world, p.x, p.y, p.z).getId())).count();
            var cutter = FieldMachines.at(world, x, y, z + (fork ? -1 : 1));
            test.expect(target == (fork ? 1 : 126) && target == logs && left == 0 && lost == 0,
                "Azure " + name() + " saw collected " + logs + " of " + target + " trunks, " + left + " left, "
                    + (cutter == null ? "missing cutter" : cutter.status()) + ", missing mid-cut " + lost + ", batches " + batches);
            test.expect(!clay.isEmpty() && clay.stream().allMatch(p -> "Soil_Clay_Red".equals(Blocks.type(world, p.x, p.y, p.z).getId())),
                "Azure " + name() + " all " + clay.size() + " red clay blocks stayed in place");
        });
        return end + 1;
    }

    private String name() { return fork ? "Large" : "Small"; }

    private void plant() {
        var tree = PrefabStore.get().getAssetPrefab("Trees/Zone5/Aqua/" + name() + "/Zone5Tree_Aqua_" + name() + "_001.prefab.json");
        if (!test.expect(tree != null, "read the installed Azure " + name())) return;
        tree.forEachBlock((a, b, c, cell) -> {
            var type = BlockType.getAssetMap().getAsset(cell.blockId());
            if (type == null || type == BlockType.EMPTY) return;
            int dx = a - tree.getAnchorX() - (fork ? -14 : 1);
            int dy = b - tree.getAnchorY() - (fork ? 20 : 6);
            int dz = c - tree.getAnchorZ() - (fork ? -7 : 1);
            // The remote limbs of the giant are on separate clay branches outside this chunk.
            if (Math.abs(dx) > 13 || Math.abs(dz) > 13 || dy < -8 || dy > 18) return;
            if (TreeSurvey.trunk(type.getId()) && dy >= 0) {
                target++;
                trunks.add(new Vector3i(x + dx, y + dy, z + dz));
            }
            if ("Soil_Clay_Red".equals(type.getId())) clay.add(new Vector3i(x + dx, y + dy, z + dz));
            Blocks.place(world, x + dx, y + dy, z + dz, type.getId(), RotationTuple.get(cell.rotation()));
        });
    }

    private void inspect() {
        var tool = Equipment.toggle(EquipmentTests.item(Equipment.FORESTRY, 10_000));
        var plan = EquipmentWork.preview(world, tool, new Vector3i(x, y, z));
        test.expect(plan.blocks() > target && plan.cost() > 0 && plan.cost() <= 10_000,
            "Forestry Tool reads Azure " + name() + " with " + plan.blocks() + " cuts for " + plan.cost() + " E");
        int offset = fork ? -1 : 1;
        for (var r : RotationTuple.VALUES) {
            if (Direction.UP.toWorld(r) == Direction.UP && Direction.SOUTH.toWorld(r).dz == -offset) {
                test.expect(Blocks.place(world, x, y, z + offset, FieldMachines.CUTTER, r), "face the Azure " + name() + " joint");
                break;
            }
        }
    }

    private void collect() {
        var cutter = FieldMachines.at(world, x, y, z + (fork ? -1 : 1));
        if (cutter == null) return;
        cutter.insert(4000, false);
        int before = logs;
        for (var item : Containers.stacks(cutter.output())) if (TreeSurvey.trunk(item.getItemId())) logs += item.getQuantity();
        if (logs > before) batches.add(logs - before);
        // Count both stores throughout the cut. A physics drop on the ground is not a paid delivery.
        int standing = 0;
        for (var p : trunks) if (TreeSurvey.trunk(Blocks.type(world, p.x, p.y, p.z).getId())) standing++;
        lost = Math.max(lost, target - standing - logs);
        cutter.output().clear();
    }
}
