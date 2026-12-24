package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** Wall pack layouts and unordered bench recipes. One real ingredient per face with a queue of finished stacks at the outlet. */
public final class WallCrafts {
    private record Job(CraftingRecipe recipe, boolean bulk, WallAccess.Rule rule, List<MaterialQuantity> costs, ItemStack made, List<String> rows,
                       List<MaterialQuantity> units) {}

    private record Index(long revision, boolean automatic, Map<Integer, List<Job>> bySize, List<CraftingRecipe> recipes) {}
    private static volatile Index known;

    private WallCrafts() {}

    public static List<CraftingRecipe> recipes() {
        return index().recipes();
    }

    private static Index index() {
        long revision = MachineRecipes.revision();
        boolean automatic = KineticSettings.current().automaticWallRecipes();
        Index current = known;
        if (current != null && current.revision == revision && current.automatic == automatic) return current;
        var bySize = new HashMap<Integer, List<Job>>();
        var recipes = new ArrayList<CraftingRecipe>();
        var installed = new ArrayList<>(MachineRecipes.of(MechanicalCrafters.BLOCK));
        // A pack layout can override a stock shape. Unordered bench jobs are fallback choices.
        installed.sort(java.util.Comparator.comparingInt(recipe -> {
            var rows = WallLayout.rows(recipe);
            return rows == null || rows.isEmpty() ? 2 : WallLayout.standard(recipe) ? 1 : 0;
        }));
        if (automatic) {
            CraftingRecipe.getAssetMap().getAssetMap().values().stream()
                .filter(r -> r.getBenchRequirement() != null
                    && Arrays.stream(r.getBenchRequirement()).anyMatch(b -> b.type == BenchType.Crafting))
                .sorted(java.util.Comparator.comparing(CraftingRecipe::getId))
                .forEach(installed::add);
        }
        var seen = new java.util.HashSet<String>();
        for (var recipe : installed) {
            if (!seen.add(recipe.getId())) continue;
            var job = prepare(recipe);
            if (job == null) continue;
            bySize.computeIfAbsent(job.costs().size(), k -> new ArrayList<>()).add(job);
            recipes.add(recipe);
        }
        // If a single item matches both, ordinary recipes keep their original priority.
        bySize.values().forEach(jobs -> jobs.sort(java.util.Comparator.comparing(Job::bulk)));
        known = current = new Index(revision, automatic, bySize, List.copyOf(recipes));
        return current;
    }

    @Nullable
    private static Job prepare(CraftingRecipe recipe) {
        var outputs = recipe.getOutputs();
        if (recipe.getInput() == null || MachineRecipes.heat(recipe) != MachineRecipes.Heat.NONE
            || outputs == null || outputs.length == 0 || MachineRecipes.chance(outputs[0]) <= 0) return null;
        int stacks = 0;
        for (var output : outputs) {
            if (MachineRecipes.chance(output) <= 0) continue;
            if (output.getItemId() == null || output.getQuantity() <= 0) return null;
            var product = MachineRecipes.product(output);
            if (ItemStack.isEmpty(product) || !product.isValid() || product.getItem() == null
                    || product.getItem().getMaxStack() < 1) return null;
            int count = Math.ceilDiv(product.getQuantity(), product.getItem().getMaxStack());
            if (count > 256 - stacks) return null;
            stacks += count;
        }
        var made = MachineRecipes.product(outputs[0]);
        var rows = WallLayout.rows(recipe);
        if (rows == null || !rows.isEmpty() && MachineRecipes.burnsFuel(recipe)) return null;
        boolean bulk = bulk(recipe);
        if (bulk && (!rows.isEmpty() || recipe.getInput().length > 81)) return null;
        List<MaterialQuantity> units = new ArrayList<>();
        List<MaterialQuantity> costs = new ArrayList<>();
        for (var amount : recipe.getInput()) {
            int n = amount.getQuantity();
            if (n <= 0 || n > MechanicalCrafter.MAX_UNITS || amount.getMetadata() != null && !amount.getMetadata().isEmpty()) return null;
            var one = amount.clone(1);
            units.add(one);
            for (int i = 0; i < (bulk ? 1 : n); i++) costs.add(one);
        }
        return costs.isEmpty() ? null : new Job(recipe, bulk, WallAccess.rule(recipe), List.copyOf(costs), made, rows, List.copyOf(units));
    }

    /** Roll only at commit. A blocked outlet or a save never rerolls a paid by-product. */
    static List<ItemStack> finish(CraftingRecipe recipe) {
        var stacks = new ArrayList<ItemStack>();
        for (var product : MachineRecipes.made(recipe, java.util.concurrent.ThreadLocalRandom.current())) {
            int limit = product.getItem().getMaxStack();
            int left = product.getQuantity();
            while (left > 0) {
                int take = Math.min(left, limit);
                stacks.add(product.withQuantity(take));
                left -= take;
            }
        }
        return stacks;
    }

    public static boolean bulk(CraftingRecipe recipe) {
        return Arrays.stream(recipe.getInput()).mapToLong(MaterialQuantity::getQuantity).sum() > 81;
    }

    public static String requirements(CraftingRecipe recipe) {
        return WallAccess.rule(recipe).hint();
    }

    static List<String> lessons(String product, java.util.Set<String> learned) {
        if (product.isEmpty() || learned == null || learned.isEmpty()) return List.of();
        return recipes().stream().filter(r -> r.isKnowledgeRequired() && learned.contains(r.getId())
            && product.equals(r.getOutputs()[0].getItemId())).map(CraftingRecipe::getId).toList();
    }

    /** Rematch an earlier resource if an overlapping or more specific requirement needs its slot. */
    private static boolean assign(List<MaterialQuantity> costs, int index, List<ItemStack> goods, int[] slots, int[] seen, int pass) {
        var cost = costs.get(index);
        for (int i = 0; i < goods.size(); i++) {
            if (seen[i] == pass || !CraftingManager.matches(cost, goods.get(i))) continue;
            seen[i] = pass;
            if (slots[i] < 0 || assign(costs, slots[i], goods, slots, seen, pass)) {
                slots[i] = index;
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static ItemStack find(List<ItemStack> goods, String product) {
        return find(goods, product, List.of(), 0);
    }

    @Nullable
    public static ItemStack layout(List<ItemStack> cells, int width, String product) {
        if (width < 1 || width > 9 || cells.isEmpty() || cells.size() % width != 0 || cells.size() / width > 9) return null;
        return find(cells.stream().filter(stack -> !ItemStack.isEmpty(stack)).toList(), product, cells, width);
    }

    @Nullable
    private static ItemStack find(List<ItemStack> goods, String product, List<ItemStack> cells, int width) {
        for (var candidate : matches(goods, product, cells, width)) {
            var job = candidate.job;
            if (!job.bulk && job.rule.open()) return job.made();
        }
        return null;
    }

    private record Candidate(Job job, @Nullable int[] quantities) {}

    private static List<Candidate> matches(List<ItemStack> goods, String product, List<ItemStack> cells, int width) {
        if (goods.isEmpty() || goods.size() > 81) return List.of();
        for (var stack : goods) if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1 || !stack.isValid()) return List.of();
        boolean plain = goods.stream().allMatch(BenchInputs::plain);
        var matched = new ArrayList<Candidate>();
        int[] slots = new int[goods.size()], seen = new int[goods.size()];
        jobs: for (var job : index().bySize.getOrDefault(goods.size(), List.of())) {
            if (!product.isEmpty() && !job.made().getItemId().equals(product)) continue;
            if (!plain && BenchInputs.crafting(job.recipe)) continue;
            if (!job.rows().isEmpty()) {
                if (WallLayout.matches(job.rows(), job.units(), cells, width, WallLayout.mirrors(job.recipe))) matched.add(new Candidate(job, null));
                continue;
            }
            Arrays.fill(slots, -1);
            Arrays.fill(seen, 0);
            for (int i = 0; i < goods.size(); i++) {
                if (!assign(job.costs(), i, goods, slots, seen, 1 + i)) continue jobs;
            }
            int[] quantities = null;
            if (job.bulk) {
                quantities = new int[cells.size()];
                for (int i = 0, n = 0; i < cells.size(); i++) {
                    if (!ItemStack.isEmpty(cells.get(i))) quantities[i] = job.recipe.getInput()[slots[n++]].getQuantity();
                }
            }
            matched.add(new Candidate(job, quantities));
        }
        return List.copyOf(matched);
    }

    /** Validate all stacks, including a split shipment, using the same assignment as the running wall. */
    @Nullable
    static String bulkProduct(Map<ItemStack, Integer> stock, String product, WallAccess access) {
        var samples = List.copyOf(stock.keySet());
        choices: for (var match : matches(samples, product, samples, samples.size())) {
            if (match.quantities == null || !access.allows(match.job.rule)) continue;
            for (int i = 0; i < samples.size(); i++) {
                if (stock.get(samples.get(i)) != match.quantities[i]) continue choices;
            }
            return match.job.made.getItemId();
        }
        return null;
    }

    /** A label follows recipe priority even if another matching shape is shorter or narrower. */
    static List<String> stamp(List<ItemStack> goods, String product) {
        for (var job : index().bySize.getOrDefault(goods.size(), List.of())) {
            if (job.rows.isEmpty() || !product.equals(job.made.getItemId())) continue;
            int width = job.rows.getFirst().length(), height = job.rows.size();
            if (width > 3 || height > 3) continue;
            boolean[] open = new boolean[width * height];
            Arrays.fill(open, true);
            var cells = arrange(goods, product, width, open, null, job);
            if (cells == null) continue;
            String[] grid = new String[9];
            Arrays.fill(grid, "");
            for (int i = 0; i < cells.length; i++) {
                if (cells[i] != null) grid[3 * (i / width) + i % width] = cells[i].getItemId();
            }
            return List.of(grid);
        }
        return List.of();
    }

    /** Plan every occupied cell of a parcel before touching the real wall. Preserve the supplied stacks. */
    @Nullable
    static ItemStack[] arrange(List<ItemStack> goods, String product, int width, boolean[] open) {
        return arrange(goods, product, width, open, null);
    }

    @Nullable
    static ItemStack[] arrange(List<ItemStack> goods, String product, int width, boolean[] open, @Nullable WallAccess access) {
        return arrange(goods, product, width, open, access, null);
    }

    @Nullable
    private static ItemStack[] arrange(List<ItemStack> goods, String product, int width, boolean[] open,
                                       @Nullable WallAccess access, @Nullable Job requested) {
        int height = open.length / width;
        int free = 0;
        for (boolean space : open) if (space) free++;
        if (free < goods.size()) return null;
        boolean plain = goods.stream().allMatch(BenchInputs::plain);
        for (var job : index().bySize.getOrDefault(goods.size(), List.of())) {
            if (!product.isEmpty() && !job.made().getItemId().equals(product)) continue;
            if (!plain && BenchInputs.crafting(job.recipe)) continue;
            if (job.bulk || requested != null && requested != job) continue;
            var rows = job.rows();
            if (rows.isEmpty() ? product.isEmpty() && free != goods.size()
                    : rows.size() != height || rows.getFirst().length() != width) continue;
            int[] slots = new int[goods.size()], seen = new int[goods.size()];
            Arrays.fill(slots, -1);
            boolean fits = true;
            for (int i = 0; i < goods.size(); i++) {
                if (!assign(job.costs(), i, goods, slots, seen, 1 + i)) {
                    fits = false;
                    break;
                }
            }
            if (!fits || access != null && !access.allows(job.rule)) continue;
            if (rows.isEmpty()) {
                var cells = new ItemStack[open.length];
                for (int i = 0, g = 0; i < open.length && g < goods.size(); i++) {
                    if (open[i]) cells[i] = goods.get(g++);
                }
                return cells;
            }
            orientations: for (boolean mirror : new boolean[]{false, true}) {
                if (mirror && !WallLayout.mirrors(job.recipe)) break;
                var cells = new ItemStack[open.length];
                boolean[] used = new boolean[goods.size()];
                for (int i = 0; i < cells.length; i++) {
                    int x = i % width;
                    char symbol = rows.get(i / width).charAt(mirror ? width - 1 - x : x);
                    if (symbol == '0') continue;
                    if (!open[i]) continue orientations;
                    var unit = job.units().get(symbol - 'A');
                    for (int g = 0; g < goods.size(); g++) {
                        if (!used[g] && job.costs().get(slots[g]) == unit) {
                            cells[i] = goods.get(g);
                            used[g] = true;
                            break;
                        }
                    }
                    if (cells[i] == null) continue orientations;
                }
                return cells;
            }
        }
        return null;
    }

    /** A busy or unmatched wall can see the same complete set of slots for many world ticks. */
    record Match(long revision, boolean automatic, String product, int width, List<ItemStack> cells, List<Candidate> jobs) {}
    record Resolution(@Nullable ItemStack made, @Nullable CraftingRecipe recipe, String missing, @Nullable int[] quantities) {}

    static Resolution resolve(WallAccess access, List<ItemStack> cells, int width, String product, boolean stacked) {
        var outlet = access.outlet();
        var old = outlet.match;
        var rules = index();
        if (old == null || old.revision != rules.revision || old.automatic != rules.automatic
                || !product.equals(old.product) || old.width != width || !old.cells.equals(cells)) {
            var goods = cells.stream().filter(stack -> !ItemStack.isEmpty(stack)).toList();
            outlet.match = new Match(rules.revision, rules.automatic, product, width, List.copyOf(cells),
                matches(goods, product, cells, width));
        }
        // Cache ingredient assignments only. Upgrades, augments and world progress can change during a craft.
        var candidates = outlet.match.jobs;
        String hint = "";
        for (var candidate : candidates) {
            var job = candidate.job;
            if (stacked && !job.bulk) continue;
            if (access.allows(job.rule)) return new Resolution(job.made, job.recipe, "", candidate.quantities);
            if (hint.isEmpty()) hint = job.rule.hint();
        }
        return new Resolution(null, null, hint, null);
    }
}
