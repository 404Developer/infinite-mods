package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.freight.Freight;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A live inventory of nearby stock. Only the network belongs to the link. Sort and page belong to the viewer. */
public final class FreightScreen extends BlockScreen {
    public static final String ID = "Kinetic_Stock_Ledger";
    private static final int ROWS = 6;
    private static final List<String> BUTTONS = List.of("Minus", "Plus", "SortName", "SortCount", "Previous", "Next");

    private record Row(String id, String name, int count) {}
    private static final Comparator<Row> BY_NAME = Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(Row::id);
    private static final Comparator<Row> BY_COUNT = Comparator.comparingInt(Row::count).reversed().thenComparing(BY_NAME);

    private final Freight link;
    private int page;
    private int pages = 1;
    private int network;
    private boolean byCount;
    private boolean empty;
    private boolean paused;
    private long lastScan;

    private FreightScreen(PlayerRef player, World world, Vector3i pos, Freight link) {
        super(player, world, pos, "Pages/Infinite/" + ID + ".ui");
        this.link = link;
    }

    @Nullable
    public static FreightScreen open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        var store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        if (pos == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        Freight link = Freight.at(world, pos.x, pos.y, pos.z);
        return link != null && link.kind() == Freight.LINK ? new FreightScreen(player, world, pos, link) : null;
    }

    @Override protected boolean isThere() { return Freight.at(world, x, y, z) == link; }
    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    @Override
    protected void click(@Nonnull String button) {
        switch (button) {
            case "Minus", "Plus" -> {
                link.cycleNetwork(button.equals("Plus") ? 1 : -1);
                BlockEntities.markChanged(world, x, y, z);
                page = 0;
            }
            case "SortName", "SortCount" -> {
                byCount = button.equals("SortCount");
                page = 0;
            }
            case "Previous" -> page = Math.floorMod(page - 1, pages);
            case "Next" -> page = (page + 1) % pages;
        }
    }

    private Row row(Freight.Stock stock) {
        Item item = Item.getAssetMap().getAsset(stock.item());
        String name = item == null ? stock.item() : Format.name(item, playerRef.getLanguage());
        return new Row(stock.item(), name, stock.count());
    }

    private static String shortName(String name) {
        return name.codePointCount(0, name.length()) <= 28 ? name : name.substring(0, name.offsetByCodePoints(0, 27)) + "…";
    }

    @Override
    protected void show(@Nonnull View view) {
        if (network != link.network()) {
            page = 0;
            network = link.network();
        }
        paused = link.powered();
        lastScan = world.getTick();
        var rows = link.ledger(world, x, y, z).stream().map(this::row).sorted(byCount ? BY_COUNT : BY_NAME).toList();
        empty = rows.isEmpty();
        pages = Math.max(1, Math.ceilDiv(rows.size(), ROWS));
        page = Math.min(page, pages - 1);
        view.text("#Network", Integer.toString(network));
        view.text("#Page", (page + 1) + " / " + pages);
        view.text("#Total", Format.number(rows.stream().mapToLong(Row::count).sum()));
        view.visible("#Empty", empty);
        view.visible("#ByName", !byCount);
        view.visible("#ByCount", byCount);
        view.visible("#Paused", paused);
        view.visible("#Order", !paused);
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            view.visible("#Row" + i, index < rows.size());
            if (index < rows.size()) {
                Row row = rows.get(index);
                view.text("#Item" + i, shortName(row.name()));
                view.text("#Count" + i, Format.number(row.count()));
                // Icons are not bound to slots. No inventory or item metadata is sent to the page.
                view.slots("#Icon" + i, List.of(new ItemStack(row.id(), 1)));
            }
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        // The header moves every tick. Limit full inventory scans to twice per second plus explicit clicks.
        if (network != link.network() || paused != link.powered() || world.getTick() - lastScan >= 15) {
            show(view);
        }
        boolean scanning = !paused && (!empty || link.activity() > 0);
        int frame = scanning ? (int) (world.getTick() & 15) + 1 : 0;
        view.visible("#Online", scanning);
        view.visible("#TopIdle", !scanning);
        for (int i = 1; i <= 16; i++) {
            view.visible("#Top" + i, frame == i);
        }
    }
}
