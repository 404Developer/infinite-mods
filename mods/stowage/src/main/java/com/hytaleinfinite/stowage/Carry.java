package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.List;
import org.joml.Vector3d;

/** Only the hotbar and ordinary storage participate. Armour, tools and utility slots are never enumerated. */
record Carry(World world, PlayerRef player, ItemContainer bar, ItemContainer pockets, short active, Vector3d at) {
    static Carry of(World world, PlayerRef player) {
        var ref = player.getReference();
        if (!world.isInThread() || ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) return null;
        var store = ref.getStore();
        var hot = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        if (hot == null || storage == null || body == null) return null;
        return new Carry(world, player, hot.getInventory(), storage.getInventory(), (short) hot.getActiveSlot(),
            new Vector3d(body.getPosition()));
    }

    Slot hand() { return new Slot(bar, active); }

    Slot pack() {
        if (Pack.isPack(hand().get())) return hand();
        for (var bag : List.of(bar, pockets)) {
            for (short i = 0; i < bag.getCapacity(); i++) {
                if (Pack.isPack(bag.getItemStack(i))) return new Slot(bag, i);
            }
        }
        return null;
    }

    ContainerPort receiver() { return new ContainerPort(List.of(pockets, bar), List.of()); }

    /** Payment follows successful encoding. A listener moving the pack cancels the edit. */
    int load(Slot slot, Slot source, int limit, boolean pickup) {
        var original = slot.get();
        var bag = Pack.read(original);
        var stack = source.get();
        if (bag == null || limit <= 0 || ItemStack.isEmpty(stack) || source.equals(slot)) return 0;
        var offer = stack.withQuantity(Math.min(stack.getQuantity(), limit));
        int n;
        if (pickup) n = bag.pickup(offer);
        else if (Pack.KIT.equals(stack.getItemId())) n = bag.upgrade() ? 1 : 0;
        else if (Pack.fitting(stack)) n = bag.fit(stack) ? 1 : 0;
        else n = Cargo.insert(bag.items(), offer, 0, false);
        if (n == 0) return 0;
        var written = bag.write(original);
        if (written == null || source.get() != stack || slot.get() != original
                || !source.container().removeItemStackFromSlot(source.index(), stack, n, true, true).succeeded()) return 0;
        if (slot.replace(original, written)) return n;
        recover(stack.withQuantity(n));
        return 0;
    }

    int unload(Slot slot, boolean fitting, short index, int limit) {
        var original = slot.get();
        var bag = Pack.read(original);
        if (bag == null || limit <= 0) return 0;
        var tray = fitting ? bag.sockets() : bag.items();
        if (index < 0 || index >= tray.getCapacity()) return 0;
        var stack = tray.getItemStack(index);
        if (ItemStack.isEmpty(stack)) return 0;
        var target = receiver();
        int n = target.insert(stack.withQuantity(Math.min(limit, stack.getQuantity())), true);
        if (n == 0) return 0;
        Cargo.remove(tray, index, n);
        if (!slot.replace(original, bag.write(original))) return 0;
        recover(stack.withQuantity(n));
        return n;
    }

    void recover(ItemStack stack) {
        int received = receiver().insert(stack, false);
        if (received < stack.getQuantity()) {
            DroppedItems.drop(world, at.x, at.y + .5, at.z, stack.withQuantity(stack.getQuantity() - received));
        }
    }
}
