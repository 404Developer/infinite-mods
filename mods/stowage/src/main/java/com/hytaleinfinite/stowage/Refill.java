package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Remember the exact variant last seen in each belt slot for this session only.
 * The player's inventory, never this hint, decides whether there is space. */
final class Refill {
    static final int POCKETS = 10, HAND = 11;
    private final Map<PlayerRef, ItemStack[]> previous = Collections.synchronizedMap(new WeakHashMap<>());

    static String destination(int slot) {
        return switch (slot) {
            case 0 -> "Automatic";
            case POCKETS -> "Pockets";
            case HAND -> "Active hand";
            default -> "Hotbar " + slot;
        };
    }

    static String hint(FittingRule rule) {
        var targets = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            int slot = rule.refillSlot(i);
            if (slot == 0) continue;
            targets.append(i + 1).append('→').append(slot == POCKETS ? "P" : slot == HAND ? "H" : slot).append("  ");
            if (targets.length() > 32) return targets + "…";
        }
        return targets.isEmpty() ? "Right-click a sample to choose its slot." : targets.toString();
    }

    void observe(Carry carry) {
        var bar = carry.bar();
        var history = previous.get(carry.player());
        if (history == null || history.length != bar.getCapacity()) {
            history = new ItemStack[bar.getCapacity()];
            previous.put(carry.player(), history);
        }
        for (short i = 0; i < history.length; i++) {
            var item = bar.getItemStack(i);
            if (ItemStack.isEmpty(item)) continue;
            history[i] = Cargo.automatic(item) ? item : null;
            if (history[i] == null) continue;
            // Moving a stack from an earlier slot supersedes that old hint.
            // Never favour a long-empty slot over the one just exhausted.
            for (short j = 0; j < history.length; j++) {
                if (i != j && Cargo.same(history[j], item)) history[j] = null;
            }
        }
    }

    void forget(PlayerRef player) { previous.remove(player); }

    private static Slot find(ItemContainer container, ItemStack sample, boolean empty) {
        for (short i = 0; i < container.getCapacity(); i++) {
            var item = container.getItemStack(i);
            if (empty ? ItemStack.isEmpty(item) : Cargo.same(item, sample))
                return new Slot(container, i);
        }
        return null;
    }

    private Slot choose(Carry carry, ItemStack sample, int mode) {
        var bar = carry.bar();
        if (mode == HAND) return carry.active() < 0 ? null : carry.hand();
        if (mode == POCKETS) {
            var found = find(carry.pockets(), sample, false);
            return found != null ? found : find(carry.pockets(), sample, true);
        }
        if (mode > 0) return mode <= bar.getCapacity() ? new Slot(bar, (short)(mode - 1)) : null;
        var current = find(bar, sample, false);
        if (current != null) return current;
        var history = previous.get(carry.player());
        if (history != null) for (short i = 0; i < Math.min(history.length, bar.getCapacity()); i++)
            if (Cargo.same(history[i], sample) && ItemStack.isEmpty(bar.getItemStack(i))) return new Slot(bar, i);
        if (Cargo.count(carry.pockets(), sample) > 0) return null;
        return find(bar, sample, true);
    }

    /** Every source edit is encoded and paid before a belt or pocket is credited.
     * Re-read both slots between callbacks, including a claim change at the placed source. */
    int tick(Carry carry, Slot source, PlacedPack placed, long pos) {
        var before = source.get();
        if (!Pack.hasModule(before, k -> k == Fitting.REFILL)) return 0;
        BooleanSupplier permitted = placed == null ? () -> carry.owns(source)
            : () -> placed.live(carry.world(), pos, null, carry.player().getUuid());
        if (!permitted.getAsBoolean() || source.get() != before) return 0;
        var bag = Pack.read(before);
        if (bag == null) return 0;
        var rule = Fitting.REFILL.active(bag.sockets());
        // A packing-list quantity alone is not an instruction to withdraw.
        // Old unconfigured modules keep the manual control until sampled.
        if (rule == null || rule.samples.isEmpty() || rule.deny || rule.mode == FittingRule.Mode.STOCK) return 0;
        int total = 0;
        for (short i = 0; i < rule.samples.getCapacity(); i++) {
            var sample = rule.samples.getItemStack(i);
            if (!Cargo.automatic(sample) || !source.releases(sample) || !rule.matches(sample, bag.items())) continue;
            int mode = rule.refillSlot(i);
            var target = choose(carry, sample, mode);
            if (target == null || target.equals(source)) continue;
            var shown = target.get();
            boolean empty = ItemStack.isEmpty(shown);
            if (!empty && !Cargo.same(shown, sample)) continue;
            int amount = empty ? 0 : shown.getQuantity();
            int available = mode == POCKETS ? Cargo.count(carry.pockets(), sample) : amount;
            int moved = bag.refill(sample, available);
            if (moved <= 0) continue;
            var written = bag.write(before);
            if (written == null || !permitted.getAsBoolean() || target.get() != shown
                    || !source.replace(before, written)) break;
            boolean paid = permitted.getAsBoolean() && source.get() == written && target.get() == shown;
            var after = sample.withQuantity(amount + moved);
            boolean applied = paid && (empty
                ? target.container().setItemStackForSlot(target.index(), after, true).succeeded()
                : target.replace(shown, after));
            if (!applied && !source.replace(written, before)) carry.recover(sample.withQuantity(moved));
            if (placed != null) BlockEntities.markChanged(carry.world(), x(pos), y(pos), z(pos));
            if (!applied) break;
            carry.changed(source, before, written);
            total += moved;
            if (source.get() != written) break;
            before = written;
        }
        return total;
    }
}
