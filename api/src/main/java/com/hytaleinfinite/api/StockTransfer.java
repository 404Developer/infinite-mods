package com.hytaleinfinite.api;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A catalogue deposit, paid delivery or refund must represent real stored units.
 * Apply this scope to the quote and to payment, on the owning world thread. It
 * follows synchronous calls through ports, filters and relays without revealing
 * the underlying inventory or bypassing any side or permission checks.
 *
 * <p>Providers must decline optional overflow deletion and keep Creative samples
 * out of counted stock and withdrawals while {@link #preserving()} is true. This cannot enforce the behaviour
 * of providers which do not participate. Never use the scope as proof of space.
 */
public final class StockTransfer {
    private static final ScopedValue<Boolean> PRESERVE = ScopedValue.newInstance();

    private StockTransfer() {}

    public static int preserve(@Nonnull IntSupplier transfer) {
        if (preserving()) return transfer.getAsInt();
        return ScopedValue.where(PRESERVE, true).call(transfer::getAsInt);
    }

    /** Read a snapshot or finish a payment in the same scope as the original
     * stock request. A provider handing work to a different world has to enter
     * the scope again on that world's thread. */
    public static <T> T preserveResult(@Nonnull Supplier<T> transfer) {
        if (preserving()) return transfer.get();
        return ScopedValue.where(PRESERVE, true).call(transfer::get);
    }

    public static boolean preserving() {
        return PRESERVE.isBound();
    }

    /** Store only what fits. Return the rest to the payer or retain it for recovery. */
    public static int insert(@Nonnull ItemPort port, @Nonnull ItemStack stack, boolean simulate) {
        return preserve(() -> port.insert(stack, simulate));
    }

    /** A paid order can spend only actual, extractable contents. */
    @Nullable
    public static ItemStack extract(@Nonnull ItemPort port, int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return preserveResult(() -> port.extract(max, filter, simulate));
    }
}
