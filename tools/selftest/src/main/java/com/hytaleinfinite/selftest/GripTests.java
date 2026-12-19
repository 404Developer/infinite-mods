package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3d;
import org.joml.Vector3i;

record GripTests(SelfTest test, World world, int x, int y, int z) {
    private static final String OAK = "Wood_Hardwood_Planks";

    private static void restore(ItemContainer bag, short slot, ItemStack item) {
        if (ItemStack.isEmpty(item)) bag.removeItemStackFromSlot(slot, false);
        else bag.setItemStackForSlot(slot, item, false);
    }

    private void put(int d, String id) { Blocks.place(world, x, y, z + d, id, Direction.UP); }

    private boolean click(PretendPlayer visitor, InteractionType type) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
        var context = InteractionContext.forInteraction(manager, ref, type, store);
        var id = context.getRootInteractionId(type);
        var root = id == null ? null : RootInteraction.getAssetMap().getAsset(id);
        if (root == null) return false;
        var chain = manager.initChain(type, context, root, false);
        var start = new InteractionChainStartEvent(chain);
        store.invoke(ref, start);
        return start.isCancelled();
    }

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
            test.expect(visitor.tools.getOrDefault("AirValue", "").endsWith("999 uses"), "the grip shows the remaining paid strokes · " + visitor.tools);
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
            var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
            var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, store);
            var point = new Vector3i(x, y, z);
            var block = Blocks.type(world, x, y, z);
            put(2, "Rock_Stone");
            var behind = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, point, block);
            store.invoke(ref, behind);
            test.expect(behind.isCancelled() && bar.getItemStack(slot).getDurability() == 199,
                "a wall cancels extended Use before wear");
            put(2, "air");
            var open = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, point, block);
            store.invoke(ref, open);
            if (!open.isCancelled()) store.invoke(ref, new UseBlockEvent.Post(world.getChunkStore(), InteractionType.Use, context, point, block));
            test.expect(!open.isCancelled() && bar.getItemStack(slot).getDurability() == 198,
                "a completed native block Use spends one grip stroke");
            boolean mined = WorkshopUse.primary(world, visitor.ref());
            test.expect(mined && bar.getItemStack(next).getDurability() == 16 && bar.getItemStack(slot).getDurability() == 197,
                "a native pickaxe strike spends one use at each end · " + mined + " " + bar.getItemStack(next).getDurability());
            put(0, "air");
            put(3, "Rock_Stone");
            Blocks.place(world, x, y - 1, z, "Rock_Stone", Direction.UP);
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
                    var position = store.getComponent(npc, TransformComponent.getComponentType()).getPosition();
                    var bounds = store.getComponent(npc, BoundingBox.getComponentType()).getBoundingBox();
                    var centre = new Vector3d(bounds.min).add(bounds.max).mul(.5).add(position);
                    head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), centre));
                    var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
                    var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, store);
                    var use = new UseEntityEvent.Pre(InteractionType.Use, context, npc);
                    double life = bar.getItemStack(slot).getDurability();
                    store.invoke(ref, use);
                    if (!use.isCancelled()) store.invoke(ref, new UseEntityEvent.Post(InteractionType.Use, context, npc));
                    test.expect(use.isCancelled() == blocked && bar.getItemStack(slot).getDurability() == life - (blocked ? 0 : 1),
                        "extended creature Use respects cover and costs only on completion · " + blocked);
                    boolean hit = WorkshopUse.primary(world, visitor.ref());
                    boolean hurt = !npc.isValid() || stats.get(hp).get() < health;
                    test.expect(hit != blocked && hurt == hit && bar.getItemStack(next).getDurability() == (blocked ? 17 : 16),
                        "a distant sword strike respects cover · wall=" + blocked + " hit=" + hit + " hurt=" + hurt
                            + " remaining=" + bar.getItemStack(next).getDurability());
                    if (npc.isValid()) store.removeEntity(npc, RemoveReason.REMOVE);
                });
            });
        }
        test.later(delay * 11, () -> {
            var card = new ItemStack(WorkshopKit.CARDBOARD_SWORD);
            bar.setItemStackForSlot(slot, card, false);
            visitor.stand(x + .5, y + .5 - height, z + 3.5);
            var result = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .01, z + .5), new Rotation3f());
            if (!test.expect(result != null && result.first().isValid(), "spawn a sparring target")) return;
            var npc = result.first();
            test.later(3, () -> {
                var position = store.getComponent(npc, TransformComponent.getComponentType()).getPosition();
                var bounds = store.getComponent(npc, BoundingBox.getComponentType()).getBoundingBox();
                head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(bounds.min).add(bounds.max).mul(.5).add(position)));
                var velocity = store.getComponent(npc, Velocity.getComponentType());
                var initial = new Vector3d(velocity.getVelocity());
                var hp = store.getComponent(npc, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
                float health = hp.get();
                boolean swung = WorkshopUse.primary(world, visitor.ref());
                var delta = new Vector3d(velocity.getVelocity()).sub(initial);
                test.expect(swung && hp.get() == health && Math.abs(Math.hypot(delta.x, delta.z) - 2) < .01
                    && card.getMaxDurability() == 0 && card.equals(bar.getItemStack(slot)),
                    "the Cardboard Sword delivers a harmless shove and takes no wear · " + delta);
                store.removeEntity(npc, RemoveReason.REMOVE);
            });
        });
        test.later(delay * 11 + 6, () -> {
            Blocks.place(world, x, y - 1, z, "air", Direction.UP);
            visitor.stand(x + .5, y + .5 - height, z + 8.5);
            Blocks.place(world, x, y, z, "Kinetic_Cogwheel", Direction.SOUTH);
            head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(x + .87, y + .83, z + .5)));
            bar.setItemStackForSlot(slot, grip, false);
            bar.setItemStackForSlot(next, new ItemStack("Kinetic_Large_Cogwheel", 3), false);
        });
        test.later(delay * 12, () -> {
            var meshed = WorkshopUse.activate(world, visitor.ref());
            var target = Blocks.withoutState(Blocks.type(world, x + 1, y + 1, z));
            test.expect(meshed && target != null && "Kinetic_Large_Cogwheel".equals(target.getId())
                    && Blocks.rotate(Blocks.rotation(world, x + 1, y + 1, z), 0, 1, 0).z != 0
                    && Blocks.isClear(Blocks.type(world, x, y, z + 1)) && bar.getItemStack(next).getQuantity() == 2
                    && bar.getItemStack(slot).getDurability() == 199,
                "the grip meshes a large gear on the far cog and spends one part and one stroke");
            Blocks.place(world, x + 1, y + 1, z, "air", Direction.UP);
            Blocks.place(world, x + 1, y + 1, z, "Rock_Stone", Direction.UP);
        });
        test.later(delay * 13, () -> {
            test.expect(!WorkshopUse.activate(world, visitor.ref()) && bar.getItemStack(next).getQuantity() == 2
                    && bar.getItemStack(slot).getDurability() == 199 && Blocks.isClear(Blocks.type(world, x, y, z + 1)),
                "a blocked diagonal mesh never falls back to the near face and costs no grip wear");
            Blocks.place(world, x + 1, y + 1, z, "air", Direction.UP);
            put(0, "air");
            put(1, "air");
            bar.removeItemStackFromSlot(next, false);
            head.setRotation(Rotation3f.lookAt(.001, 0, -1));
            put(0, "Signals_Lever");
        });
        test.later(delay * 14, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && Blocks.state(world, x, y, z).startsWith("On")
                    && bar.getItemStack(slot).getDurability() == 198, "reach out and throw a lever with the empty grip");
            put(0, "air");
            put(0, "Furniture_Crude_Trapdoor");
        });
        test.later(delay * 15, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && Blocks.state(world, x, y, z).startsWith("OpenDoor")
                    && bar.getItemStack(slot).getDurability() == 197, "open a distant trapdoor with the grip");
        });
        test.later(delay * 16, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && Blocks.state(world, x, y, z).startsWith("CloseDoor")
                    && bar.getItemStack(slot).getDurability() == 196, "close a distant trapdoor with the grip");
            put(0, "air");
            put(0, "Furniture_Crude_Chest_Small");
        });
        test.later(delay * 17, () -> {
            var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
            box.getItemContainer().setItemStackForSlot((short) 0, new ItemStack(OAK, 7));
            test.expect(WorkshopUse.activate(world, visitor.ref()), "request an ordinary chest at grip range");
        });
        test.later(delay * 18, () -> {
            var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
            var windows = store.getComponent(ref, Player.getComponentType()).getWindowManager();
            var window = box.getWindows().get(visitor.ref().getUuid());
            test.expect(window != null && windows.getWindow(window.getId()) == window
                    && window.getItemContainer() == box.getItemContainer() && bar.getItemStack(slot).getDurability() == 195,
                "open the actual distant chest and spend one stroke · " + box.getWindows().size() + " windows, "
                    + bar.getItemStack(slot).getDurability() + " uses, " + Blocks.state(world, x, y, z));
            test.expect(window != null && window.validate(ref, store), "the held grip keeps the native window in reach");
            put(3, "Rock_Stone");
            test.expect(window != null && !window.validate(ref, store), "a wall immediately invalidates the chest window");
        });
        test.later(delay * 20, () -> {
            var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
            var windows = store.getComponent(ref, Player.getComponentType()).getWindowManager();
            var window = box.getWindows().get(visitor.ref().getUuid());
            test.expect(window == null && box.getItemContainer().getItemStack((short) 0).getQuantity() == 7,
                "the distant chest closes on loss of sight without taking stock");
            if (window != null) windows.closeWindow(ref, window.getId(), store);
            put(3, "air");
            box.setDroplist("Reserved");
            test.expect(!WorkshopUse.activate(world, visitor.ref()) && box.getWindows().isEmpty()
                    && bar.getItemStack(slot).getDurability() == 195, "the grip cannot open unrolled loot and refunds its stroke");
            box.setDroplist(null);
        });
        test.later(delay * 21, () -> {
            Blocks.place(world, x + 1, y - 1, z, "Rock_Stone", Direction.UP);
            Blocks.place(world, x + 1, y, z, "Rock_Stone", Direction.UP);
            test.expect(WorkshopUse.activate(world, visitor.ref()), "reopen the packed chest before departure");
        });
        test.later(delay * 22, () -> {
            long pos = BlockPos.pack(x, y, z);
            var old = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
            var window = old.getWindows().get(visitor.ref().getUuid());
            test.expect(window != null && BlockMotion.carryable(world, pos)
                && !BlockMotion.carry(world, new long[]{pos}, Direction.EAST)
                && window.validate(ref, store), "a blocked departure leaves the chest open");
            Blocks.place(world, x + 1, y, z, "air", Direction.UP);
            boolean moved = BlockMotion.carry(world, new long[]{pos}, Direction.EAST);
            var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 1, y, z);
            test.expect(moved && window != null && old.getWindows().isEmpty()
                && store.getComponent(ref, Player.getComponentType()).getWindowManager().getWindow(window.getId()) == null
                && box != null && new ItemStack(OAK, 7).equals(box.getItemContainer().getItemStack((short) 0)),
                "departure closes the real chest window and transfers the seven logs once · moved " + moved
                    + " · viewers " + old.getWindows().size() + " · pose " + Blocks.state(world, x, y, z));
            if (box != null) box.getItemContainer().clear();
            else old.getItemContainer().clear();
            Blocks.place(world, x + 1, y, z, "air", Direction.UP);
            Blocks.place(world, x + 1, y - 1, z, "air", Direction.UP);
            put(0, "air");
            Player.setGameMode(ref, GameMode.Creative, store);
            put(0, "Rock_Stone");
            bar.setItemStackForSlot(slot, grip, false);
            bar.setItemStackForSlot(next, new ItemStack(OAK, 1), false);
            armor.setItemStackForSlot(Backtank.CHEST, full, false);
        });
        test.later(delay * 23, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && new ItemStack(OAK, 1).equals(bar.getItemStack(next))
                && grip.equals(bar.getItemStack(slot)) && OAK.equals(Blocks.type(world, x, y, z + 1).getId())
                && full.equals(armor.getItemStack(Backtank.CHEST)), "creative grip keeps the sample, air and tool intact");
            put(1, "air");
            utility.setItemStackForSlot(other, grip, false);
            bar.setItemStackForSlot(slot, new ItemStack(OAK, 1), false);
            bar.removeItemStackFromSlot(next, false);
        });
        test.later(delay * 24, () -> {
            test.expect(WorkshopUse.utility(world, visitor.ref()) && new ItemStack(OAK, 1).equals(bar.getItemStack(slot))
                && grip.equals(utility.getItemStack(other)) && OAK.equals(Blocks.type(world, x, y, z + 1).getId())
                && full.equals(armor.getItemStack(Backtank.CHEST)), "creative utility grip reuses the selected main-hand block");
            put(1, "air");
            Player.setGameMode(ref, GameMode.Adventure, store);
            armor.removeItemStackFromSlot(Backtank.CHEST, false);
            bar.setItemStackForSlot(slot, new ItemStack(OAK, 2), false);
        });
        test.later(delay * 25, () -> {
            put(3, "Rock_Stone");
            test.expect(!click(visitor, InteractionType.Secondary), "near building stays on the ordinary main-hand chain");
            put(3, "air");
            test.expect(click(visitor, InteractionType.Secondary), "distant building starts from the main-hand block");
        });
        test.later(delay * 26, () -> {
            test.expect(new ItemStack(OAK).equals(bar.getItemStack(slot)) && utility.getItemStack(other).getDurability() == 199
                && OAK.equals(Blocks.type(world, x, y, z + 1).getId()), "the utility grip extends one main-hand placement");
            put(1, "air");
            bar.setItemStackForSlot(slot, new ItemStack("Tool_Pickaxe_Iron").withDurability(20), false);
            test.expect(click(visitor, InteractionType.Primary), "a remote pick swing starts from the main-hand tool");
        });
        test.later(delay * 27, () -> {
            double pick = bar.getItemStack(slot).getDurability(), spring = utility.getItemStack(other).getDurability();
            test.expect(pick == 19.75 && spring == 198,
                "a main-hand iron pick pays the native quarter-point on stone and one grip stroke · " + pick + " / " + spring);
            put(0, "Rock_Stone");
            bar.setItemStackForSlot(slot, new ItemStack(OAK, 2), false);
            test.expect(click(visitor, InteractionType.Secondary), "a second remote build starts");
            bar.setItemStackForSlot(slot, new ItemStack("Rock_Stone", 2), false);
        });
        test.later(delay * 28, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, x, y, z + 1)) && bar.getItemStack(slot).getQuantity() == 2
                && utility.getItemStack(other).getDurability() == 198, "a changed sample cancels the pending grip action for free");
            put(0, "air");
            restore(utility, other, shield);
            if (chosen < 0) off.setActiveSlot(chosen, ref, store);
            restore(bar, slot, original);
            restore(bar, next, following);
            restore(armor, Backtank.CHEST, chest);
            if (active < 0) main.setActiveSlot(active, ref, store);
            visitor.stand(before.x, before.y, before.z);
            head.setRotation(look);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
            new CannonTests(test, world, x, y, z).use(visitor, then);
        });
    }
}
