package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.HarvestLoot;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import org.joml.Vector3d;

/** Feed actual Dig output back into powered Placer heads. Never destroy settings or duplicate the input. */
record FieldRecoveryTests(SelfTest test, World world, int x, int y, int z) {
    void schedule(int start, int rate) {
        var names = List.of(FluidProcessors.CHILLER, FluidProcessors.REFINERY, FluidProcessors.TAINTED);
        for (int i = 0; i < names.size(); i++) sharedPipes(start, rate, 5 + 10 * i, names.get(i));
        for (int i = 0; i < ConstructionCatalogueTests.MOSS.size(); i++) {
            repeatPickup(start, rate, 5 * (i + 1), ConstructionCatalogueTests.MOSS.get(i));
        }
        test.step(start, this::returns);
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private void rig(int dx, int dz) {
        test.step(3, () -> {
            put(dx, 5, dz + 1, "Soil_Dirt");
            put(dx, 6, dz, FieldMachines.PLACER);
            put(dx, 9, dz, FieldMachines.BREAKER);
        });
        test.step(11, () -> {
            put(dx - 1, 9, dz, "Circuitry_Machine_Frame");
            put(dx + 1, 9, dz, "Circuitry_Machine_Frame");
            var head = FieldMachines.at(world, x + dx, y + 9, z + dz);
            if (head.crops()) head.toggleCrops();
            head.cycleMode();
            head.cycleMode();
        });
    }

    private void sharedPipes(int start, int rate, int dx, String id) {
        rig(dx, 10);
        test.step(start, () -> {
            var placer = FieldMachines.at(world, x + dx, y + 6, z + 10);
            placer.input().addItemStack(new ItemStack(id));
            placer.setEnergy(400);
        });
        test.step(start + rate, () -> {
            var placer = FieldMachines.at(world, x + dx, y + 6, z + 10);
            var unit = FluidProcessors.at(world, x + dx, y + 6, z + 11);
            if (!test.expect(unit != null && !unit.sharedPipes() && placer.getAmount() == 0 && placer.input().isEmpty(),
                    "the Placer installs a fresh machine with separate pipes " + id)) return;
            unit.togglePipes();
            var saved = FluidProcessor.CODEC.encode(unit, new ExtraInfo());
            test.expect(FluidProcessor.CODEC.decode(saved, new ExtraInfo()).sharedPipes() && unit.clone().sharedPipes(),
                "shared pipes survive save and component copy " + id);
            saved.asDocument().remove("SharedPipes");
            test.expect(!FluidProcessor.CODEC.decode(saved, new ExtraInfo()).sharedPipes(),
                "older machines retain the original separate pipe mode " + id);
            FieldMachines.at(world, x + dx, y + 9, z + 10).setEnergy(5240);
        });
        test.step(start + 5 * rate, () -> {
            var head = FieldMachines.at(world, x + dx, y + 9, z + 10);
            var unit = FluidProcessors.at(world, x + dx, y + 6, z + 11);
            test.expect(unit != null && unit.sharedPipes() && head.getAmount() == 5240 && head.output().isEmpty(),
                "Dig leaves a customized pipe setting and all power untouched " + id);
            if (unit != null && unit.sharedPipes()) unit.togglePipes();
        });
        test.step(start + 9 * rate, () -> {
            var head = FieldMachines.at(world, x + dx, y + 9, z + 10);
            test.expect(Blocks.type(world, x + dx, y + 6, z + 11) == BlockType.EMPTY
                    && head.getAmount() == 0 && Containers.stacks(head.output()).equals(List.of(new ItemStack(id)))
                    && DroppedItems.within(world, new Vector3d(x + dx - 1, y + 5, z + 10),
                        new Vector3d(x + dx + 2, y + 9, z + 13)).isEmpty(),
                "restoring separate pipes permits exactly one paid recovery " + id);
        });
    }

    /** Check all potentially placeable products from every branch, even those not observed in a random pickup. */
    private void returns() {
        var installer = FieldMachines.at(world, x + 5, y + 6, z + 15);
        var edges = new HashMap<String, List<String>>();
        var gains = new ArrayList<String>();
        for (var entry : Item.getAssetMap().getAssetMap().entrySet()) {
            var id = entry.getKey();
            var item = entry.getValue();
            if (item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())
                    || !installer.takes(new ItemStack(id))) continue;
            var type = BlockType.getAssetMap().getAsset(id);
            if (type == null || type.getBlockEntity() != null) continue;
            var loot = HarvestLoot.digging(type, 3);
            if (loot == null) continue;
            edges.put(id, loot.maximum().stream().map(ItemStack::getItemId).toList());
            if (loot.maximum().stream().map(loot::reward).mapToInt(ItemStack::getQuantity).sum() > 1) gains.add(id);
        }
        var repeats = new ArrayList<String>();
        for (var id : gains) {
            var seen = new HashSet<String>();
            var queue = new ArrayDeque<>(edges.get(id));
            while (!queue.isEmpty()) {
                var next = queue.removeFirst();
                if (next.equals(id)) {
                    repeats.add(id);
                    break;
                }
                if (seen.add(next)) queue.addAll(edges.getOrDefault(next, List.of()));
            }
        }
        test.expect(edges.size() > 2500 && !gains.isEmpty() && repeats.isEmpty(),
            "no repeatable Yield cycle in " + edges.size() + " ordinary drop tables including " + gains.size()
                + " potential multiple outputs, offenders " + repeats);
    }

    /** Feed the first tray back to the Placer. Even with Yield this must stay a single piece. */
    private void repeatPickup(int start, int rate, int dx, String id) {
        rig(dx, 15);
        test.step(start - 10, () -> {
            test.expect(Blocks.place(world, x + dx, y + 9, z + 14, "Circuitry_Yield_Module",
                ModulePlacement.rotation(Direction.SOUTH)), "mount a Yield module for " + id);
            var loose = HarvestLoot.digging(BlockType.getAssetMap().getAsset(id), 3);
            test.expect(loose != null && loose.recoverIntact() && loose.roll().equals(List.of(new ItemStack(id))),
                "the loose item never rolls a full moss block table for " + id);
            for (var name : List.of("Block", "Cave")) {
                var full = id.replace("Moss_", "Moss_" + name + "_");
                var table = HarvestLoot.digging(BlockType.getAssetMap().getAsset(full), 0);
                test.expect(table != null && !table.recoverIntact() && table.table() != null
                        && table.maximum().stream().anyMatch(stack -> id.equals(stack.getItemId()) && stack.getQuantity() > 1),
                    "full material retains its native multiple-piece table " + full);
            }
        });
        for (int pass : List.of(1, 2)) {
            int tick = start + (pass - 1) * 4 * rate;
            test.step(tick, () -> {
                var placer = FieldMachines.at(world, x + dx, y + 6, z + 15);
                var tray = FieldMachines.at(world, x + dx, y + 9, z + 15).output();
                var offer = pass == 1 ? new ItemStack(id) : tray.getItemStack((short) 0);
                if (pass == 2) tray.removeItemStackFromSlot((short) 0);
                if (ItemStack.isEmpty(offer)) return;
                placer.input().addItemStack(offer);
                placer.setEnergy(400);
            });
            test.step(tick + rate, () -> {
                var placer = FieldMachines.at(world, x + dx, y + 6, z + 15);
                test.expect(id.equals(Blocks.type(world, x + dx, y + 6, z + 16).getId())
                        && placer.input().isEmpty() && placer.getAmount() == 0,
                    "place one piece for pickup " + pass + " of " + id);
                FieldMachines.at(world, x + dx, y + 9, z + 15).setEnergy(5240);
            });
            test.step(tick + 4 * rate - 1, () -> {
                var head = FieldMachines.at(world, x + dx, y + 9, z + 15);
                test.expect(Blocks.type(world, x + dx, y + 6, z + 16) == BlockType.EMPTY
                        && head.getAmount() == 0 && Containers.stacks(head.output()).equals(List.of(new ItemStack(id)))
                        && DroppedItems.within(world, new Vector3d(x + dx - 1, y + 5, z + 15),
                            new Vector3d(x + dx + 2, y + 9, z + 18)).isEmpty(),
                    "one Yield pickup returns one loose piece and no extras on pass " + pass + " of " + id);
            });
        }
    }
}
