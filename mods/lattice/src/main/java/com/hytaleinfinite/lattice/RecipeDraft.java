package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The encoder samples a recipe without taking real ingredients. Match it by
 * the same ingredient rules as the wired and wireless crafting grids. */
final class RecipeDraft {
    private final ItemStack[] samples=new ItemStack[9];
    private final List<String> options=new ArrayList<>();
    private int selected,option;
    RecipeDraft() { clear(); }

    static void match(List<ItemStack> held,List<String> options) {
        options.clear();
        var occupied=held.stream().filter(i->!ItemStack.isEmpty(i)).toList();
        if (occupied.isEmpty()) return;
        if (occupied.size()==2) {
            var repair=ToolRepair.sample(occupied.getFirst());
            if (repair!=null && repair.pair(occupied)!=null) options.add(repair.getId());
        }
        for (var r:Crafting.recipes().values()) {
            if (r instanceof FacadeFinishes finish) {
                if (finish.matches(held)) options.add(r.getId());
                continue;
            }
            var take=MachineRecipes.take(MachineRecipes.ingredients(r),held);
            if (take==null) continue;
            boolean matches=true;
            for (int i=0;i<held.size();i++) if (take[i]==0 && !ItemStack.isEmpty(held.get(i))) matches=false;
            if (!matches) {
                var layout=GridLayout.forRecipe(r,held);
                matches=layout!=null && layout.matches(held);
            }
            if (matches) options.add(r.getId());
        }
    }
    private static ItemStack example(MaterialQuantity q,List<ItemStack> carried) {
        if (q.getItemId()!=null) return MachineRecipes.product(q);
        var one=q.clone(1);
        for (var item:carried) if (CraftingManager.matches(one,item)) return item.withQuantity(q.getQuantity());
        // Only on explicit opening of a recipe without a matching carried item.
        return Item.getAssetMap().getAssetMap().keySet().stream().filter(id->!id.startsWith("*"))
            .sorted().map(ItemStack::new).filter(s->CraftingManager.matches(one,s))
            .findFirst().map(s->s.withQuantity(q.getQuantity())).orElse(ItemStack.EMPTY);
    }
    boolean start(CraftingRecipe recipe,List<ItemStack> carried) {
        if (recipe==null) return true;
        if (recipe instanceof RecipePattern p) recipe=p.physical();
        var needs=MachineRecipes.ingredients(recipe);
        if (needs.size()>samples.length || Processing.external(recipe)) return false;
        var next=new ItemStack[9];
        Arrays.fill(next,ItemStack.EMPTY);
        if (recipe instanceof ToolRepair) {
            next[0]=next[1]=Crafting.output(recipe);
        } else {
            int slot=0;
            for (var need:needs) {
                var item=example(need,carried);
                if (ItemStack.isEmpty(item)) return false;
                int limit=item.getItem().getMaxStack();
                if (limit<1) return false;
                for (int left=item.getQuantity();left>0;left-=limit) {
                    if (slot>=next.length) return false;
                    next[slot++]=item.withQuantity(Math.min(left,limit));
                }
            }
        }
        var layout=GridLayout.forRecipe(recipe);
        if (layout!=null) layout.arrange(Arrays.asList(next));
        var found=new ArrayList<String>();
        match(Arrays.asList(next),found);
        int index=found.indexOf(recipe instanceof RecipePattern p ? p.baseId() : recipe.getId());
        if (index<0) return false;
        System.arraycopy(next,0,samples,0,next.length);
        selected=0;
        options.clear();
        options.addAll(found);
        option=index;
        return true;
    }

    void save(EncodingDraft design) { design.collect(List.<ItemStack[]>of(samples)); }
    void restore(EncodingDraft design) {
        design.restore(List.<ItemStack[]>of(samples));
        for (int i=0;i<samples.length;i++) if (ItemStack.isEmpty(samples[i])) samples[i]=ItemStack.EMPTY;
        match(items(),options);
        option=Math.max(0,options.indexOf(design.recipe()));
    }
    void clear() {
        Arrays.fill(samples,ItemStack.EMPTY);
        options.clear();
        selected=option=0;
    }
    private void changed() {
        String previous=recipe();
        match(items(),options);
        option=Math.max(0,options.indexOf(previous));
    }
    void move(int from,int to) {
        java.util.Collections.swap(items(),from,to);
        selected=to;
        changed();
    }
    int selected() { return selected; }

    void sample(ItemStack held,boolean one) {
        samples[selected]=one ? held.withQuantity(1) : held;
        for (int i=1;i<samples.length;i++) {
            int candidate=(selected+i)%samples.length;
            if (ItemStack.isEmpty(samples[candidate])) { selected=candidate; break; }
        }
        changed();
    }
    void select(int slot,boolean remove) {
        if (slot<0 || slot>=samples.length) return;
        selected=slot;
        if (remove) {
            samples[slot]=ItemStack.EMPTY;
            changed();
        }
    }
    List<ItemStack> items() { return Arrays.asList(samples); }
    String recipe() { return options.isEmpty() ? "" : options.get(option); }
    void cycle(int delta) {
        if (!options.isEmpty()) option=Math.floorMod(option+delta,options.size());
    }
    void show(BlockScreen.View v,CraftingRecipe recipe) {
        v.text("#StockHeader","RECIPE SAMPLES");
        v.text("#SourceText","Samples");
        v.text("#SortText","Clear");
        v.slots("#Samples",items());
        v.slots("#Example",List.of(recipe==null ? ItemStack.EMPTY : Crafting.output(recipe)));
        v.text("#Page",options.isEmpty() ? "No matching recipe" : "Recipe "+(option+1)+" of "+options.size());
        v.text("#SampleCaption","SELECT SLOT "+(selected+1)+"   /   RIGHT-CLICK TO CLEAR");
        v.text("#Hint","Ctrl-click stack, right-click one");
        v.text("#Summary","Samples stay in your inventory");
        v.text("#Detail","Click the result to encode");
    }
}
