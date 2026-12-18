package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.farm.FarmUse;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A dedicated grove keeps the mature canopies clear of the other test floors. */
record TreeDressingTests(SelfTest test, World world, int x, int y, int z) {
    private void ground(int px, String species) {
        for (int i = -5; i <= 5; i++) for (int k = -5; k <= 5; k++) test.place(px + i, y - 1, z + k, "Soil_Dirt", Direction.UP);
        test.place(px, y, z, "Plant_Sapling_" + species, Direction.UP);
    }

    private boolean grown(int px, String species) {
        String trunk = "Wood_" + species + "_Trunk";
        for (int h = 0; h < 3; h++) {
            var block = Blocks.type(world, px, y + h, z);
            if (block == null || !trunk.equals(block.getId())) return false;
        }
        return true;
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var position = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var items = bar.getInventory();
        byte active = bar.getActiveSlot();
        short slot = 0;
        var before = items.getItemStack(slot);
        var oak = new Vector3i(x - 7, y, z);
        var birch = new Vector3i(x + 7, y, z);
        var hand = new ItemStack(FarmSupplies.TREE, 2);
        ground(oak.x, "Oak");
        ground(birch.x, "Birch");
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        bar.setActiveSlot((byte) slot, ref, store);
        visitor.stand(oak.x + .5, y, z + 4.5);
        items.setItemStackForSlot(slot, hand, false);
        test.place(oak.x, y + 2, z, "Rock_Stone", Direction.UP);
        test.later(5, () -> {
            test.expect(hand.isValid() && !FarmSupplies.canFertilize(world, birch.x, y, z)
                && FarmSupplies.canFeed(world, birch.x, y, z, FarmSupplies.TREE),
                "saplings accept Tree Dressing separately from crop feed");
            test.expect(!FarmUse.use(world, visitor.ref(), oak) && hand.equals(items.getItemStack(slot))
                && "Rock_Stone".equals(Blocks.type(world, oak.x, y + 2, z).getId()),
                "a blocked trunk keeps the obstruction and costs no dressing");
            test.place(oak.x, y + 2, z, "air", Direction.UP);
            test.expect(!FarmSupplies.canFeed(world, oak.x, y - 1, z, FarmSupplies.TREE)
                && FarmUse.use(world, visitor.ref(), oak) && hand.withQuantity(1).equals(items.getItemStack(slot)),
                "right-clicking the visible sapling spends one dose");
            test.expect(!FarmSupplies.feed(world, oak.x, y, z, hand, false) && !FarmUse.use(world, visitor.ref(), oak)
                && hand.withQuantity(1).equals(items.getItemStack(slot)), "concurrent feeding cannot consume a second dose");
            visitor.stand(birch.x + .5, y, z + 4.5);
            Player.setGameMode(ref, GameMode.Creative, store);
            test.later(4, () -> {
                test.expect(FarmUse.use(world, visitor.ref(), birch) && hand.withQuantity(1).equals(items.getItemStack(slot)),
                    "a Creative gardener can grow birch without spending the last dose");
                test.when(() -> grown(oak.x, "Oak") && grown(birch.x, "Birch"), 90, () -> {
                    test.expect(grown(oak.x, "Oak") && grown(birch.x, "Birch"),
                        "native growth turns both saplings into their own mature trees · "
                            + Blocks.type(world, oak.x, y, z).getId() + " and " + Blocks.type(world, birch.x, y, z).getId());
                    test.expect(!FarmSupplies.canFeed(world, oak.x, y, z, FarmSupplies.TREE)
                        && Blocks.type(world, oak.x, y + 1, z) != BlockType.EMPTY, "tree dressing cannot regrow a trunk");
                    items.setItemStackForSlot(slot, before, false);
                    bar.setActiveSlot(active, ref, store);
                    if (mode != GameMode.Creative) Player.setGameMode(ref, mode, store);
                    visitor.stand(position.x, position.y, position.z);
                    then.run();
                });
            });
        });
    }
}
