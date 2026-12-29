package com.hytaleinfinite.lattice;

import java.util.List;
import java.util.Map;

/** Detached read-only preview. No ingredients, energy or processor are reserved.
 * The fit option seeks the largest whole batch count with stock and CPU room.
 * Emitted supplies are indexed by the order id of the signal source. */
public record CraftingEstimate(int batches,ResourceStack output,long bytes,int nodes,
        Map<String,Long> patternRuns,Map<String,Long> emissions,List<ResourceStack> inputs,
        List<ResourceStack> missing,String reason,Map<String,Long> missingMaterials) {
    /** Keep the previous constructor for integrations with item and fluid requirements only. */
    public CraftingEstimate(int batches,ResourceStack output,long bytes,int nodes,Map<String,Long> patternRuns,
                            Map<String,Long> emissions,List<ResourceStack> inputs,List<ResourceStack> missing,String reason) {
        this(batches,output,bytes,nodes,patternRuns,emissions,inputs,missing,reason,Map.of());
    }

    public CraftingEstimate {
        patternRuns=Map.copyOf(patternRuns);
        emissions=Map.copyOf(emissions);
        inputs=List.copyOf(inputs);
        missing=List.copyOf(missing);
        missingMaterials=Map.copyOf(missingMaterials);
    }

    public boolean ready() { return reason.isEmpty(); }

    private static List<ResourceStack> items(JobInventory inv) {
        return inv.entries.stream().map(e->ResourceStack.target(e.sample(),
            FluidParcel.fluid(e.sample()),e.amount())).toList();
    }

    /** Returns null for an unknown order or a stale endpoint. A zero capacity
     * checks ingredients alone, without assuming any particular CPU size. */
    public static CraftingEstimate preview(Device d,String id,int count,boolean fit,long capacity) {
        if (d==null || !d.online() || !d.grid.world.isInThread() || !d.attached()
                || count<1 || capacity<0) return null;
        var patterns=Crafting.catalog(d.grid);
        var recipe=patterns.get(id);
        if (recipe==null) return null;
        CraftingQuote quote;
        if (fit) {
            var result=CraftingQuote.fit(d.grid,patterns,id,count,capacity);
            if (result.batches()>0) count=result.batches();
            quote=result.quote();
        } else quote=CraftingQuote.calculate(d.grid,patterns,id,count).within(capacity);
        var out=Crafting.output(recipe);
        var product=ResourceStack.target(out,FluidParcel.fluid(out),(long)out.getQuantity()*count);
        return new CraftingEstimate(count,product,quote.cost.bytes(),quote.cost.nodes(),quote.cost.times,
            quote.cost.emissions,items(quote.ingredients),items(quote.missing),quote.reason,quote.missingMaterials);
    }
}
