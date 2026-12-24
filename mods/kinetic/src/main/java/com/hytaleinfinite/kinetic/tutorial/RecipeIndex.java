package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.asset.type.item.config.container.MultipleItemDropContainer;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.assembly.DriveAssembly;
import com.hytaleinfinite.kinetic.fluid.SpoutRecipes;
import com.hytaleinfinite.kinetic.crafting.WallCrafts;
import com.hytaleinfinite.kinetic.crafting.WallLayout;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.kinetic.machine.SawCuts;
import com.hytaleinfinite.kinetic.mixing.Mixers;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe.Group;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe.Part;
import com.hytaleinfinite.kinetic.workshop.CasingWork;
import com.hytaleinfinite.kinetic.workshop.CopperWork;
import com.hytaleinfinite.kinetic.workshop.DepotTools;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Indexes the installed recipes, including data-pack overrides, once per language and asset revision. */
public final class RecipeIndex {
    private static final Map<String, RecipeIndex> INDEX = new LinkedHashMap<>();
    private final long revision;
    private final String language;
    private final Map<String, String> names = new HashMap<>();
    private final Map<String, Part> families = new HashMap<>();
    private final List<BookRecipe> entries;
    private final List<Group> groups;
    private static final String SERIES = "Kinetic_Assembly_";

    public static synchronized RecipeIndex read(String language) {
        long revision = MachineRecipes.revision();
        var index = INDEX.get(language);
        if (index == null || index.revision != revision) {
            if (INDEX.size() >= 4) INDEX.clear();
            index = new RecipeIndex(language, revision);
            INDEX.put(language, index);
        }
        return index;
    }

    private RecipeIndex(String language, long revision) {
        this.language = language;
        this.revision = revision;
        List<BookRecipe> list = new ArrayList<>();
        for (var recipe : MachineRecipes.crafted("Workbench")) {
            add(list, Group.BENCH, recipe, workbench(recipe));
        }
        bench(list, Group.BUILD, MachineRecipes.structural("Builders"), "Use the Builder's Workbench. Pick the matching stone, then select its cut.");
        building(list);
        mining(list);
        bench(list, Group.COOK, MachineRecipes.crafted("Cookingbench"), "Prepare at the Chef’s Stove.");
        bench(list, Group.FARM, MachineRecipes.crafted("Farmingbench"), "Craft at the Farmer's Workbench.");
        bench(list, Group.SMELT, MachineRecipes.of("Furnace"), "Use a furnace with fuel.");
        for (var entry : MachineRecipes.of("Kinetic_Millstone")) {
            add(list, Group.MILL, entry, "Feed from the top. Collect underneath.");
        }
        for (var entry : MachineRecipes.of("Kinetic_Crushing")) {
            add(list, Group.CRUSH, entry, "Turn a pair of wheels inward. Feed the gap.");
        }
        for (var entry : MachineRecipes.of("Kinetic_Press")) {
            add(list, Group.PRESS, entry, "Press the work on a Depot or Belt.");
        }
        for (var entry : SawCuts.matching(null, "")) {
            add(list, Group.SAW, entry, "Set the saw filter to the product you want.");
        }
        for (var entry : MachineRecipes.of("Kinetic_Deployer")) {
            add(list, Group.DEPLOY, entry, "First item on a Depot or Belt. Load the second into the hand.");
        }
        for (var mix : Mixers.recipes()) addMix(list, Group.MIX, mix);
        for (var mix : Mixes.compacting()) addMix(list, Group.COMPACT, mix);
        for (var air : Airing.values()) {
            String hint = switch (air) {
                case WASHING -> "Blow air through water or a Mist Screen.";
                case SMOKING -> "Blow air through fire or an Ember Screen.";
                case BLASTING -> "Blow air through lava or a Kiln Screen.";
                case HAUNTING -> "Blow air through a Veil Brazier.";
            };
            for (var recipe : air.recipes()) add(list, Group.valueOf(air.name()), recipe, hint);
        }
        for (var recipe : WallCrafts.recipes()) {
            var rows = WallLayout.rows(recipe);
            if (rows == null) continue;
            if (rows.isEmpty()) {
                String requirements = WallCrafts.requirements(recipe);
                String hint = WallCrafts.bulk(recipe) ? "One face per ingredient. Fill each amount. "
                    : requirements.isEmpty() ? "Any order · one item per face. " : "";
                add(list, Group.WALL, recipe, hint + (requirements.isEmpty()
                    ? "Crouch + F with a product on the last arrow to choose it." : requirements));
            } else {
                var grid = new ArrayList<List<Part>>();
                var input = MachineRecipes.ingredients(recipe);
                for (String row : rows) {
                    var cells = new ArrayList<Part>();
                    for (char c : row.toCharArray()) {
                        cells.add(c == '0' ? Part.EMPTY : part(input.get(c - 'A').clone(1), false));
                    }
                    grid.add(List.copyOf(cells));
                }
                list.add(BookRecipe.create(Group.WALL, recipe.getId(), Group.WALL.machine,
                    WallLayout.mirrors(recipe) ? "Front view · cover blanks. Mirrored layouts also work."
                        : "Front view · cover blanks. Keep this exact orientation.",
                    input.stream().map(q -> part(q, false)).toList(), java.util.Arrays.stream(recipe.getOutputs())
                        .filter(amount -> MachineRecipes.chance(amount) > 0).map(amount -> part(amount, true)).toList(), grid));
            }
        }
        for (var pair : DepotTools.FINISHES.entrySet()) {
            list.add(BookRecipe.create(Group.POLISH, pair.getKey(), Group.POLISH.machine,
                "Hold left-click 1.6 s for a drop or utility item. Crouch for the next slot. Works on Depots and in Deployers.",
                List.of(item(pair.getKey(), 1, 1)), List.of(item(pair.getValue(), 1, 1)), List.of()));
        }
        for (var pour : SpoutRecipes.all()) {
            add(list, Group.FILL, pour.recipe(), "Pour " + pour.label() + " onto the work on a Depot or Belt.", pour);
        }
        for (var id : Item.getAssetMap().getAssetMap().keySet()) {
            if (!id.startsWith(FluidContainers.EMPTY + "_") && !LiquidMeasure.potion(id) && !LiquidMeasure.drink(id)
                    && !id.equals(LiquidMeasure.MUG) && !id.equals(LiquidMeasure.WATER)
                    && !id.equals(LiquidMeasure.MILK) && !id.equals(LiquidMeasure.MOSSHORN)) continue;
            var contents = LiquidMeasure.drain(new ItemStack(id));
            if (contents == null) continue;
            var empty = item(contents.result().getItemId(), 1, 1);
            var filled = item(id, 1, 1);
            var measure = liquid(contents.liquid(), contents.amount());
            list.add(BookRecipe.create(Group.FILL, id, Group.FILL.machine, "Place the empty container on a Depot or Belt under the Spout.",
                List.of(empty, measure), List.of(filled), List.of()));
            list.add(BookRecipe.create(Group.DRAIN, id, Group.DRAIN.machine, "Lead the liquid away through a pipe.",
                List.of(filled), List.of(empty, measure), List.of()));
        }
        list.sort(Comparator.comparing(BookRecipe::group)
            .thenComparing(r -> r.outputs().getFirst().name(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(r -> r.layout().isEmpty())
            .thenComparing(BookRecipe::id));
        entries = List.copyOf(list);
        var choices = new ArrayList<>(List.of(Group.ALL));
        for (var entry : entries) {
            if (!choices.contains(entry.group())) choices.add(entry.group());
            for (var part : entry.inputs()) if (part.key().startsWith("#")) families.putIfAbsent(part.key(), part);
        }
        groups = List.copyOf(choices);
    }

    public List<BookRecipe> entries() { return entries; }
    List<Group> groups() { return groups; }

    boolean current() { return revision == MachineRecipes.revision(); }

    /** A resource ingredient such as wood planks leads to actual products of any matching kind. */
    public boolean matches(BookRecipe recipe, BookRecipe.Match mode, String target, String[] words) {
        var family = families.get(target);
        if (family == null || mode == BookRecipe.Match.ANY) return recipe.matches(mode, target, words);
        var parts = mode == BookRecipe.Match.PRODUCT ? recipe.outputs() : recipe.inputs();
        return recipe.matches(mode, "", words) && parts.stream().anyMatch(part -> family.accepts(part.key()));
    }

    /** Show the fixed ore drops in the installed pack. Never roll a drop table just to draw the book. */
    private void mining(List<BookRecipe> list) {
        var settings = KineticSettings.current();
        String note = settings.zincVeins() == 0 || settings.zincMinHeight() > settings.zincMaxHeight()
            ? "Natural zinc is disabled here. Look for older ore or mill calcite rubble for Zinc Grit."
            : "Mine pale blue crystals in newly generated rock between heights " + settings.zincMinHeight()
                + " and " + settings.zincMaxHeight() + ".";
        for (String id : Item.getAssetMap().getAssetMap().keySet()) {
            if (!id.startsWith("Kinetic_Zinc_Ore_")) continue;
            var type = BlockType.getAssetMap().getAsset(id);
            if (type == null || type.getGathering() == null) continue;
            var ore = type.getGathering().getBreaking();
            if (ore == null || ore.getDropListId() == null) continue;
            var table = ItemDropList.getAssetMap().getAsset(ore.getDropListId());
            if (table == null || !(table.getContainer() instanceof MultipleItemDropContainer drops)) continue;
            var items = drops.getAllDrops(new ArrayList<>());
            if (items.size() != 2 || items.stream().anyMatch(d -> d.getQuantityMin() != 1 || d.getQuantityMax() != 1)
                    || !"Kinetic_Raw_Zinc".equals(items.getFirst().getItemId())) continue;
            var outputs = items.stream().map(d -> item(d.getItemId(), 1, 1)).toList();
            list.add(BookRecipe.create(Group.MINE, id, Group.MINE.machine, note,
                List.of(item(id, 1, 1)), outputs, List.of()));
        }
    }

    /** Use the actual surface transitions so the diagram always keeps the source shape. */
    private void building(List<BookRecipe> list) {
        for (var pair : CasingWork.FINISHES.entrySet()) {
            list.add(BookRecipe.create(Group.SURFACE, "Case_" + pair.getValue(), Group.SURFACE.machine,
                "Right-click a stripped log with the finish, or use a Deployer. The log must be dry and unglued.",
                List.of(item("Wood_Stripped_Deco", 1, 1), item(pair.getKey(), 1, 1)),
                List.of(item(pair.getValue(), 1, 1)), List.of()));
        }
        for (String id : Item.getAssetMap().getAssetMap().keySet()) {
            if (!id.startsWith("Kinetic_Copperwork_")) continue;
            for (String agent : List.of("Water", CopperWork.WAX, WorkshopKit.CLOTH)) {
                String next = CopperWork.roof(id, agent);
                if (next == null || Item.getAssetMap().getAsset(next) == null) continue;
                String tool = Group.SURFACE.machine;
                String note;
                List<Part> in;
                if ("Water".equals(agent)) {
                    tool = Group.FILL.machine;
                    note = "Pour 250 mB over placed copper. Exposed, unsealed roofing can also change over time.";
                    in = List.of(item(id, 1, 1), liquid(agent, 250));
                } else if (WorkshopKit.CLOTH.equals(agent)) {
                    tool = WorkshopKit.CLOTH;
                    note = "Use one stroke of a Polishing Cloth by hand or in a Deployer. Removes wax first, then patina.";
                    in = List.of(item(id, 1, 1));
                } else {
                    note = "Seal the current colour with wax. Right-click the placed roof or use a Deployer.";
                    in = List.of(item(id, 1, 1), item(agent, 1, 1));
                }
                list.add(BookRecipe.create(Group.SURFACE, id + "_" + agent, tool, note, in,
                    List.of(item(next, 1, 1)), List.of()));
            }
        }
    }

    private static String workbench(CraftingRecipe recipe) {
        var options = new java.util.LinkedHashSet<String>();
        for (var bench : recipe.getBenchRequirement()) {
            if (bench.type != BenchType.Crafting || !"Workbench".equals(bench.id)) continue;
            String name = "Workbench" + (bench.requiredTierLevel > 1 ? " tier " + bench.requiredTierLevel : "");
            if (bench.requiredAugmentTags != null && bench.requiredAugmentTags.length > 0) {
                name += " with " + String.join(" + ", bench.requiredAugmentTags).replace('_', ' ');
            }
            options.add(name);
        }
        String note = "Craft at a " + String.join(" or ", options) + ".";
        if (recipe.isKnowledgeRequired()) note += " Learn the recipe first.";
        if (recipe.getRequiredMemoriesLevel() > 1) note += " Memories level " + recipe.getRequiredMemoriesLevel() + ".";
        return note;
    }

    private void bench(List<BookRecipe> list, Group group, List<CraftingRecipe> source, String note) {
        for (var recipe : source) {
            var goal = recipe.getPrimaryOutput();
            if (goal == null || goal.getItemId() == null || !goal.getItemId().startsWith("Kinetic_")
                    && !"Infinite_Wrench".equals(goal.getItemId()) && !recipe.getId().startsWith("Kinetic_")) continue;
            add(list, group, recipe, note);
        }
    }

    private void add(List<BookRecipe> list, Group group, CraftingRecipe recipe, String note) {
        add(list, group, recipe, note, null);
    }

    private void add(List<BookRecipe> list, Group group, CraftingRecipe recipe, String note, SpoutRecipes.Pour pour) {
        String station = group.machine;
        String id = recipe.getId();
        if (id.equals(DriveAssembly.RETURN)) {
            group = Group.SERIES;
            note = "Repeat · Apply a cogwheel to each unfinished drive, then a shaft and press";
        } else if (id.startsWith(SERIES)) {
            group = Group.SERIES;
            String step = id.substring(id.lastIndexOf('_') + 1);
            note = "Step " + step + " · " + note;
            if (id.startsWith(DriveAssembly.GROUP)) note = DriveAssembly.passes() + " passes · " + note;
        }
        var outputs = recipe.getOutputs();
        var inputs = recipe.getInput();
        if (inputs == null || inputs.length == 0) return;
        var in = new ArrayList<Part>();
        var out = new ArrayList<Part>();
        if (pour != null) {
            in.add(item(pour.work(), 1, 1));
            in.add(liquid(pour.liquid(), pour.amount()));
        } else {
            for (var amount : inputs) in.add(part(amount, false));
        }
        if (group == Group.BENCH) {
            for (var part : in) if (part.sampleFluid() != null) note += " Use " + part.name() + " by hand.";
        }
        if (id.equals(DriveAssembly.GROUP + "_03")) {
            int count = DriveAssembly.passes();
            int percent = DriveAssembly.yieldPercent();
            note = count + (count == 1 ? " pass" : " passes") + " · Final press " + percent + "% drive, otherwise one part";
            if (count > 1) {
                list.add(BookRecipe.create(group, id + "_Loop", station, "Step 03 · Passes 1-" + (count - 1)
                    + " return to the cogwheel", in, List.of(item(DriveAssembly.UNFINISHED, 1, 1)), List.of()));
            }
            if (percent > 0) out.add(item(DriveAssembly.FINISHED, 1, percent / 100f));
            if (percent < 100) for (String part : DriveAssembly.PARTS) {
                out.add(item(part, 1, (100 - percent) / (100f * DriveAssembly.PARTS.size())));
            }
        } else if (outputs == null || outputs.length == 0) {
            if (recipe.getPrimaryOutput() != null) out.add(part(recipe.getPrimaryOutput(), true));
        } else {
            for (var amount : outputs) if (MachineRecipes.chance(amount) > 0) out.add(part(amount, true));
        }
        if (!out.isEmpty()) list.add(BookRecipe.create(group, id, station, note, in, out, List.of()));
    }

    private void addMix(List<BookRecipe> list, Group group, Mixes.Mix mix) {
        var in = new ArrayList<Part>();
        var out = new ArrayList<Part>();
        for (var ingredient : mix.ingredients()) in.add(part(ingredient, false));
        for (var fluid : mix.take()) in.add(liquid(fluid.id(), fluid.amount()));
        for (int i = 0; i < mix.made().size(); i++) {
            var made = mix.made().get(i);
            out.add(item(made.getItemId(), made.getQuantity(), mix.itemChance(i)));
        }
        for (var fluid : mix.give()) {
            if (fluid.chance() > 0) out.add(liquid(fluid.id(), fluid.amount(), fluid.chance()));
        }
        String heat = switch (mix.heat()) {
            case HEATED -> "Heated Burner";
            case SUPERHEATED -> "Superheated Burner";
            case NONE -> "No heat required";
        };
        String setup = group == Group.MIX ? "Mixer above Basin · at least 30 RPM" : "Press above Basin";
        String id = mix.recipe().getId();
        if (mix.brewing()) {
            id = "Kinetic_Brew_" + id;
            setup = "Brew 1,000 mB at 30+ RPM · four bottles";
        }
        if (!out.isEmpty()) list.add(BookRecipe.create(group, id, group.machine, setup + " · " + heat,
            in, out, List.of()));
    }

    private Part part(MaterialQuantity amount, boolean output) {
        String id = amount.getItemId();
        if (!output && FluidContainers.SAMPLE.equals(id) && amount.getMetadata() != null && !amount.getMetadata().isEmpty()) {
            // Keep only a validated fluid ID in the guide. Unknown labels may still be shown for hand crafting.
            var sample = new ItemStack(id, 1, amount.getMetadata());
            String fluid = FluidContainers.fluid(sample);
            var name = fluid.isEmpty() ? "Labelled Canister" : FluidContainers.name(fluid) + " Canister";
            var canonical = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), fluid);
            return new Part(id, id, name, amount.getQuantity(), 1, false, null, sample.equals(canonical) ? fluid : "");
        }
        if (id != null) return item(id, amount.getQuantity(), output ? MachineRecipes.chance(amount) : 1);
        String family = amount.getResourceTypeId();
        String key = family == null ? "Tag_" + amount.getTagIndex() : family;
        String icon = switch (key) {
            case "Wood_Planks" -> "Wood_Hardwood_Planks";
            case "Rock" -> "Rock_Stone";
            default -> key.startsWith("Rock_") && Item.getAssetMap().getAsset(key) != null ? key : "";
        };
        return new Part("#" + key, icon, "Any " + key.replace('_', ' '), amount.getQuantity(), 1, false, amount);
    }

    private Part liquid(String id, int amount) {
        return liquid(id, amount, 1);
    }

    private Part liquid(String id, int amount, float chance) {
        String icon = FluidContainers.EMPTY + "_" + FluidContainers.skin(id);
        return new Part("~" + id, icon, FluidContainers.name(id), amount, chance, true, null);
    }

    private Part item(String id, int count, float chance) {
        var name = names.computeIfAbsent(id, key -> {
            var asset = Item.getAssetMap().getAsset(key);
            return asset == null ? key.replace('_', ' ') : Format.name(asset, language);
        });
        return new Part(id, id, name, count, chance, false, null);
    }
}
