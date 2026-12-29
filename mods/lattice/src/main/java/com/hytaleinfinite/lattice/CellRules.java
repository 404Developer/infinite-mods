package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.List;

/** Physical keys and fitted cards travel with the media, including when carried or dropped. */
final class CellRules {
    static final List<String> CARDS=List.of("Lattice_Void_Card","Lattice_Equal_Distribution_Card",
        "Lattice_Fuzzy_Card","Lattice_Inverter_Card","Lattice_Energy_Card","Lattice_Speed_Card");
    // Partitions are lists of eligible keys. Fluid cells can hold fewer
    // distinct liquids at once than they can have on their list.
    static final int MAX_KEYS=63;
    static final ArrayCodec<ItemStack> SAMPLES=new ArrayCodec<>(ItemStack.CODEC,n->{
        if (n>MAX_KEYS) throw new IllegalArgumentException("Too many filter entries");
        return new ItemStack[n];
    });
    static final BuilderCodec<CellRules> CODEC=BuilderCodec.builder(CellRules.class,CellRules::new)
        .append(new KeyedCodec<>("Durability",Codec.INTEGER),(r,v)->r.durability=Math.clamp(v,0,99),r->r.durability).add()
        .append(new KeyedCodec<>("Keys",SAMPLES),(r,v)->r.keys.addAll(List.of(v)),
                r->r.keys.toArray(ItemStack[]::new)).add()
        .append(new KeyedCodec<>("Cards",Codec.STRING_ARRAY),(r,v)->r.cards.addAll(List.of(v)),
                r->r.cards.toArray(String[]::new)).add().build();
    int durability;
    final List<ItemStack> keys=new ArrayList<>();

    /** Fuzzy filters group variants by item and by the side of a remaining-life boundary.
     * The highest setting singles out pristine tools, including those with more than 100 uses. */
    static boolean similar(ItemStack key,ItemStack sample,int percent) {
        if (!key.getItemId().equals(sample.getItemId())) return false;
        if (percent<=0) return true;
        int limit=percent>=99 ? 100 : percent;
        return healthy(sample,limit)==healthy(key,limit);
    }

    private static boolean healthy(ItemStack item,int limit) {
        var wear=ToolWear.of(item);
        return wear.maximum()<=0 || 100*wear.remaining()>=limit*wear.maximum();
    }

    static double condition(ItemStack item) {
        return ToolWear.of(item).fraction();
    }

    static String label(int percent) {
        return percent<=0 ? "Ignore wear" : percent>=99 ? "99%   /   Pristine" : "Durability %   "+percent;
    }
    final List<String> cards=new ArrayList<>();

    boolean has(String card) { return cards.contains("Lattice_"+card+"_Card"); }
    int count(String card) { return java.util.Collections.frequency(cards,"Lattice_"+card+"_Card"); }

    private static int limit(Cell cell) {
        if (cell.view || PoweredTools.COLOUR.equals(cell.magazine)) return 2;
        return cell.liquid ? 3 : 4;
    }

    private static int limit(Cell cell,String id) {
        if (id.endsWith("Energy_Card")) return cell.portable || !cell.magazine.isEmpty() ? 2 : 0;
        if (id.endsWith("Speed_Card")) return PoweredTools.CANNON.equals(cell.magazine) ? 4 : 0;
        return 1;
    }

    boolean valid(Cell cell) {
        return keys.size()<=MAX_KEYS && cards.size()<=limit(cell) && cards.stream().allMatch(id->CARDS.contains(id)
            && java.util.Collections.frequency(cards,id)<=limit(cell,id))
            && keys.stream().allMatch(s->Cell.storable(s) && s.getQuantity()==1);
    }

    int index(ItemStack sample,String fluid) {
        for (int i=0;i<keys.size();i++) {
            var key=keys.get(i);
            if (fluid!=null) {
                if (fluid.equals(CellFilter.fluid(key))) return i;
            } else if (!ItemStack.isEmpty(sample) && key.getItemId().equals(sample.getItemId()) && ExternalStorage.fluidKey(key)==null) {
                if (has("Fuzzy") ? similar(key,sample,durability) : CellFilter.matches(key,sample)) return i;
            }
        }
        return -1;
    }

    boolean accepts(ItemStack sample,String fluid) {
        return keys.isEmpty() || (index(sample,fluid)>=0)!=has("Inverter");
    }
    String fit(Cell cell,String id) {
        if (!CARDS.contains(id) || cell.creative || cell.view && !id.endsWith("Fuzzy_Card") && !id.endsWith("Inverter_Card"))
            return "Incompatible card";
        if (id.endsWith("Energy_Card") && cell.magazine.isEmpty() && !cell.portable
                || id.endsWith("Speed_Card") && !cell.magazine.equals(PoweredTools.CANNON)) return "Incompatible card";
        if (cards.size()>=limit(cell) || java.util.Collections.frequency(cards,id)>=limit(cell,id)) return "Duplicate or full";
        if (cell.liquid && id.endsWith("Fuzzy_Card")) return "Item cells only";
        cards.add(id);
        return "";
    }
}
