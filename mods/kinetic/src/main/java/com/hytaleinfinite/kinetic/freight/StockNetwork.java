package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.freight.Freight.*;

/** A world-thread snapshot of loaded, linked stores. Orders always take a fresh snapshot. */
final class StockNetwork {
    private StockNetwork() {}

    private record Store(long link, long machine, Freight packager, long inventory, ItemPort stock) {}
    private record Pick(Store store, int amount) {}

    private static List<Store> stores(World world, long origin, int network, boolean ordering) {
        List<Store> stores = new ArrayList<>();
        var vaults = new IdentityHashMap<Object, Long>();
        for (long pos : FreightSystem.nearby(world, origin, LINK)) {
            Freight link = FreightSystem.at(world, pos);
            if (link == null || link.paused() || link.network() != network) {
                continue;
            }
            long machine = BlockPos.offset(pos, Direction.DOWN);
            Freight packager = FreightSystem.at(world, machine);
            if (packager == null || packager.kind() != PACKAGER || ordering && !packager.ready()) {
                continue;
            }
            Direction back = FreightSystem.front(world, machine).opposite();
            ItemPort source = FreightSystem.adjacent(world, machine, back);
            if (source == null || !source.canExtract()) {
                continue;
            }
            long stock = BlockPos.offset(machine, back);
            long base = source.storageBase(Blocks.base(world, x(stock), y(stock), z(stock)));
            if (!FreightSystem.loaded(world, base) || SupplyCrate.at(world, x(base), y(base), z(base)) != null) {
                continue;
            }
            // The joined vault shares one cached reading across all sections until its next change.
            // Compare by identity here so two separate equally full vaults still count independently.
            ItemVault section = ItemVault.at(world, x(base), y(base), z(base));
            long inventory = section == null ? base : vaults.computeIfAbsent(section.reading(), ignored -> base);
            stores.add(new Store(pos, machine, packager, inventory, source));
        }
        return stores;
    }

    static List<Stock> ledger(World world, long origin, int network) {
        var inventories = new HashMap<Long, Map<ItemStack, Integer>>();
        for (Store store : stores(world, origin, network, false)) {
            // Filters can expose overlapping sets of slots. Count every equal stack within a
            // single view, then take the union of views of each physical inventory.
            var visible = new HashMap<ItemStack, Integer>();
            // Reject every stack to walk the extractable slots, including metadata variants.
            store.stock.extract(1, stack -> {
                if (Parcel.packable(stack)) {
                    visible.merge(stack, stack.getQuantity(), StockNetwork::sum);
                }
                return false;
            }, true);
            var inventory = inventories.computeIfAbsent(store.inventory, ignored -> new HashMap<>());
            visible.forEach((stack, count) -> inventory.merge(stack, count, Math::max));
        }
        var amounts = new TreeMap<String, Integer>();
        inventories.values().forEach(items -> items.forEach((stack, count) ->
            amounts.merge(stack.getItemId(), count, StockNetwork::sum)));
        return amounts.entrySet().stream().map(e -> new Stock(e.getKey(), e.getValue())).toList();
    }

    private static int sum(int a, int b) {
        return Math.clamp((long) a + b, 0, Integer.MAX_VALUE);
    }

    /** At most nine source stacks can fit in one dispatch. Count the exact variant, including wear. */
    private static int available(ItemPort stock, Predicate<ItemStack> matches) {
        class Count implements Predicate<ItemStack> {
            int slots, quantity;

            @Override public boolean test(ItemStack stack) {
                if (slots < Parcel.SLOTS && matches.test(stack)) {
                    slots++;
                    quantity += Math.min(Parcel.LIMIT, stack.getQuantity());
                }
                return false;
            }
        }
        var count = new Count();
        stock.extract(1, count, true);
        return count.quantity;
    }

    static void request(World world, long pos, Freight requester) {
        ItemStack sample = requester.sample();
        if (sample == null) {
            requester.blocked = "Choose an item";
            return;
        }
        Predicate<ItemStack> matches = stack -> Parcel.packable(stack) && sample.getItemId().equals(stack.getItemId())
            && sample.equals(stack.withQuantity(sample.getQuantity()));
        int needed = sample.getQuantity();
        var plan = new ArrayList<Pick>();
        var used = new HashSet<Long>();
        for (Store store : stores(world, pos, requester.network(), true)) {
            if (used.contains(store.inventory)) {
                continue;
            }
            int count = Math.min(needed, available(store.stock, matches));
            if (count > 0) {
                // A nearer filter that rejects this exact variant must not hide a valid route.
                used.add(store.inventory);
                plan.add(new Pick(store, count));
                needed -= count;
            }
            if (needed == 0) {
                break;
            }
        }
        if (needed > 0) {
            requester.blocked = "Stock short or busy";
            return;
        }
        // Keep every withdrawal loose until the entire order has been verified. If a port supplies
        // less than advertised, the packagers return the loose stacks through their rear outputs.
        var boxes = new ArrayList<ItemStack>(plan.size());
        for (Pick pick : plan) {
            Store store = pick.store;
            int held = FreightSystem.collect(world, store.machine, store.packager, store.stock, matches, pick.amount);
            ItemStack sealed = held == pick.amount ? Parcel.seal(store.packager.cargo, requester.address()) : null;
            if (sealed == null) {
                requester.blocked = "Supply changed";
                return;
            }
            boxes.add(sealed);
        }
        for (int i = 0; i < plan.size(); i++) {
            Store store = plan.get(i).store;
            FreightSystem.dispatch(world, store.machine, store.packager, boxes.get(i));
            Freight link = FreightSystem.at(world, store.link);
            if (link != null) {
                link.start();
                FreightSystem.changed(world, store.link);
            }
        }
        requester.start();
    }
}
