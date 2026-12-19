package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The station owns orders and stock. Selection, the displayed offer and feedback belong to each viewer. */
public final class StockMarketPage extends BlockScreen {
    private final KineticText labels = new KineticText(playerRef);
    public static final String ID = "Kinetic_Stock_Market";
    private static final List<String> SLOTS = List.of("Pick0", "Pick1", "Pick2", "Pick3", "Pick4",
        "Pick5", "Pick6", "Pick7", "Pick8");
    private static final List<String> GAUGE = List.of("Sample", "Mode", "AccessNetwork", "Suggest", "Stamp", "Scope", "Expiry", "Enable", "Less", "Lower", "Higher", "More",
        "PrevNetwork", "NextNetwork", "PrevAddress", "NextAddress", "Request", "Reset", "Add", "Clear", "Read", "Order");
    private static final List<String> TABLE = List.of("Sample", "Price", "PriceDown", "PriceUp", "Ship", "Outlet", "Enable", "Collect", "Add", "Clear", "Read");
    private static final List<String> FILTER = List.of("PrevAddress", "NextAddress", "Mode", "Enable");

    private final StockMarket plate;
    private StockMarket market;
    private final List<String> controls;
    private final List<String> keys;
    private short selected;
    private int shownQuote;
    private long lastRefresh;
    private long noticeUntil;
    private String notice = "";

    private StockMarketPage(PlayerRef player, World world, Vector3i pos, StockMarket market, String layout) {
        super(player, world, pos, "Pages/Infinite/Kinetic_" + layout + ".ui");
        this.plate = this.market = market;
        var ref = player.getReference();
        if (market.panelCount() > 1 && ref != null && nearby(ref)) {
            this.market = plate.pointing(world, pos, com.hytaleinfinite.api.interaction.BlockHit.of(world, ref.getStore(), ref, pos));
        }
        controls = switch (market.kind()) {
            case StockMarket.GAUGE -> GAUGE;
            case StockMarket.TABLE -> TABLE;
            default -> FILTER;
        };
        var actions = new ArrayList<>(controls);
        if (market.kind() != StockMarket.FILTER) {
            actions.addAll(SLOTS);
            actions.add("Copy");
            if (market.kind() == StockMarket.GAUGE) actions.add("Panel");
            if (market.kind() == StockMarket.TABLE) {
                actions.add("Buy");
            }
        }
        keys = List.copyOf(actions);
        var hand = hotbar();
        if (hand != null && hand.getActiveSlot() >= 0 && hand.getActiveSlot() < SLOTS.size()) {
            selected = hand.getActiveSlot();
        }
    }

    @Nullable
    public static StockMarketPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        var store = block.getStore();
        Vector3i at = BlockEntities.position(block, store);
        if (at == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        StockMarket market = StockMarket.at(world, at.x, at.y, at.z);
        if (market == null) {
            return null;
        }
        String layout = switch (market.kind()) {
            case StockMarket.GAUGE -> "Factory_Gauge";
            case StockMarket.TABLE -> "Sale_Table";
            case StockMarket.FILTER -> "Parcel_Filter";
            default -> null;
        };
        return layout == null ? null : new StockMarketPage(player, world, at, market, layout);
    }

    private boolean nearby(Ref<EntityStore> ref) {
        if (!ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) {
            return false;
        }
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 144;
    }

    @Override
    protected boolean isThere() {
        var ref = playerRef.getReference();
        return StockMarket.at(world, x, y, z) == plate && plate.indexOf(market) >= 0 && (ref == null || nearby(ref));
    }

    @Nullable
    private InventoryComponent.Hotbar hotbar() {
        var ref = playerRef.getReference();
        return ref == null || !nearby(ref) ? null : ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
    }

    @Override @Nonnull protected List<String> buttons() { return keys; }

    @Override protected boolean requiresCurrentView(@Nonnull String button) { return "Buy".equals(button) || "Copy".equals(button) && market.shipping(); }

    @Override
    protected void click(@Nonnull String button) {
        if (!keys.contains(button) || controls.contains(button) && !market.editable(playerRef.getUuid())) {
            return;
        }
        var hand = hotbar();
        if (hand == null) {
            return;
        }
        if ("Panel".equals(button)) {
            market = plate.panel((plate.indexOf(market) + 1) % plate.panelCount());
            noticeUntil = 0;
            return;
        }
        int pick = SLOTS.indexOf(button);
        if (pick >= 0) {
            selected = (short) pick;
            noticeUntil = 0;
            return;
        }
        // Never reconstruct a trade from a preview. The station checks the live slot, owner and price revision.
        ItemContainer inventory = hand.getInventory();
        if (market.kind() == StockMarket.TABLE && (button.equals("Buy") || button.equals("Collect"))) {
            var ref = playerRef.getReference();
            if (ref == null || !nearby(ref)) return;
            inventory = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        }
        notice = market.act(world, x, y, z, inventory, selected, playerRef.getUuid(), button, shownQuote);
        noticeUntil = world.getTick() + 3L * world.getTps();
    }

    private String word(String key) {
        return labels.ui("market." + key);
    }

    private static String shorten(String value, int limit) {
        return value.codePointCount(0, value.length()) <= limit ? value
            : value.substring(0, value.offsetByCodePoints(0, limit - 1)) + "…";
    }

    private String name(@Nullable ItemStack stack, int limit) {
        if (ItemStack.isEmpty(stack)) {
            return word("none");
        }
        var item = stack.getItem();
        return shorten(item == null ? stack.getItemId() : Format.name(item, playerRef.getLanguage()), limit);
    }

    private static ItemStack icon(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) ? ItemStack.EMPTY : stack;
    }

    private String help(boolean editing, @Nullable ItemStack chosen) {
        if (world.getTick() < noticeUntil) {
            return shorten(notice, 60);
        }
        if (market.kind() == StockMarket.FILTER) {
            return labels.ui("market.addressHint", market.destination());
        }
        if (market.kind() == StockMarket.GAUGE && !ItemStack.isEmpty(chosen) && Parcel.TAG.equals(chosen.getItemId())) {
            return labels.ui("market.useMail", Parcel.destination(chosen));
        }
        if (market.shipping() && !ItemStack.isEmpty(chosen) && ShoppingListUse.ITEM.equals(chosen.getItemId()))
            return word("copyHelp");
        if (market.shipping()) return labels.ui("market.ships", market.destination()) + " · " + word("network") + " " + market.networkLabel();
        if (editing && market.kind() == StockMarket.TABLE && !ItemStack.isEmpty(chosen) && Parcel.TAG.equals(chosen.getItemId()))
            return word("shipHelp");
        if (market.bundle()) {
            return word(editing && !market.enabled() ? "bundleSetup" : "bundleHelp");
        }
        if (!editing) {
            return word("guestHelp");
        }
        if (!ItemStack.isEmpty(chosen) && ShoppingListUse.ITEM.equals(chosen.getItemId())) {
            return word("paperHelp");
        }
        if (market.kind() == StockMarket.TABLE) {
            return word(market.enabled() ? "tableHelp" : "tableSetup");
        }
        if (market.pending() > 0) {
            return market.ordersRecipes() ? word("finishHelp") : word("pendingHelp");
        }
        if (market.monitorsNetwork()) return word("networkHelp");
        if (market.ordersRecipes() && !market.routes().isEmpty())
            return labels.ui("market.linked", market.routes().size());
        if (market.ordersRecipes()) return market.list().isEmpty()
            ? word("wallHelp")
            : word("ingredients");
        if (market.destination().length() > 4) return labels.ui("market.at", market.destination());
        return word(market.sample() == null ? "gaugeSetup" : "gaugeHelp");
    }

    private ItemStack shopping(View view) {
        var lines = market.list();
        List<ItemStack> order = new ArrayList<>(lines);
        while (order.size() < Parcel.SLOTS) {
            order.add(ItemStack.EMPTY);
        }
        view.slots("#Lines", order);
        view.text("#LineCount", lines.size() + " / " + Parcel.SLOTS);

        var hotbar = hotbar();
        ItemContainer inventory = hotbar == null ? null : hotbar.getInventory();
        List<ItemStack> bar = new ArrayList<>(SLOTS.size());
        for (short i = 0; i < SLOTS.size(); i++) {
            bar.add(inventory == null || i >= inventory.getCapacity() ? ItemStack.EMPTY : icon(inventory.getItemStack(i)));
            view.visible("#Selected" + i, i == selected);
        }
        view.slots("#Bar", bar);
        ItemStack chosen = bar.get(selected);
        view.text("#Chosen", ItemStack.isEmpty(chosen) ? word("empty") : name(chosen, 28));
        return chosen;
    }

    @Override
    protected void show(@Nonnull View view) {
        boolean table = market.kind() == StockMarket.TABLE;
        boolean editing = market.editable(playerRef.getUuid());
        for (String key : controls) {
            view.visible("#" + key, editing && (!key.equals("AccessNetwork") || market.controlsAccess(playerRef.getUuid())));
        }
        view.text("#Access", word(editing ? "owner" : table ? "buyer" : "guest"));
        view.text("#State", table ? market.mode(labels) : word(market.enabled() ? "on" : "off"));
        view.text("#EnableText", word(table ? market.enabled() ? "shut" : "open" : market.enabled() ? "stop" : "start"));
        if (!table) {
            view.text("#ReadMode", editing ? "" : market.mode(labels));
            view.text("#ModeText", market.mode(labels));
            view.text("#Address", shorten(market.destination(), 4));
        }
        ItemStack chosen = null;
        if (market.kind() != StockMarket.FILTER) {
            chosen = shopping(view);
            view.text("#Paper", editing ? word("paper") : word("copy") + " · " + word("list"));
            view.slots("#Product", List.of(icon(market.sample())));
            view.text("#ItemName", market.bundle() ? word("bundle") : name(market.sample(), 18));
            view.text("#Current", market.incomplete() ? "?" : market.current() == Integer.MAX_VALUE ? labels.ui("common.infinite") : Format.number(market.current()));
            if (table) {
                view.slots("#Cost", List.of(icon(market.price())));
                view.text("#PriceName", name(market.price(), 18));
                view.visible("#Outlet", editing && !market.shipping());
                view.visible("#Collect", editing && !market.shipping());
                view.text("#ShipText", market.shipping() ? labels.ui("common.local") : word("ship"));
                view.text("#BuyerGuide", market.shipping() && !editing ? labels.ui("market.ships", shorten(market.destination(), 25))
                    : editing ? "" : word("buyHelp"));
                view.text("#Sales", Format.number(market.sales()));
                String outlet = market.outlet() ? " ↓ " : " · ";
                view.text("#Drawer", editing ? word("drawer") + outlet + market.contents().size() + " / " + StockMarket.DRAWER : "");
                if (!editing && lastRefresh != 0 && shownQuote != market.quote()) {
                    notice = word("updated");
                    noticeUntil = world.getTick() + 3L * world.getTps();
                }
                shownQuote = market.quote();
            } else {
                view.visible("#Panel", plate.panelCount() > 1);
                view.visible("#Access", plate.panelCount() == 1);
                view.text("#PanelText", labels.ui("market.panel", (plate.indexOf(market) + 1) + "/" + plate.panelCount()));
                view.text("#SuggestText", word("find"));
                view.visible("#Stamp", editing && market.ordersRecipes());
                view.text("#StampText", word(market.stamped() ? "gridOn" : "gridOff"));
                view.text("#ScopeText", (market.monitorsNetwork() ? labels.ui("ledger.network")
                    : word(market.ordersRecipes() ? "recipe" : "from")) + " ›");
                view.text("#ExpiryText", labels.ui("timetable.wait") + " " + market.timeout());
                view.text("#Target", Format.number(market.target()));
                view.text("#Pending", Format.number(market.pending()));
                view.text("#AccessNetworkText", market.locked() ? word("you") : labels.ui("desk.all"));
                view.text("#Network", market.networkLabel());
            }
        }
        view.text("#Status", shorten(market.status(labels), 24));
        view.text("#Receipt", shorten(market.receipt(), 34));
        view.text("#Help", help(editing, chosen));
        lastRefresh = world.getTick();
    }

    @Override
    protected void showLive(@Nonnull View view) {
        if (world.getTick() - lastRefresh >= 6 || world.getTick() == noticeUntil) {
            show(view);
        }
        int frame = market.activity() > 0 ? 1 + (24 - market.activity()) * 16 / 24 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) {
            view.visible("#Top" + i, i == frame);
        }
    }
}
