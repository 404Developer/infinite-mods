package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Both the brush and the block name the two surfaces. Natural restores the actual underlying material. */
public record Finish(Shade body, Shade trim) {
    public static final String BENCH = "Stowage_Finishing_Bench", BRUSH = "Stowage_Finishing_Brush";
    public static final String RED = "Plant_Flower_Common_Red", BLUE = "Plant_Flower_Common_Blue",
        YELLOW = "Plant_Flower_Common_Yellow", LIGHT = "Wood_Lightwood_Planks", DARK = "Wood_Blackwood_Planks",
        CLOTH = "Ingredient_Fibre";
    private static final String KEY = "StowageFinish";
    static final KeyedCodec<String> DATA = new KeyedCodec<>(KEY, Codec.STRING);

    public enum Shade {
        Natural("Original", "#b87333", "#f8c568", "#73391f", CLOTH),
        Lightwood("Lightwood", "#e5bf88", "#fff2cf", "#976342", LIGHT),
        Blackwood("Blackwood", "#4a475c", "#928399", "#292337", DARK),
        Red("Madder", "#bc4042", "#ff9880", "#672537", RED),
        Yellow("Saffron", "#e6a332", "#ffe983", "#984720", YELLOW),
        Blue("Indigo", "#436fb7", "#96d7ff", "#2a3468", BLUE),
        Orange("Amber", "#e96d30", "#ffc46a", "#9a3626", RED, YELLOW),
        Green("Fern", "#42845b", "#b5de79", "#204739", BLUE, YELLOW),
        Violet("Heather", "#8d589e", "#e3a1df", "#44295e", RED, BLUE);

        final String label, mid, bright, shadow;
        final List<String> materials;

        boolean primary() { return this == Red || this == Blue || this == Yellow; }

        Shade mix(Shade other) {
            if (!primary() || !other.primary()) return null;
            if (this == other) return this;
            for (var shade : values()) {
                if (shade.materials.containsAll(materials) && shade.materials.containsAll(other.materials)) return shade;
            }
            return null;
        }

        Shade(String label, String mid, String bright, String shadow, String... materials) {
            this.label = label;
            this.mid = mid;
            this.bright = bright;
            this.shadow = shadow;
            this.materials = List.of(materials);
        }
    }

    public static final Finish NATURAL = new Finish(Shade.Natural, Shade.Natural);
    private static final Map<String, Finish> KNOWN = new HashMap<>();
    static {
        for (var body : Shade.values()) for (var trim : Shade.values()) {
            var finish = new Finish(body, trim);
            KNOWN.put(finish.code(), finish);
        }
    }

    public String code() { return equals(NATURAL) ? "" : body.name() + "_" + trim.name(); }
    static Finish parse(String code) { return KNOWN.get(code); }

    /** Accumulate the inputs for one physical cabinet. Pay separately for each changed surface. */
    int cost(Finish old, Map<String, Integer> bill) {
        if (body != old.body) for (var id : body.materials) bill.merge(id, 1, Integer::sum);
        if (trim != old.trim) for (var id : trim.materials) bill.merge(id, 1, Integer::sum);
        return (body == old.body ? 0 : 1) + (trim == old.trim ? 0 : 1);
    }

    static boolean brush(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.getQuantity() == 1 && BRUSH.equals(stack.getItemId()) && stack.isValid();
    }

    @SuppressWarnings("deprecation")
    static boolean blank(ItemStack stack) {
        return brush(stack) && (stack.getMetadata() == null || !stack.getMetadata().containsKey(KEY));
    }

    public static Finish read(ItemStack stack) {
        if (!brush(stack)) return null;
        try {
            String text = stack.getFromMetadataOrNull(DATA);
            return text != null && text.startsWith("1/") ? parse(text.substring(2)) : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    ItemStack write(ItemStack original) {
        if (!blank(original) && read(original) == null) return null;
        try {
            var next = original.withMetadata(DATA, "1/" + code());
            ItemMetadataValidation.requireValid(next.getMetadata());
            return equals(read(next)) ? next : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}
