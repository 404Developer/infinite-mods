package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Objects;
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
    static final String SHORTAGE = "Stock short or busy";

    private record Store(long link, long machine, Freight packager, long inventory, ItemPort stock, boolean endless) {
        int available(ItemStack example) {
            int offered = count(stock, example);
            return endless && offered > 0 ? Integer.MAX_VALUE : offered;
        }
    }
    private record Pick(ItemPort source, ItemStack example, int amount, int group) {}
    record Dispatch(int items, int boxes, String problem, @Nullable ItemStack missing) {
        Dispatch(String problem) { this(0, 0, problem, null); }
    }

    // Published 0.9.0 API jars predate physical source enumeration.
    private static final boolean HAS_SOURCES = java.util.Arrays.stream(ItemPort.class.getMethods())
        .anyMatch(method -> method.getName().equals("stockSources") && method.getParameterCount() == 0);

    static List<ItemPort> sources(ItemPort stock) {
        return HAS_SOURCES ? stock.stockSources() : List.of(stock);
    }

    private static List<Store> stores(World world, long origin, int network, @Nullable Demand ordering, @Nullable StockMarket gauge) {
        return stores(world, origin, network, ordering, gauge, FreightSystem.nearby(world, origin, LINK));
    }

    private static List<Store> stores(World world, long origin, int network, @Nullable Demand ordering,
                                       @Nullable StockMarket gauge, long[] candidates) {
        List<Store> stores = new ArrayList<>();
        Freight sourceLink = FreightSystem.at(world, origin);
        if (gauge == null && sourceLink == null) gauge = StockMarket.at(world, x(origin), y(origin), z(origin));
        UUID owner = sourceLink != null ? sourceLink.owner() : gauge != null && gauge.locked ? gauge.owner : null;
        if (gauge != null && gauge.locked && owner == null) return stores;
        UUID group = sourceLink != null ? sourceLink.group : gauge == null ? null : gauge.group;
        var inventories = new IdentityHashMap<Object, Long>();
        int range = owner == null ? KineticSettings.current().publicStockRange() : 0;
        for (long pos : candidates) {
            if (range > 0 && FreightSystem.distanceSquared(origin, pos) > (long) range * range) continue;
            Freight link = FreightSystem.at(world, pos);
            if (link == null || link.paused() || link.network() != network || !Objects.equals(link.owner(), owner)
                    || !Objects.equals(group, link.group)) {
                continue;
            }
            var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
            Direction support = Direction.of(Blocks.rotate(rotation, 0, -1, 0));
            if (support == null) continue;
            long machine = BlockPos.offset(pos, support);
            Freight packager = FreightSystem.at(world, machine);
            if (packager == null || packager.kind() != PACKAGER
                    || packager.locked() && !Objects.equals(owner, packager.owner())
                    || ordering != null && !packager.acceptsOrders(ordering)) {
                continue;
            }
            Direction back = FreightSystem.front(world, machine).opposite();
            ItemPort source = FreightSystem.adjacent(world, machine, back, true);
            if (source == null || !source.canExtract()) {
                continue;
            }
            long stock = BlockPos.offset(machine, back);
            long adjacent = Blocks.base(world, x(stock), y(stock), z(stock));
            long base = source.storageBase(adjacent);
            if (!FreightSystem.loaded(world, base)) continue;
            var crate = SupplyCrate.at(world, x(base), y(base), z(base));
            if (crate != null && !crate.listed()) continue;
            StockDirectory.remember(world, pos, link, machine, base);
            for (var part : sources(source)) {
                long physical = part == source ? base : part.storageBase(adjacent);
                if (physical == machine || !FreightSystem.loaded(world, physical) || part != source && !part.canExtract()) continue;
                var supply = physical == base ? crate : SupplyCrate.at(world, x(physical), y(physical), z(physical));
                if (supply != null && !supply.listed()) continue;
                // A controller and a neighbouring direct link can expose the same physical tray.
                var shared = ParcelHandlers.identity(world, physical);
                long inventory = shared == null ? physical : inventories.computeIfAbsent(shared, ignored -> physical);
                stores.add(new Store(pos, machine, packager, inventory, part, supply != null));
            }
        }
        // Stable sort keeps distance and position as the tie-breaks within one priority.
        if (ordering != null) stores.sort(Comparator.comparingInt(s -> FreightSystem.at(world, s.link).priority()));
        return stores;
    }

    static List<Stock> ledger(World world, long origin, int network) {
        var amounts = new TreeMap<String, Integer>();
        for (Offer offer : offers(world, origin, network)) {
            amounts.merge(offer.sample().getItemId(), offer.count(), StockNetwork::sum);
        }
        return amounts.entrySet().stream().map(e -> new Stock(e.getKey(), e.getValue())).toList();
    }

    static List<Offer> offers(World world, long origin, int network) {
        var amounts = new LinkedHashMap<ItemStack, Integer>();
        for (var item : local(world, origin, network, FreightSystem.nearby(world, origin, LINK)))
            amounts.put(item.sample(), item.count());
        var source = FreightSystem.at(world, origin);
        if (source != null && source.network() == network) {
            for (var peer : WorldStock.others(world, source)) {
                for (var item : peer.offers()) amounts.merge(item.sample(), item.count(), StockNetwork::sum);
            }
        }
        return amounts.entrySet().stream().map(e -> new Offer(e.getKey(), e.getValue())).toList();
    }

    static List<Offer> local(World world, long origin, int network, long[] candidates) {
        var inventories = new HashMap<Long, Map<ItemStack, Integer>>();
        for (Store store : stores(world, origin, network, null, null, candidates)) {
            // Filters can expose overlapping sets of slots. Count every equal stack within a
            // single view, then take the union of views of each physical inventory.
            var visible = new HashMap<ItemStack, Integer>();
            // Reject every stack to walk the extractable slots, including metadata variants.
            StockTransfer.extract(store.stock, 1, stack -> {
                if (Parcel.packable(stack)) {
                    visible.merge(stack.withQuantity(1), store.endless ? Integer.MAX_VALUE : stack.getQuantity(), StockNetwork::sum);
                }
                return false;
            }, true);
            var inventory = inventories.computeIfAbsent(store.inventory, ignored -> new HashMap<>());
            visible.forEach((stack, count) -> inventory.merge(stack, count, Math::max));
        }
        var amounts = new LinkedHashMap<ItemStack, Integer>();
        inventories.values().forEach(items -> items.forEach((stack, count) ->
            amounts.merge(stack, count, StockNetwork::sum)));
        return amounts.entrySet().stream().map(e -> new Offer(e.getKey(), e.getValue())).toList();
    }

    /** Multiple views through different filters may expose the same physical stack. */
    static int count(World world, long pos, int network, ItemStack sample) {
        return count(world, pos, network, sample, null);
    }

    static int count(World world, long pos, int network, ItemStack sample, @Nullable StockMarket gauge) {
        var totals = new HashMap<Long, Integer>();
        for (Store store : stores(world, pos, network, null, gauge)) {
            totals.merge(store.inventory, store.available(sample), Math::max);
        }
        return totals.values().stream().reduce(0, StockNetwork::sum);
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
        StockTransfer.extract(stock, 1, held -> {
            if (matches(example, held)) count[0] = sum(count[0], held.getQuantity());
            return false;
        }, true);
        return count[0];
    }

    /** Two different faces, filters or vault sections may draw on the same stock. */
    static boolean sameStore(World world, long a, long b) {
        if (a == b) return true;
        if (!FreightSystem.loaded(world, a) || !FreightSystem.loaded(world, b)) return false;
        var first = ParcelHandlers.identity(world, a);
        return first != null && first == ParcelHandlers.identity(world, b);
    }

    /** The nine slots of one shipment group fit one reunited parcel. Split before withdrawal
     * and share a slot across suppliers of the same item, including tools that stack to one. */
    private static final class Plan {
        List<String> pattern = List.of();
        final Map<Long, Batch> batches = new LinkedHashMap<>();
        final Demand demand;

        Plan(Demand demand) { this.demand = demand; }
        int slots;
        int space;

        void reserve(Store store, ItemStack line, int amount) {
            var batch = batches.computeIfAbsent(store.machine, ignored -> new Batch(store));
            while (amount > 0) {
                if (space == 0) {
                    slots++;
                    space = Math.min(Parcel.LIMIT, line.getItem().getMaxStack());
                }
                int n = Math.min(amount, space);
                batch.picks.add(new Pick(store.stock, line.withQuantity(1), n, (slots - 1) / Parcel.SLOTS));
                space -= n;
                amount -= n;
            }
        }

        Dispatch ship(World world, String address, int total, @Nullable StockTicket ticket, String product) {
            int count = Math.ceilDiv(slots, Parcel.SLOTS);
            if (count == 0) return new Dispatch(SHORTAGE);
            int[] suppliers = new int[count];
            var ids = new UUID[count];
            for (int i = 0; i < count; i++) ids[i] = i == 0 && ticket != null ? ticket.id() : UUID.randomUUID();
            for (var batch : batches.values()) {
                int previous = -1, packages = 0;
                for (var pick : batch.picks) {
                    if (previous != pick.group && ++packages > 100) return new Dispatch("Use smaller quantities");
                    if (previous != pick.group && ++suppliers[pick.group] > OrderLabel.CAPACITY)
                        return new Dispatch("Use fewer suppliers");
                    previous = pick.group;
                }
            }

            for (var batch : batches.values()) {
                if (!batch.store.packager.acceptsOrders(demand)) return new Dispatch(SHORTAGE);
            }
            for (var batch : batches.values()) batch.store.packager.reserving = true;
            try {
                return withdraw(world, address, total, ticket, product, ids, suppliers);
            } finally {
                for (var batch : batches.values()) batch.store.packager.reserving = false;
            }
        }

        private Dispatch withdraw(World world, String address, int total, @Nullable StockTicket ticket,
                                  String product, UUID[] ids, int[] suppliers) {
            // No source moves until all requested lines and group sizes have been checked.
            // A port changing during withdrawal leaves real, saved loose cargo for return.
            int[] part = new int[ids.length];
            int boxes = 0;
            for (var batch : batches.values()) {
                if (!batch.take(world)) return new Dispatch("Supply changed");
                for (var entry : batch.groups.entrySet()) {
                    int i = entry.getKey();
                    ItemStack box = Parcel.seal(entry.getValue(), address);
                    if (box == null) return new Dispatch("Cannot seal");
                    if (ticket != null) {
                        box = ticket.attach(box);
                        if (box == null) return new Dispatch("Cannot label");
                    }
                    box = new OrderLabel(ids[i], ++part[i], suppliers[i], product, pattern).attach(box);
                    if (box == null) return new Dispatch("Cannot label");
                    batch.boxes.add(box);
                    boxes++;
                }
            }
            for (var batch : batches.values()) {
                var store = batch.store;
                FreightSystem.append(world, store.machine, store.packager, batch.prefix, batch.boxes);
                Freight link = FreightSystem.at(world, store.link);
                if (link != null) {
                    link.start();
                    FreightSystem.changed(world, store.link);
                }
            }
            return new Dispatch(total, boxes, "", null);
        }
    }

    private static final class Batch {
        final Store store;
        final List<Pick> picks = new ArrayList<>();
        final Map<Integer, List<ItemStack>> groups = new LinkedHashMap<>();
        final List<ItemStack> boxes = new ArrayList<>();

        int prefix;

        Batch(Store store) { this.store = store; }

        boolean take(World world) {
            if (FreightSystem.at(world, store.machine) != store.packager) return false;
            prefix = store.packager.cargo.size();
            for (Pick pick : picks) {
                var group = groups.computeIfAbsent(pick.group, ignored -> new ArrayList<>());
                int left = pick.amount;
                while (left > 0) {
                    var withdrawn = StockTransfer.extract(pick.source, left, stack -> matches(pick.example, stack), false);
                    if (ItemStack.isEmpty(withdrawn)) return false;
                    Parcel.combine(store.packager.cargo, withdrawn);
                    FreightSystem.changed(world, store.machine);
                    if (!matches(pick.example, withdrawn) || withdrawn.getQuantity() > left) return false;
                    Parcel.combine(group, withdrawn);
                    left -= withdrawn.getQuantity();
                }
            }
            return true;
        }
    }

    private static final class Supply {
        final Store store;
        int remaining;

        Supply(Store store, int amount) {
            this.store = store;
            this.remaining = amount;
        }
    }

    /** Never mix the end of one craft with the start of the next. Each group receives a distinct assembly label. */
    static Dispatch crafts(World world, long pos, StockMarket gauge, String address, List<ItemStack> lines,
                           String product, int wanted) {
        return crafts(world, pos, gauge.network, address, lines, product, wanted, gauge, Demand.RESTOCK, true);
    }

    static Dispatch crafts(World world, long pos, int network, String address, CraftOrder order, Demand demand, boolean partial) {
        return crafts(world, pos, network, address, order.unit(), order.product(), order.count(), null, demand, partial);
    }

    private static Dispatch crafts(World world, long pos, int network, String address, List<ItemStack> lines,
                                   String product, int wanted, @Nullable StockMarket gauge, Demand demand, boolean partial) {
        if (wanted < 1 || gauge != null && product.isEmpty() || lines.isEmpty() || !ShoppingListUse.valid(lines))
            return new Dispatch("Check the ingredient list");
        // Resolve each source before reserving any stock. One missing route rejects the entire order.
        var networks = new java.util.IdentityHashMap<StockMarket, List<Store>>();
        int sets = Math.min(100, wanted);
        int units = 0;
        var stocks = new ArrayList<List<Supply>>();
        for (var line : lines) {
            StockMarket origin = gauge;
            long location = pos;
            if (gauge != null) for (var route : gauge.routes) {
                if (!matches(line, route.item())) continue;
                origin = route.source(world, pos, gauge);
                if (origin == null) return new Dispatch("Check ingredient gauge");
                location = route.block(world);
                break;
            }
            var sources = networks.get(origin);
            if (sources == null) {
                sources = stores(world, location, origin == null ? network : origin.network, demand, origin);
                networks.put(origin, sources);
            }
            var suppliers = new ArrayList<Supply>();
            var used = new HashSet<Long>();
            int total = 0;
            for (var store : sources) {
                if (used.contains(store.inventory)) continue;
                int count = store.available(line);
                if (count <= 0) continue;
                used.add(store.inventory);
                suppliers.add(new Supply(store, count));
                total = sum(total, count);
                if (total / line.getQuantity() >= sets) break;
            }
            sets = Math.min(sets, total / line.getQuantity());
            if (sets == 0 || !partial && sets < wanted) return new Dispatch(SHORTAGE);
            stocks.add(suppliers);
            units += line.getQuantity();
        }

        var plan = new Plan(demand);
        if (gauge == null || gauge.stamped()) {
            plan.pattern = com.hytaleinfinite.kinetic.crafting.CraftingGrid.pattern(product, lines);
        }
        for (int craft = 0; craft < sets; craft++) {
            plan.slots = craft * Parcel.SLOTS;
            for (int i = 0; i < lines.size(); i++) {
                var line = lines.get(i);
                plan.space = 0;
                int needed = line.getQuantity();
                for (var supply : stocks.get(i)) {
                    int take = Math.min(needed, supply.remaining);
                    if (take <= 0) continue;
                    plan.reserve(supply.store, line, take);
                    supply.remaining -= take;
                    needed -= take;
                    if (needed == 0) break;
                }
            }
        }
        return plan.ship(world, address, sets * units, null, product);
    }

    static void request(World world, long pos, Freight requester) {
        requester.lastSuccess = false;
        List<ItemStack> lines = requester.orderLines();
        if (lines.isEmpty()) {
            requester.blocked = "Choose an item";
            return;
        }
        String address = requester.destination();
        var recipe = CraftOrder.read(requester.sample());
        if (recipe != null) {
            recipe = recipe.stocked(offers(world, pos, requester.network()));
            lines = recipe.lines();
        }
        Dispatch local = recipe == null ? send(world, pos, requester.network(), address, lines, null, "", requester.partial)
            : crafts(world, pos, requester.network(), address, recipe, Demand.REQUESTER, requester.partial);
        WorldStock.fallback(world, pos, requester, address, lines, requester.partial, local, recipe).thenAccept(result -> {
            if (FreightSystem.at(world, pos) != requester) return;
            if (result.items > 0) {
                requester.lastSuccess = true;
                requester.start();
            } else requester.blocked = ShoppingListUse.paper(requester.sample()) && result.missing != null
                ? "Short " + Format.items(result.missing) : result.problem;
            FreightSystem.changed(world, pos);
        });
    }

    static Dispatch send(World world, long pos, int network, String address, List<ItemStack> lines,
                         @Nullable StockTicket ticket) {
        return send(world, pos, network, address, lines, ticket, "");
    }

    static Dispatch send(World world, long pos, int network, String address, List<ItemStack> lines,
                         @Nullable StockTicket ticket, String product) {
        return send(world, pos, network, address, lines, ticket, product, ticket != null);
    }

    static Dispatch send(World world, long pos, int network, String address, List<ItemStack> lines,
                         @Nullable StockTicket ticket, String product, boolean partial) {
        return send(world, pos, network, address, lines, ticket, product, partial, null);
    }

    static Dispatch send(World world, long pos, int network, String address, List<ItemStack> lines,
                         @Nullable StockTicket ticket, String product, boolean partial, @Nullable StockMarket gauge) {
        if (ticket != null) {
            // An exact-variant restock request can span all nine slots, including metadata-bearing tools.
            if (lines.size() != 1) return new Dispatch("Check the sample");
            var line = lines.getFirst();
            if (!Parcel.packable(line.withQuantity(1)) || line.getQuantity() < 1
                    || line.getQuantity() > Parcel.SLOTS * Math.min(Parcel.LIMIT, line.getItem().getMaxStack()))
                return new Dispatch("Check the sample");
        } else if (lines.isEmpty() || !ShoppingListUse.validShipment(lines)) return new Dispatch("Check the list");
        var origin = FreightSystem.at(world, pos);
        var demand = ticket != null ? Demand.RESTOCK
            : origin != null && origin.kind() == REQUESTER ? Demand.REQUESTER : Demand.PLAYER;
        return fulfil(world, pos, network, address, lines, ticket, product, partial, gauge, demand);
    }

    static Dispatch fulfil(World world, long pos, int network, String address, List<ItemStack> lines,
                           @Nullable StockTicket ticket, String product, boolean partial, @Nullable StockMarket gauge,
                           Demand demand) {
        var sources = stores(world, pos, network, demand, gauge);
        var plan = new Plan(demand);
        int total = 0;
        for (ItemStack line : lines) {
            plan.space = 0;
            int needed = line.getQuantity();
            var used = new HashSet<Long>();
            for (Store store : sources) {
                if (used.contains(store.inventory)
                    || ticket != null && ticket.targets(world, store.inventory)) continue;
                int reserved = Math.min(store.available(line), needed);
                if (reserved > 0) {
                    plan.reserve(store, line, reserved);
                    used.add(store.inventory);
                    needed -= reserved;
                    total += reserved;
                }
                if (needed == 0) break;
            }
            if (needed > 0 && !partial) {
                return new Dispatch(0, 0, SHORTAGE, line.withQuantity(needed));
            }
        }
        if (!product.isEmpty() && plan.slots > Parcel.SLOTS) return new Dispatch("Craft one parcel at a time");
        return plan.ship(world, address, total, ticket, product);
    }
}
