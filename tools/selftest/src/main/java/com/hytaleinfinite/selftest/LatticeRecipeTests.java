package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Independent trials after the starter network. Exercise each registered
 * Workbench recipe with only its bill and again with one ingredient short. */
record LatticeRecipeTests(SelfTest test,PretendPlayer user,CraftingManager bench,ItemContainer bag) {
    private static String result(CraftingRecipe r) { return r.getPrimaryOutput().getItemId(); }
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice recipes • "+label); }

    void run(Runnable done) {
        var recipes=CraftingRecipe.getAssetMap().getAssetMap().values().stream()
            .filter(r->r.getPrimaryOutput()!=null && result(r)!=null && result(r).startsWith("Lattice_")
                && r.getBenchRequirement()!=null
                && Arrays.stream(r.getBenchRequirement()).anyMatch(b->"Workbench".equals(b.id)))
            .sorted(Comparator.comparing(CraftingRecipe::getId)).toList();
        long products=recipes.stream().map(LatticeRecipeTests::result).distinct().count();
        check(products==334 && recipes.size()==717,recipes.size()+" bills and "+products+" distinct Workbench outputs");
        check(recipes.stream().noneMatch(r->MachineRecipes.ingredients(r).stream()
            .anyMatch(q->"Lattice_Wireless_Terminal".equals(q.getItemId()))),"no native recipe consumes a paired radio");
        reachable(recipes);
        var saved=new ItemStack[bag.getCapacity()];
        for (short i=0;i<saved.length;i++) saved[i]=bag.getItemStack(i);
        batch(recipes,0,new ArrayList<>(),()->{
            bag.clear();
            for (short i=0;i<saved.length;i++) if (!ItemStack.isEmpty(saved[i])) bag.setItemStackForSlot(i,saved[i],false);
            done.run();
        });
    }

    private static boolean ready(Set<String> have,CraftingRecipe r) {
        return !MachineRecipes.ingredients(r).isEmpty() && MachineRecipes.ingredients(r).stream()
            .allMatch(q->q.getQuantity()>0 && q.getItemId()!=null && have.contains(q.getItemId()));
    }

    /** No generated paints, presses or other advanced Lattice parts are
     * initial inputs. Sky Stone comes from the meteor trial. */
    private void reachable(List<CraftingRecipe> recipes) {
        var have=new HashSet<String>();
        for (String item:List.of("Bar_Iron","Bar_Gold","Bar_Copper","Charcoal","Fibre","Crystal_Cyan","Crystal_Blue",
                "Crystal_Green","Crystal_Pink","Crystal_Purple","Crystal_Red","Crystal_Void","Crystal_White","Crystal_Yellow"))
            have.add("Ingredient_"+item);
        have.addAll(List.of("Bench_WorkBench","Bench_Furnace","Ingredient_Fabric_Scrap_Wool","Ingredient_Stick",
            "Ingredient_Void_Essence","Ingredient_Powder_Boom","Rock_Gem_Diamond","Furniture_Crude_Torch",
            "Furniture_Crude_Chest_Small","Deco_Lever"));
        check(have.stream().allMatch(id->new ItemStack(id).isValid()),"native ingredients registered");
        have.add("Lattice_Sky_Stone");
        var blocks=MachineRecipes.of("Kinetic_Compacting").stream()
            .filter(r->"Metal_Iron".equals(result(r)) && ready(have,r)).toList();
        if (check(!blocks.isEmpty(),"native iron block available from Kinetic compacting")) have.add("Metal_Iron");
        var stations=List.of("Lattice_Charger","Lattice_Inscriber");
        int previous;
        do {
            previous=have.size();
            for (var r:recipes) if (ready(have,r)) have.add(result(r));
            if (have.contains("Lattice_Crank")) for (var station:stations) if (have.contains(station))
                for (var r:MachineRecipes.of(station)) if (ready(have,r))
                    for (var product:MachineRecipes.possible(r)) have.add(product.getItemId());
            if (have.contains("Lattice_Condenser") && have.contains("Lattice_Memory_1K")) {
                have.add("Lattice_Matter_Ball");
                if (have.contains("Lattice_Memory_64K")) have.add("Lattice_Singularity");
            }
            if (have.containsAll(List.of("Lattice_Singularity","Lattice_Rift_Dust","Lattice_Pulse_Charge")))
                have.add("Lattice_Entangled_Singularity");
        } while (previous!=have.size());
        var missing=recipes.stream().filter(r->!ready(have,r)).map(CraftingRecipe::getId).toList();
        check(missing.isEmpty(),"all Workbench inputs reachable, unresolved "+missing);
        var machines=stations.stream().flatMap(s->MachineRecipes.of(s).stream()).toList();
        check(machines.size()==27 && machines.stream().allMatch(r->ready(have,r)),
            machines.size()+" machine recipes reachable from those supplies");
    }

    private Map<String,Integer> inventory() {
        var items=new TreeMap<String,Integer>();
        for (var s:Containers.stacks(bag)) items.merge(s.getItemId(),s.getQuantity(),Integer::sum);
        return items;
    }

    boolean trial(CraftingRecipe r,boolean shortOne) {
        bag.clear();
        var ref=user.ref().getReference();
        var bill=MachineRecipes.ingredients(r);
        for (int i=0;i<bill.size();i++) {
            var q=bill.get(i);
            int n=q.getQuantity()-(shortOne && i==bill.size()-1 ? 1 : 0);
            if (q.getItemId()==null || n<0) return false;
            if (n>0) bag.addItemStack(new ItemStack(q.getItemId(),n));
        }
        var before=inventory();
        boolean made=bench.craftItem(ref,ref.getStore(),r,1,bag);
        if (shortOne) return !made && before.equals(inventory());
        var expected=new TreeMap<String,Integer>();
        for (var product:MachineRecipes.possible(r)) expected.merge(product.getItemId(),product.getQuantity(),Integer::sum);
        if (result(r).startsWith("Lattice_Portable_")) {
            var installed=Containers.stacks(bag);
            if (installed.size()!=1 || Boolean.TRUE.equals(installed.getFirst().getFromMetadataOrNull("LatticeChestCase",
                    com.hypixel.hytale.codec.Codec.BOOLEAN))!=r.getId().startsWith("Lattice_Workshop_")) return false;
        }
        return made && !expected.isEmpty() && expected.equals(inventory());
    }

    private void batch(List<CraftingRecipe> recipes,int first,List<String> issues,Runnable done) {
        int end=Math.min(first+12,recipes.size());
        for (int i=first;i<end;i++) {
            var r=recipes.get(i);
            boolean missing=trial(r,true);
            boolean exact=trial(r,false);
            if (!missing) issues.add(r.getId()+" incomplete");
            if (!exact) issues.add(r.getId()+" exact");
            check(missing && exact,"Workbench "+r.getId()+" -> "+result(r));
        }
        if (end<recipes.size()) test.later(1,()->batch(recipes,end,issues,done));
        else {
            check(issues.isEmpty(),(2*recipes.size())+" native Workbench trials, "+issues.size()+" issues "
                +issues.stream().limit(8).toList());
            done.run();
        }
    }
}
