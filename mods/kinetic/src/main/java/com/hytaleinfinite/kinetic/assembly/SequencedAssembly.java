package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.fluid.SpoutRecipes;
import com.hytaleinfinite.kinetic.workshop.DepotTools;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

/**
 * Every step consumes the preceding step's actual item. Its identity carries the progress through
 * chests, split stacks and restarts. Press steps are ordinary single-input pressing recipes.
 */
final class SequencedAssembly {
    private static final String PRESS = "Kinetic_Press";
    private static final String SAW = "Kinetic_Mechanical_Saw";
    private static final String SERIES = "Kinetic_Assembly_";

    private SequencedAssembly() {}

    /** The first ingredient lies on the worktop. The second goes in the hand. Zero cost means a tool. */
    record Application(String work, String part, int cost, String result, @Nullable CraftingRecipe recipe) {
        Application(String work, String part, int cost, String result) {
            this(work, part, cost, result, null);
        }

        int batch() { return recipe == null ? 1 : recipe.getInput()[0].getQuantity(); }

        boolean accepts(ItemStack stock) {
            return work.equals(stock.getItemId()) && stock.getQuantity() >= batch()
                && (recipe == null || AssemblySteps.ready(recipe, stock));
        }

        List<ItemStack> products(ItemStack stock, boolean simulate) {
            if (recipe == null) return List.of(new ItemStack(result));
            var products = simulate ? MachineRecipes.possible(recipe)
                : MachineRecipes.made(recipe, ThreadLocalRandom.current());
            if (DriveAssembly.completed(stock) == 0) return AssemblySteps.label(products);
            return AssemblySteps.label(products.stream().map(item -> DriveAssembly.apply(stock, item)).toList());
        }

        boolean ready(@Nullable ItemStack held) {
            return !ItemStack.isEmpty(held) && part.equals(held.getItemId())
                && (polishing() ? DepotTools.remaining(held) > 0 : cost == 0 ? !held.isBroken() : held.getQuantity() >= cost);
        }

        boolean polishing() {
            return cost == 0 && WorkshopKit.CLOTH.equals(part);
        }

        String requirement() {
            if (polishing()) return "a polishing cloth";
            return cost == 0 ? "a working hatchet" : Format.items(new ItemStack(part, cost));
        }
    }

    static boolean hatchet(String id) {
        return id.startsWith("Tool_Hatchet_");
    }

    /** Share only immutable recipe data across worlds. The recipe API replaces its list on asset reload. */
    private record Catalogue(List<CraftingRecipe> source, List<Application> jobs) {}
    private static volatile Catalogue catalogue = new Catalogue(List.of(), List.of());

    private static List<Application> applications() {
        List<CraftingRecipe> recipes = MachineRecipes.of(Deployer.BLOCK);
        Catalogue current = catalogue;
        if (current.source == recipes) {
            return current.jobs;
        }
        List<Application> jobs = new ArrayList<>();
        for (CraftingRecipe recipe : recipes) {
            var in = recipe.getInput();
            var out = recipe.getOutputs();
            if (in == null || in.length != 2 || in[0].getItemId() == null || in[0].getQuantity() <= 0
                    || in[1].getItemId() == null || in[1].getQuantity() <= 0 || out == null || out.length == 0) continue;
            boolean valid = true;
            for (var output : out) {
                var id = output.getItemId();
                if (id == null || output.getQuantity() <= 0 || Item.getAssetMap().getAsset(id) == null) {
                    valid = false;
                    break;
                }
            }
            if (valid) jobs.add(new Application(in[0].getItemId(), in[1].getItemId(),
                in[1].getQuantity(), out[0].getItemId(), recipe));
        }
        current = new Catalogue(recipes, List.copyOf(jobs));
        catalogue = current;
        return current.jobs;
    }

    static boolean accepts(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) {
            return false;
        }
        if (WorkshopKit.CLOTH.equals(stack.getItemId())) return DepotTools.remaining(stack) > 0;
        if (hatchet(stack.getItemId())) {
            return !stack.isBroken();
        }
        for (Application job : applications()) {
            if (stack.getItemId().equals(job.part)) {
                return true;
            }
        }
        return false;
    }

    /** An empty hand reserves only work that this machine could do. An unrelated load passes through. */
    @Nullable
    static Application find(@Nullable ItemStack work, @Nullable ItemStack held) {
        if (ItemStack.isEmpty(work)) {
            return null;
        }
        String id = work.getItemId();
        String part = ItemStack.isEmpty(held) ? null : held.getItemId();
        for (Application job : applications()) {
            if (job.accepts(work) && (part == null || part.equals(job.part))) {
                return job;
            }
        }
        if (part == null || WorkshopKit.CLOTH.equals(part)) {
            String finish = DepotTools.FINISHES.get(id);
            if (finish != null && work.isStackableWith(new ItemStack(id, 1))) {
                return new Application(id, WorkshopKit.CLOTH, 0, finish);
            }
        }
        if (part == null || hatchet(part)) {
            CraftingRecipe recipe = MachineRecipes.find(SAW, work);
            if (recipe != null && recipe.getId().startsWith("Kinetic_Stripping_")) {
                var out = recipe.getOutputs();
                if (out != null && out.length == 1 && out[0].getItemId() != null && out[0].getQuantity() == 1
                        && recipe.getInput()[0].getQuantity() == 1) {
                    return new Application(id, part == null ? "" : part, 0, out[0].getItemId());
                }
            }
        }
        return null;
    }

    /** Show alternatives when a workpiece has several uses, or the loaded part has no work yet. */
    static void suggest(@Nullable ItemStack work, @Nullable ItemStack part, List<String> lines) {
        if (part != null && WorkshopKit.CLOTH.equals(part.getItemId())) {
            lines.add("Set a cyan crystal or plain brick within reach");
            return;
        }
        if (part != null && hatchet(part.getItemId())) {
            lines.add("Set a trunk within reach to strip its bark");
            return;
        }
        boolean woodShown = false;
        for (Application job : applications()) {
            if (work == null && part != null && part.getItemId().equals(job.part) && job.work.startsWith("Kinetic_Stripped_")) {
                if (!woodShown) lines.add("Set any stripped wood within reach for " + name(job.result));
                woodShown = true;
            } else if (work != null && job.accepts(work)) {
                lines.add("Load " + job.requirement() + " for " + name(job.result));
            } else if (work == null && part != null && part.getItemId().equals(job.part)) {
                lines.add("Set " + name(job.work) + " within reach for " + name(job.result));
            }
        }
    }

    /** Read the same recipes for the Probe. Numbered recipe names group the steps for display only. */
    static boolean describe(@Nullable ItemStack work, List<String> lines) {
        if (ItemStack.isEmpty(work)) {
            return false;
        }
        List<CraftingRecipe> all = new ArrayList<>();
        for (String machine : List.of(Deployer.BLOCK, PRESS, SAW)) {
            for (CraftingRecipe recipe : MachineRecipes.of(machine)) {
                var input = recipe.getInput();
                var out = recipe.getOutputs();
                if (recipe.getId().startsWith(SERIES) && input != null && (input.length == 1 || input.length == 2)
                        && (input.length == 1 || input[1].getItemId() != null)
                        && out != null && out.length > 0 && out[0].getItemId() != null) {
                    all.add(recipe);
                }
            }
        }
        for (var pour : SpoutRecipes.all()) {
            if (pour.recipe().getId().startsWith(SERIES)) all.add(pour.recipe());
        }
        for (CraftingRecipe step : all) {
            var input = step.getInput();
            boolean restart = DriveAssembly.UNFINISHED.equals(work.getItemId())
                && step.getId().equals(DriveAssembly.GROUP + "_01");
            if (!restart && (!work.getItemId().equals(input[0].getItemId()) || !AssemblySteps.ready(step, work))) {
                continue;
            }
            String group = group(step);
            List<CraftingRecipe> route = all.stream().filter(r -> group.equals(group(r)))
                .sorted(Comparator.comparing(CraftingRecipe::getId)).toList();
            String goal = route.getLast().getOutputs()[0].getItemId();
            if (DriveAssembly.FINISHED.equals(goal)) lines.add(DriveAssembly.progress(work));
            int done = route.indexOf(step);
            lines.add(name(goal) + " · step " + (done + 1) + " of " + route.size());
            if (route.size() <= 16) lines.add("[" + "=".repeat(done) + ".".repeat(route.size() - done) + "]");
            var pour = SpoutRecipes.all().stream().filter(job -> job.recipe() == step).findFirst().orElse(null);
            lines.add(pour != null ? "Next · use a Spout with " + pour.label()
                : MachineRecipes.of(SAW).contains(step) ? "Next · trim on a Mechanical Saw"
                : input.length == 1 ? "Next · use a Kinetic Press"
                : "Next · load " + Format.items(new ItemStack(input[1].getItemId(), Math.max(1, input[1].getQuantity())))
                + " into a Deployer");
            return true;
        }
        return false;
    }

    private static String group(CraftingRecipe recipe) {
        String id = recipe.getId();
        return id.substring(0, id.lastIndexOf('_'));
    }

    static String name(String id) {
        var item = new ItemStack(id, 1).getItem();
        return item == null ? id : Format.name(item, I18nModule.DEFAULT_LANGUAGE);
    }
}
