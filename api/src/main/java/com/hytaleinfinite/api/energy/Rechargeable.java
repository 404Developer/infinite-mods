package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.LongFunction;
import javax.annotation.Nullable;

/**
 * The owner of a powered item defines its capacity, intake rate per service
 * step and how to update its meter. Chargers only commit energy after replacing
 * the exact stack from which this snapshot was made.
 */
public record Rechargeable(long stored, long capacity, long rate, boolean handheld, LongFunction<ItemStack> write) {
    private static final CopyOnWriteArrayList<Function<ItemStack, Rechargeable>> PROVIDERS = new CopyOnWriteArrayList<>();

    public Rechargeable {
        if (stored < 0 || capacity <= 0 || stored > capacity || rate <= 0 || write == null)
            throw new IllegalArgumentException("Invalid charge limits");
    }

    /** Return null from the provider for items belonging to another plugin. */
    public static Runnable register(Function<ItemStack, Rechargeable> provider) {
        PROVIDERS.add(provider);
        return () -> PROVIDERS.remove(provider);
    }

    @Nullable
    public static Rechargeable find(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1) return null;
        for (var provider : PROVIDERS) {
            var charge = provider.apply(stack);
            if (charge != null) return charge;
        }
        return null;
    }

    public long accepts(long offered) {
        return Math.clamp(offered, 0, Math.min(rate, capacity - stored));
    }

    public ItemStack add(long amount) {
        if (amount <= 0 || amount != accepts(amount)) throw new IllegalArgumentException("Charge exceeds intake limit");
        return write.apply(stored + amount);
    }
}
