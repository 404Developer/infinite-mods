package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.EnumSet;

/** General fittings are separate from drawer-only hardware. Every physical half owns its sockets. */
final class StoreGear {
    static int slots(StoreKind kind) {
        return kind == null || kind.rack() ? 0 : kind.sockets();
    }

    private static int stacks(StoreKind kind) {
        return kind.family() == StoreKind.Family.LIMITED ? slots(kind) : Math.min(2, slots(kind));
    }

    static boolean valid(StoreKind kind, SimpleItemContainer tray) {
        if (tray == null) return true;
        if (slots(kind) == 0 || tray.getCapacity() != slots(kind)) return false;
        if (Fitting.COMPRESSION.index(tray) >= 0 && (kind.divided() && (kind.family()!=StoreKind.Family.LIMITED
                || kind.compartments()<2) || Fitting.COMPACTOR.index(tray) >= 0)) return false;
        var roles = EnumSet.noneOf(Fitting.class);
        int scales = 0;
        for (var item : Containers.stacks(tray)) {
            var type = Fitting.type(item);
            if (type == null || !type.store || !FittingProviders.current(item,FittingProviders.host(kind))
                    || type == Fitting.STACK && (!StackScale.type(item).store || ++scales > stacks(kind))
                    || type != Fitting.STACK && !roles.add(type) || FittingRule.read(item) == null) return false;
        }
        return true;
    }

    static SimpleItemContainer copy(SimpleItemContainer tray, int capacity) {
        var target = new SimpleItemContainer((short) capacity);
        if (tray != null) Containers.copy(tray, target);
        return target;
    }

    static boolean install(SimpleItemContainer tray, ItemStack module) { return install(tray,module,null); }

    static boolean install(SimpleItemContainer tray, ItemStack module, Carry carry) {
        if (!Supply.permitted(module,carry == null ? null : carry.player())) return false;
        var kind = Fitting.type(module);
        if (kind == null || !kind.store || kind == Fitting.STACK && !StackScale.type(module).store
                || kind != Fitting.STACK && kind.index(tray) >= 0 || FittingRule.read(module) == null) return false;
        if (kind == Fitting.COMPRESSION && Fitting.COMPACTOR.index(tray) >= 0
                || kind == Fitting.COMPACTOR && Fitting.COMPRESSION.index(tray) >= 0) return false;
        for (short i = 0; i < tray.getCapacity(); i++) {
            if (ItemStack.isEmpty(tray.getItemStack(i))) {
                var mounted = FittingProviders.mount(module);
                if (mounted == null) return false;
                tray.setItemStackForSlot(i, mounted, false);
                return true;
            }
        }
        return false;
    }

    /** Validate the whole encoded load, including the new fitting and its samples, before charging. */
    private static boolean saves(Cabinet store, SimpleItemContainer tray) {
        var trial = store.clone();
        return trial.gear(tray) && Packed.write(trial, new ItemStack(trial.spec().id())) != null;
    }

    static boolean install(Wall wall, Carry carry, ReturnTrip.Slot from) {
        if (!wall.live() || !wall.root.supportsGear() || !wall.clearLid()
                || !Refit.personal(carry,from) || !Refit.current(carry)) return false;
        long policy = FittingProviders.revision();
        var item = from.get();
        var store = wall.root;
        long before = store.revision();
        var trial = store.gear();
        short occupied = Fitting.type(item) == Fitting.STACK && !StackScale.room(trial, stacks(store.spec()))
            ? Fitting.STACK.index(trial) : -1;
        ItemStack replaced = occupied < 0 ? null : trial.getItemStack(occupied);
        if (occupied >= 0) {
            if (item.equals(replaced)) return false;
            trial.setItemStackForSlot(occupied, item, false);
        } else if (!install(trial, item, carry)) return false;
        if (!saves(store, trial) || store.revision() != before || policy != FittingProviders.revision()
                || !Workshop.pay(from,item,1)) return false;
        boolean committed = false;
        try {
            if (!wall.live() || !wall.clearLid() || !Refit.near(carry,wall.pos) || store.revision() != before
                    || !Supply.permitted(item,carry.player()) || policy != FittingProviders.revision()
                    || !store.gear(trial)) return false;
            committed = true;
            Workshop.dirty(wall);
            if (replaced != null) carry.recover(replaced);
            return true;
        } finally {
            if (!committed) carry.recover(item);
        }
    }

    static boolean remove(Wall wall, Carry carry, short index) {
        if (!wall.live() || !wall.root.supportsGear()) return false;
        var store = wall.root;
        var trial = store.gear();
        if (index < 0 || index >= trial.getCapacity()) return false;
        var item = trial.getItemStack(index);
        if (ItemStack.isEmpty(item) || WorkOrder.busy(item) || ReelDeck.occupied(item) || Supply.occupied(item)
                || !Supply.permitted(item,carry.player()) || carry.receiver().insert(item, true) != 1) return false;
        trial.setItemStackForSlot(index, ItemStack.EMPTY, false);
        if (!store.gear(trial)) return false;
        Workshop.dirty(wall);
        carry.recover(item);
        return true;
    }

    static String edit(Wall wall, GearPanel panel, String button, ItemStack sample, int index) {
        if (!wall.live() || !wall.root.supportsGear()) return "This store is no longer available.";
        var store = wall.root;
        var trial = store.gear();
        String operation = panel.operate(trial, button, store.items(), store::preserveSlot, store.space(),
            store.drawer() ? store : null);
        if (operation != null) {
            if (panel.changed()) { store.touch(); Workshop.dirty(wall); }
            return operation;
        }
        String message = panel.edit(trial, button, sample, index, true);
        if (!panel.changed()) return message;
        if (!saves(store, trial) || !store.gear(trial)) return "Could not save this fitting safely.";
        Workshop.dirty(wall);
        return message;
    }

    private StoreGear() {}
}
