package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;

/** Server-side key and exact amount for informational slots. The icon is
 * disposable. Inventory actions always use the backing key and current stock. */
public record IndexEntry(Kind kind,String id,ItemStack sample,long amount) {
    public enum Kind { ITEM, FLUID, MATERIAL, UNAVAILABLE }
    static final String ENTRY="Lattice_Index_Entry",MISSING="Lattice_Unavailable_Entry";

    public IndexEntry {
        if (kind==null || id==null || id.isBlank() || amount<0) throw new IllegalArgumentException();
        if (kind==Kind.ITEM) {
            if (ItemStack.isEmpty(sample) || !id.equals(sample.getItemId())) throw new IllegalArgumentException();
            sample=sample.withQuantity(1);
        } else sample=null;
    }

    public static IndexEntry item(ItemStack stack,long amount) {
        return new IndexEntry(Kind.ITEM,stack.getItemId(),stack,amount);
    }
    public static IndexEntry fluid(String id,long amount) {
        return new IndexEntry(Kind.FLUID,id,null,amount);
    }
    static IndexEntry material(String id,long amount) {
        return new IndexEntry(Kind.MATERIAL,id,null,amount);
    }
    static boolean known(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.isValid()
            && stack.getItem()!=com.hypixel.hytale.server.core.asset.type.item.config.Item.UNKNOWN;
    }
    static boolean knownFluid(String id) { return id!=null && FluidContainers.supported(id); }
    static boolean marker(String id) { return MISSING.equals(id) || ENTRY.equals(id) || id.startsWith("*"+ENTRY+"_State_"); }
    static IndexEntry missingPattern(ItemStack pattern) {
        String key=null;
        try {
            key=pattern.getFromMetadataOrNull(Crafting.RECIPE);
            if (RecipePattern.variant(key)) {
                var choices=pattern.getFromMetadataOrNull(RecipePattern.KEY);
                if (choices!=null && choices.length>0) key=choices[0];
            }
        } catch (RuntimeException invalid) { /* The physical pattern can still be removed. */ }
        return new IndexEntry(Kind.UNAVAILABLE,key==null || key.isBlank() ? pattern.getItemId() : key,null,pattern.getQuantity());
    }

    static String title(String id) {
        var text=id.replaceAll("\\p{Cntrl}"," ").strip();
        return text.length()>160 ? text.substring(0,157)+"..." : text;
    }

    /** A badge replaces the native integer count in narrow terminal slots.
     * Keep the real key, any custom title and the complete figure on hover. */
    static ItemStack badged(ItemStack icon,long amount) {
        var one=icon.withQuantity(1);
        var display=one.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        if (marker(icon.getItemId())) return one;
        var details=Message.raw(amount+(FluidParcel.parcel(one) ? " mB" : " ×"));
        if (display!=null && display.getDescription()!=null) details.insert("\n").insert(display.getDescription());
        return one.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(display==null ? null : display.getName(),details));
    }

    public ItemStack icon() {
        var stack=switch (kind) {
            case ITEM -> known(sample) ? sample : null;
            case FLUID -> FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),id);
            default -> null;
        };
        boolean missing=stack==null && kind!=Kind.MATERIAL;
        boolean numbered=amount>0 && amount<=Integer.MAX_VALUE;
        int n=Math.clamp(amount,1,Integer.MAX_VALUE);
        if (stack!=null && numbered && kind==Kind.ITEM) return stack.withQuantity(n);
        String value=amount+(kind==Kind.FLUID ? " mB" : " ×");
        String name=title(kind==Kind.FLUID ? FluidContainers.name(id) : id);
        var display=new ItemDisplayMetadata(Message.raw((missing ? "Unavailable   /   " : "")+name),Message.raw(value+"   /   "+title(id)));
        var base=stack==null || amount==0 ? new ItemStack(missing ? MISSING : ENTRY) : stack;
        return base.withQuantity(numbered ? n : 1).withMetadata(ItemDisplayMetadata.KEYED_CODEC,display);
    }
}
