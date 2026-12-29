package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.ui.BlockScreen.View;

/** Permission belongs only to this physical cartridge on this grid.
 * It is never encoded, cloned, or copied to a Memory Card. */
record CreativeFill(ChannelGraph wiring,short slot,ItemStack stack,int filters,int release,int signal) {
    private static int gate(Device d) { return d.has("Signal") ? d.setting : -1; }

    boolean current(Device d) {
        // Unrelated builds replace every Grid in the world. Only unchanged
        // local membership and routing retain this channel graph.
        return d.grid!=null && d.grid.segment==wiring && d.mode==1 && release==d.access && signal==gate(d)
            && d.bays().getItemStack(slot)==stack;
    }

    static CreativeFill active(Device d) {
        if (d.creativeFill!=null && !d.creativeFill.current(d)) d.creativeFill=null;
        return d.creativeFill;
    }

    private static CreativeFill find(Device d) {
        if (d.mode!=1 || d.grid==null) return null;
        if (active(d)!=null) return d.creativeFill;
        for (short i=0;i<CellIO.SLOTS;i++) {
            var item=d.bays().getItemStack(i);
            if (!Cell.creative(item)) continue;
            var cell=Cell.read(item);
            if (cell!=null && !cell.rules.keys.isEmpty())
                return new CreativeFill(d.grid.segment,i,item,cell.rules.keys.size(),d.access,gate(d));
        }
        return null;
    }

    /** Each visitor gets a separate warning. A second event for the initial
     * button cannot confirm it, even if both clicks reach the same tick. */
    static final class Prompt {
        private CreativeFill shown,observed;
        private boolean warning,displayed;
        private long revision;

        void cancel() { warning=displayed=false; }

        boolean stale(Device d) {
            // Signal edges and other slots also increment inventoryRevision.
            // They must not keep cancelling an unchanged cartridge warning.
            return shown==null ? revision!=d.inventoryRevision
                : !shown.current(d) || observed!=d.creativeFill;
        }

        void draw(View view,Device d,boolean compact) {
            if (shown==null || stale(d)) {
                cancel();
                shown=find(d);
                observed=d.creativeFill;
                revision=d.inventoryRevision;
            }
            boolean active=shown!=null && shown==d.creativeFill;
            view.visible("#VoidCell",shown!=null);
            displayed=shown!=null && warning;
            view.visible("#ConfirmVoid",displayed);
            view.visible("#Selection",!displayed);
            view.visible("#Cost",!displayed);
            if (shown==null) return;
            view.bounds("#VoidCell",compact ? 344 : 685,compact ? 187 : 289,compact ? 144 : 100,34);
            // Separate the two targets so a double-click cannot start disposal.
            view.bounds("#ConfirmVoid",compact ? 24 : 529,compact ? 187 : 350,compact ? 144 : 256,34);
            String tip="Permanently delete matching items and fluids from network storage.";
            view.tooltip("#VoidCell",active ? "Stop deleting matching stock." : warning ? "Keep all stock." : tip);
            view.tooltip("#ConfirmVoid",tip);
            view.text("#VoidCellText",active ? "Stop void" : warning ? "Cancel" : "Void matches");
            String which="Cell "+(shown.slot+1)+"   /   "+shown.filters+(shown.filters==1 ? " filter" : " filters");
            if (warning) {
                view.text("#Summary",which);
                view.text("#Detail","Delete all matching stock?");
            } else if (active) view.text("#Summary","Void ON   /   "+which);
            else view.text("#Summary","Creative "+which);
        }

        String click(Device d,boolean confirm) {
            if (shown==null || stale(d)) {
                cancel();
                return "Check the cell again";
            }
            if (confirm && !displayed) return "";
            if (!confirm && warning) { cancel(); return ""; }
            if (!confirm && d.creativeFill==null) {
                warning=true;
                return "";
            }
            cancel();
            if (confirm && !d.online()) return "Port offline";
            d.creativeFill=confirm ? shown : null;
            d.status=confirm ? "Void enabled" : "Deletion stopped";
            d.changed();
            return "";
        }
    }
}
