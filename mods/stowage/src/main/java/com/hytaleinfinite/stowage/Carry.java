package com.hytaleinfinite.stowage;

import com.hypixel.hytale.protocol.ItemArmorSlot;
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

/** Only a worn Stowage pack is read from armour. Transfer grids never enumerate equipment. */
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

    Slot worn() {
        var ref = player == null ? null : player.getReference();
        if (ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) return null;
        var armor = ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType());
        if (armor == null) return null;
        var chest = new Slot(armor.getInventory(), (short) ItemArmorSlot.Chest.getValue());
        return Pack.isPack(chest.get()) ? chest : null;
    }

    Slot pack() {
        if (Pack.isPack(hand().get())) return hand();
        var worn = worn();
        if (worn != null) return worn;
        for (var bag : List.of(bar, pockets)) {
            for (short i = 0; i < bag.getCapacity(); i++) {
                if (Pack.isPack(bag.getItemStack(i))) return new Slot(bag, i);
            }
        }
        return null;
    }

    ContainerPort receiver() { return receiver(false); }

    ContainerPort receiver(boolean hotbarFirst) {
        return new ContainerPort(hotbarFirst ? List.of(bar, pockets) : List.of(pockets, bar), List.of());
    }

    /** Payment follows successful encoding. A listener moving the pack cancels the edit. */
    int load(Slot slot, Slot source, int limit, boolean pickup) {
        return load(slot, source, limit, pickup, null);
    }

    int load(Slot slot, Slot source, int limit, boolean pickup, Disposal.Receipt receipt) {
        long policy = FittingProviders.revision();
        var original = slot.get();
        var bag = Pack.read(original);
        var stack = source.get();
        if (bag == null || limit <= 0 || ItemStack.isEmpty(stack) || source.equals(slot)
                || !Pack.isPack(stack) && !Cargo.allowed(stack)) return 0;
        var offer = stack.withQuantity(Math.min(stack.getQuantity(), limit));
        ItemStack replaced = null;
        int n;
        if (pickup) n = bag.pickup(offer);
        else if (Pack.isKit(stack.getItemId())) n = bag.upgrade(stack.getItemId()) ? 1 : 0;
        else if (Fitting.type(stack) == Fitting.STACK && Fitting.STACK.index(bag.sockets()) >= 0) {
            replaced = bag.replaceScale(stack);
            n = replaced == null ? 0 : 1;
        }
        else if (Pack.fitting(stack)) {
            if (Fitting.type(stack) == Fitting.SUPPLY && slot.parent() != null) return 0;
            n = bag.fit(stack,player) ? 1 : 0;
        }
        else n = bag.manual(offer, receipt);
        if (n == 0) return 0;
        var written = bag.write(original);
        if (written == null || source.get() != stack || slot.get() != original
                || !source.container().removeItemStackFromSlot(source.index(), stack, n, true, true).succeeded()) return 0;
        if (Supply.permitted(stack,player) && policy == FittingProviders.revision() && slot.replace(original, written)) {
            if (replaced != null) recover(replaced);
            return n;
        }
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
        if (ItemStack.isEmpty(stack) || fitting && (!bag.removable(index) || !Supply.permitted(stack,player))) return 0;
        var target = receiver();
        int n = target.insert(stack.withQuantity(Math.min(limit, stack.getQuantity())), true);
        if (n == 0) return 0;
        if (fitting) {
            if (!bag.unfit(index)) return 0;
        } else bag.debit(index, n);
        if (!slot.replace(original, bag.write(original))) return 0;
        recover(stack.withQuantity(n));
        return n;
    }

    /** A deliberate hotbar refill. Pay from the pack first, and never replace a changed stack. */
    int refill(Slot slot, short index, ItemStack shown) {
        var target = new Slot(bar, index);
        if (target.equals(slot) || target.get() != shown || !Cargo.automatic(shown)) return 0;
        var original = slot.get();
        var bag = Pack.read(original);
        if (bag == null) return 0;
        int n = bag.refill(shown);
        if (n == 0) return 0;
        var written = bag.write(original);
        if (target.get() != shown || !slot.replace(original, written)) return 0;
        if (target.replace(shown, shown.withQuantity(shown.getQuantity() + n))) return n;
        if (!slot.replace(written, original)) recover(shown.withQuantity(n));
        return 0;
    }

    void recover(ItemStack stack) {
        int received = receiver().insert(stack, false);
        if (received < stack.getQuantity()) {
            DroppedItems.drop(world, at.x, at.y + .5, at.z, stack.withQuantity(stack.getQuantity() - received));
        }
    }
}
