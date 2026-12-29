package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;

/** Short server-side readouts. Never use a rounded number to decide what fits. */
public final class ItemHint {
    private ItemHint() {}

    public static String bytes(long bytes,Locale locale) {
        if (bytes<0) throw new IllegalArgumentException("Negative capacity");
        if (bytes<1024) return bytes+" B";
        int unit=1;
        long factor=1024;
        while (unit<6 && bytes/factor>=1000) {
            factor*=1024;
            unit++;
        }
        long whole=bytes/factor;
        int places=whole>=100 ? 1 : whole>=10 ? 2 : 3;
        var value=BigDecimal.valueOf(bytes).divide(BigDecimal.valueOf(factor),places,RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString();
        char decimal=DecimalFormatSymbols.getInstance(locale).getDecimalSeparator();
        return value.replace('.',decimal)+" "+"KMGTPE".charAt(unit-1)+"iB";
    }

    /** Resolve translations before wrapping. Keep blank lines between paragraphs. */
    public static List<String> lines(String... sections) {
        return java.util.Arrays.stream(sections).flatMap(section->section.lines()).toList();
    }

    /** Add the server's current conversion rate to a display copy only.
     * A custom name, existing description and exact-count badge stay intact. */
    public static ItemStack withCost(ItemStack icon,String language) {
        if (ItemStack.isEmpty(icon)) return icon;
        boolean ball="Lattice_Matter_Ball".equals(icon.getItemId());
        if (!ball && !"Lattice_Singularity".equals(icon.getItemId())) return icon;
        int units=LatticeSettings.unitCost(ball);
        var rate=Message.translation("lattice.hint.condenser")
            .param("items",Integer.toString(units))
            .param("volume",Integer.toString(Condenser.volume(units)));
        var lines=BlockScreen.tooltipLines(language,rate);
        var display=icon.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var text=Message.raw("");
        if (display!=null && display.getDescription()!=null) text.insert(display.getDescription()).insert("\n");
        text.insert(String.join("\n",lines));
        return icon.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(display==null ? null : display.getName(),text));
    }

    private static void appendName(Message result,ItemStack item) {
        ItemDisplayMetadata display;
        try { display=item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC); }
        catch (RuntimeException unreadable) { display=null; }
        String custom=display==null || display.getName()==null ? null : display.getName().getRawText();
        if (custom!=null && !custom.isBlank()) result.insert(IndexEntry.title(custom));
        else if (IndexEntry.known(item)) result.insert(item.getItem().getTranslationMessage());
        else result.insert(IndexEntry.title(item.getItemId()));
    }

    // Display the programmed keys in workbench order. No simulated stock
    // quantities or bucket counts belong in a Creative Cell's supply list.
    static Message supplies(Cell cell,int limit) {
        var keys=cell.rules.keys;
        var result=Message.raw(cell.usage()+"   /   "+keys.size()+(keys.size()==1 ? " filter" : " filters"));
        if (limit<=0) return result;
        int shown=Math.min(keys.size(),limit);
        for (int i=0;i<shown;i++) {
            var key=keys.get(i);
            var fluid=CellFilter.fluid(key);
            if (fluid.isEmpty()) appendName(result.insert("\n"),key);
            else result.insert("\n"+IndexEntry.title(FluidContainers.name(fluid)));
        }
        int extra=keys.size()-shown;
        if (extra>0) result.insert("\n+"+extra+(extra==1 ? " type" : " types"));
        return result;
    }

    static Message preview(Cell cell,String heading,String options,int limit) {
        var result=Message.raw(String.join("\n",lines(heading,options)));
        if (limit<=0) return result;
        // Keep insertion order for equal counts.
        int[] top=new int[Math.min(limit,cell.types())];
        java.util.Arrays.fill(top,-1);
        for (int i=0;i<cell.types();i++) {
            int slot=i;
            for (int j=0;j<top.length && slot>=0;j++) {
                if (top[j]>=0 && cell.count(top[j])>=cell.count(slot)) continue;
                int old=top[j];
                top[j]=slot;
                slot=old;
            }
        }
        for (int slot:top) {
            if (slot<0) break;
            if (cell.liquid) {
                result.insert("\n"+cell.count(slot)+" mB   "+IndexEntry.title(FluidContainers.name(cell.fluid(slot))));
            } else {
                result.insert("\n"+cell.count(slot)+" × ");
                appendName(result,cell.item(slot));
            }
        }
        int extra=cell.types()-top.length;
        if (extra>0) result.insert("\n+"+extra+(extra==1 ? " type" : " types"));
        return result;
    }
}
