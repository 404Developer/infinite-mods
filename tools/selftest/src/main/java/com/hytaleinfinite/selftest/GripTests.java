package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3d;

record GripTests(SelfTest test, World world, int x, int y, int z) {
    private static final String OAK = "Wood_Hardwood_Planks";

    private static void restore(ItemContainer bag, short slot, ItemStack item) {
        if (ItemStack.isEmpty(item)) bag.removeItemStackFromSlot(slot, false);
        else bag.setItemStackForSlot(slot, item, false);
    }

    private void put(int d, String id) { Blocks.place(world, x, y, z + d, id, Direction.UP); }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var before = new Vector3d(pose.getPosition());
        var look = new Rotation3f(head.getRotation());
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        var main = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = main.getInventory();
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        byte active = main.getActiveSlot();
        short slot = (short) Math.max(0, active);
        short next = (short) ((slot + 1) % bar.getCapacity());
        if (active < 0) main.setActiveSlot((byte) slot, ref, store);
        var original = bar.getItemStack(slot);
        var following = bar.getItemStack(next);
        var chest = armor.getItemStack(Backtank.CHEST);
        var grip = new ItemStack(WorkshopKit.GRIP);
        var full = Headgear.charged(new ItemStack(Backtank.COPPER), 900);
        var spent = full;
        for (int i = 0; i < 1000; i++) spent = Backtank.spend(spent, 9);
        test.expect(spent != null && Backtank.tenths(spent) == 0 && Backtank.spend(spent, 9) == null,
            "exactly a thousand grip strokes from a standard backtank");
        double height = BlockHit.eye(store, ref).y - pose.getPosition().y;
        visitor.stand(x + .5, y + .5 - height, z + 8.5);
        head.setRotation(Rotation3f.lookAt(.001, 0, -1));
        for (int i = 1; i <= 9; i++) put(i, "air");
        put(0, "Rock_Stone");
        armor.setItemStackForSlot(Backtank.CHEST, full, false);
        bar.setItemStackForSlot(slot, grip, false);
        bar.setItemStackForSlot(next, new ItemStack(OAK, 3), false);
        int delay = world.getTps() / 2 + 4;
        test.later(delay, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && bar.getItemStack(next).getQuantity() == 2
                && grip.equals(bar.getItemStack(slot)) && OAK.equals(Blocks.type(world, x, y, z + 1).getId()),
                "the grip spends air instead of wear on a remote placement");
            var tank = armor.getItemStack(Backtank.CHEST);
            var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(tank, new ExtraInfo()), new ExtraInfo());
            test.expect(Backtank.tenths(saved) == 8991, "tenths survive a tank save");
            put(1, "air");
            bar.removeItemStackFromSlot(next, false);
        });
        test.later(delay * 2, () -> {
            test.expect(!WorkshopUse.activate(world, visitor.ref()) && Backtank.tenths(armor.getItemStack(Backtank.CHEST)) == 8991
                && grip.equals(bar.getItemStack(slot)), "an empty grip action refunds its compressed air");
            armor.removeItemStackFromSlot(Backtank.CHEST, false);
            bar.setItemStackForSlot(next, new ItemStack(OAK, 2), false);
        });
        test.later(delay * 3, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && bar.getItemStack(slot).getDurability() == 199
                && bar.getItemStack(next).getQuantity() == 1, "no tank costs one of 200 grip uses");
            put(1, "air");
            bar.setItemStackForSlot(slot, grip.withDurability(0), false);
        });
        test.later(delay * 4, () -> {
            test.expect(!WorkshopUse.activate(world, visitor.ref()) && bar.getItemStack(next).getQuantity() == 1,
                "a broken grip cannot place a block");
            put(0, "air");
            put(1, "air");
            restore(bar, slot, original);
            restore(bar, next, following);
            restore(armor, Backtank.CHEST, chest);
            if (active < 0) main.setActiveSlot(active, ref, store);
            visitor.stand(before.x, before.y, before.z);
            head.setRotation(look);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
            then.run();
        });
    }
}
