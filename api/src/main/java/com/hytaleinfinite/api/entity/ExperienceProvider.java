package com.hytaleinfinite.api.entity;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

/**
 * Optional access to an existing personal experience system. Call on the player's world thread.
 * A provider owns the level curve, the meaning of a charged item and equipment eligibility.
 * Never interchange currencies. If several providers are active the default lookup is disabled.
 */
public interface ExperienceProvider {
    String name();
    /** Negative if the account cannot be used. */
    int points(Ref<EntityStore> player);
    int level(int points);
    /** Points at the beginning of the level, or -1 for an unsupported target. */
    int threshold(int level);

    /**
     * Compare the live balance and reserve the change before calling the synchronous inventory commit once.
     * Restore the balance if the commit returns false or throws. A failed commit must leave its own
     * inventory unchanged. No world changes or recursive account transactions during this callback.
     */
    boolean exchange(Ref<EntityStore> player, int expected, int replacement, BooleanSupplier commit);

    /** A single, valid vessel. Return null for unsupported, stacked or malformed items. */
    record Vessel(int points, int capacity) {
        public Vessel {
            if (capacity <= 0 || points < 0 || points > capacity) throw new IllegalArgumentException();
        }
    }
    @Nullable Vessel inspect(ItemStack item);
    /** Return an updated vessel without modifying the original, or null if the change is unsafe. */
    @Nullable ItemStack fill(ItemStack item, int points);

    record Repair(ItemStack item, int cost) {
        public Repair {
            if (ItemStack.isEmpty(item) || cost <= 0) throw new IllegalArgumentException();
        }
    }
    /** A preview that spends at most the requested amount, or null if ineligible. */
    @Nullable Repair mend(ItemStack item, int budget);

    static Runnable register(ExperienceProvider provider) {
        Registry.entries.add(Objects.requireNonNull(provider));
        return () -> Registry.entries.remove(provider);
    }

    @Nullable static ExperienceProvider current() {
        var all = Registry.entries.toArray(ExperienceProvider[]::new);
        return all.length == 1 ? all[0] : null;
    }

    final class Registry {
        private Registry() {}
        private static final CopyOnWriteArrayList<ExperienceProvider> entries = new CopyOnWriteArrayList<>();
    }
}
