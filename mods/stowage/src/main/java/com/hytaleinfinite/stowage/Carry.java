package com.hytaleinfinite.stowage;

import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.ArrayList;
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

    /** Automatic work visits every physical pack once, in the same order as manual selection. */
    List<Slot> packs() {
        var found = new ArrayList<Slot>();
        var hand = hand();
        if (Pack.isPack(hand.get())) found.add(hand);
        var chest = worn();
        if (chest != null) found.add(chest);
        for (var bag : List.of(bar, pockets)) {
            for (short i = 0; i < bag.getCapacity(); i++) {
                if (bag == bar && i == active) continue;
                if (Pack.isPack(bag.getItemStack(i))) found.add(new Slot(bag, i));
            }
        }
        return found;
    }

    boolean owns(Slot slot) {
        if (slot == null || !slot.operational() || !Pack.isPack(slot.get())) return false;
        var root = slot.root();
        return root.container() == bar || root.container() == pockets || root.equals(worn());
    }

    /** Only a successful server edit may advance the shell an open menu is following. */
    void changed(Slot slot, ItemStack before, ItemStack after) {
        if (after == null || slot.get() != after || player == null) return;
        var ref = player.getReference();
        if (ref == null || !ref.isValid()) return;
        var body = ref.getStore().getComponent(ref, Player.getComponentType());
        if (body != null && body.getPageManager().getCustomPage() instanceof StorePage page) {
            if (slot.parent() == null) page.cargoChanged(slot, before, after);
            else if (before != after && slot.outerBefore() != null)
                page.cargoChanged(slot.root(), slot.outerBefore(), slot.root().get());
        }
    }

    ContainerPort receiver() { return receiver(false); }

    ContainerPort receiver(boolean hotbarFirst) {
        return new ContainerPort(hotbarFirst ? List.of(bar, pockets) : List.of(pockets, bar), List.of());
    }

    /** Inventory stashing moves ordinary supplies only. Never install, upgrade, link or discard by accident. */
    int stash(Slot source, ItemStack shown, Slot target, ItemStack shell, int amount) {
        if (TrunkStash.trunk(shell)) return TrunkStash.insert(this,source,shown,target,shell,amount,null,() -> true);
        if (amount <= 0 || source == null || source.parent() != null || source.container() != bar && source.container() != pockets
                || source.get() != shown || !Cargo.automatic(shown) || target == null || target.parent() != null
                || source.equals(target) || target.get() != shell || !owns(target)) return 0;
        long policy = FittingProviders.revision();
        var bag = Pack.read(shell);
        if (bag == null) return 0;
        int moved = bag.insert(shown.withQuantity(Math.min(amount,shown.getQuantity())));
        if (moved == 0) return 0;
        var written = bag.write(shell);
        if (written == null || policy != FittingProviders.revision() || source.get() != shown || target.get() != shell
                || !source.container().removeItemStackFromSlot(source.index(),shown,moved,true,true).succeeded()) return 0;
        if (policy == FittingProviders.revision() && target.replace(shell,written)) {
            changed(target,shell,written);
            return moved;
        }
        recover(shown.withQuantity(moved));
        return 0;
    }

    /** Payment follows successful encoding. A listener moving the pack cancels the edit. */
    int load(Slot slot, Slot source, int limit, boolean pickup) {
        return load(slot, source, limit, pickup, null);
    }

    int load(Slot slot, Slot source, int limit, boolean pickup, Disposal.Receipt receipt) {
        return load(slot,source,limit,pickup,receipt,() -> true);
    }

    int load(Slot slot, Slot source, int limit, boolean pickup, Disposal.Receipt receipt,
             java.util.function.BooleanSupplier accessible) {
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
        else if (Pack.isKit(stack.getItemId())) n = Refit.kit(stack) && bag.upgrade(stack.getItemId()) ? 1 : 0;
        else if (Fitting.type(stack) == Fitting.STACK && Fitting.STACK.index(bag.sockets()) >= 0
                && !StackScale.room(bag.sockets(), 3)) {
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
        boolean committed = false;
        try {
            if (!accessible.getAsBoolean() || !Supply.permitted(stack,player) || policy != FittingProviders.revision()
                    || !slot.replace(original,written)) return 0;
            committed = true;
            if (replaced != null) recover(replaced);
            return n;
        } finally {
            if (!committed) recover(stack.withQuantity(n));
        }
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
