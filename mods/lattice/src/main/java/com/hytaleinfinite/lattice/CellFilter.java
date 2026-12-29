package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;

/** Workbench samples have no physical contents. Mixed cells distinguish the
 * actual filled container from the liquid it represents, even for add-ons. */
final class CellFilter {
    private CellFilter() {}

    // Older mixed cells used a plain full canister for a liquid. Mark only
    // an explicit canister item choice and strip it before exposing stock.
    private static final KeyedCodec<Boolean> ITEM=new KeyedCodec<>("LatticeCanisterItem",Codec.BOOLEAN);

    static String hint(Device bench) {
        var target=bench.bays().getItemStack((short)0);
        if (ItemStack.isEmpty(target)) return "Fit a cell, then choose a sample";
        if (Cell.creative(target) || Cell.view(target)) return "Left-click item, right-click liquid";
        if (Cell.fluidCell(target)) return "Sample a filled container";
        return "Ctrl-click to remove a filter or card";
    }

    static ItemStack select(Device bench,ItemStack held,boolean right) {
        var target=bench.bays().getItemStack((short)0);
        boolean mixed=ItemStack.isEmpty(target) || Cell.creative(target) || Cell.view(target);
        if (mixed ? right : Cell.fluidCell(target)) return ExternalStorage.sample(held,true);
        return mixed ? literal(held) : held;
    }

    private static ItemStack literal(ItemStack sample) {
        return FluidContainers.fluid(sample).isEmpty() ? sample : sample.withMetadata(ITEM,true);
    }

    static ItemStack item(ItemStack key) {
        return Boolean.TRUE.equals(key.getFromMetadataOrNull(ITEM)) ? key.withMetadata(ITEM,null) : key;
    }

    static boolean matches(ItemStack key,ItemStack sample) {
        if (key.isStackableWith(sample)) return true;
        var actual=item(key);
        return actual!=key && actual.isStackableWith(sample);
    }

    static String fluid(ItemStack key) {
        if (Boolean.TRUE.equals(key.getFromMetadataOrNull(ITEM))) return "";
        String id=ExternalStorage.fluidKey(key);
        return id!=null ? id : FluidContainers.fluid(key);
    }

    /** Normalize any supported vessel to the same one-unit filter. A raw
     * canister staged by older code still selects its liquid on mixed media.
     * Templates already distinguish item and fluid keys explicitly. */
    static ItemStack key(Cell cell,ItemStack sample,boolean template) {
        boolean mixed=cell.creative || cell.view;
        String id=ExternalStorage.fluidKey(sample);
        if (id==null && cell.liquid) {
            if (template) return null;
            var measure=LiquidMeasure.drain(sample);
            if (measure==null) return null;
            id=measure.liquid();
        }
        if (id==null && mixed && !template) {
            String implicit=fluid(sample);
            if (!implicit.isEmpty()) id=implicit;
        }
        if (id==null) return mixed ? literal(sample) : item(sample);
        if (!mixed && !cell.liquid) return null;
        var canister=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),id);
        if (ItemStack.isEmpty(canister)) return null;
        return mixed ? canister.withMetadata(ExternalStorage.LIQUID,id) : canister;
    }

    static String liquidId(Cell cell,ItemStack key) {
        if (!cell.liquid && !cell.view && !cell.creative) return null;
        String id=fluid(key);
        return id.isEmpty() ? null : id;
    }

    static ItemStack template(Cell cell,ItemStack key) {
        String id=liquidId(cell,key);
        return id==null ? item(key) : key.withMetadata(ExternalStorage.LIQUID,id);
    }
}
