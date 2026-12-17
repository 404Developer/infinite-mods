package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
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
        var off = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
        var utility = off.getInventory();
        byte chosen = off.getActiveSlot();
        if (chosen < 0) off.setActiveSlot((byte) 0, ref, store);
        short other = off.getActiveSlot();
        var shield = utility.getItemStack(other);
        utility.removeItemStackFromSlot(other, false);
        byte active = main.getActiveSlot();
        short slot = (short) Math.max(0, active);
        short next = (short) ((slot + 1) % bar.getCapacity());
        if (active < 0) main.setActiveSlot((byte) slot, ref, store);
        var original = bar.getItemStack(slot);
        var following = bar.getItemStack(next);
        var chest = armor.getItemStack(Backtank.CHEST);
        var grip = new ItemStack(WorkshopKit.GRIP);
        test.expect(grip.getItem().getUtility().isUsable() && grip.getItem().getUtility().isCompatible(),
            "the selected utility slot can trigger a grip");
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
            utility.setItemStackForSlot(other, grip, false);
            bar.setItemStackForSlot(slot, new ItemStack(OAK, 3), false);
        });
        test.later(delay * 5, () -> {
            test.expect(WorkshopUse.utility(world, visitor.ref()) && bar.getItemStack(slot).getQuantity() == 2
                && utility.getItemStack(other).getDurability() == 199 && OAK.equals(Blocks.type(world, x, y, z + 1).getId()),
                "a utility grip places the selected main-hand block at distance");
            put(1, "air");
            for (int i = 9; i <= 12; i++) put(i, "air");
            visitor.stand(x + .5, y + .5 - height, z + 11.5);
        });
        test.later(delay * 6, () -> {
            test.expect(!WorkshopUse.utility(world, visitor.ref()) && bar.getItemStack(slot).getQuantity() == 2,
                "a single grip cannot reach an eleven-block target");
            bar.setItemStackForSlot(slot, grip, false);
        });
        test.later(delay * 7, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && ItemStack.isEmpty(bar.getItemStack(next))
                && OAK.equals(Blocks.type(world, x, y, z + 1).getId()) && bar.getItemStack(slot).getDurability() == 199,
                "two equipped grips extend the same visible lane to twelve blocks");
            put(1, "air");
            visitor.stand(x + .5, y + .5 - height, z + 8.5);
            bar.setItemStackForSlot(next, new ItemStack("Tool_Pickaxe_Iron").withDurability(17), false);
        });
        test.later(delay * 8, () -> {
            boolean mined = WorkshopUse.primary(world, visitor.ref());
            test.expect(mined && bar.getItemStack(next).getDurability() == 16 && bar.getItemStack(slot).getDurability() == 198,
                "a native pickaxe strike spends one use at each end · " + mined + " " + bar.getItemStack(next).getDurability());
            put(0, "air");
            put(3, "Rock_Stone");
            bar.setItemStackForSlot(next, new ItemStack("Weapon_Sword_Iron").withDurability(17), false);
        });
        for (int i = 9; i <= 10; i++) {
            boolean blocked = i == 9;
            test.later(delay * i - 3, () -> {
                if (!blocked) put(3, "air");
                var result = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .18, z + .5), new Rotation3f());
                if (!test.expect(result != null && result.first().isValid(), "spawn a long reach target")) return;
                var npc = result.first();
                var stats = store.getComponent(npc, EntityStatMap.getComponentType());
                int hp = DefaultEntityStatTypes.getHealth();
                float health = stats.get(hp).get();
                test.later(3, () -> {
                    boolean hit = WorkshopUse.primary(world, visitor.ref());
                    boolean hurt = !npc.isValid() || stats.get(hp).get() < health;
                    test.expect(hit != blocked && hurt == hit && bar.getItemStack(next).getDurability() == (blocked ? 17 : 16),
                        "a distant sword strike respects cover · wall=" + blocked + " hit=" + hit + " hurt=" + hurt
                            + " remaining=" + bar.getItemStack(next).getDurability());
                    if (npc.isValid()) store.removeEntity(npc, RemoveReason.REMOVE);
                });
            });
        }
        test.later(delay * 10 + 4, () -> {
            restore(utility, other, shield);
            if (chosen < 0) off.setActiveSlot(chosen, ref, store);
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
