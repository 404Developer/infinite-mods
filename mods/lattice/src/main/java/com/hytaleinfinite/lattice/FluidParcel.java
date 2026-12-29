package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;

/** A processing sample counts mB in its quantity. It exists only inside a pattern,
 * a quote or a CPU. The recovery item always has quantity one and a sealed balance. */
final class FluidParcel {
    static final String ID="Lattice_Fluid_Parcel";
    private static final KeyedCodec<String> KEY=new KeyedCodec<>("LatticeLiquid",Codec.STRING);
    private static final KeyedCodec<Integer> BALANCE=new KeyedCodec<>("LatticeMillibuckets",Codec.INTEGER);
    static final int LIMIT=16000;

    private FluidParcel() {}

    static boolean parcel(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && ID.equals(stack.getItemId());
    }

    static String fluid(ItemStack s) {
        return !parcel(s) || s.getFromMetadataOrNull(BALANCE)!=null ? null : s.getFromMetadataOrNull(KEY);
    }

    static ItemStack measure(String id,int count) {
        if (id==null || id.isBlank() || id.length()>128 || count<1) throw new IllegalArgumentException("Invalid fluid");
        return new ItemStack(ID,count).withMetadata(KEY,id);
    }

    static ItemStack seal(String id,int count) {
        return measure(id,1).withMetadata(BALANCE,count).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw(FluidContainers.name(id)+"   /   "+count+" mB"),
                Message.raw("Open Liquids and Ctrl-click to return fluid")));
    }

    static String label(ItemStack s) {
        String id=s.getFromMetadataOrNull(KEY);
        if (id==null) return "Fluid Parcel";
        var n=s.getFromMetadataOrNull(BALANCE);
        return FluidContainers.name(id)+(n==null ? " (mB)" : "   /   "+n+" mB");
    }

    static String deposit(FluidPort target,ItemContainer items,short slot,ItemStack held) {
        if (!parcel(held) || held.getQuantity()!=1) return "Invalid parcel";
        String id=held.getFromMetadataOrNull(KEY);
        Integer count=held.getFromMetadataOrNull(BALANCE);
        if (id==null || count==null || count<1 || !FluidContainers.supported(id)) return "Unknown parcel contents";
        int offer=target.insert(id,count,true);
        if (offer<1 || !held.equals(items.getItemStack(slot))) return "No compatible space";
        if (!items.removeItemStackFromSlot(slot,1).succeeded()) return "Inventory changed";
        int moved=target.insert(id,offer,false);
        if (moved<count) items.setItemStackForSlot(slot,seal(id,count-moved),false);
        return "Stored "+moved+" mB of "+FluidContainers.name(id);
    }
}
