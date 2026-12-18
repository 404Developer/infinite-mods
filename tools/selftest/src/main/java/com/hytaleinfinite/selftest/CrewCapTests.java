package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import java.util.List;

final class CrewCapTests {
    static final String BLUE = "Kinetic_Conductor_Cap", RED = "Kinetic_Stockkeeper_Cap";
    private CrewCapTests() {}

    static void wear(SelfTest test, Ref<EntityStore> player) {
        var gear = player.getStore().getComponent(player, InventoryComponent.Armor.getComponentType()).getInventory();
        var original = gear.getItemStack(Headgear.HEAD);
        try {
            for (var id : List.of(BLUE, RED)) {
                var cap = new ItemStack(id);
                test.expect(cap.isValid() && gear.setItemStackForSlot(Headgear.HEAD, cap).succeeded()
                    && cap.equals(gear.getItemStack(Headgear.HEAD)), "wear the crafted head item " + id);
            }
        } finally {
            if (ItemStack.isEmpty(original)) gear.removeItemStackFromSlot(Headgear.HEAD, false);
            else gear.setItemStackForSlot(Headgear.HEAD, original, false);
        }
    }

    static int count(World world, String id, double x, double y, double z) {
        var amount = new int[1];
        Query<EntityStore> query = Query.and(ItemComponent.getComponentType(), PreventPickup.getComponentType(),
            TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var item = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (id.equals(item.getItemId()) && at.distanceSquared(x, y, z) < 4) amount[0]++;
            }
        });
        return amount[0];
    }
}
