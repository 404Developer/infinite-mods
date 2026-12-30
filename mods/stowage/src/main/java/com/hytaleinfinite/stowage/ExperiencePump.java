package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import java.util.List;
import static com.hytaleinfinite.stowage.ServiceJob.*;
import static com.hytaleinfinite.stowage.ServiceMode.*;

/** One capsule or one eligible tool per operation. Sign is relative to the personal account. */
final class ExperiencePump {
    private record Version(Object host, ExperienceProvider provider, int goal) {}

    static int delta(ServiceMode mode, int points, int target, ExperienceProvider.Vessel vessel) {
        if (points < 0 || target < 0) return 0;
        if (points > target && (mode == DRAIN || mode == BALANCE))
            return -Math.min(points - target, vessel.capacity() - vessel.points());
        if (points < target && (mode == REFILL || mode == BALANCE))
            return Math.min(target - points, vessel.points());
        return 0;
    }

    static String balance(Carry carry, int level) {
        var provider = ExperienceProvider.current();
        if (provider == null) return "No unique XP provider";
        int n = provider.points(carry.player().getReference());
        if (n < 0 || provider.threshold(level) < 0) return "Account or level unavailable";
        return provider.name() + "    L" + provider.level(n) + " · " + n + " XP    /    Goal " + provider.threshold(level);
    }

    static boolean active(ServiceHost host, Ref<EntityStore> ref) {
        if (ref == null || !ref.isValid()) return false;
        var player = Carry.of(host.world, host.carry.player());
        return player != null && player.player().getReference() == ref && ServiceState.adventure(player) && host.live();
    }

    static ServiceJob plan(ServiceHost host, FittingRule rule, ServiceMode mode, int level, short slot) {
        var provider = ExperienceProvider.current();
        if (provider == null) return stop("One compatible XP provider is required.");
        var ref = host.carry.player().getReference();
        if (!active(host, ref)) return stop("Stand in Adventure mode with access to the host.");
        int n = provider.points(ref);
        int target = provider.threshold(level);
        if (n < 0 || target < 0) return stop("Account or level unavailable.");
        if (mode.liquid()) return ExperienceTank.plan(host, rule, provider, mode, level, n, target);
        if (n == target || (mode == DRAIN || mode == MEND) && n < target || mode == REFILL && n > target)
            return stop("Already at the requested limit.");
        for (short i = 0; i < host.stock.getCapacity(); i++) {
            if (slot >= 0 && i != slot) continue;
            var input = host.usable(i);
            if (input == null || host.units(i) != 1 || !rule.matches(input, host.stock)) continue;
            ItemStack output;
            int change;
            String action;
            if (mode == MEND) {
                if (!PortableTrade.equipment(input)) continue;
                var offer = provider.mend(input, n - target);
                if (offer == null || offer.cost() > n - target) continue;
                change = -offer.cost();
                output = offer.item();
                if (!input.getItemId().equals(output.getItemId()) || input.getMaxDurability() != output.getMaxDurability()
                        || !input.withDurability(output.getDurability()).equals(output)
                        || !(output.getDurability() > input.getDurability()) || output.getDurability() > input.getMaxDurability()) continue;
                action = "Mend · " + (int) input.getDurability() + " → " + (int) output.getDurability() + " durability";
            } else {
                var vessel = provider.inspect(input);
                if (vessel == null) continue;
                change = delta(mode, n, target, vessel);
                if (change == 0) continue;
                int after = vessel.points() - change;
                output = provider.fill(input, after);
                var filled = output == null ? null : provider.inspect(output);
                if (filled == null || filled.points() != after || filled.capacity() != vessel.capacity()) continue;
                action = "Vessel · " + vessel.points() + " → " + after + " XP";
            }
            if (!host.replace(i, output)) return stop("Check slot, locks and input filter.");
            var quote = new Quote(new Version(host.version(), provider, target), i, input, output, List.of(), action,
                "Personal XP    " + n + " → " + (n + change), false);
            return new ServiceJob(quote, () -> active(host, ref) && ExperienceProvider.current() == provider
                && provider.exchange(ref, n, n + change, () -> active(host, ref) && ExperienceProvider.current() == provider
                    && provider.threshold(level) == target && host.save()));
        }
        return stop(mode == MEND ? "No eligible worn gear with Mending." : "No eligible vessel in cargo.");
    }
}
