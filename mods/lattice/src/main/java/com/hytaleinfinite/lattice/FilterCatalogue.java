package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Plain examples for filter slots only. Created on first use in a bus
 * console. A click resolves a fresh key and never grants this display stack. */
record FilterCatalogue(List<ItemStack> items,List<String> fluids) {
    static FilterCatalogue load() {
        var items=new ArrayList<ItemStack>();
        var fluids=new TreeSet<>(WorldLiquids.registeredIds());
        fluids.add("MosshornMilk");
        for (var fluid:Fluid.getAssetMap().getAssetMap().values()) {
            String id=WorldLiquids.liquid(fluid);
            if (!id.isEmpty()) fluids.add(id);
        }
        for (var entry:Item.getAssetMap().getAssetMap().entrySet()) {
            var asset=entry.getValue();
            String id=entry.getKey();
            if (asset==Item.UNKNOWN || asset.getMaxStack()<1 || IndexEntry.marker(id) || id.equals(FluidContainers.SAMPLE)
                || id.equals("Lattice_Fluid_Parcel")) continue;
            var stack=new ItemStack(id);
            var measure=LiquidMeasure.drain(stack);
            if (measure!=null) fluids.add(measure.liquid());
            // Native filled buckets are states of a parent item. Keep real
            // fluid containers while excluding cosmetic machine states.
            if ((asset.isVariant() || asset.isState() || id.startsWith("*") || !id.equals(asset.getId())) && measure==null) continue;
            if (stack.isValid() && Cell.storable(stack)) items.add(stack);
        }
        fluids.removeIf(id->!FluidContainers.supported(id));
        return new FilterCatalogue(List.copyOf(items),List.copyOf(fluids));
    }

    static ItemStack sample(Device d,String key,boolean liquid,boolean right) {
        if (!d.bus()) return null;
        boolean dedicated=d.kind.equals("Fluid_Import_Bus") || d.kind.equals("Fluid_Export_Bus");
        if (liquid) {
            var can=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),key);
            if (can==null || !IndexEntry.known(can)) return null;
            return dedicated ? can : ExternalStorage.sample(can,true);
        }
        if (dedicated || Item.getAssetMap().getAsset(key)==null) return null;
        var stack=new ItemStack(key);
        return IndexEntry.known(stack) ? ExternalStorage.sample(stack,right) : null;
    }
}
