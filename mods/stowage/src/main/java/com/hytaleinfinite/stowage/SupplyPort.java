package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * The serialised nonce reserves a machine output. It is not authority to make an item.
 * Only the live placement that was explicitly armed can hold the corresponding grant.
 */
record SupplyPort(UUID session, String sample, DrawerVending.Grant grant) {
    private static SupplyPort grant(Object placement) {
        return placement instanceof Cabinet store ? store.supplyPort
            : placement instanceof PlacedPack pack ? pack.supplyPort : null;
    }

    private static boolean live(World world, long pos, Object placement, FittingRule rule) {
        var port = grant(placement);
        return port != null && port.session.equals(rule.vending) && rule.seed != null
            && port.sample.equals(rule.seed.getItemId()) && port.grant.live(world, pos, placement);
    }

    static boolean live(ServiceHost host, FittingRule rule) {
        return live(host.world, host.pos, host.placement(), rule);
    }

    static String configure(ServiceHost host, short socket, ItemStack module, FittingRule rule) {
        Object owner = host.placement();
        if (owner == null || (owner instanceof PlacedPack pack ? !PackProtection.editable(pack,host.carry,host.pos)
                : !Linking.allowed(host.carry,host.pos)) || !host.live()) return "Cannot edit this placement.";
        var user = host.carry.player();
        boolean enable = rule.vending == null;
        if (enable && !DrawerVending.plain(rule.seed)) return "Use a plain stackable supply sample.";
        rule.vending = enable ? UUID.randomUUID() : null;
        var changed = rule.write(module);
        host.requireConsent(() -> Supply.permitted(module,user));
        if (changed == null || !host.saveFitting(socket,changed)) return "Fitting changed. Check the seed and your permissions.";
        var lease = enable ? new SupplyPort(rule.vending,rule.seed.getItemId(),new DrawerVending.Grant(user, host.pos, owner)) : null;
        if (owner instanceof Cabinet store) store.supplyPort = lease;
        else ((PlacedPack)owner).supplyPort = lease;
        return enable ? "Pipes can take copies from this placement. Regular cargo stays separate."
            : "Vending off. Normal paid output restored.";
    }

    static ItemStack copy(World world, long pos, Object placement, FittingRule rule, int limit,
                          Predicate<ItemStack> output, Predicate<ItemStack> select, BooleanSupplier current) {
        long policy = FittingProviders.revision();
        if (limit <= 0 || !DrawerVending.plain(rule.seed) || !output.test(rule.seed)
                || !live(world,pos,placement,rule) || !current.getAsBoolean()) return null;
        var offer = rule.seed.withQuantity(Math.min(limit,rule.seed.getItem().getMaxStack()));
        if (!select.test(offer) || policy != FittingProviders.revision() || !DrawerVending.plain(rule.seed)
                || !live(world,pos,placement,rule) || !current.getAsBoolean()) return null;
        return offer;
    }
}
