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
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockTuning;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Only the channel belongs to the link. Search terms and the unsent order belong to one viewer. */
public final class FreightScreen extends BlockScreen {
    public static final String ID = "Kinetic_Stock_Ledger";
    private static final int ROWS = 6;
    private static final int GRID_SIZE = 9 * 6;
    private static final int[] STEPS = {1, 10, Parcel.LIMIT, 256, 1024, ShoppingListUse.ORDER_LIMIT};
    private static final List<String> BUTTONS = buttonsForRows();

    private record Row(ItemStack sample, String name, int count) {
        String id() { return sample.getItemId(); }
    }
    private static final Comparator<Row> BY_NAME = Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(Row::id).thenComparingInt(row -> row.sample.hashCode());
    private static final Comparator<Row> BY_COUNT = Comparator.comparingInt(Row::count).reversed().thenComparing(BY_NAME);

    private final Freight link;
    private final ArrayList<ItemStack> cart = new ArrayList<>();
    private List<Row> shown = List.of();
    private StockSearch search = new StockSearch("");
    private String address = "";
    private String notice = "";
    private int cartPage;
    private int step;
    private boolean grid;
    private int page;
    private int pages = 1;
    private int network;
    private java.util.UUID group;

    private boolean differentNetwork() {
        return network != link.network() || locked != link.locked() || !java.util.Objects.equals(group, link.stockGroup());
    }
    private boolean locked;
    private boolean materials;
    private boolean partial;
    private boolean byCount;
    private boolean empty;
    private boolean paused;
    private long lastScan;

    private static List<String> buttonsForRows() {
        var keys = new ArrayList<>(List.of("Minus", "Plus", "SortName", "SortCount", "Previous", "Next",
            "Access", "Catalogue", "CartPrev", "CartNext", "Step", "Partial", "Write", "Load", "Clear", "Send"));
        for (int i = 0; i < ROWS; i++) {
            keys.add("Pick" + i);
            keys.add("Add" + i);
            keys.add("Less" + i);
        }
        return List.copyOf(keys);
    }

    private FreightScreen(PlayerRef player, World world, Vector3i pos, Freight link) {
        super(player, world, pos, "Pages/Infinite/" + ID + ".ui");
        this.link = link;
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
        if (!grid || !nearby() || differentNetwork() || slot < 0 || slot >= GRID_SIZE) return;
        int index = page * GRID_SIZE + slot;
        if (index >= shown.size()) return;
        var sample = shown.get(index).sample;
        add(sample, right ? Math.max(1, sample.getItem().getMaxStack()) : STEPS[step]);
    }

    @Override @Nonnull protected List<String> textFields() { return List.of("Search", "Destination"); }
    @Override protected boolean requiresCurrentView(@Nonnull String button) {
        return switch (button) {
            case "Send", "Write", "Load", "Access" -> true;
            default -> button.startsWith("Pick");
        };
    }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        notice = "";
        if ("Search".equals(field)) {
            search = new StockSearch(value);
            page = 0;
        } else if ("Destination".equals(field)) {
            address = Parcel.clean(value);
            if (address.isEmpty() && !value.isEmpty()) notice = "Check the address";
        }
    }

    @Override protected void click(@Nonnull String button) {
        if (!nearby() || !BUTTONS.contains(button)) return;
        // A second event in the same tick may sort the new list. Never act on a stale cart or row.
        if (differentNetwork()
            && !button.equals("SortName") && !button.equals("SortCount")) return;
        notice = "";
        switch (button) {
            case "Minus", "Plus", "Access" -> {
                if (!link.configurable(playerRef.getUuid())) {
                    notice = "Only the builder can change network settings";
                    return;
                }
                if ("Access".equals(button)) {
                    if (!link.togglePrivate(playerRef.getUuid())) return;
                } else link.cycleNetwork(button.equals("Plus") ? 1 : -1);
                BlockEntities.markChanged(world, x, y, z);
            }
            case "Catalogue" -> {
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
                notice = partial ? "Send any available items" : "Require the entire order";
            }
            case "Write" -> write();
            case "Send" -> send();
            default -> {
                int row = button.charAt(button.length() - 1) - '0';
                if (button.startsWith("Pick")) {
                    if (grid) return;
                    int index = page * ROWS + row;
                    if (index < shown.size()) add(shown.get(index).sample, STEPS[step]);
                } else {
                    int index = cartPage * ROWS + row;
                    if (index < cart.size()) adjust(index, button.startsWith("Add") ? STEPS[step] : -STEPS[step]);
                }
            }
        }
    }

    private void add(ItemStack unit, int amount) {
        if (ShoppingListUse.ITEM.equals(unit.getItemId())) {
            notice = "Order loose products only";
            return;
        }
        for (int i = 0; i < cart.size(); i++) {
            if (unit.equals(cart.get(i).withQuantity(1))) {
                adjust(i, amount);
                return;
            }
        }
        if (materials) {
            notice = "Clear the materials to add other items";
            return;
        }
        if (cart.size() >= Parcel.SLOTS) {
            notice = "Nine products per order";
            return;
        }
        cartPage = cart.size() / ROWS;
        cart.add(unit.withQuantity(Math.min(amount, ShoppingListUse.ORDER_LIMIT)));
    }

    private void adjust(int index, int amount) {
        ItemStack line = cart.get(index);
        int limit = materials ? Math.max(ShoppingListUse.ORDER_LIMIT, line.getQuantity()) : ShoppingListUse.ORDER_LIMIT;
        int count = Math.min(limit, line.getQuantity() + amount);
        if (count < 1) cart.remove(index);
        else cart.set(index, line.withQuantity(count));
        cartPage = index / ROWS;
    }

    private void resetCart() {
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
            notice = "Clear the current order first";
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
            notice = "Use a written list or printer checklist";
            return;
        }
        partial = ShoppingListUse.partial(held);
        cart.addAll(lines);
        cartPage = 0;
        notice = materials ? "Loaded unchecked printer supplies" : "Loaded your shopping list";
    }

    private void write() {
        if (cart.isEmpty()) {
            notice = "Choose at least one item first";
            return;
        }
        if (cart.size() > Parcel.SLOTS || cart.stream().anyMatch(s -> s.getQuantity() > ShoppingListUse.ORDER_LIMIT)) {
            notice = "Write up to 9 products of " + ShoppingListUse.ORDER_LIMIT + " each";
            return;
        }
        var bar = hotbar();
        if (bar == null) return;
        short slot = bar.getActiveSlot();
        var held = bar.getInventory().getItemStack(slot);
        boolean requester = StockTuning.requester(held);
        if (requester && address.isEmpty()) {
            notice = "Enter a delivery address";
            return;
        }
        var written = requester ? StockTuning.preset(held, link, address, cart, partial)
            : ShoppingListUse.write(held, cart, partial);
        if (written == null) notice = "Hold a shopping list or stock requester";
        else if (held.equals(written) || bar.getInventory().replaceItemStackInSlot(slot, held, written).succeeded())
            notice = requester ? "Saved to your held requesters" : "Saved to your shopping list";
        else notice = "The held item changed";
    }

    private void send() {
        if (cart.isEmpty()) {
            notice = "Choose at least one item first";
            return;
        }
        var sent = link.dispatch(world, x, y, z, playerRef.getUuid(), address, List.copyOf(cart), partial);
        notice = sent.problem();
        if (sent.count() > 0) {
            notice = "Sent " + sent.count() + " to " + address;
            resetCart();
        }
    }

    private String name(ItemStack stack) {
        Item item = stack.getItem();
        return item == null ? stack.getItemId() : Format.name(item, playerRef.getLanguage());
    }

    private static String shorten(String name, int max) {
        return name.codePointCount(0, name.length()) <= max ? name : name.substring(0, name.offsetByCodePoints(0, max - 1)) + "…";
    }

    @Override protected void show(@Nonnull View view) {
        if (differentNetwork()) {
            resetCart();
            page = 0;
            network = link.network();
            group = link.stockGroup();
            locked = link.locked();
            notice = locked ? "Private · Only your locked stations" : group == null ? "Public · Shared with all players" : "Paired · Copy this link to connect";
        }
        paused = link.powered();
        lastScan = world.getTick();
        shown = link.offers(world, x, y, z, playerRef.getUuid()).stream()
            .map(offer -> new Row(offer.sample(), name(offer.sample()), offer.count()))
            .filter(row -> search.matches(row.id(), row.name)).sorted(byCount ? BY_COUNT : BY_NAME).toList();
        empty = shown.isEmpty();
        pages = Math.max(1, Math.ceilDiv(shown.size(), grid ? GRID_SIZE : ROWS));
        page = Math.min(page, pages - 1);
        view.text("#Network", link.networkLabel());
        view.text("#Page", (page + 1) + " / " + pages);
        view.text("#Total", Format.number(shown.stream().mapToLong(Row::count).sum()));
        view.visible("#Empty", empty && !search.active());
        view.visible("#NoResults", empty && search.active());
        view.visible("#ByName", !byCount);
        view.visible("#ByCount", byCount);
        view.visible("#Paused", paused);
        view.visible("#Order", !paused);
        view.text("#CatalogueText", grid ? "List" : "Grid");
        view.visible("#ListCaption", !grid);
        view.visible("#GridCaption", grid);
        view.visible("#Offers", grid && !empty);
        if (grid && !empty) {
            int from = page * GRID_SIZE;
            var stock = shown.subList(from, Math.min(shown.size(), from + GRID_SIZE));
            view.slots("#Offers", stock.stream().map(row -> new ItemStack(row.id(), row.count)).toList());
        }
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            view.visible("#Row" + i, !grid && index < shown.size());
            if (!grid && index < shown.size()) {
                Row row = shown.get(index);
                view.text("#Item" + i, shorten(row.name, 25));
                view.text("#Count" + i, row.count == Integer.MAX_VALUE ? "Infinite" : Format.number(row.count));
                // Preview icons are not transferable. Keep the actual variant and any private metadata on the server.
                view.slots("#Icon" + i, List.of(new ItemStack(row.id(), 1)));
            }
        }
        showCart(view);
    }

    private void showCart(View view) {
        int last = Math.max(1, Math.ceilDiv(cart.size(), ROWS));
        cartPage = Math.min(cartPage, last - 1);
        view.text("#AccessText", locked ? "Private" : "Public");
        view.text("#CartPage", (cartPage + 1) + " / " + last);
        view.text("#PartialText", partial ? "Some" : "All");
        view.text("#StepText", "×" + STEPS[step]);
        view.text("#LineTotal", cart.size() + " / " + (materials ? ClipboardBook.limit(true) : Parcel.SLOTS));
        view.text("#Notice", notice.isEmpty() ? "Load a list or choose stock · All requires every item" : notice);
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
