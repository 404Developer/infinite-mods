package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import java.util.UUID;
import javax.annotation.Nonnull;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.crafting.CraftingParcels;
import com.hytaleinfinite.kinetic.instruments.GaugePanels;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.freight.StockMarket.*;

/** Loaded stores only. Settle orders, port traffic and player transactions on the same world thread. */
public final class StockMarketSystem {
    public static final List<String> BLOCKS = List.of("Kinetic_Factory_Gauge", "Kinetic_Sale_Table", "Kinetic_Parcel_Filter", MarketCloth.ID);
    private static final int PERIOD = 30;
    private static final int DELIVERY_PERIOD = 5;
    private static BlockTracker tracker;

    static long[] positions(World world) { return tracker.positions(world); }

    private StockMarketSystem() {}

    public static void setup(JavaPlugin plugin) {
        StockMarket.type = plugin.getChunkStoreRegistry().registerComponent(StockMarket.class, StockMarket.ID, StockMarket.CODEC);
        for (String item : BLOCKS) {
            new IdleStock<>(StockMarket.type) {
                @Override public boolean suppliesDrop() { return MarketCloth.ID.equals(item); }
                @Override protected void bind(StockMarket station, UUID builder) {
                    if (station.kind() == GAUGE && station.builder == null) station.builder = builder;
                    if (station.kind() == TABLE) MarketClothPlacement.claim(station, builder);
                }
                @Override protected boolean localIdentity(StockMarket fresh, StockMarket live) {
                    return fresh.matchGroup(live);
                }
                @Override protected boolean idle(World world, long pos, StockMarket m) {
                    return m.canDismantle() && !m.powered && !m.pulse && m.order == null && m.deliveries.isEmpty()
                        && m.activity == 0 && m.restockTicks == 0 && m.current == 0 && !m.incomplete
                        && m.blocked.isEmpty() && m.panelId == null && m.routes.isEmpty() && m.receipt.isEmpty();
                }
            }.register(item);
        }
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticShoppingListUse", ShoppingListUse.class, ShoppingListUse.CODEC);
        ItemLookup.registerProvider(ParcelFilter::find);
        ItemLookup.registerProvider(PaymentOutlet::find);
        WrenchInteraction.register(StockMarketSystem::wrench);
        Inspector.register(StockMarketSystem::inspect);
        for (String block : BLOCKS) {
            SignalInputs.register(block, StockMarketSystem::signal);
            SignalReadings.register(block, StockMarketSystem::read);
        }
    }

    public static void start(JavaPlugin plugin) {
        var placements = new MarketClothPlacement();
        plugin.getEntityStoreRegistry().registerSystem(placements);
        tracker = new BlockTracker(StockMarket.type) {
            @Override
            public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                      @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
                super.onEntityAdded(ref, reason, store, buffer);
                var station = buffer.getComponent(ref, StockMarket.type);
                if (station != null) {
                    station.initializeGroup();
                    if (station.kind() == TABLE) placements.added(buffer.getExternalData().getWorld(),
                        BlockEntities.position(ref, buffer), station);
                }
            }

            @Override
            public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                       @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
                super.onEntityRemove(ref, reason, store, buffer);
                if (reason != RemoveReason.REMOVE) return;
                var plate = buffer.getComponent(ref, StockMarket.type);
                if (plate == null) return;
                for (int i = 0; i < plate.panelCount(); i++) {
                    var id = plate.panel(i).panelId;
                    if (id != null) StockDirectory.removePanel(buffer, id);
                }
            }
        };
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(StockMarket.type, MarketCloth::drops) {});
        WorldTicks.register(world -> {
            placements.finish(world);
            long[] positions = tracker.positions(world);
            Arrays.sort(positions);
            var counters = world.getTick() % 5 == 0 ? new it.unimi.dsi.fastutil.longs.LongArrayList() : null;
            for (long pos : positions) {
                StockMarket market = StockMarket.at(world, x(pos), y(pos), z(pos));
                if (market == null) continue;
                for (int slot = 0; slot < market.panelCount(); slot++) tick(world, pos, market.panel(slot), slot == 0);
                if (market.kind() == GAUGE) GaugePanels.show(world, pos, market);
                if (counters != null && market.kind() == TABLE && (market.sample != null || !market.lines.isEmpty())) {
                    counters.add(pos);
                    MarketCloth.show(world, pos, market);
                }
            }
            GaugePanels.finish(world);
            if (counters != null) MarketCloth.finishFrame(world, counters.toLongArray());
        });
    }

    private static void signal(World world, int x, int y, int z, int previous, int level) {
        StockMarket m = StockMarket.at(world, x, y, z);
        if (m == null || m.powered == (level > 0)) return;
        for (int slot = 0; slot < m.panelCount(); slot++) power(m.panel(slot), level);
        BlockEntities.markChanged(world, x, y, z);
    }

    private static void power(StockMarket m, int level) {
        m.powered = level > 0;
        if (m.powered && m.enabled() && m.kind() == GAUGE && m.mode == PULSE && (m.scope == STORE || m.pending == 0)) {
            m.pulse = true;
        }
        m.retry = 0;
    }

    private static void tick(World world, long pos, StockMarket m, boolean primary) {
        if (m.powered && !SignalInputs.hasDriver()) {
            m.powered = false;
            FreightSystem.changed(world, pos);
        }
        if (!m.paused()) {
            if (m.restockTicks > 0 && --m.restockTicks == 0) m.retry = 0;
            if (m.kind() == GAUGE && !m.incomplete && m.age(Math.max(1, world.getTps()))) FreightSystem.changed(world, pos);
            if (m.activity > 0) {
                m.activity--;
                if (m.pending > 0 && m.activity % DELIVERY_PERIOD == 0) measure(world, pos, m);
                FreightSystem.changed(world, pos);
            } else if (m.retry > 0) {
                m.retry--;
            } else if (m.kind() == FILTER) {
                new ParcelFilter(world, pos, m, null).tick();
            } else if (m.kind() == GAUGE && m.scope != NETWORK && m.enabled()
                && (m.scope == STORE ? m.mode != AUTO || m.restockTicks == 0 : m.pending == 0)
                && (m.mode == AUTO || m.mode == PULSE && m.pulse)) {
                if (m.pulse) {
                    m.pulse = false;
                    FreightSystem.changed(world, pos);
                }
                if (m.scope == STORE && m.mode == AUTO) {
                    m.restockTicks = com.hytaleinfinite.kinetic.KineticSettings.current().gaugeRestockSeconds() * Math.max(1, world.getTps());
                }
                request(world, pos, m, false);
            } else {
                measure(world, pos, m);
            }
        }
        if (!primary || !m.cloth.isEmpty() && world.getTick() % 5 != 0) return;
        String state = !m.cloth.isEmpty() ? MarketCloth.state(world, pos, m.cloth)
            : m.paused() ? "Paused" : m.activity > 0 ? "Active"
            : !m.blocked.isEmpty() || m.kind() == TABLE && !m.paymentFits() ? "Blocked"
            : m.satisfied() ? "Loaded" : Blocks.DEFAULT_STATE;
        Blocks.setState(world, x(pos), y(pos), z(pos), state);
    }

    @Nullable
    static ItemPort rear(World world, long pos) {
        return FreightSystem.adjacent(world, pos, FreightSystem.front(world, pos).opposite());
    }

    @Nullable
    private static ItemPort measure(World world, long pos, StockMarket m) {
        m.retry = (m.pending > 0 ? DELIVERY_PERIOD : PERIOD) - 1;
        m.current = 0;
        m.blocked = "";
        if (m.kind() == GAUGE && unavailable(world, pos, m)) return null;
        if (m.sample == null) return null;
        if (m.shipping()) {
            MarketOrder.measure(world, pos, m);
            return null;
        }
        if (m.kind() == GAUGE && m.scope != STORE) {
            m.current = StockNetwork.count(world, pos, m.network, m.sample, m);
            if (m.scope == RECIPE && m.observe()) FreightSystem.changed(world, pos);
            return null;
        }
        ItemPort stock = rear(world, pos);
        if (stock == null || !stock.canExtract()) {
            m.blocked = "Check rear inventory";
            return null;
        }
        if (m.bundle()) {
            int sets = Integer.MAX_VALUE;
            for (ItemStack line : m.lines) {
                int count = StockNetwork.count(stock, line);
                sets = Math.min(sets, count / line.getQuantity());
                if (count < line.getQuantity() && m.blocked.isEmpty()) {
                    m.blocked = "Short " + Format.items(line.withQuantity(line.getQuantity() - count));
                }
            }
            m.current = m.lines.isEmpty() ? 0 : sets;
        } else {
            m.current = StockNetwork.count(stock, m.sample);
            if (m.kind() == GAUGE && m.observe()) FreightSystem.changed(world, pos);
        }
        return stock;
    }

    private static boolean unavailable(World world, long pos, StockMarket m) {
        m.incomplete = StockDirectory.incomplete(world, pos, m)
            || m.ordersRecipes() && GaugeRoute.sleeping(world, pos, m);
        if (!m.incomplete) return false;
        m.current = 0;
        m.retry = PERIOD - 1;
        m.blocked = "Network unloaded";
        return true;
    }

    static String request(World world, long pos, StockMarket m, boolean shopping) {
        if (unavailable(world, pos, m)) return m.blocked;
        StockTicket ticket = null;
        List<ItemStack> lines;
        int producing = 0;
        if (shopping) {
            if (m.lines.isEmpty()) return "List empty";
            lines = m.list();
        } else if (m.scope != STORE) {
            measure(world, pos, m);
            if (m.scope == NETWORK) return "Monitoring network";
            if (m.sample == null) return "Set a product";
            if (m.current >= m.target) return "Target reached";
            if (m.lines.isEmpty()) {
                var recipe = CraftingParcels.recipe(m.sample.getItemId());
                if (recipe == null) return m.blocked = "Add an ingredient list";
                lines = recipe.ingredients();
                producing = recipe.count();
            } else {
                lines = m.list();
                producing = m.sample.getQuantity();
            }
            if (lines.stream().anyMatch(item -> StockNetwork.matches(m.sample, item))) {
                return m.blocked = "Product in ingredient list";
            }
        } else {
            ItemPort stock = measure(world, pos, m);
            if (m.sample == null) return "Set a product";
            if (stock == null) return m.blocked;
            if (m.current >= m.target) return "Target reached";
            if (!Parcel.packable(m.sample)) return m.blocked = "Check the sample";
            int limit = Math.min(m.sample.getItem().getMaxStack(), Parcel.LIMIT);
            int deficit = Math.min(Parcel.SLOTS * limit, m.target - m.current - m.pending);
            if (deficit <= 0) return "Awaiting delivery";
            int room = stock.canInsert() ? StockTransfer.insert(stock, m.sample.withQuantity(deficit + m.pending), true) - m.pending : 0;
            if (room <= 0) return m.blocked = "No room in store";
            long back = BlockPos.offset(pos, FreightSystem.front(world, pos).opposite());
            long base = stock.storageBase(Blocks.base(world, x(back), y(back), z(back)));
            ticket = new StockTicket(pos, base, stock);
            lines = List.of(m.sample.withQuantity(Math.min(room, deficit)));
        }
        StockNetwork.Dispatch result = producing > 0
            ? StockNetwork.crafts(world, pos, m, m.destination(), lines, m.sample.getItemId(),
                Math.ceilDiv(m.target - m.current, producing))
            : StockNetwork.send(world, pos, m.network, m.destination(), lines, ticket, "", ticket != null, m);
        if (result.items() == 0) {
            if (shopping && result.missing() != null) {
                m.receipt = "Short " + Format.items(result.missing());
                FreightSystem.changed(world, pos);
            }
            return m.blocked = result.problem();
        }
        if (ticket != null) {
            // A manual top-up can land between a rising edge and its scheduled tick.
            m.pulse = false;
            m.dispatched(ticket.id(), result.items());
        } else if (producing > 0) {
            m.pulse = false;
            int ingredients = lines.stream().mapToInt(ItemStack::getQuantity).sum();
            int sets = result.items() / ingredients;
            m.awaitProduct(Math.clamp((long) producing * sets, 1, Integer.MAX_VALUE));
        }
        m.start(result.items() + " sent · " + result.boxes() + " parcel" + (result.boxes() == 1 ? "" : "s")
            + " · to " + m.destination());
        FreightSystem.changed(world, pos);
        FreightSystem.sound(world, pos, "Order");
        return m.receipt;
    }

    private static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        StockMarket m = StockMarket.at(world, at.x, at.y, at.z);
        if (m == null) return false;
        var player = FreightUse.nearby(entities, entity, at);
        var hotbar = entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        if (player == null || hotbar == null) return true;
        if (m.panelCount() > 1) m = m.pointing(world, at, com.hytaleinfinite.api.interaction.BlockHit.of(world, entities, entity, at));
        boolean reverse = FreightUse.crouching(entities, entity);
        String action = switch (m.kind()) {
            case GAUGE -> reverse ? "PrevMode" : "Mode";
            case FILTER -> reverse ? "PrevAddress" : "NextAddress";
            default -> "Enable";
        };
        String setting = m.act(world, at.x, at.y, at.z, hotbar.getInventory(), hotbar.getActiveSlot(),
            player.getUuid(), action, m.quote);
        player.sendMessage(Message.translation("kinetic.market.setting").param("setting", setting));
        return true;
    }

    @Nullable
    private static SignalReadings.Reading read(World world, int x, int y, int z, SignalReadings.Kind kind) {
        StockMarket m = StockMarket.at(world, x, y, z);
        if (m == null) return null;
        if (kind == SignalReadings.Kind.ACTIVITY) return new SignalReadings.Reading(kind, m.activity > 0 ? 1 : 0, 1);
        if (kind != SignalReadings.Kind.ITEMS) return null;
        if (m.kind() == GAUGE) return new SignalReadings.Reading(kind, m.current, m.target);
        return new SignalReadings.Reading(kind, m.cargo.size(), m.kind() == TABLE ? DRAWER : 1);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        StockMarket m = StockMarket.at(world, x, y, z);
        if (m == null) return;
        var front = FreightSystem.front(world, BlockPos.pack(x, y, z));
        lines.add(m.status() + " · " + m.mode());
        if (m.kind() == FILTER) {
            lines.add("Address " + m.destination() + " · In " + front.opposite() + " · Out " + front);
        } else {
            if (m.bundle()) lines.add("Store " + front.opposite() + " · " + m.current + " complete bundles");
            else lines.add((m.scope == STORE ? "Store " + front.opposite() : m.scope()) + " · " + (m.sample == null ? "Select a product with F"
                : Format.items(m.sample.withQuantity(1)) + " · " + (m.incomplete() ? "?" : m.current) + " stocked"));
            if (m.kind() == TABLE) {
                if (m.bundle()) for (ItemStack line : m.lines) lines.add(Format.items(line));
                if (m.sample != null && m.price != null) {
                    lines.add((m.bundle() ? "Bundle" : Format.items(m.sample)) + " for " + Format.items(m.price));
                }
                lines.add(m.sales + " sold · Drawer " + m.cargo.size() + " / " + DRAWER);
                if (m.shipping()) lines.add("Stock Link " + m.networkLabel() + " · Ships to " + m.destination());
                if (m.outlet()) lines.add("Payment outlet open underneath");
            } else {
                for (int slot = 1; slot < m.panelCount(); slot++) {
                    var panel = m.panel(slot);
                    lines.add("Gauge " + (slot + 1) + " · " + panel.networkLabel() + " · "
                        + (panel.sample == null ? "Empty" : Format.items(panel.sample.withQuantity(1)) + " "
                            + (panel.incomplete() ? "?" : panel.current()) + "/" + panel.target()));
                }
                if (m.ordersRecipes()) for (var route : m.routes) {
                    var source = route.source(world, BlockPos.pack(x, y, z), m);
                    lines.add(Format.items(route.item()) + " · " + (source == null ? "Check gauge" : "Network " + source.networkLabel()));
                }
                lines.add("Network " + m.networkLabel() + " · Address " + m.destination());
                lines.add("Target " + m.target + " · " + m.pending + " due" + (m.shipments() > 1 ? " in " + m.shipments() + " orders" : ""));
                lines.add("Expiry " + m.timeout() + (m.pending > 0 ? " · Waiting " + m.waiting + "s" : ""));
                if (m.pending > 0) lines.add(m.scope == RECIPE ? "Return products to linked storage"
                    : "Unpack directly into the store · Reset clears tracking at any time");
            }
            if (!m.lines.isEmpty()) lines.add("Shopping list · " + m.lines.size() + " / " + Parcel.SLOTS);
        }
        if (!m.receipt.isBlank()) lines.add(m.receipt);
    }
}
