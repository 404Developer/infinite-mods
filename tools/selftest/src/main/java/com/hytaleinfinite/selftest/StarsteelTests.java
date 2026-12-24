package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import org.joml.Vector3i;

/** Direct harvesting and interruption on the same server eye ray as the powered tools. */
record StarsteelTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                      short slot, Vector3i face) {
    private static final String WOOD = "Wood_Hardwood_Planks", CHEST = "Furniture_Crude_Chest_Small";
    private static final String BENCH = "Bench_WorkBench", ROCK = "Rock_Stone";

    private void put(int dx, int dy, String id) { test.place(face.x + dx, face.y + dy, face.z, id, Direction.UP); }
    private BlockType block(int dy) { return Blocks.type(world, face.x, face.y + dy, face.z); }
    private void hold(ItemStack item) { bar.getInventory().setItemStackForSlot(slot, item, false); }
    private boolean strike() { return FieldTools.activate(world, player.ref(), InteractionType.Primary); }

    void run(Runnable done) {
        var axe = new ItemStack(FieldTools.AXE);
        var area = new ItemStack(FieldTools.PICK);
        var pick = area.withMetadata("CircuitryArea", Codec.BOOLEAN, false);
        int delay = world.getTps() / 2 + 3;
        for (int i = -1; i <= 1; i++) put(i, -1, ROCK);
        put(0, 0, WOOD);
        test.later(delay, () -> {
            hold(axe);
            test.expect(strike() && block(0) == BlockType.EMPTY, "the Starsteel Axe cuts a placed board without a tree");
            if (block(0) != BlockType.EMPTY) put(0, 0, "air");
            put(0, 0, CHEST);
        });
        test.later(delay * 2, () -> {
            var chest = BlockEntities.get(ItemContainerBlock.getComponentType(), world, face.x, face.y, face.z).getItemContainer();
            var coin = new ItemStack("Ingredient_Bar_Iron");
            chest.setItemStackForSlot((short) 0, coin);
            test.expect(!strike() && CHEST.equals(block(0).getId()) && coin.equals(chest.getItemStack((short) 0)),
                "the axe cannot bypass a chest's contents");
            chest.removeItemStackFromSlot((short) 0);
        });
        test.later(delay * 3, () -> {
            try (var veto = BreakGuard.protect(world, face)) {
                test.expect(!strike() && veto.denied() == 1 && CHEST.equals(block(0).getId()),
                    "the axe consults native protections on empty storage");
            }
        });
        test.later(delay * 4, () -> {
            test.expect(strike() && block(0) == BlockType.EMPTY, "a direct axe hit can recover an empty wooden chest");
            if (block(0) != BlockType.EMPTY) put(0, 0, "air");
            put(0, 0, BENCH);
        });
        test.later(delay * 5, () -> {
            hold(area);
            test.expect(!strike() && BENCH.equals(block(0).getId()), "an area pick cannot collect a fixture");
        });
        test.later(delay * 6, () -> {
            hold(pick);
            test.expect(strike() && block(0) == BlockType.EMPTY, "a direct specimen strike can recover an idle bench");
            if (block(0) != BlockType.EMPTY) put(0, 0, "air");
            put(0, 0, ROCK);
        });
        test.later(delay * 7, () -> {
            try (var watch = BreakGuard.observe(world, face, () -> hold(axe))) {
                test.expect(!strike() && player.ref().getUuid().equals(watch.actor()) && ROCK.equals(block(0).getId()),
                    "a changed tool during the specimen callback leaves the original block intact");
            }
            if (block(0) == BlockType.EMPTY) put(0, 0, ROCK);
            put(0, 1, ROCK);
        });
        test.later(delay * 8, () -> {
            hold(area);
            try (var watch = BreakGuard.observe(world, face, () -> hold(axe))) {
                strike();
                test.expect(player.ref().getUuid().equals(watch.actor()) && ROCK.equals(block(1).getId()),
                    "an interrupted area cut cannot mine neighbors with a tool that left the hand");
            }
            if (block(0) != BlockType.EMPTY) put(0, 0, "air");
            if (block(1) != BlockType.EMPTY) put(0, 1, "air");
            for (int i = -1; i <= 1; i++) put(i, -1, "air");
        });
        test.later(delay * 9, () -> new StarsteelSwingTests(test, world, player, bar, slot, face).run(done));
    }
}
