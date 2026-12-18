package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Player damage, break and placement events followed by their real block-entity transitions. */
record ToolboxTests(SelfTest test, World world, Vector3i at) {
    private static final String ID = "Kinetic_Toolbox_Blue";

    private static void put(ItemContainer items, short slot, ItemStack stack) {
        if (ItemStack.isEmpty(stack)) items.removeItemStackFromSlot(slot, false);
        else items.setItemStackForSlot(slot, stack, false);
    }

    private static short packed(ItemContainer bag) {
        for (short i = 0; i < bag.getCapacity(); i++) if (Toolbox.packed(bag.getItemStack(i)) != null) return i;
        return -1;
    }

    private Toolbox box() { return Toolbox.at(world, at.x, at.y, at.z); }

    private boolean place(PretendPlayer visitor, ItemContainer bar, short slot, ItemStack stack, boolean creative) {
        put(bar, slot, stack);
        var ref = visitor.ref().getReference();
        var event = new PlaceBlockEvent(world.getChunkStore(), stack, new Vector3i(at), RotationTuple.NONE);
        ref.getStore().invoke(ref, event);
        if (event.isCancelled()) return false;
        if (!creative) put(bar, slot, null);
        return Blocks.place(world, at.x, at.y, at.z, ID, RotationTuple.NONE) && box() != null;
    }

    private void take(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var type = Blocks.type(world, at.x, at.y, at.z);
        var event = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(at), type);
        ref.getStore().invoke(ref, event);
        test.expect(!event.isCancelled() && Blocks.place(world, at.x, at.y, at.z, "air", RotationTuple.NONE),
            "lift the toolbox after the protection event");
    }

    void run(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var player = store.getComponent(ref, Player.getComponentType());
        var mode = player.getGameMode();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var active = hotbar.getActiveSlot();
        if (active < 0) hotbar.setActiveSlot((byte) 0, ref, store);
        var bar = hotbar.getInventory();
        short slot = hotbar.getActiveSlot();
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var original = new ItemStack[bag.getCapacity()];
        for (short i = 0; i < original.length; i++) original[i] = bag.getItemStack(i);
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        visitor.stand(at.x + 2.5, at.y, at.z + .5);
        Blocks.place(world, at.x, at.y - 1, at.z, "Rock_Stone", RotationTuple.NONE);
        var shafts = new ItemStack("Kinetic_Shaft", 19);
        var sample = new ItemStack("Ingredient_Crystal_Cyan", 4);
        Runnable finish = () -> {
            for (short i = 0; i < original.length; i++) put(bag, i, original[i]);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            if (player.getGameMode() != mode) Player.setGameMode(ref, mode, store);
            visitor.stand(before.x, before.y, before.z);
            then.run();
        };
        test.later(3, () -> {
            var tag = new ItemDisplayMetadata(Message.raw("Bridge kit"), Message.raw("East trestle"));
            var shell = new ItemStack(ID).withMetadata(ItemDisplayMetadata.KEYED_CODEC, tag);
            if (!test.expect(place(visitor, bar, slot, shell, false), "place a named blue toolbox")) {
                finish.run();
                return;
            }
            var box = box();
            test.expect(box.insert(shafts, false) == 19 && box.insert(sample, false) == 4 && box.cycle() == SideMode.OFF,
                "prepare two occupied drawers with automation disabled");
            var type = Blocks.type(world, at.x, at.y, at.z);
            var hit = new DamageBlockEvent(world.getChunkStore(), null, new Vector3i(at), type, 0, .1f);
            store.invoke(ref, hit);
            test.expect(hit.getDamage() == 1 && !hit.isCancelled(), "a bare hand can lift a toolbox in one strike");
            var veto = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(at), type);
            store.invoke(ref, veto);
            veto.setCancelled(true);
            test.later(3, () -> {
                test.expect(box() == box && box.count(0) == 19 && packed(bag) == -1,
                    "a cancelled pickup leaves the real stock untouched and pays nothing");
                take(visitor);
            });
            test.later(7, () -> {
                var index = packed(bag);
                if (!test.expect(index >= 0 && box() == null, "receive one carried toolbox directly in inventory")) {
                    finish.run();
                    return;
                }
                var full = bag.getItemStack(index);
                ItemMetadataValidation.requireValid(full.getMetadata());
                var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(full, new ExtraInfo()), new ExtraInfo());
                var contents = Toolbox.packed(saved);
                test.expect(ID.equals(saved.getItemId()) && saved.getQuantity() == 1 && contents != null
                    && contents.count(0) == 19 && contents.count(1) == 4 && contents.mode() == SideMode.OFF
                    && "Bridge kit".equals(saved.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getName().getRawText()),
                    "the item codec keeps finish, name, mode and exact drawers");
                put(bag, index, null);
                test.expect(packed(bag) == -1 && place(visitor, bar, slot, saved, false)
                    && box().contents().equals(java.util.List.of(shafts, sample)) && box().mode() == SideMode.OFF,
                    "set down the only copy and recover the stocked drawers");
                if (box() == null) {
                    finish.run();
                    return;
                }
                take(visitor);
                for (short i = 0; i < bag.getCapacity(); i++) put(bag, i, new ItemStack("Rock_Stone"));
                test.later(5, () -> {
                    var ground = new SimpleItemContainer((short) 3);
                    for (var drop : DroppedItems.within(world, new Vector3d(at).sub(2, 1, 2), new Vector3d(at).add(3, 3, 3))) {
                        if (!drop.isValid()) continue;
                        var item = store.getComponent(drop, ItemComponent.getComponentType());
                        if (item != null && ID.equals(item.getItemStack().getItemId()))
                            DroppedItems.collect(world, drop, ContainerPort.of(ground));
                    }
                    var dropped = ground.getItemStack((short) 0);
                    test.expect(full.equals(dropped) && ItemStack.isEmpty(ground.getItemStack((short) 1)),
                        "when inventory is full a single sealed toolbox lands at the block");
                    if (!ItemStack.isEmpty(dropped)) {
                        Player.setGameMode(ref, GameMode.Creative, store);
                        test.expect(place(visitor, bar, slot, dropped, true) && new ItemStack(ID).equals(bar.getItemStack(slot))
                            && box().count(0) == 19 && box().count(1) == 4, "creative placement keeps only the emptied shell in hand");
                    }
                    finish.run();
                });
            });
        });
    }
}
