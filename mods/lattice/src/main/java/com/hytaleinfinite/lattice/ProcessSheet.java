package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** A contract for a physical machine. Never register this as a crafting recipe.
 * Only the processing path may use it. Its outputs are expected deliveries. */
final class ProcessSheet extends CraftingRecipe {
    static final int INPUTS=81, OUTPUTS=27;
    private static final String PREFIX="Lattice_Order_";
    private static ArrayCodec<ItemStack> stacks(int maximum) {
        return new ArrayCodec<>(ItemStack.CODEC,n->{
            if (n<1 || n>maximum) throw new IllegalArgumentException("Invalid processing pattern");
            return new ItemStack[n];
        });
    }
    static final class Bill {
        ItemStack[] materials,products;
        InputOptions[] options;
    }
    private static final BuilderCodec<Bill> BILL=BuilderCodec.builder(Bill.class,Bill::new)
        .append(new KeyedCodec<>("Inputs",stacks(INPUTS)),(b,v)->b.materials=v,b->b.materials).add()
        .append(new KeyedCodec<>("Outputs",stacks(OUTPUTS)),(b,v)->b.products=v,b->b.products).add()
        .append(InputOptions.KEY,(b,v)->b.options=v,b->b.options).add().build();
    static final KeyedCodec<Bill> KEY=new KeyedCodec<>("LatticeProcessing",BILL);
    // Slot positions are a visual aid. Keep them outside the contract hash so
    // old providers can still fulfill the same job after the layout changes.
    private static final KeyedCodec<int[]> SLOTS=new KeyedCodec<>("LatticeProcessSlots",Codec.INT_ARRAY);
    // Outside the recipe hash for compatibility with existing CPU orders.
    // Missing storage types stay attached to the pattern and cannot turn into items.
    static final KeyedCodec<String[]> MEDIA=new KeyedCodec<>("LatticeResourceTypes",Codec.STRING_ARRAY);
    private static String[] media(Bill bill) {
        var kinds=new String[bill.products.length+bill.materials.length];
        int i=0;
        for (var group:List.of(bill.products,bill.materials))
            for (var key:group) kinds[i++]=FluidParcel.parcel(key) ? "Fluid" : "Item";
        return kinds;
    }
    final Bill bill;
    final List<ToolReturn> tools;

    ToolReturn tool(int inputIndex) {
        for (var tool:tools) if (tool.input()==inputIndex) return tool;
        return null;
    }
    private static final ItemStack[] NONE=new ItemStack[0];
    ItemStack[] options(int index) {
        if (bill.options!=null) for (var row:bill.options) if (row.input==index) return row.samples;
        return NONE;
    }

    boolean matches(int index,ItemStack stack) {
        var tool=tool(index);
        if (tool!=null) return tool.accepts(stack);
        if (bill.materials[index].isStackableWith(stack)) return true;
        // Whole filled alternatives are debited in mB by the planner. A
        // plain per-unit match here would charge one bucket for each mB.
        if (FluidParcel.parcel(bill.materials[index])) return false;
        for (var option:options(index)) if (option.isStackableWith(stack)) return true;
        return false;
    }

    boolean returned(ItemStack output) {
        for (int i=0;i<bill.materials.length;i++) if (matches(i,output)) return true;
        for (var tool:tools) if (tool.sample().getItemId().equals(output.getItemId())) return true;
        return false;
    }

    private int[] layout;

    private static boolean ordered(int[] slots,int start,int length,int capacity) {
        int last=-1;
        for (int i=start;i<start+length;i++) {
            int slot=slots[i];
            if (slot<=last || slot>=capacity) return false;
            last=slot;
        }
        return true;
    }

    void populate(ItemStack[] inputs,ItemStack[] outputs,ItemStack[][] alternatives) {
        int at=0;
        for (int i=0;i<bill.materials.length;i++) {
            int to=layout==null ? i : layout[at++];
            inputs[to]=bill.materials[i];
            var options=options(i);
            System.arraycopy(options,0,alternatives[to],0,options.length);
        }
        for (int i=0;i<bill.products.length;i++) outputs[layout==null ? i : layout[at++]]=bill.products[i];
    }

    private ProcessSheet(Bill bill) {
        this.bill=bill;
        tools=ToolReturn.find(bill);
        InputOptions.validate(this);
        // A process can return the exact catalyst or fluid it received.
        // Planning must reserve that input before any return can count.
        input=quantities(bill.materials);
        outputs=quantities(bill.products);
        primaryOutput=outputs[0];
        benchRequirement=new BenchRequirement[]{new BenchRequirement(BenchType.Processing,"Custom",new String[0],0,new String[0])};
        // Equal instructions on different providers have the same id, including
        // after reload. Never accept an id from the client as the instruction.
        var bytes=BILL.encode(bill,new ExtraInfo()).asDocument().toJson().getBytes(StandardCharsets.UTF_8);
        if (bytes.length>48*1024) throw new IllegalArgumentException("Oversized processing pattern");
        id=PREFIX+UUID.nameUUIDFromBytes(bytes);
    }

    @SuppressWarnings("deprecation")
    private static MaterialQuantity[] quantities(ItemStack[] items) {
        return java.util.Arrays.stream(items).map(s->new MaterialQuantity(s.getItemId(),null,null,s.getQuantity(),s.getMetadata()))
            .toArray(MaterialQuantity[]::new);
    }

    static boolean custom(String id) { return id!=null && id.startsWith(PREFIX); }
    // A count in a pattern describes a delivery, never a physical stack.
    // Bound the number of real stacks staged at once by the CPU's shipment limit.
    static int limit(ItemStack sample) {
        return FluidParcel.parcel(sample) ? FluidParcel.LIMIT :
            Math.clamp((long)JobInventory.TYPES*sample.getItem().getMaxStack(),1,Integer.MAX_VALUE);
    }
    static boolean sample(ItemStack s) {
        if (ItemStack.isEmpty(s) || s.getQuantity()<=0) return false;
        if (FluidParcel.parcel(s)) {
            var id=FluidParcel.fluid(s);
            return id!=null && com.hytaleinfinite.api.fluid.FluidContainers.supported(id)
                && s.getQuantity()<=FluidParcel.LIMIT && s.equals(FluidParcel.measure(id,s.getQuantity()));
        }
        // Patterns and spatial cartridges are exact samples, including
        // their labels and instructions. The encoded bill is size-checked.
        return IndexEntry.known(s) && Cell.storable(s) && s.getQuantity()<=limit(s);
    }
    private static boolean valid(ItemStack[] list,int maximum) {
        if (list==null || list.length==0 || list.length>maximum) return false;
        int pieces=0;
        long total=0;
        for (var s:list) {
            if (!sample(s)) return false;
            total+=s.getQuantity();
            pieces+=FluidParcel.parcel(s) ? 1 : 1+(s.getQuantity()-1)/Math.max(1,s.getItem().getMaxStack());
        }
        return total<=Integer.MAX_VALUE && pieces<=JobInventory.TYPES;
    }

    static ProcessSheet read(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !stack.getItemId().equals("Lattice_Processing_Pattern")) return null;
        try {
            var bill=stack.getFromMetadataOrNull(KEY);
            if (bill==null || !valid(bill.materials,INPUTS) || !valid(bill.products,OUTPUTS)) return null;
            var types=stack.getFromMetadataOrNull(MEDIA);
            if (types!=null && !java.util.Arrays.equals(types,media(bill))) return null;
            var sheet=new ProcessSheet(bill);
            int[] layout=stack.getFromMetadataOrNull(SLOTS);
            int n=bill.materials.length,m=bill.products.length;
            if (layout!=null && layout.length==n+m && ordered(layout,0,n,INPUTS) && ordered(layout,n,m,OUTPUTS))
                sheet.layout=layout;
            return sheet;
        } catch (RuntimeException badPattern) { return null; }
    }

    @SuppressWarnings("deprecation")
    static ItemStack encode(ItemStack[] inputs,ItemStack[] outputs,ItemStack[][] options) {
        var materials=new java.util.ArrayList<ItemStack>();
        var products=new java.util.ArrayList<ItemStack>();
        var slots=new int[inputs.length+outputs.length];
        int count=0;
        boolean holes=false;
        for (var row:List.of(inputs,outputs)) {
            var list=row==inputs ? materials : products;
            for (int i=0;i<row.length;i++) if (!ItemStack.isEmpty(row[i])) {
                if (i!=list.size()) holes=true;
                list.add(row[i]);
                slots[count++]=i;
            }
        }
        var encoded=encode(materials,products,InputOptions.from(inputs,options));
        if (!holes || encoded==null) return encoded;
        try {
            var result=encoded.withMetadata(SLOTS,java.util.Arrays.copyOf(slots,count));
            ItemMetadataValidation.requireValid(result.getMetadata());
            return result;
        } catch (RuntimeException invalid) { return null; }
    }

    @SuppressWarnings("deprecation")
    static ItemStack encode(List<ItemStack> materials,List<ItemStack> products) {
        return encode(materials,products,null);
    }

    @SuppressWarnings("deprecation")
    private static ItemStack encode(List<ItemStack> materials,List<ItemStack> products,InputOptions[] options) {
        if (materials.isEmpty() || products.isEmpty() || materials.size()>INPUTS || products.size()>OUTPUTS) return null;
        try {
            var bill=new Bill();
            bill.materials=materials.toArray(ItemStack[]::new);
            bill.options=options;
            bill.products=products.toArray(ItemStack[]::new);
            if (!valid(bill.materials,INPUTS) || !valid(bill.products,OUTPUTS)) return null;
            var sheet=new ProcessSheet(bill);
            var first=bill.products[0];
            var encoded=new ItemStack("Lattice_Processing_Pattern").withMetadata(KEY,bill).withMetadata(Crafting.RECIPE,sheet.id)
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(FluidParcel.parcel(first)
                    ? Message.raw(FluidParcel.label(first)) : first.getItem().getTranslationMessage(),
                    Message.raw("Custom process   /   "+materials.size()+" in   /   "+products.size()+" out")));
            ItemMetadataValidation.requireValid(encoded.getMetadata());
            try {
                var tagged=encoded.withMetadata(MEDIA,media(bill));
                ItemMetadataValidation.requireValid(tagged.getMetadata());
                return RecipeNotes.describe(tagged,sheet);
            } catch (RuntimeException tooLarge) { return RecipeNotes.describe(encoded,sheet); }
        } catch (RuntimeException badPattern) { return null; }
    }
}
