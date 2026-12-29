package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** The guide reads the same definitions as the world's transformations.
 * These are reference cards, never recipes offered to an Assembler. */
record GuideProcess(String action,String device,Map<String,Integer> inputs,Map<String,Integer> outputs,String note) {
    static List<GuideProcess> all() {
        var list=new ArrayList<GuideProcess>();
        for (var r:FluidReactions.all()) list.add(new GuideProcess(r.fluid().replace('_',' '),null,
            r.costs(),Map.of(r.output(),r.quantity()),""));
        for (var r:ExplosionRecipes.recipes()) list.add(new GuideProcess("Explosion","Lattice_Pulse_Charge",
            r.costs(),Map.of(r.output(),r.quantity()),""));
        for (boolean ball:new boolean[]{true,false}) {
            int units=LatticeSettings.unitCost(ball);
            list.add(new GuideProcess("Condenser","Lattice_Condenser",Map.of(),
                Map.of(ball ? "Lattice_Matter_Ball" : "Lattice_Singularity",1),
                units+" items or "+Condenser.volume(units)+" mB"));
        }
        for (var r:EntropyRecipe.all()) {
            var out=new LinkedHashMap<String,Integer>();
            if (r.outputBlock()!=null) out.put(r.outputBlock(),1);
            if (r.outputFluid()!=null) out.put(r.outputFluid(),1);
            for (var d:r.drops()) out.merge(d.item(),d.count(),Integer::sum);
            var in=new LinkedHashMap<String,Integer>();
            if (r.inputBlock()!=null) in.put(r.inputBlock(),1);
            if (r.inputFluid()!=null) in.put(r.inputFluid(),1);
            String note=r.requirement();
            if (r.outputState()!=null) note+="  →  "+r.outputState();
            if (r.keepProperties()) note+="  /  Keep properties";
            if (r.outputFluid()!=null && !r.keepLevel()) note+="  /  level "+r.outputLevel();
            list.add(new GuideProcess(r.cool() ? "Cool" : "Heat",PoweredTools.ENTROPY,in,out,note.strip()));
        }
        return List.copyOf(list);
    }

    boolean uses(String key) { return key.equals(device) || inputs.containsKey(key); }
    boolean makes(String key) { return outputs.containsKey(key); }

    private static String line(Map<String,Integer> rows,Function<String,String> label) {
        var text=new ArrayList<String>();
        rows.forEach((id,n)->text.add(n+" × "+label.apply(id)));
        return String.join("  +  ",text);
    }

    String title(Function<String,String> label) {
        return action+"    /    "+(outputs.isEmpty() ? "Clear" : line(outputs,label));
    }

    String cost(Function<String,String> label) {
        String text=line(inputs,label);
        return note.isEmpty() ? text : text.isEmpty() ? note : text+"  /  "+note;
    }

    void icons(List<ItemStack> icons,boolean uses) {
        if (uses) outputs.forEach((id,n)->add(icons,id,n));
        inputs.forEach((id,n)->add(icons,id,n));
        if (device!=null) add(icons,device,1);
    }

    private static void add(List<ItemStack> icons,String id,int count) {
        if (Item.getAssetMap().getAsset(id)!=null) icons.add(IndexEntry.item(new ItemStack(id),count).icon());
    }
}
