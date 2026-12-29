package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** One read-only snapshot per draw. The craft itself still checks and pays the live network. */
final class RecipeStock {
    record Line(String name,long have,long need,ItemStack icon) {}
    private final List<Storage.Entry> stock;
    private final RecipeStock network;
    private final Map<String,List<Storage.Entry>> byId=new HashMap<>();
    private final Map<String,Boolean> available=new HashMap<>();

    private final long revision=MachineRecipes.revision();

    static RecipeStock read(Device terminal,RecipeStock last,boolean direct) {
        var all=terminal.online() && terminal.grid!=null ? terminal.grid.storage.contents() : List.<Storage.Entry>of();
        // A CPU uses its own network. Only direct crafting withdraws on the
        // player's behalf through this terminal's fitted views.
        var filters=direct ? CellWorkbench.filters(terminal,null) : List.<CellRules>of();
        var shown=filters.isEmpty() ? all : all.stream()
            .filter(e->CellWorkbench.visible(filters,e.sample(),null)).toList();
        if (last!=null && last.revision==MachineRecipes.revision() && last.stock.equals(shown)
                && last.network.stock.equals(all)) return last;
        var network=new RecipeStock(all,null);
        return shown.size()==all.size() ? network : new RecipeStock(shown,network);
    }

    private RecipeStock(List<Storage.Entry> items,RecipeStock network) {
        this.network=network==null ? this : network;
        stock=items;
        for (var entry:stock) byId.computeIfAbsent(entry.sample().getItemId(),key->new ArrayList<>()).add(entry);
    }

    // The caller already checked result visibility, including exact pins.
    long stored(ItemStack target) {
        long total=0;
        for (var entry:network.byId.getOrDefault(target.getItemId(),List.of()))
            if (entry.sample().isStackableWith(target)) total+=entry.amount();
        return total;
    }

    boolean supplied(CraftingRecipe recipe) {
        return recipe!=null && available.computeIfAbsent(recipe.getId(),id->scan(recipe,1,null,null,null));
    }

    // Only blame a filter if removing it really would supply the recipe.
    boolean hidden(CraftingRecipe recipe) {
        return network!=this && network.supplied(recipe);
    }

    List<Line> bill(CraftingRecipe recipe,int batches,Function<ItemStack,String> label) {
        var lines=new ArrayList<Line>();
        scan(recipe,batches,lines,label,null);
        return lines;
    }

    // Use a fresh read on the click. A display snapshot may outlive a withdrawal,
    // a filter change or even a network split.
    static List<ItemStack> payment(Device terminal,CraftingRecipe recipe) {
        var inputs=new ArrayList<ItemStack>();
        return read(terminal,null,true).scan(recipe,1,null,null,inputs) ? inputs : null;
    }

    // Reserve named items first, then allow flexible materials to use the remainder.
    // A stack cannot satisfy two ingredients just because they share a material.
    private boolean scan(CraftingRecipe recipe,int batches,List<Line> lines,Function<ItemStack,String> label,
                         List<ItemStack> inputsToTake) {
        var inputs=new ArrayList<>(MachineRecipes.ingredients(recipe));
        inputs.sort(Comparator.comparing(q->q.getItemId()==null));
        var spent=new java.util.IdentityHashMap<Storage.Entry,Long>();
        boolean enough=true;
        int index=0;
        for (var q:inputs) {
            index++;
            long have=0, need=(long)q.getQuantity()*batches;
            var candidates=q.getItemId()==null ? stock : byId.getOrDefault(q.getItemId(),List.of());
            for (var entry:candidates) {
                long n=entry.amount()-spent.getOrDefault(entry,0L);
                if (n<=0 || !Crafting.matches(recipe,index,q,entry.sample())) continue;
                if (have<need) {
                    long take=Math.min(n,need-have);
                    spent.merge(entry,take,Long::sum);
                    if (inputsToTake!=null) inputsToTake.add(entry.sample().withQuantity(Math.toIntExact(take)));
                }
                have+=n;
                if (lines==null && have>=need) break;
            }
            if (have<need) {
                if (lines==null) return false;
                enough=false;
            }
            if (lines!=null) {
                // A category can have many substitutes. Only a specific item gets a fixed icon.
                var icon=q.getItemId()==null ? ItemStack.EMPTY : new ItemStack(q.getItemId());
                lines.add(new Line(name(q,label),have,need,icon));
            }
        }
        return enough;
    }

    private static String name(MaterialQuantity q,Function<ItemStack,String> label) {
        if (q.getItemId()!=null) return label.apply(new ItemStack(q.getItemId()));
        return q.getResourceTypeId()==null ? "Matching material" : q.getResourceTypeId().replace('_',' ');
    }
}
