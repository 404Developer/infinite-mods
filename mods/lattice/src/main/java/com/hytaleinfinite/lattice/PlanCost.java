package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Estimate the storage used by one expanded crafting tree. Count request
 * volumes in mB until the final rounding so small fluid lines share a byte. */
final class PlanCost {
    private final Map<String,Integer> expansions=new LinkedHashMap<>();
    final Map<String,Long> times=new LinkedHashMap<>();
    final Map<String,Long> emissions=new LinkedHashMap<>();
    private long units,returns,inputVolume;

    private static int width(CraftingRecipe recipe) {
        if (recipe instanceof EmitterPattern) return 0;
        int n=0;
        for (var q:MachineRecipes.ingredients(recipe))
            if (recipe instanceof ProcessSheet || !Processing.external(recipe) || !Processing.press(q.getItemId())) n++;
        return n;
    }

    // A supplier fork occupies tree space even though only its chosen branch
    // actually consumes inputs. Do not explore a branch satisfied from stock.
    void fork(String address,List<CraftingRecipe> candidates) {
        if (expansions.containsKey(address)) return;
        int size=0;
        for (var r:candidates) size+=width(r);
        expansions.put(address,size);
    }

    void run(CraftingRecipe r,int batches,boolean root) {
        if (root) {
            expansions.computeIfAbsent("root/"+r.getId(),k->width(r));
            var out=Crafting.output(r);
            units+=(long)batches*out.getQuantity()*(FluidParcel.parcel(out) ? 1 : 1000);
        }
        (r instanceof EmitterPattern ? emissions : times).merge(r.getId(),(long)batches,Long::sum);
    }

    void input(CraftingRecipe r,int i,MaterialQuantity q,int batches) {
        long pieces=(long)batches*q.getQuantity();
        boolean liquid=r instanceof ProcessSheet p ? FluidParcel.parcel(p.bill.materials[i])
            : r instanceof RecipePattern variant && variant.measure(q)!=null;
        units+=pieces*(liquid ? 1 : 1000);
        inputVolume+=pieces*(liquid ? 1 : TransferPower.LIQUID);
        if (liquid) return;
        if (r instanceof ProcessSheet sheet && sheet.tool(i)!=null) { returns+=batches; return; }
        if (q.getItemId()==null || r.getOutputs().length<2) return;
        var sample=r instanceof ProcessSheet sheet ? sheet.bill.materials[i] : new ItemStack(q.getItemId());
        var drained=LiquidMeasure.drain(sample.withQuantity(1));
        if (drained==null) return;
        var outputs=Crafting.products(r);
        for (int j=1;j<outputs.size();j++) if (outputs.get(j).isStackableWith(drained.result())) {
            returns+=Math.min(pieces,(long)outputs.get(j).getQuantity()*batches);
            return;
        }
    }

    void containers(int count) { returns+=count; }

    void filled(int count,int volume) {
        inputVolume+=(long)count*(TransferPower.LIQUID-volume);
    }

    // Quoted before CPU selection, with no prepaid fractional balance.
    long inputEnergy() {
        return TransferPower.cost(LatticeSettings.usage(),inputVolume,TransferPower.LIQUID,0).amount();
    }

    int nodes() { return 1+expansions.values().stream().mapToInt(Integer::intValue).sum(); }

    long bytes() {
        return 8L*nodes()+times.values().stream().mapToLong(Long::longValue).sum()+Math.ceilDiv(units,1000L)+returns;
    }

    void copy(PlanCost previous) {
        inputVolume=previous.inputVolume;
        units=previous.units;
        returns=previous.returns;
        times.putAll(previous.times);
        emissions.putAll(previous.emissions);
        expansions.putAll(previous.expansions);
    }

    void repeat(PlanCost first,int copies) {
        inputVolume+=(inputVolume-first.inputVolume)*copies;
        units+=(units-first.units)*copies;
        returns+=(returns-first.returns)*copies;
        times.replaceAll((id,n)->n+(n-first.times.getOrDefault(id,0L))*copies);
        emissions.replaceAll((id,n)->n+(n-first.emissions.getOrDefault(id,0L))*copies);
    }
}
