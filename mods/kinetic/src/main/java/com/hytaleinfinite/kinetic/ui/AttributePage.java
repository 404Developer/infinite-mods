package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The card is edited in its original slot. Every property can be tested against another hotbar item. */
public final class AttributePage extends BlockScreen {
    private static final List<String> ROWS = List.of("Rule0", "Rule1", "Rule2", "Rule3", "Rule4", "Rule5");
    private static final List<String> BUTTONS = List.of("Rule0", "Rule1", "Rule2", "Rule3", "Rule4", "Rule5",
        "Earlier", "Later", "Sample", "Reset", "Policy", "Logic", "Previous", "Next");

    private final ItemContainer bar;
    private final short slot;
    private ItemStack card;
    private HandlingFilter filter;
    private short preview;
    private int page;

    private AttributePage(PlayerRef reader, World world, ItemContainer bar, short slot) {
        super(reader, world, new Vector3i(), "Pages/Infinite/Kinetic_Attribute_Filter.ui");
        this.slot = slot;
        this.bar = bar;
        card = bar.getItemStack(slot);
        filter = HandlingFilter.read(card);
        preview = slot;
        select(1);
    }

    @Nullable
    private static InventoryComponent.Hotbar hand(PlayerRef reader, World world) {
        var ref = reader.getReference();
        if (!world.isInThread() || ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null) return null;
        return ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
    }

    public static boolean open(PlayerRef reader, World world, @Nullable InteractionContext context) {
        var hand = hand(reader, world);
        if (hand == null) return false;
        short slot = hand.getActiveSlot();
        ItemContainer bar = hand.getInventory();
        if (slot < 0 || slot >= bar.getCapacity()) return false;
        ItemStack card = bar.getItemStack(slot);
        if (ItemStack.isEmpty(card) || card.getQuantity() != 1 || !Handling.ATTRIBUTE.equals(card.getItemId())) return false;
        if (context != null && (context.getHeldItemContainer() != bar || context.getHeldItemSlot() != slot
            || !card.equals(context.getHeldItem()))) return false;
        var ref = reader.getReference();
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player == null || player.getPageManager().getCustomPage() != null) return false;
        player.getPageManager().openCustomPage(ref, ref.getStore(), new AttributePage(reader, world, bar, slot));
        return true;
    }

    @Override protected boolean isThere() {
        var hand = hand(playerRef, world);
        return hand != null && hand.getInventory() == bar && hand.getActiveSlot() == slot
            && card.equals(bar.getItemStack(slot));
    }

    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    private void select(int delta) {
        for (int i = 0; i < bar.getCapacity(); i++) {
            preview = (short) Math.floorMod(preview + delta, bar.getCapacity());
            if (preview != slot && !ItemStack.isEmpty(bar.getItemStack(preview))) return;
        }
        preview = slot;
    }

    @Override protected void click(@Nonnull String button) {
        if (!isThere()) return;
        HandlingFilter next;
        switch (button) {
            case "Earlier", "Later" -> { select("Earlier".equals(button) ? -1 : 1); return; }
            case "Previous", "Next" -> { page = 1 - page; return; }
            case "Sample" -> next = preview == slot ? filter.clear() : filter.sample(bar.getItemStack(preview));
            case "Reset" -> next = filter.resetProperties();
            case "Policy" -> next = filter.change(true);
            case "Logic" -> next = filter.toggleAll();
            default -> {
                int row = ROWS.indexOf(button);
                if (row < 0) return;
                next = filter.cycle(HandlingFilter.PROPERTIES.get(page * ROWS.size() + row));
            }
        }
        ItemStack written = RoutingTools.write(card, next);
        if (card.equals(bar.getItemStack(slot)) && bar.replaceItemStackInSlot(slot, card, written).succeeded()) {
            card = written;
            filter = next;
        }
    }

    private static String shortName(String name) {
        return name.length() > 20 ? name.substring(0, 19) + "…" : name;
    }

    @Override protected void show(@Nonnull View view) {
        ItemStack example = preview == slot ? null : bar.getItemStack(preview);
        boolean empty = ItemStack.isEmpty(example);
        String name = empty ? "Add hotbar items" : shortName(Format.name(example.getItem(), playerRef.getLanguage()));
        view.text("#Preview", empty ? name : (preview + 1) + " · " + name);
        view.text("#LogicText", filter.all() ? "Match all" : "Match any");
        view.text("#PolicyText", filter.denies() ? "Deny" : "Allow");
        view.text("#Page", (page + 1) + " / 2");
        for (int row = 0; row < ROWS.size(); row++) {
            var property = HandlingFilter.PROPERTIES.get(page * ROWS.size() + row);
            view.text("#Property" + row, property.label());
            view.text("#Test" + row, empty ? "–" : filter.test(property, example) ? "Yes" : "No");
            view.text("#State" + row, !filter.selected(property) ? "Ignore" : filter.inverted(property) ? "Exclude" : "Require");
            view.visible("#Active" + row, filter.selected(property));
        }
        var sample = filter.samples().isEmpty() ? null : new ItemStack(filter.samples().getFirst(), 1);
        String saved = ItemStack.isEmpty(sample) || sample.getItem() == null ? "none"
            : shortName(Format.name(sample.getItem(), playerRef.getLanguage()));
        String result = !filter.ready() ? filter.count() == 0 ? "Choose properties" : "Pick a valid sample"
            : empty ? "Ready" : filter.accepts(example) ? "Passes" : "Blocked";
        view.text("#Status", result + " · " + filter.count() + " selected · Sample " + saved);
    }
}
