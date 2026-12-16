package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.bson.BsonString;

/** One reversible inscription per durable tool or piece of armour. Rank is carried by the actual item. */
public final class Runes {
    private static final String KEY = "CircuitryRune";
    private static final String DISPLAY = ItemDisplayMetadata.KEY;
    public static final int MAX = 3;

    public enum Action {
        TEMPER, RENEW, REPAIR, RECOVER;

        public static Action of(String name) {
            for (var action : values()) {
                if (action.name().equals(name)) return action;
            }
            return TEMPER;
        }
    }

    public record Mark(Action action, int rank, double base) {}
    public record Result(ItemStack item, int crystals, int recovered, long cost) {}

    private Runes() {}

    public static boolean accepts(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.getQuantity() == 1 && stack.getItem().getMaxStack() == 1
            && (stack.getItem().getArmor() != null || stack.getItemId().startsWith("Tool_") && stack.getItem().getTool() != null)
            && stack.getMaxDurability() > 0 && Double.isFinite(stack.getMaxDurability())
            && stack.getDurability() >= 0 && stack.getDurability() <= stack.getMaxDurability();
    }

    @SuppressWarnings("deprecation") // Preserve third-party metadata and custom labels through the public BSON API.
    private static BsonDocument data(ItemStack item) {
        var data = item.getMetadata();
        return data == null ? new BsonDocument() : data;
    }

    @Nullable
    public static Mark mark(@Nullable ItemStack stack) {
        if (!accepts(stack)) return null;
        var record = data(stack).get(KEY);
        if (record == null || !record.isDocument()) return null;
        var tag = record.asDocument();
        if (!tag.isString("Type") || !tag.isInt32("Rank") || !tag.isDouble("Base")) return null;
        String type = tag.getString("Type").getValue();
        int rank = tag.getInt32("Rank").getValue();
        double base = tag.getDouble("Base").getValue();
        Action action = Action.of(type);
        if (!action.name().equals(type) || action != Action.TEMPER && action != Action.RENEW
                || rank < 1 || rank > MAX || !Double.isFinite(base) || base <= 0) return null;
        return new Mark(action, rank, base);
    }

    private static ItemStack resize(ItemStack item, double max) {
        // Rescaling the fraction prevents a free repair by repeatedly binding and removing a rune.
        double wear = item.getDurability() / item.getMaxDurability();
        return item.withMaxDurability(max).withDurability(Math.clamp(wear * max, 0, max));
    }

    /** Returns a proposed result without changing the input, even during output checks and previews. */
    @Nullable
    public static Result preview(Action action, @Nullable ItemStack stack) {
        if (!accepts(stack)) return null;
        var mark = mark(stack);
        if (mark == null && data(stack).containsKey(KEY)) return null;
        if (action == Action.REPAIR) {
            if (stack.getDurability() >= stack.getMaxDurability()) return null;
            return new Result(stack.withDurability(stack.getMaxDurability()), 1, 0, 3_000);
        }
        var data = data(stack).clone();
        if (action == Action.RECOVER) {
            if (mark == null) return null;
            var tag = data.remove(KEY).asDocument();
            data.remove(DISPLAY);
            if (tag.isDocument("Label")) data.put(DISPLAY, tag.getDocument("Label"));
            ItemStack clean = stack.withMetadata(data.isEmpty() ? null : data);
            if (mark.action == Action.TEMPER) {
                // Keep any permanent wear penalty accumulated after tempering.
                double max = Math.min(mark.base, stack.getMaxDurability() / (1 + .25 * mark.rank));
                clean = resize(clean, max);
            }
            return new Result(clean, 0, mark.rank, 2_000L * mark.rank);
        }
        if (mark != null && (mark.action != action || mark.rank >= MAX)) return null;
        int rank = mark == null ? 1 : mark.rank + 1;
        double base = mark == null ? stack.getMaxDurability()
            : Math.min(mark.base, stack.getMaxDurability() / (action == Action.TEMPER ? 1 + .25 * mark.rank : 1));
        var label = mark == null ? data.get(DISPLAY) : data.getDocument(KEY).get("Label");
        var tag = new BsonDocument("Type", new BsonString(action.name()))
            .append("Rank", new BsonInt32(rank)).append("Base", new BsonDouble(base));
        if (label != null && label.isDocument()) tag.put("Label", label);
        data.put(KEY, tag);
        data.remove(DISPLAY);
        if (label != null && label.isDocument()) data.put(DISPLAY, label);
        ItemStack enchanted = stack.withMetadata(data);
        var prior = enchanted.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var name = prior == null || prior.getName() == null ? stack.getItem().getTranslationMessage() : prior.getName();
        var details = prior == null || prior.getDescription() == null
            ? stack.getItem().getDescriptionTranslationMessage() : prior.getDescription();
        var suffix = Message.translation(action == Action.TEMPER ? "circuitry.rune.temper" : "circuitry.rune.renew")
            .param("level", "I".repeat(rank)).color("#84efdd");
        var title = Message.join(name, Message.raw(" · "), suffix);
        enchanted = enchanted.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(title, details));
        if (action == Action.TEMPER) enchanted = resize(enchanted, base * (1 + .25 * rank));
        return new Result(enchanted, 1, 0, 6_000L * rank);
    }

    /** Renewal works only on worn pieces and the selected tool. Spare stacks in pockets stay untouched. */
    static void tick(World world) {
        if (world.getTick() % Math.max(1, 10 * world.getTps()) != 0) return;
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            var ref = ChargeStations.live(world, player);
            if (ref == null) continue;
            var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
            var hand = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            if (armor != null) {
                var items = armor.getInventory();
                for (short slot = 0; slot < items.getCapacity(); slot++) renew(items, slot);
            }
            if (hand != null) renew(hand.getInventory(), hand.getActiveSlot());
        }
    }

    public static boolean renew(ItemContainer items, short slot) {
        if (slot < 0 || slot >= items.getCapacity()) return false;
        var item = items.getItemStack(slot);
        var mark = mark(item);
        if (mark == null || mark.action != Action.RENEW || item.getDurability() >= item.getMaxDurability()) return false;
        return Equipment.replace(items, slot, item,
            item.withDurability(Math.min(item.getMaxDurability(), item.getDurability() + mark.rank)));
    }
}
