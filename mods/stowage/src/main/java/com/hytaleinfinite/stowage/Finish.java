package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A two-surface finish, a whole timber frame or a seven-piece barrel inlay. */
public record Finish(Shade body, Shade trim, Timber frame, int inlay) {
    public Finish(Shade body, Shade trim) { this(body, trim, null, -1); }

    public enum Timber {
        Lightwood("#e5bf88", "#fff2cf", "#976342"),
        Blackwood("#4a475c", "#928399", "#292337"),
        Darkwood("#754257", "#BB8679", "#432339"),
        Deadwood("#92776B", "#CDC2A7", "#4B3B41"),
        Drywood("#C98553", "#F7D291", "#764630"),
        Goldenwood("#D89B3C", "#FFE398", "#995920"),
        Greenwood("#79975B", "#C8DB91", "#36482B"),
        Hardwood("#A95939", "#EEAC6B", "#5E2C2E"),
        Redwood("#B94B3B", "#F2AB75", "#64232C"),
        Softwood("#DAAD72", "#FCE2B4", "#8F5639"),
        Tropicalwood("#AC5350", "#F0B283", "#5A2835");

        final String mid, bright, shadow;
        Timber(String mid, String bright, String shadow) {
            this.mid = mid;
            this.bright = bright;
            this.shadow = shadow;
        }
        public String plank() { return "Wood_" + name() + "_Planks"; }
    }

    public static Finish frame(Timber timber) {
        return switch (timber) {
            case Lightwood -> new Finish(Shade.Lightwood, Shade.Lightwood);
            case Blackwood -> new Finish(Shade.Blackwood, Shade.Blackwood);
            default -> new Finish(Shade.Natural, Shade.Natural, timber, -1);
        };
    }

    public static Finish barrel(int bits) {
        if (bits < 0 || bits >= 128) throw new IllegalArgumentException("Seven inlay pieces required");
        return new Finish(Shade.Natural, Shade.Natural, null, bits);
    }

    public boolean regional() { return inlay >= 0; }
    Shade piece(int number) {
        if (regional()) return (inlay & (1 << number)) != 0 ? Shade.Blackwood : Shade.Lightwood;
        return number < 2 ? body : number < 5 ? trim : Shade.Natural;
    }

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
        for (var timber : Timber.values()) {
            var finish = frame(timber);
            KNOWN.put(finish.code(), finish);
        }
        for (int i = 0; i < 128; i++) {
            var finish = barrel(i);
            KNOWN.put(finish.code(), finish);
        }
        for (var body : Shade.values()) for (var trim : Shade.values()) {
            var finish = new Finish(body, trim);
            KNOWN.put(finish.code(), finish);
        }
    }

    public String code() {
        if (regional()) return "Inlay_" + inlay;
        if (frame != null) return "Frame_" + frame.name();
        return equals(NATURAL) ? "" : body.name() + "_" + trim.name();
    }
    static Finish parse(String code) { return KNOWN.get(code); }

    private List<String> input(int piece, boolean regions) {
        if (frame != null && (!regions || piece < 5)) return List.of(frame.plank());
        return (regions ? piece(piece) : piece == 0 ? body : trim).materials;
    }

    /** Expand the previous and next designs into the same physical regions before quoting. */
    int cost(Finish old, Map<String, Integer> bill) {
        boolean regions = regional() || old.regional();
        int changes = 0;
        for (int i = 0; i < (regions ? 7 : 2); i++) {
            var materials = input(i, regions);
            if (materials.equals(old.input(i, regions))) continue;
            for (var id : materials) bill.merge(id, 1, Integer::sum);
            changes++;
        }
        return changes;
    }

    static boolean brush(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.getQuantity() == 1 && BRUSH.equals(stack.getItemId()) && stack.isValid();
    }

    @SuppressWarnings("deprecation")
    static boolean blank(ItemStack stack) {
        return brush(stack) && (stack.getMetadata() == null || !stack.getMetadata().containsKey(KEY));
    }

    static String brushCode(ItemStack stack) {
        if (!brush(stack)) return null;
        try {
            return stack.getFromMetadataOrNull(DATA);
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    static Finish nativeDesign(String code) {
        return code != null && code.startsWith("1/") ? parse(code.substring(2)) : null;
    }

    public static Finish read(ItemStack stack) {
        var code = brushCode(stack);
        var preset = FinishPresets.lookup(code);
        return preset == null ? nativeDesign(code) : preset.design();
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
