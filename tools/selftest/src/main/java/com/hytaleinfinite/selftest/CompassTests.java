package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import com.hytaleinfinite.kinetic.blueprint.SymmetryCompass;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3d;
import org.joml.Vector3i;

record CompassTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final RotationTuple TURN = RotationTuple.NONE;

    private static ItemStack reload(ItemStack item) {
        return ItemStack.CODEC.decode(ItemStack.CODEC.encode(item, new ExtraInfo()), new ExtraInfo());
    }

    private boolean rock(int dx, int dy, int dz) {
        return STONE.equals(Blocks.type(world, x + dx, y + dy, z + dz).getId());
    }

    private int corners() {
        int count = 0;
        for (int i : new int[]{-1, 1}) for (int j : new int[]{-1, 1}) for (int k : new int[]{-1, 1}) {
            if (rock(i, j, k)) count++;
        }
        return count;
    }

    void run(PretendPlayer visitor, ItemContainer all, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        var bag = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        byte active = hotbar.getActiveSlot();
        short other = (short) (bar.getCapacity() - 1);
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var old = new Rotation3f(head.getRotation());
        all.clear();
        visitor.stand(x + .5, y - 1, z + 3.5);
        Blocks.place(world, x, y, z, STONE, TURN);
        var pivot = new Vector3i(x, y, z);
        head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(x + .5, y + .5, z + .5)));
        var blank = new ItemStack(SymmetryCompass.ID);
        bar.setItemStackForSlot((short) 0, blank);
        if (active != 0) hotbar.setActiveSlot((byte) 0, ref, store);
        test.later(20, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && !blank.equals(bar.getItemStack((short) 0)),
                "point the compass at a block to anchor an independent reflection");
        });
        test.later(35, () -> {
            var anchored = bar.getItemStack((short) 0);
            test.expect(WorkshopUse.primary(world, visitor.ref()) && !anchored.equals(bar.getItemStack((short) 0)),
                "primary cycles a handheld mirror without hitting the block");
            var tool = bar.getItemStack((short) 0);
            for (int i = 0; i < 3; i++) tool = SymmetryCompass.adjust(world, tool, null, true, false).item();
            var restored = reload(tool);
            test.expect(restored.equals(tool) && SymmetryCompass.adjust(world, restored, pivot, false, false).message()
                .startsWith("X + Y + Z"), "the eight-way setting survives an item save");
            bar.clear();
            bar.setItemStackForSlot(other, restored);
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 8));
            test.expect(BuilderEdits.place(world, visitor.ref(), new Vector3i(x + 1, y + 1, z + 1), TURN, bag,
                (short) 0, true, () -> true), "place into a cube with the compass in another slot");
        });
        test.later(41, () -> {
            test.expect(corners() == 8 && bag.isEmpty(), "three planes buy exactly seven extra blocks");
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 9));
            test.expect(BuilderEdits.place(world, visitor.ref(), new Vector3i(x + 2, y, z), TURN, bag,
                (short) 0, true, () -> true), "place directly on two planes");
        });
        test.later(47, () -> {
            test.expect(rock(-2, 0, 0) && new ItemStack(STONE, 7).equals(bag.getItemStack((short) 0)),
                "overlapping copies cost just one spare");
            bag.setItemStackForSlot((short) 1, bar.getItemStack(other));
            bar.clear();
            test.expect(BuilderEdits.place(world, visitor.ref(), new Vector3i(x, y + 2, z), TURN, bag,
                (short) 0, true, () -> true), "stow the compass and place a final source");
        });
        test.later(54, () -> {
            test.expect(!rock(0, -2, 0) && new ItemStack(STONE, 6).equals(bag.getItemStack((short) 0)),
                "a compass outside the hotbar does no work");
            for (int i : new int[]{-1, 1}) for (int j : new int[]{-1, 1}) for (int k : new int[]{-1, 1}) {
                Blocks.place(world, x + i, y + j, z + k, "air", TURN);
            }
            for (int d : new int[]{-2, 0, 2}) {
                Blocks.place(world, x + d, y, z, "air", TURN);
                Blocks.place(world, x, y + d, z, "air", TURN);
            }
            head.setRotation(old);
            all.clear();
            if (active != 0) hotbar.setActiveSlot(active, ref, store);
            then.run();
        });
    }
}
