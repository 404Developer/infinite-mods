package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.freight.Freight.*;

/** A world-thread snapshot of loaded, linked stores. Orders always take a fresh snapshot. */
final class StockNetwork {
    private StockNetwork() {}

    private record Store(long link, long machine, Freight packager, long inventory, ItemPort stock) {}
    private record Pick(ItemStack example, int amount) {}
    record Dispatch(int items, int boxes, String problem, @Nullable ItemStack missing) {
        Dispatch(String problem) { this(0, 0, problem, null); }
    }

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

    /** Stack quantity is the only part of the sample that may differ. */
    static boolean matches(ItemStack example, ItemStack held) {
        return Parcel.packable(held) && example.getItemId().equals(held.getItemId())
            && example.equals(held.withQuantity(example.getQuantity()));
    }

    static int count(ItemPort stock, ItemStack example) {
        int[] count = {0};
        stock.extract(1, held -> {
            if (matches(example, held)) count[0] = sum(count[0], held.getQuantity());
            return false;
        }, true);
        return count[0];
    }

    /** Two different faces, filters or vault sections may draw on the same stock. */
    static boolean sameStore(World world, long a, long b) {
        if (a == b) return true;
        if (!FreightSystem.loaded(world, a) || !FreightSystem.loaded(world, b)) return false;
        ItemVault first = ItemVault.at(world, x(a), y(a), z(a));
        if (first == null) return false;
        ItemVault second = ItemVault.at(world, x(b), y(b), z(b));
        return second != null && first.reading() == second.reading();
    }

    /** Identical stacks in different slots can share one parcel slot. */
    private static final class Batch {
        final Store store;
        final List<Pick> picks = new ArrayList<>();

        Batch(Store store) {
            this.store = store;
        }

        int plan(ItemStack example, int needed) {
            int found = Math.min(count(store.stock, example), needed);
            if (found > 0) picks.add(new Pick(example, found));
            return found;
        }

        boolean take(World world) {
            if (!store.packager.ready() || FreightSystem.at(world, store.machine) != store.packager) return false;
            for (Pick pick : picks) {
                int left = pick.amount;
                while (left > 0) {
                    var withdrawn = store.stock.extract(left, stack -> matches(pick.example, stack), false);
                    if (ItemStack.isEmpty(withdrawn)) return false;
                    Parcel.combine(store.packager.cargo, withdrawn);
                    FreightSystem.changed(world, store.machine);
                    if (!matches(pick.example, withdrawn) || withdrawn.getQuantity() > left) return false;
                    left -= withdrawn.getQuantity();
                }
            }
            return true;
        }
    }

    static void request(World world, long pos, Freight requester) {
        List<ItemStack> lines = requester.orderLines();
        if (lines.isEmpty()) {
            requester.blocked = "Choose an item";
            return;
        }
        Dispatch result = send(world, pos, requester.network(), requester.address(), lines, null);
        if (result.items > 0) requester.start();
        else requester.blocked = ShoppingListUse.paper(requester.sample()) && result.missing != null
            ? "Short " + Format.items(result.missing) : result.problem;
    }

    /**
     * A shopping list and a Requester demand the entire order. A gauge can use a smaller
     * shipment and request the next batch once the previous one has reached its store.
     */
    static Dispatch send(World world, long pos, int network, int address, List<ItemStack> lines,
                         @Nullable StockTicket ticket) {
        if (lines.isEmpty() || !ShoppingListUse.valid(lines)) return new Dispatch("Check the list");
        var sources = stores(world, pos, network, true);
        var batches = new LinkedHashMap<Long, Batch>();
        int total = 0;
        for (ItemStack line : lines) {
            int needed = line.getQuantity();
            var used = new HashSet<Long>();
            for (Store store : sources) {
                if (used.contains(store.inventory)
                    || ticket != null && sameStore(world, store.inventory, ticket.destination())) continue;
                Batch batch = batches.computeIfAbsent(store.machine, ignored -> new Batch(store));
                if (batch.picks.size() >= Parcel.SLOTS) continue;
                int reserved = batch.plan(line, needed);
                if (reserved > 0) {
                    used.add(store.inventory);
                    needed -= reserved;
                    total += reserved;
                }
                if (needed == 0) break;
            }
            if (needed > 0 && (ticket == null || total == 0)) {
                return new Dispatch(0, 0, "Stock short or busy", line.withQuantity(needed));
            }
        }
        // No source moves until every line fits. Leave withdrawals as saved loose cargo
        // on any mismatch. The Packagers then return them through their rear faces.
        int suppliers = (int) batches.values().stream().filter(batch -> !batch.picks.isEmpty()).count();
        if (suppliers > OrderLabel.CAPACITY) return new Dispatch("Use fewer suppliers");
        UUID order = ticket == null ? UUID.randomUUID() : ticket.id();
        var boxes = new LinkedHashMap<Store, ItemStack>();
        for (Batch batch : batches.values()) {
            if (batch.picks.isEmpty()) continue;
            if (!batch.take(world)) return new Dispatch("Supply changed");
            ItemStack box = Parcel.seal(batch.store.packager.cargo, address);
            if (box == null) return new Dispatch("Cannot seal");
            if (ticket != null) {
                box = ticket.attach(box);
                if (box == null) return new Dispatch("Cannot label");
            }
            box = new OrderLabel(order, boxes.size() + 1, suppliers).attach(box);
            if (box == null) return new Dispatch("Cannot label");
            boxes.put(batch.store, box);
        }
        boxes.forEach((store, box) -> {
            FreightSystem.dispatch(world, store.machine, store.packager, box);
            Freight link = FreightSystem.at(world, store.link);
            if (link != null) {
                link.start();
                FreightSystem.changed(world, store.link);
            }
        });
        return new Dispatch(total, boxes.size(), "", null);
    }
}
