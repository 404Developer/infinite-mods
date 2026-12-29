package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;

/** One explicit allow-list on a processing input. All choices share the
 * input's quantity. Never infer equivalence from a name, icon or translation. */
final class InputOptions {
    static final int LIMIT=9;
    private static final BuilderCodec<InputOptions> ENTRY=BuilderCodec.builder(InputOptions.class,InputOptions::new)
        .append(new KeyedCodec<>("Input",Codec.INTEGER),(o,v)->o.input=v,o->o.input).add()
        .append(new KeyedCodec<>("Samples",new ArrayCodec<>(ItemStack.CODEC,n->{
            if (n<=0 || n>LIMIT) throw new IllegalArgumentException("Invalid options");
            return new ItemStack[n];
        })),(o,v)->o.samples=v,o->o.samples).add().build();
    static final KeyedCodec<InputOptions[]> KEY=new KeyedCodec<>("Options",new ArrayCodec<>(ENTRY,n->{
        if (n<=0 || n>ProcessSheet.INPUTS) throw new IllegalArgumentException("Invalid option rows");
        return new InputOptions[n];
    }));
    int input=-1;
    ItemStack[] samples;

    static InputOptions[] from(ItemStack[] materials,ItemStack[][] options) {
        if (options==null) return null;
        var rows=new ArrayList<InputOptions>();
        int index=0;
        for (int i=0;i<materials.length;i++) {
            if (ItemStack.isEmpty(materials[i])) continue;
            var row=new InputOptions();
            row.input=index++;
            row.samples=java.util.Arrays.stream(options[i]).filter(s->!ItemStack.isEmpty(s))
                .map(s->s.withQuantity(1)).toArray(ItemStack[]::new);
            if (row.samples.length>0) rows.add(row);
        }
        return rows.isEmpty() ? null : rows.toArray(InputOptions[]::new);
    }

    // A liquid option is a real filled container delivered to the machine.
    // It must replace whole measures in one shipment, with no partial bottle.
    static int volume(ItemStack main,ItemStack option) {
        var id=FluidParcel.fluid(main);
        if (id==null || ItemStack.isEmpty(option)) return 0;
        var full=com.hytaleinfinite.api.fluid.LiquidMeasure.drain(option.withQuantity(1));
        return full!=null && full.amount()>0 && id.equals(full.liquid()) && main.getQuantity()%full.amount()==0
            ? full.amount() : 0;
    }

    static void validate(ProcessSheet sheet) {
        if (sheet.bill.options==null) return;
        int last=-1;
        for (var row:sheet.bill.options) {
            if (row==null || row.input<=last || row.input>=sheet.bill.materials.length
                    || row.samples==null || row.samples.length<1 || row.samples.length>LIMIT
                    || sheet.tool(row.input)!=null) throw new IllegalArgumentException("Invalid option input");
            var main=sheet.bill.materials[row.input];
            boolean liquid=FluidParcel.parcel(main);
            for (int i=0;i<row.samples.length;i++) {
                var option=row.samples[i];
                if (!ProcessSheet.sample(option) || option.getQuantity()!=1 || FluidParcel.parcel(option)
                        || main.isStackableWith(option) || (liquid ? volume(main,option)==0
                            || main.getQuantity()/volume(main,option)>ProcessSheet.limit(option)
                            : main.getQuantity()>ProcessSheet.limit(option)))
                    throw new IllegalArgumentException("Invalid option");
                for (int j=0;j<i;j++) if (option.isStackableWith(row.samples[j]))
                    throw new IllegalArgumentException("Duplicate option");
                for (var tool:sheet.tools) if (tool.accepts(option))
                    throw new IllegalArgumentException("Ambiguous tool");
            }
            last=row.input;
        }
    }
}
