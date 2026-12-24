package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import java.util.ArrayList;
import javax.annotation.Nullable;

/** Independent enchantments coexist on the same piece of equipment. Every design can be overcharged. */
public enum Glyph {
    EDGE("Edge", "Add 2 damage to a direct strike.", 5, 1),
    VOLLEY("Volley", "Add 3 damage to a projectile.", 5, 2),
    DRAIN("Drain", "Recover 2 health on a kill.", 3, 4),
    HARVEST("Harvest", "Add 25% gathering power per rank, 100% for railgun cuts.", 5, 1),
    GUARD("Guard", "Reduce incoming damage by 4%.", 4, 1),
    FEATHER("Feather", "Reduce fall damage by 10%.", 4, 2),
    EMBER("Ember", "Reduce fire damage by 10%.", 4, 2),
    MIRROR("Mirror", "Reduce projectile damage by 8%.", 4, 2),
    BREATH("Breath", "Restore 1 oxygen each second.", 3, 4),
    ENDURANCE("Endurance", "Restore 1 stamina each second.", 3, 2),
    MEND("Mend", "Repair 1 durability every 10 seconds.", 1, 4),
    INDUCTION("Induction", "Gain 128 E/s and save 12.5% on electric actions per rank (75% cap).", 3, 4),
    SPECIMEN("Specimen", "Drill, Starsteel area or Railgun beam. Keep one block instead of extra drops.", 1, 4),
    YIELD("Yield", "Drill, Starsteel area or Railgun beam. Add one mineral per rank, up to six.", 3, 4);

    public final String title;
    public final String detail;
    public final int normal;
    final int weight;
    private final String key;

    Glyph(String title, String detail, int normal, int weight) {
        this.title = title;
        this.detail = detail;
        this.normal = normal;
        this.weight = weight;
        this.key = "CircuitryGlyph" + title;
    }

    public static boolean equipment(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1 || !stack.isValid() || stack.getItem().getMaxStack() != 1) return false;
        var item = stack.getItem();
        return item.getArmor() != null || item.getWeapon() != null || item.getTool() != null || powered(stack)
            || FieldTools.AXE.equals(stack.getItemId()) || FieldTools.PICK.equals(stack.getItemId());
    }

    private static boolean powered(ItemStack stack) {
        Equipment kind = Equipment.of(stack);
        return kind != null && kind != Equipment.BATTERY && kind != Equipment.HIGH_CAPACITY;
    }

    public boolean supports(ItemStack stack) {
        if (!equipment(stack)) return false;
        var item = stack.getItem();
        var kind = Equipment.of(stack);
        return switch (this) {
            case EDGE, DRAIN -> item.getWeapon() != null || item.getTool() != null || kind == Equipment.MACE
                || kind == Equipment.RAILGUN || FieldTools.AXE.equals(stack.getItemId()) || FieldTools.PICK.equals(stack.getItemId());
            case VOLLEY -> item.getWeapon() != null;
            case GUARD, FEATHER, EMBER, MIRROR, BREATH, ENDURANCE -> item.getArmor() != null;
            case MEND -> stack.getMaxDurability() > 0;
            case HARVEST -> item.getTool() != null || kind == Equipment.RAILGUN;
            case INDUCTION -> powered(stack);
            case SPECIMEN, YIELD -> kind == Equipment.DRILL || kind == Equipment.RAILGUN
                || FieldTools.PICK.equals(stack.getItemId());
        };
    }

    int read(@Nullable ItemStack stack) {
        try {
            Integer value = ItemStack.isEmpty(stack) ? null : stack.getFromMetadataOrNull(key, Codec.INTEGER);
            if (value == null) return 0;
            return value >= 0 && value <= 255 ? value : -1;
        } catch (RuntimeException malformed) {
            return -1;
        }
    }

    public int level(@Nullable ItemStack stack) {
        return Math.max(0, read(stack));
    }

    /** Rank 255 is the serialization boundary. The soul budget generally limits overcharging much earlier. */
    public int price(ItemStack stack, boolean crucible) {
        if (!supports(stack)) return 0;
        return Enchantments.find(Enchantments.id(this)).price(read(stack) + 1, crucible);
    }

    @Nullable
    public ItemStack raise(ItemStack input, boolean crucible) {
        if (price(input, crucible) == 0) return null;
        return write(input, level(input) + 1);
    }

    ItemStack write(ItemStack input, int rank) {
        var result = input.withMetadata(key, Codec.INTEGER, rank);
        var previous = input.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var name = previous == null ? null : previous.getName();
        var text = previous == null ? null : previous.getDescription();
        if (name == null) name = input.getItem().getTranslationMessage();
        if (text == null) text = input.getItem().getDescriptionTranslationMessage();
        var children = text == null ? null : text.getFormattedMessage().children;
        if (children != null && children.length >= 3 && "circuitry.equipment.charge".equals(children[0].messageId)) {
            text = text.getChildren().getLast();
            children = text.getFormattedMessage().children;
        }
        if (children != null && children.length == 3 && "circuitry.soul.ranks".equals(children[0].messageId)) {
            text = text.getChildren().getLast();
        }
        var lines = new ArrayList<String>();
        for (var glyph : values()) {
            int level = glyph.level(result);
            if (level > 0) lines.add(glyph.title + " " + level);
        }
        var description = Message.join(Message.translation("circuitry.soul.ranks").param("ranks", String.join(" · ", lines))
            .color("#a6e2f4"), Message.raw("\n"), text == null ? Message.raw("") : text);
        result = result.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(name, description));
        return powered(result) ? Equipment.charged(result, Equipment.energy(result)) : result;
    }
}
