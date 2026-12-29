package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Read-only cartridge snapshot for other mods. Item examples have quantity
 * one so an unstackable tool and a stack of bars can both have large counts.
 * Fluids are measured in mB. No world or inventory lock is retained. */
public final class CellContents {
    private final Cell data;

    private CellContents(Cell data) { this.data=data; }

    /** Returns null for non-cells, invalid data, view filters and virtual supplies. */
    public static CellContents read(ItemStack cartridge) {
        var data=Cell.read(cartridge);
        return data==null || data.creative || data.view ? null : new CellContents(data);
    }

    public boolean liquid() { return data.liquid; }
    public String state() { return data.lamp(); }
    public int types() { return data.types(); }
    public int typeLimit() { return data.limit(); }
    public long usedBytes() { return data.used(); }
    public int capacityBytes() { return data.bytes(); }

    public int count(ItemStack key) {
        if (data.liquid || ItemStack.isEmpty(key)) return 0;
        int i=data.index(key,null);
        return i<0 ? 0 : data.count(i);
    }

    public int volume(String fluid) {
        if (!data.liquid || fluid==null) return 0;
        int i=data.index(null,fluid);
        return i<0 ? 0 : data.count(i);
    }

    public Map<ItemStack,Integer> items() {
        if (data.liquid) return Map.of();
        var out=new LinkedHashMap<ItemStack,Integer>();
        for (int i=0;i<data.types();i++) out.put(data.item(i),data.count(i));
        return Collections.unmodifiableMap(out);
    }

    public Map<String,Integer> fluids() {
        if (!data.liquid) return Map.of();
        var out=new LinkedHashMap<String,Integer>();
        for (int i=0;i<data.types();i++) out.put(data.fluid(i),data.count(i));
        return Collections.unmodifiableMap(out);
    }
}
