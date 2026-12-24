package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.Format;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

/** Read-only guide data. Item previews never carry mutable machine or storage metadata. */
public record BookRecipe(Group group, String id, String station, String note, List<Part> inputs,
                         List<Part> outputs, List<List<Part>> layout, String terms) {
    public enum Group {
        ALL("All recipes", ""),
        BENCH("Workbench", "Bench_WorkBench"),
        BUILD("Stone cutting", "Bench_Builders"),
        MINE("Mining", "Tool_Pickaxe_Iron"),
        SURFACE("Finishing", "Kinetic_Deployer"),
        COOK("Cooking", "Bench_Cooking"),
        FARM("Farming", "Bench_Farming"),
        SMELT("Smelting", "Bench_Furnace"),
        MILL("Milling", "Kinetic_Millstone"),
        CRUSH("Crushing", "Kinetic_Crushing_Wheel"),
        PRESS("Pressing", "Kinetic_Press"),
        COMPACT("Compacting", "Kinetic_Press"),
        MIX("Mixing", "Kinetic_Mixer"),
        SAW("Sawing", "Kinetic_Mechanical_Saw"),
        DEPLOY("Applying parts", "Kinetic_Deployer"),
        SERIES("Sequenced assembly", "Kinetic_Deployer"),
        WALL("Mechanical crafting", "Kinetic_Mechanical_Crafter"),
        WASHING("Washing", "Kinetic_Fan"),
        HAUNTING("Haunting", "Kinetic_Fan"),
        SMOKING("Smoking", "Kinetic_Fan"),
        BLASTING("Blasting", "Kinetic_Fan"),
        POLISH("Polishing", "Kinetic_Polishing_Cloth"),
        FILL("Filling", "Kinetic_Spout"),
        DRAIN("Draining", "Kinetic_Item_Drain");

        final String title;
        final String machine;

        Group(String title, String machine) {
            this.title = title;
            this.machine = machine;
        }
    }

    public enum Match {
        ANY("All fields"), PRODUCT("Makes"), USE("Uses");
        final String label;
        Match(String label) { this.label = label; }
    }

    public record Part(String key, String icon, String name, int quantity, float chance, boolean liquid,
                       @Nullable MaterialQuantity alternatives, @Nullable String sampleFluid) {
        public Part(String key, String icon, String name, int quantity, float chance, boolean liquid,
                    @Nullable MaterialQuantity alternatives) {
            this(key, icon, name, quantity, chance, liquid, alternatives, null);
        }

        public boolean needsSample() { return "".equals(sampleFluid); }

        static final Part EMPTY = new Part("", "", "", 0, 1, false, null);

        public String amount() {
            String units = liquid ? " mB" : "×";
            String odds = chance >= 1 ? "" : " · " + Format.number(100 * chance) + "%";
            return Format.number(quantity) + units + odds;
        }

        public boolean accepts(String target) {
            if (key.equals(target)) return true;
            if (target.isEmpty() || target.startsWith("#") || target.startsWith("~")) return false;
            if (alternatives != null) return CraftingManager.matches(alternatives, new ItemStack(target, Math.max(1, quantity)));
            if (!key.equals("#Wood_Planks")) return false;
            var type = Item.getAssetMap().getAsset(target);
            if (type == null || type.getResourceTypes() == null) return false;
            for (var resource : type.getResourceTypes()) if ("Wood_Planks".equals(resource.id)) return true;
            return false;
        }
    }

    private static final Pattern SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}]+");

    static String normalize(String text) {
        return SEPARATOR.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    static BookRecipe create(Group group, String id, String station, String note,
                             List<Part> in, List<Part> out, List<List<Part>> layout) {
        StringBuilder index = new StringBuilder(group.title).append(' ').append(id).append(' ')
            .append(station).append(' ').append(note);
        for (var part : in) index.append(' ').append(part.key).append(' ').append(part.name);
        for (var part : out) index.append(' ').append(part.key).append(' ').append(part.name);
        return new BookRecipe(group, id, station, note, List.copyOf(in), List.copyOf(out), List.copyOf(layout),
            normalize(index.toString()));
    }

    public boolean matches(Match mode, String target, String[] words) {
        if (!target.isEmpty()) {
            if (mode == Match.PRODUCT && outputs.stream().noneMatch(part -> part.accepts(target))) return false;
            if (mode == Match.USE && inputs.stream().noneMatch(part -> part.accepts(target))) return false;
            if (mode == Match.ANY && !station.equals(target)) return false;
        }
        for (String word : words) if (!terms.contains(word)) return false;
        if (mode == Match.ANY || words.length == 0) return true;
        for (var part : mode == Match.PRODUCT ? outputs : inputs) {
            String key = normalize(part.key + " " + part.name);
            boolean fits = true;
            for (String word : words) if (!key.contains(word)) { fits = false; break; }
            if (fits) return true;
        }
        return false;
    }
}
