package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import java.util.function.BooleanSupplier;
import static com.hytaleinfinite.rootstock.EssenceUse.*;

/** Shares the saved reserve and capsule format used by EssenceUse. */
final class PersonalExperience implements ExperienceProvider {
    @Override public String name() { return "Rootstock"; }
    private static final Liquid ESSENCE = new Liquid("Rootstock", 10);
    @Override public Liquid liquid() { return ESSENCE; }
    @Override public int level(int points) { return points < 0 ? -1 : EssenceUse.level(points); }
    @Override public int threshold(int target) {
        return target < 0 || target > 25000 || total(target) > Integer.MAX_VALUE ? -1 : (int) total(target);
    }

    private static boolean live(Ref<EntityStore> actor) {
        if (actor == null || !actor.isValid()) return false;
        var store = actor.getStore();
        if (!store.getExternalData().getWorld().isInThread()) return false;
        var ref = store.getComponent(actor, PlayerRef.getComponentType());
        return ref != null && actor.equals(ref.getReference());
    }

    @Override public int points(Ref<EntityStore> actor) {
        if (!live(actor)) return -1;
        var account = actor.getStore().getComponent(actor, Reserve.type);
        return account == null ? 0 : account.exchanging ? -1 : account.points;
    }

    @Override public boolean exchange(Ref<EntityStore> actor, int expected, int replacement, BooleanSupplier commit) {
        if (expected < 0 || replacement < 0 || expected == replacement || points(actor) != expected) return false;
        var account = reserve(actor);
        if (account.exchanging || account.points != expected) return false;
        account.exchanging = true;
        account.points = replacement;
        boolean done = false;
        try {
            done = commit.getAsBoolean();
            return done;
        } finally {
            if (!done) account.points = expected;
            account.exchanging = false;
        }
    }

    private static ItemStack capsuleAt(int amount) {
        if (amount == CAPACITY) return new ItemStack(FULL);
        var empty = new ItemStack(EMPTY);
        return amount == 0 ? empty : empty.withMetadata(Grafts.CHARGE, "Experience=" + amount);
    }

    @Override public Vessel inspect(ItemStack item) {
        if (ItemStack.isEmpty(item) || item.getQuantity() != 1
                || !EMPTY.equals(item.getItemId()) && !FULL.equals(item.getItemId())) return null;
        int value = capsule(item);
        return value < 0 || value > CAPACITY || !capsuleAt(value).equals(item) ? null : new Vessel(value, CAPACITY);
    }

    @Override public ItemStack fill(ItemStack item, int amount) {
        return amount < 0 || amount > CAPACITY || inspect(item) == null ? null : capsuleAt(amount);
    }

    @Override public Repair mend(ItemStack item, int budget) {
        return repair(item, budget);
    }

    static Repair repair(ItemStack item, int budget) {
        if (budget <= 0 || ItemStack.isEmpty(item) || item.getQuantity() != 1 || Grafts.rank(item, "Mending") <= 0) return null;
        double gain = Math.min(budget * 2.0, item.getMaxDurability() - item.getDurability());
        return Double.isFinite(gain) && gain > 0
            ? new Repair(item.withDurability(item.getDurability() + gain), (int) Math.ceil(gain * .5)) : null;
    }
}
