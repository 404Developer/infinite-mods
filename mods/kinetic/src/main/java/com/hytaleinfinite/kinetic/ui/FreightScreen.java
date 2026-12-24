package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.freight.CraftOrder;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockTuning;
import com.hytaleinfinite.kinetic.freight.StockCategory;
import com.hytaleinfinite.kinetic.freight.StockCategory.Mode;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Only the channel belongs to the link. Search terms and the unsent order belong to one viewer. */
public final class FreightScreen extends BlockScreen {
    private final KineticText labels = new KineticText(playerRef);
    public static final String ID = "Kinetic_Stock_Ledger";
    private static final int ROWS = 6;
    private static final int GRID_SIZE = 9 * 6;
    private static final int[] STEPS = {1, 10, Parcel.LIMIT, 256, 1024, ShoppingListUse.ORDER_LIMIT};
    private static final List<String> BUTTONS = buttonsForRows();

    private record Row(ItemStack sample, String name, int count, @Nullable StockCategory folded) {
        Row(ItemStack sample, String name, int count) { this(sample, name, count, null); }
        String id() { return sample.getItemId(); }
    }
    private static final Comparator<Row> BY_NAME = Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(Row::id).thenComparingInt(row -> row.sample.hashCode());
    private static final Comparator<Row> BY_COUNT = Comparator.comparingInt(Row::count).reversed().thenComparing(BY_NAME);

    private final Freight link;
    private final StockEditor editor;
    private final ArrayList<ItemStack> cart = new ArrayList<>();
    private List<Row> shown = List.of();
    private final LinkedSearch query;
    private StockSearch search;
    private String address = "";
    private final AddressChoices addresses;
    private boolean fillAddress;
    private String notice = "";
    private int cartPage;
    private int step;
    private boolean grid;
    private boolean grouping;
    private List<StockCategory> groups = List.of();
    private int page;
    private int pages = 1;
    private int network;
    private java.util.UUID group;

    private boolean differentNetwork() {
        return network != link.network() || locked != link.locked() || !java.util.Objects.equals(group, link.stockGroup());
    }
    private boolean locked;
    private boolean materials;
    @Nullable private CraftOrder craft;
    private boolean partial;
    private boolean byCount;
    private boolean empty;
    private boolean paused;
    private long lastScan;
    private boolean sending;

    private static List<String> buttonsForRows() {
        var keys = new ArrayList<>(List.of("Minus", "Plus", "SortName", "SortCount", "Previous", "Next",
            "Access", "Catalogue", "Categories", "Take", "Outlet", "NewGroup", "ShowAll", "CartPrev", "CartNext", "Step", "Partial", "Write", "Load", "Clear", "Send",
            "Back", "Forward", "Suggest", "SearchSync"));
        keys.addAll(StockEditor.BUTTONS);
        for (int i = 0; i < ROWS; i++) {
            keys.add("Fold" + i);
            keys.add("Hide" + i);
            keys.add("DropGroup" + i);
            keys.add("Pick" + i);
            keys.add("Add" + i);
            keys.add("Less" + i);
        }
        return List.copyOf(keys);
    }

    private FreightScreen(PlayerRef player, World world, Vector3i pos, Freight link) {
        super(player, world, pos, "Pages/Infinite/" + ID + ".ui");
        this.link = link;
        query = new LinkedSearch(player, LinkedSearch.Page.STOCK);
        search = new StockSearch(query.text());
        editor = new StockEditor(link, labels);
        addresses = new AddressChoices(player, (short) -1);
        network = link.network();
        group = link.stockGroup();
        locked = link.locked();
    }

    @Nullable
    public static FreightScreen open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) return null;
        var store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        if (pos == null) return null;
        World world = store.getExternalData().getWorld();
        Freight link = Freight.at(world, pos.x, pos.y, pos.z);
        return link != null && link.kind() == Freight.LINK && link.accessible(player.getUuid())
            ? new FreightScreen(player, world, pos, link) : null;
    }

    private boolean nearby() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null) return false;
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 144;
    }

    @Override protected boolean isThere() {
        return Freight.at(world, x, y, z) == link && link.accessible(playerRef.getUuid())
            && (playerRef.getReference() == null || nearby());
    }

    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }
    @Override @Nonnull protected List<String> previewGrids() { return List.of("Offers"); }

    @Override protected void previewClick(@Nonnull String source, int slot, boolean right) {
        if (sending || !grid || grouping || !nearby() || differentNetwork() || slot < 0 || slot >= GRID_SIZE) return;
        int index = page * GRID_SIZE + slot;
        if (index >= shown.size()) return;
        select(shown.get(index), right);
    }

    private void select(Row row, boolean stack) {
        if (row.folded != null) {
            if (link.displayCategory(playerRef.getUuid(), row.folded, Mode.OPEN)) BlockEntities.markChanged(world, x, y, z);
        } else if (editor.open()) editor.count(row.id());
        else add(row.sample, stack ? Math.max(1, row.sample.getItem().getMaxStack()) : STEPS[step]);
    }

    @Override @Nonnull protected List<String> textFields() { return List.of("Search", "Destination",
        "Script0", "Script1", "Script2", "Script3", "Script4", "Script5",
        "Script6", "Script7", "Script8", "Script9", "Script10", "Script11"); }
    @Override protected boolean requiresCurrentView(@Nonnull String button) {
        if (StockEditor.BUTTONS.contains(button)) return true;
        return switch (button) {
            case "Send", "Write", "Load", "Access", "Take", "Outlet", "Suggest" -> true;
            default -> button.startsWith("Pick") || button.startsWith("Fold") || button.startsWith("Hide") || button.startsWith("DropGroup");
        };
    }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        if (field.startsWith("Script")) {
            if (!differentNetwork() && link.configurable(playerRef.getUuid()))
                editor.input(Integer.parseInt(field.substring(6)), value);
            return;
        }
        if (editor.open() && !field.equals("Search")) return;
        notice = "";
        if ("Search".equals(field)) {
            query.input(value);
            search = new StockSearch(query.text());
            page = 0;
        } else if ("Destination".equals(field)) {
            addresses.filter(value);
            address = Parcel.clean(value);
            fillAddress = false;
            if (address.isEmpty() && !value.isEmpty()) notice = labels.ui("ledger.checkAddress");
        }
    }

    @Override protected void click(@Nonnull String button) {
        if (sending || !nearby() || !BUTTONS.contains(button)) return;
        // A second event in the same tick may sort the new list. Never act on a stale cart or row.
        if (differentNetwork()
            && !button.equals("SortName") && !button.equals("SortCount")) return;
        if (StockEditor.BUTTONS.contains(button)) {
            editor.click(world, BlockPos.pack(x, y, z), button, cart, address);
            return;
        }
        if (editor.open() && (switch (button) {
            case "Back", "Forward", "Suggest", "CartPrev", "CartNext", "Step", "Partial", "Write", "Load", "Clear", "Send", "Access" -> true;
            default -> button.startsWith("Add") || button.startsWith("Less");
        })) return;
        if (button.equals("Suggest") || button.equals("Back") || button.equals("Forward")) {
            if (!notice.isEmpty() || grouping || addresses.selected().isEmpty()) return;
            if (button.equals("Suggest")) {
                address = addresses.selected();
                addresses.filter(address);
                fillAddress = true;
                notice = labels.ui("ledger.delivery", address);
            } else addresses.cycle(button);
            return;
        }
        notice = "";
        switch (button) {
            case "Minus", "Plus", "Access" -> {
                if (!link.configurable(playerRef.getUuid())) {
                    notice = labels.ui("ledger.builder");
                    return;
                }
                if ("Access".equals(button)) {
                    if (!link.togglePrivate(playerRef.getUuid())) {
                        notice = labels.ui("ledger.collectFirst");
                        return;
                    }
                } else link.cycleNetwork(button.equals("Plus") ? 1 : -1);
                BlockEntities.markChanged(world, x, y, z);
            }
            case "SearchSync" -> {
                if (!paused || grouping) query.cycle();
            }
            case "Categories" -> {
                grouping = !grouping;
                page = 0;
            }
            case "Take", "Outlet" -> {
                if (!grouping || !locked || !link.configurable(playerRef.getUuid())) return;
                if (button.equals("Outlet")) {
                    if (!link.toggleOutlet(playerRef.getUuid())) return;
                    BlockEntities.markChanged(world, x, y, z);
                    notice = link.outlet() ? labels.ui("ledger.outOpen") : labels.ui("ledger.outShut");
                    return;
                }
                var bar = hotbar();
                var ref = playerRef.getReference();
                if (ref == null || bar == null) return;
                var inventory = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
                notice = link.collect(world, x, y, z, playerRef.getUuid(), inventory, bar.getActiveSlot());
            }
            case "NewGroup" -> {
                var bar = hotbar();
                if (!grouping || bar == null) return;
                var filter = bar.getInventory().getItemStack(bar.getActiveSlot());
                if (!link.addCategory(playerRef.getUuid(), filter)) {
                    notice = groups.size() == StockCategory.LIMIT ? labels.ui("ledger.sixGroups") : labels.ui("ledger.holdFilter");
                    return;
                }
                BlockEntities.markChanged(world, x, y, z);
            }
            case "ShowAll" -> {
                if (!grouping) return;
                for (var group : groups) link.displayCategory(playerRef.getUuid(), group, Mode.OPEN);
                BlockEntities.markChanged(world, x, y, z);
            }
            case "Catalogue" -> {
                grouping = false;
                page = grid ? page * GRID_SIZE / ROWS : page * ROWS / GRID_SIZE;
                grid = !grid;
            }
            case "SortName", "SortCount" -> {
                byCount = button.equals("SortCount");
                page = 0;
            }
            case "Previous" -> page = Math.floorMod(page - 1, pages);
            case "Next" -> page = (page + 1) % pages;
            case "CartPrev", "CartNext" -> cartPage = Math.floorMod(cartPage + (button.equals("CartPrev") ? -1 : 1),
                Math.max(1, Math.ceilDiv(cart.size(), ROWS)));
            case "Clear" -> resetCart();
            case "Load" -> load();
            case "Step" -> step = (step + 1) % STEPS.length;
            case "Partial" -> {
                partial = !partial;
                notice = !partial ? labels.ui("ledger.entire")
                    : craft == null ? labels.ui("ledger.available") : labels.ui("ledger.whole");
            }
            case "Write" -> write();
            case "Send" -> send();
            default -> {
                int row = button.charAt(button.length() - 1) - '0';
                if (button.startsWith("Fold") || button.startsWith("Hide") || button.startsWith("DropGroup")) {
                    if (!grouping || row >= groups.size()) return;
                    var selected = groups.get(row);
                    var owner = playerRef.getUuid();
                    boolean changed = button.startsWith("DropGroup") ? link.removeCategory(owner, selected)
                        : link.displayCategory(owner, selected, button.startsWith("Hide") ? Mode.HIDDEN
                            : selected.mode(owner) == Mode.FOLDED ? Mode.OPEN : Mode.FOLDED);
                    if (changed) BlockEntities.markChanged(world, x, y, z);
                } else if (button.startsWith("Pick")) {
                    if (grid || grouping) return;
                    int index = page * ROWS + row;
                    if (index < shown.size()) select(shown.get(index), false);
                } else {
                    int index = cartPage * ROWS + row;
                    if (index < cart.size()) adjust(index, button.startsWith("Add") ? STEPS[step] : -STEPS[step]);
                }
            }
        }
    }

    private void add(ItemStack unit, int amount) {
        if (craft != null) {
            notice = labels.ui("ledger.adjust");
            return;
        }
        if (ShoppingListUse.ITEM.equals(unit.getItemId())) {
            notice = labels.ui("ledger.loose");
            return;
        }
        for (int i = 0; i < cart.size(); i++) {
            if (unit.equals(cart.get(i).withQuantity(1))) {
                adjust(i, amount);
                return;
            }
        }
        if (materials) {
            notice = labels.ui("ledger.clearMaterials");
            return;
        }
        if (cart.size() >= Parcel.SLOTS) {
            notice = labels.ui("ledger.limit");
            return;
        }
        cartPage = cart.size() / ROWS;
        cart.add(unit.withQuantity(Math.min(amount, ShoppingListUse.ORDER_LIMIT)));
    }

    private void adjust(int index, int amount) {
        if (craft != null) {
            int requested = craft.count() + amount;
            if (requested < 1) resetCart();
            else {
                int available = craft.available(link.offers(world, x, y, z, playerRef.getUuid()));
                int count = amount < 0 ? requested : Math.max(craft.count(), Math.min(requested, available));
                craft = craft.times(count);
                cart.clear();
                cart.addAll(craft.lines());
                notice = available < requested ? labels.ui("ledger.availableCrafts", available) : labels.ui("ledger.oneGroup");
            }
            return;
        }
        ItemStack line = cart.get(index);
        int limit = materials ? Math.max(ShoppingListUse.ORDER_LIMIT, line.getQuantity()) : ShoppingListUse.ORDER_LIMIT;
        int count = Math.min(limit, line.getQuantity() + amount);
        if (count < 1) cart.remove(index);
        else cart.set(index, line.withQuantity(count));
        cartPage = index / ROWS;
    }

    private void resetCart() {
        craft = null;
        cart.clear();
        cartPage = 0;
        materials = false;
    }

    @Nullable private InventoryComponent.Hotbar hotbar() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid()) return null;
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        return bar != null && bar.getActiveSlot() >= 0 && bar.getActiveSlot() < bar.getInventory().getCapacity() ? bar : null;
    }

    private void load() {
        if (!cart.isEmpty()) {
            notice = labels.ui("ledger.clearFirst");
            return;
        }
        var bar = hotbar();
        if (bar == null) return;
        var held = bar.getInventory().getItemStack(bar.getActiveSlot());
        var lines = ShoppingListUse.read(held);
        materials = lines == null;
        if (materials) lines = ClipboardBook.materials(held);
        if (lines.isEmpty()) {
            materials = false;
            notice = labels.ui("ledger.written");
            return;
        }
        partial = ShoppingListUse.partial(held);
        var recipe = CraftOrder.read(held);
        if (recipe != null) {
            var stock = link.offers(world, x, y, z, playerRef.getUuid());
            var resolved = recipe.stocked(stock);
            int available = resolved.available(stock);
            craft = resolved.times(Math.min(resolved.count(), available));
            cart.addAll(craft.lines());
            cartPage = 0;
            notice = available == 0 ? labels.ui("ledger.waiting")
                : labels.ui("ledger.steps");
            return;
        }
        cart.addAll(lines);
        cartPage = 0;
        notice = materials ? labels.ui("ledger.materialsLoaded") : labels.ui("ledger.listLoaded");
    }

    private void write() {
        if (cart.isEmpty()) {
            notice = labels.ui("ledger.choose");
            return;
        }
        if (cart.size() > Parcel.SLOTS || cart.stream().anyMatch(s -> s.getQuantity() > ShoppingListUse.ORDER_LIMIT)) {
            notice = labels.ui("ledger.writeLimit", ShoppingListUse.ORDER_LIMIT);
            return;
        }
        var bar = hotbar();
        if (bar == null) return;
        short slot = bar.getActiveSlot();
        var held = bar.getInventory().getItemStack(slot);
        boolean requester = StockTuning.requester(held);
        if (requester && address.isEmpty()) {
            notice = labels.ui("ledger.enter");
            return;
        }
        var written = requester ? StockTuning.preset(held, link, address, cart, partial, craft)
            : craft != null ? craft.write(held, partial) : ShoppingListUse.write(held, cart, partial);
        if (requester && written != null) BlockEntities.markChanged(world, x, y, z);
        if (written == null) notice = labels.ui("ledger.holdList");
        else if (held.equals(written) || bar.getInventory().replaceItemStackInSlot(slot, held, written).succeeded())
            notice = requester ? labels.ui("ledger.toRequest") : labels.ui("ledger.toList");
        else notice = labels.ui("ledger.changed");
    }

    private void send() {
        if (cart.isEmpty()) {
            notice = labels.ui("ledger.choose");
            return;
        }
        sending = true;
        String destination = address;
        var order = List.copyOf(cart);
        notice = labels.ui("ledger.checking");
        var recipe = craft;
        link.dispatchAsync(world, x, y, z, playerRef.getUuid(), destination, order, partial, recipe).thenAccept(sent -> {
            sending = false;
            if (differentNetwork()) return;
            notice = sent.problem();
            if (sent.count() > 0) {
                if (recipe == null) notice = labels.ui("ledger.sent", sent.count()).replace("{target}", destination);
                else {
                    int crafts = sent.count() / recipe.unit().stream().mapToInt(ItemStack::getQuantity).sum();
                    notice = labels.ui(crafts == 1 ? "ledger.sentOne" : "ledger.sentMany", crafts).replace("{target}", destination);
                }
                if (cart.equals(order)) resetCart();
            }
            lastScan = world.getTick() - 15;
        });
    }

    private String name(ItemStack stack) {
        Item item = stack.getItem();
        return item == null ? stack.getItemId() : Format.name(item, playerRef.getLanguage());
    }

    private static String shorten(String name, int max) {
        return name.codePointCount(0, name.length()) <= max ? name : name.substring(0, name.offsetByCodePoints(0, max - 1)) + "…";
    }

    /** First match wins, so overlapping filters cannot duplicate a line or its count. */
    private List<Row> grouped(List<Row> stock) {
        if (groups.isEmpty()) return stock;
        var buckets = new ArrayList<List<Row>>();
        for (int i = 0; i <= groups.size(); i++) buckets.add(new ArrayList<>());
        for (var row : stock) {
            int i = 0;
            while (i < groups.size() && !groups.get(i).matches(row.sample)) i++;
            buckets.get(i).add(row);
        }
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            var category = groups.get(i);
            var matches = buckets.get(i);
            if (matches.isEmpty()) continue;
            switch (category.mode(playerRef.getUuid())) {
                case OPEN -> rows.addAll(matches);
                case HIDDEN -> {}
                case FOLDED -> {
                    int amount = Math.clamp(matches.stream().mapToLong(Row::count).sum(), 1, Integer.MAX_VALUE);
                    rows.add(new Row(category.icon(), "+ " + category.name(), amount, category));
                }
            }
        }
        rows.addAll(buckets.getLast());
        return rows;
    }

    private void showGroups(View view) {
        var player = playerRef.getUuid();
        view.text("#CategoriesText", labels.ui(grouping ? "guide.back" : "ledger.groups"));
        view.visible("#CategoryPanel", grouping);
        view.visible("#StockPager", !grouping);
        view.visible("#ShowAll", grouping);
        boolean edit = link.configurable(player);
        view.visible("#Take", grouping && edit && locked);
        view.visible("#Outlet", grouping && edit && locked);
        view.visible("#Register", grouping && edit && locked);
        if (grouping && edit && locked) {
            view.text("#OutletText", labels.ui(link.outlet() ? "threshold.auto" : "market.shut"));
            view.text("#Register", link.contents().size() + " / 27");
        }
        view.visible("#NewGroup", grouping && edit && groups.size() < StockCategory.LIMIT);
        if (!grouping) return;
        view.visible("#GroupHelp", groups.isEmpty());
        for (int i = 0; i < StockCategory.LIMIT; i++) {
            var category = i < groups.size() ? groups.get(i) : null;
            boolean visible = category != null && category.mode(player) != Mode.HIDDEN;
            view.visible("#GroupRow" + i, visible);
            if (!visible) continue;
            view.slots("#GroupIcon" + i, List.of(category.icon()));
            view.text("#GroupName" + i, shorten(category.name(), 17));
            view.text("#Fold" + i + "Text", labels.ui(category.mode(player) == Mode.FOLDED ? "market.open" : "ledger.fold"));
            view.visible("#DropGroup" + i, edit);
        }
    }

    @Override protected void show(@Nonnull View view) {
        if (differentNetwork()) {
            editor.reset();
            resetCart();
            page = 0;
            network = link.network();
            group = link.stockGroup();
            locked = link.locked();
            notice = locked ? labels.ui("ledger.privateHelp") : group == null ? labels.ui("ledger.publicHelp") : labels.ui("ledger.pairedHelp");
        }
        paused = link.powered();
        lastScan = world.getTick();
        groups = link.categories();
        showGroups(view);
        shown = grouped(link.offers(world, x, y, z, playerRef.getUuid()).stream()
            .map(offer -> new Row(offer.sample(), name(offer.sample()), offer.count()))
            .filter(row -> search.matches(row.id(), row.name)).sorted(byCount ? BY_COUNT : BY_NAME).toList());
        empty = shown.isEmpty();
        pages = Math.max(1, Math.ceilDiv(shown.size(), grid ? GRID_SIZE : ROWS));
        page = Math.min(page, pages - 1);
        view.text("#Network", link.networkLabel());
        view.text("#Page", (page + 1) + " / " + pages);
        view.text("#Total", Format.number(shown.stream().mapToLong(Row::count).sum()));
        view.visible("#Empty", !grouping && empty && !search.active());
        view.visible("#NoResults", !grouping && empty && search.active());
        view.visible("#ByName", !byCount);
        view.visible("#ByCount", byCount);
        view.visible("#Paused", paused && !grouping);
        view.visible("#Order", !paused || grouping);
        if (!paused || grouping) query.show(view);
        view.text("#CatalogueText", labels.ui(grid ? "ledger.list" : "ledger.grid"));
        view.visible("#ListCaption", !grouping && !grid);
        view.visible("#GridCaption", !grouping && grid);
        view.visible("#Offers", !grouping && grid && !empty);
        if (!grouping && grid && !empty) {
            int from = page * GRID_SIZE;
            var stock = shown.subList(from, Math.min(shown.size(), from + GRID_SIZE));
            view.slots("#Offers", stock.stream().map(row -> new ItemStack(row.id(), row.count)).toList());
        }
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            view.visible("#Row" + i, !grouping && !grid && index < shown.size());
            if (!grouping && !grid && index < shown.size()) {
                Row row = shown.get(index);
                view.text("#Item" + i, shorten(row.name, 25));
                view.text("#Count" + i, row.count == Integer.MAX_VALUE ? labels.ui("common.infinite") : Format.number(row.count));
                // Preview icons are not transferable. Keep the actual variant and any private metadata on the server.
                view.slots("#Icon" + i, List.of(new ItemStack(row.id(), 1)));
            }
        }
        editor.show(view);
        if (!editor.open()) showCart(view);
    }

    private void showCart(View view) {
        int last = Math.max(1, Math.ceilDiv(cart.size(), ROWS));
        cartPage = Math.min(cartPage, last - 1);
        view.text("#AccessText", labels.ui(locked ? "ledger.private" : "ledger.public"));
        view.text("#CartPage", (cartPage + 1) + " / " + last);
        view.text("#PartialText", labels.ui(partial ? "ledger.some" : "desk.all"));
        view.text("#StepText", "×" + STEPS[step]);
        view.text("#LineTotal", craft == null ? cart.size() + " / " + (materials ? ClipboardBook.limit(true) : Parcel.SLOTS)
            : labels.ui(craft.count() == 1 ? "ledger.oneCraft" : "ledger.crafts", craft.count()));
        String hint = grouping ? labels.ui("ledger.groupsHelp") : labels.ui("ledger.cartHelp");
        if (craft != null && !grouping) hint = labels.ui("ledger.craftHelp");
        if (fillAddress) {
            view.inputValue("#Destination", address);
            fillAddress = false;
        }
        boolean suggesting = addresses.show(view, notice.isEmpty() && !sending && !grouping);
        view.visible("#Notice", !suggesting);
        view.text("#Notice", notice.isEmpty() ? hint : notice);
        for (int i = 0; i < ROWS; i++) {
            int index = cartPage * ROWS + i;
            view.visible("#Cart" + i, index < cart.size());
            if (index < cart.size()) {
                var line = cart.get(index);
                view.slots("#Product" + i, List.of(new ItemStack(line.getItemId(), 1)));
                view.text("#Line" + i, shorten(name(line), 22));
                view.text("#Amount" + i, Integer.toString(line.getQuantity()));
            }
        }
    }

    @Override protected void showLive(@Nonnull View view) {
        if (differentNetwork() || paused != link.powered() || world.getTick() - lastScan >= 15) {
            show(view);
        }
        boolean scanning = !paused && (!empty || link.activity() > 0);
        int frame = scanning ? (int) (world.getTick() & 15) + 1 : 0;
        view.visible("#Online", scanning);
        view.visible("#TopIdle", !scanning);
        for (int i = 1; i <= 16; i++) view.visible("#Top" + i, frame == i);
    }
}
