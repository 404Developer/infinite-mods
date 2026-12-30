package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;

/** A carried trunk has no live ports. Encode the detached change before collecting loose supplies. */
final class TrunkStash {
    private TrunkStash() {}

    static boolean trunk(ItemStack item) {
        var type = ItemStack.isEmpty(item) ? null : StoreKind.of(item.getItemId());
        return type != null && type.family() == StoreKind.Family.TRUNK;
    }

    static Cabinet read(ItemStack item) {
        if (!trunk(item) || Channels.bound(item) || Cistern.sealed(item)) return null;
        var tray = Packed.read(item);
        return tray == null || tray.channel() || tray.links().parent() != null ? null : tray;
    }

    static int insert(Carry carry, Slot source, ItemStack shown, Slot target, ItemStack shell, int amount,
                      Disposal.Receipt manual, java.util.function.BooleanSupplier current) {
        if (!Refit.personal(carry,source) || !Refit.personal(carry,target) || source.equals(target)
                || amount <= 0 || source.get() != shown || target.get() != shell || !Refit.current(carry)
                || (manual == null ? !Cargo.automatic(shown) : !Cargo.allowed(shown))) return 0;
        long policy = FittingProviders.revision();
        var tray = read(shell);
        if (tray == null || !tray.intact() || !tray.acceptsIntake(shown)) return 0;
        var offer = shown.withQuantity(Math.min(amount,shown.getQuantity()));
        // Picking a destination in All packs is always a transfer. Only an explicit trunk deposit can use
        // an installed disposal fitting that the owner has separately armed for manual input.
        int n = manual == null ? tray.put(0,offer,false,true) : tray.intake(0,offer,true,false,manual);
        if (n <= 0 || n > offer.getQuantity()) return 0;
        var written = Packed.write(tray,shell);
        if (written == null || policy != FittingProviders.revision() || target.get() != shell
                || !Workshop.pay(source,shown,n)) return 0;
        boolean committed = false;
        try {
            if (!Refit.current(carry) || policy != FittingProviders.revision() || !Cargo.allowed(shown)
                    || !current.getAsBoolean() || !tray.intact() || !target.replace(shell,written)) return 0;
            committed = true;
            return n;
        } finally {
            if (!committed) carry.recover(shown.withQuantity(n));
        }
    }
}
