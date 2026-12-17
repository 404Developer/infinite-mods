package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ParcelUse;
import java.util.List;

record ParcelHandTests(SelfTest test, World world) {
    void use(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var stance = motion.getMovementStates();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = hotbar.getActiveSlot();
        var bar = hotbar.getInventory();
        var items = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var saved = new ItemStack[items.getCapacity()];
        for (short i = 0; i < saved.length; i++) saved[i] = items.getItemStack(i);
        var copper = new ItemStack("Ingredient_Bar_Copper", 17).withMetadata("Fresh", Codec.INTEGER, 122);
        var iron = new ItemStack("Ingredient_Bar_Iron", 7);
        var small = Parcel.seal(List.of(copper), "Rolling mill");
        var large = Parcel.seal(List.of(copper, iron), 3);
        try {
            for (var box : List.of(small, large)) {
                var root = HeldToolAssetTests.binding(box, InteractionType.Secondary);
                test.expect(root != null && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof ParcelUse,
                    "sealed packages have a hand action · " + box.getItemId());
            }
            for (short i = 0; i < saved.length; i++) items.setItemStackForSlot(i, new ItemStack("Rock_Stone"), false);
            bar.setItemStackForSlot(slot, large, false);
            motion.setMovementStates(new MovementStates());
            test.expect(!ParcelUse.open(world, visitor.ref(), slot, large), "an upright player keeps the package sealed");
            var sneak = new MovementStates();
            sneak.crouching = true;
            motion.setMovementStates(sneak);
            test.expect(!ParcelUse.open(world, visitor.ref(), slot, large) && large.equals(bar.getItemStack(slot))
                && !Containers.stacks(items).contains(copper), "one free slot cannot partially open two stacks");
            bar.setItemStackForSlot(slot, small, false);
            test.expect(!ParcelUse.open(world, visitor.ref(), slot, large) && small.equals(bar.getItemStack(slot)),
                "a stale use cannot spend a different package");
            test.expect(ParcelUse.open(world, visitor.ref(), slot, small) && copper.equals(bar.getItemStack(slot))
                && !ParcelUse.open(world, visitor.ref(), slot, small), "the wrapper's slot takes its cargo exactly once with metadata");
            var empty = new ItemStack(Parcel.SMALL);
            bar.setItemStackForSlot(slot, empty, false);
            test.expect(!ParcelUse.open(world, visitor.ref(), slot, empty), "a shell without a manifest stays intact");
            items.clear();
            bar.setItemStackForSlot(slot, large, false);
            test.expect(ParcelUse.open(world, visitor.ref(), slot, large) && Containers.stacks(items).equals(List.of(copper, iron)),
                "open a sale or delivery bundle without an unpacking machine");
        } finally {
            motion.setMovementStates(stance);
            items.clear();
            for (short i = 0; i < saved.length; i++) if (!ItemStack.isEmpty(saved[i])) items.setItemStackForSlot(i, saved[i], false);
        }
    }
}
