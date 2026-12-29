package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** The pattern describes a tool type. Never produce the icon on the pattern.
 * The result is calculated from the two real inputs, including their wear. */
final class ToolRepair extends CraftingRecipe {
    private static final String PREFIX="Lattice_Repair/";
    private final ItemStack tool;

    private ToolRepair(ItemStack standard) {
        tool=standard;
        id=PREFIX+tool.getItemId();
        benchRequirement=new BenchRequirement[0];
        input=new MaterialQuantity[]{new MaterialQuantity(tool.getItemId(),null,null,2,null)};
        outputs=new MaterialQuantity[]{new MaterialQuantity(tool.getItemId(),null,null,1,null)};
        primaryOutput=outputs[0];
    }

    static boolean repair(String id) { return id!=null && id.startsWith(PREFIX); }

    static ToolRepair read(String id) {
        if (!repair(id) || id.length()<=PREFIX.length() || id.length()>280) return null;
        try {
            var base=new ItemStack(id.substring(PREFIX.length()));
            return valid(base) ? new ToolRepair(base) : null;
        } catch (RuntimeException invalid) { return null; }
    }

    static ToolRepair sample(ItemStack stack) {
        return valid(stack) ? read(PREFIX+stack.getItemId()) : null;
    }

    private static boolean valid(ItemStack held) {
        return IndexEntry.known(held) && held.getItem().getMaxStack()==1 && Cell.storable(held)
            && held.getMaxDurability()>0 && Double.isFinite(held.getMaxDurability())
            && held.getDurability()>=0 && held.getDurability()<=held.getMaxDurability();
    }

    boolean accepts(ItemStack item) { return valid(item) && item.getItemId().equals(tool.getItemId()); }

    private ItemStack combine(ItemStack a,ItemStack b) {
        if (!accepts(a) || !accepts(b) || !a.withDurability(0).equals(b.withDurability(0))) return null;
        double cap=a.getMaxDurability();
        return a.withQuantity(1).withDurability(Math.min(cap,a.getDurability()+b.getDurability()+Math.floor(cap/20)));
    }

    record Pair(int first,int second,ItemStack result) {
        int[] usage(int size) {
            var take=new int[size];
            take[first]=take[second]=1;
            return take;
        }
    }

    Pair pair(List<ItemStack> slots) {
        for (int i=0;i<slots.size();i++) {
            var a=slots.get(i);
            if (!accepts(a)) continue;
            for (int j=i+1;j<slots.size();j++) {
                var result=combine(a,slots.get(j));
                if (result!=null) return new Pair(i,j,result);
            }
        }
        return null;
    }

    // An unattended request can only select ordinary worn gear. Custom gear
    // can be supplied as a matching pair directly to a grid or fitted assembler.
    boolean automatic(ItemStack stack) {
        return accepts(stack) && stack.getDurability()<stack.getMaxDurability()
            && tool.withDurability(stack.getDurability()).equals(stack.withQuantity(1));
    }

    String plan(List<Storage.Entry> stock,int batches,JobInventory inputs,JobInventory results,
                JobInventory missing,Map<String,String> routes) {
        // Every pair needs an individual durability receipt. No feasible CPU can hold a larger plan.
        if (batches>JobInventory.TYPES) return "Too many tool pairs";
        var available=new ArrayList<Storage.Entry>();
        for (var e:stock) if (automatic(e.sample())) available.add(e);
        available.sort(Comparator.comparingDouble(e->e.sample().getDurability()));
        var pairs=new ArrayList<ItemStack>();
        for (var e:available) {
            int n=(int)Math.min(e.amount(),2*batches-pairs.size());
            if (n<=0) break;
            if (inputs.change(e.sample(),n,true)!=n) return "Too many tool variants";
            for (int i=0;i<n;i++) pairs.add(e.sample());
        }
        if (pairs.size()<2*batches) {
            int need=2*batches-pairs.size();
            missing.change(tool,need,true);
            return "Need "+need+" more worn "+tool.getItemId();
        }
        for (int i=0;i<batches;i++) {
            var a=pairs.get(2*i);
            var b=pairs.get(2*i+1);
            var result=combine(a,b);
            if (result==null || results.change(result,1,true)!=1) return "Check tool variants";
            routes.put(key(batches-i),a.getDurability()+","+b.getDurability());
        }
        return "";
    }

    private String key(int pending) { return id+"/pair/"+pending; }

    boolean execute(Storage.Batch batch,Map<String,String> routes,int pending) {
        var pair=routes.get(key(pending));
        if (pair==null) return false;
        var uses=pair.split(",",-1);
        if (uses.length!=2) return false;
        try {
            var first=tool.withDurability(Double.parseDouble(uses[0]));
            var second=tool.withDurability(Double.parseDouble(uses[1]));
            var repaired=combine(first,second);
            return repaired!=null && automatic(first) && automatic(second)
                && batch.change(first,null,1,false)==1 && batch.change(second,null,1,false)==1
                && batch.change(repaired,null,1,true)==1;
        } catch (IllegalArgumentException invalid) { return false; }
    }
}
