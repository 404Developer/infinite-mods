package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.util.Config;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Dropped-item recipes. The first input triggers the reaction in its
 * liquid. Each repeated ingredient is another unit of the same item. */
final class FluidReactions {
    private static final String CHARGE="Lattice_Charged_Prism";
    private static final BuilderCodec<Entry> ENTRY=BuilderCodec.builder(Entry.class,Entry::new)
        .append(new KeyedCodec<>("Fluid",Codec.STRING),(r,v)->r.fluid=v,r->r.fluid).add()
        .append(new KeyedCodec<>("Inputs",Codec.STRING_ARRAY),(r,v)->r.inputs=v,r->r.inputs).add()
        .append(new KeyedCodec<>("Output",Codec.STRING),(r,v)->r.output=v,r->r.output).add()
        .append(new KeyedCodec<>("Quantity",Codec.INTEGER),(r,v)->r.quantity=v,r->r.quantity).add()
        .build();
    static final BuilderCodec<FluidReactions> CODEC=BuilderCodec.builder(FluidReactions.class,FluidReactions::new)
        .append(new KeyedCodec<>("Recipes",new ArrayCodec<>(ENTRY,Entry[]::new)),(b,v)->b.rows=v,b->b.rows).add().build();

    private static final class Entry {
        private String fluid="Water",output;
        private int quantity=1;
        private String[] inputs;
        private Entry() {}
        private Entry(String output,int quantity,String... inputs) {
            this.output=output;
            this.quantity=quantity;
            this.inputs=inputs;
        }
    }

    record Recipe(String fluid, Map<String,Integer> costs, String output, int quantity) {
        boolean accepts(Fluid liquid) {
            return liquid!=null && ("Water".equals(fluid) ? Fluids.isWater(liquid) : fluid.equals(liquid.getId()));
        }
    }

    private Entry[] rows={
        new Entry("Lattice_Prism",2,CHARGE,"Lattice_Prism_Dust"),
        new Entry("Lattice_Chipped_Budding_Prism",1,CHARGE,"Lattice_Damaged_Budding_Prism"),
        new Entry("Lattice_Damaged_Budding_Prism",1,CHARGE,"Lattice_Prism_Block"),
        new Entry("Lattice_Flawed_Budding_Prism",1,CHARGE,"Lattice_Chipped_Budding_Prism"),
        new Entry("Lattice_Phase_Crystal",1,CHARGE,"Lattice_Phase_Dust"),
        new Entry("Lattice_Phase_Crystal",4,CHARGE,"Ingredient_Bar_Copper","Ingredient_Crystal_Purple")
    };

    private static volatile Map<String,List<Recipe>> rules=Map.of();

    static List<Recipe> all() { return rules.values().stream().flatMap(List::stream)
        .sorted(java.util.Comparator.comparing(Recipe::fluid).thenComparing(Recipe::output)).toList(); }

    static List<Recipe> recipes(String trigger) { return rules.getOrDefault(trigger,List.of()); }

    static void load(Config<FluidReactions> file) {
        var next=new LinkedHashMap<String,List<Recipe>>();
        for (var row:file.get().rows) {
            if (row==null || row.fluid==null || row.fluid.isBlank() || row.output==null || row.output.isBlank()
                    || row.inputs==null || row.inputs.length<1 || row.inputs.length>64 || row.quantity<=0)
                throw new IllegalArgumentException("Invalid Lattice fluid reaction");
            var cost=new LinkedHashMap<String,Integer>();
            for (String item:row.inputs) {
                if (item==null || item.isBlank()) throw new IllegalArgumentException("Missing Lattice reaction ingredient");
                cost.merge(item,1,Integer::sum);
            }
            var list=next.computeIfAbsent(row.inputs[0],k->new ArrayList<>());
            if (list.stream().anyMatch(r->r.fluid().equals(row.fluid) && r.costs().equals(cost)))
                throw new IllegalArgumentException("Duplicate Lattice fluid reaction for "+cost);
            list.add(new Recipe(row.fluid,Collections.unmodifiableMap(cost),row.output,row.quantity));
        }
        next.replaceAll((key,recipes)->List.copyOf(recipes));
        rules=Map.copyOf(next);
        file.save().join();
    }
}
