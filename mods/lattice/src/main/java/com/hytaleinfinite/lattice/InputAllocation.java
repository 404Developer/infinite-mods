package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/** Match all the item lines of a process together. An earlier flexible line
 * can give up an ingredient to a later one if it can take a different sample.
 * Only move counts in the simulation, never the original pattern slots. */
final class InputAllocation {
    private static final class Supply {
        final ItemStack sample;
        final List<Use> uses=new ArrayList<>();
        long free;
        Supply(ItemStack sample) { this.sample=sample.withQuantity(1); }
    }
    private static final class Use {
        final Line line;
        final Supply supply;
        int quantity;
        Use(Line line,Supply supply) { this.line=line; this.supply=supply; }
    }
    private static final class Line {
        final List<Use> choices=new ArrayList<>();
        int visit,needed;
        void add(Supply supply) {
            var use=new Use(this,supply);
            choices.add(use);
            supply.uses.add(use);
        }

        // Find one augmenting path. Every step moves a whole affordable lot.
        int claim(int want,int pass) {
            if (visit==pass) return 0;
            visit=pass;
            for (var use:choices) if (use.supply.free>0) {
                int moved=(int)Math.min(want,use.supply.free);
                use.quantity+=moved;
                use.supply.free-=moved;
                return moved;
            }
            for (var use:choices) for (var prev:use.supply.uses) {
                if (prev.quantity==0 || prev.line.visit==pass) continue;
                int moved=prev.line.claim(Math.min(want,prev.quantity),pass);
                if (moved==0) continue;
                prev.quantity-=moved;
                use.quantity+=moved;
                return moved;
            }
            return 0;
        }
    }

    private final Line[] lines;
    private final HashMap<String,List<Supply>> index=new HashMap<>();
    private Supply supply(ItemStack sample) {
        var types=index.computeIfAbsent(sample.getItemId(),id->new ArrayList<>());
        for (var s:types) if (s.sample.isStackableWith(sample)) return s;
        var result=new Supply(sample);
        types.add(result);
        return result;
    }
    private void add(ItemStack sample,long amount) {
        var types=index.get(sample.getItemId());
        if (types!=null) for (var s:types) if (s.sample.isStackableWith(sample)) {
            s.free+=amount;
            return;
        }
    }

    InputAllocation(ProcessSheet sheet,int batches,List<Storage.Entry> stock,JobInventory used,JobInventory produced) {
        this(sheet,batches,stock,used,produced,null);
    }

    InputAllocation(ProcessSheet sheet,int batches,List<Storage.Entry> stock,JobInventory used,JobInventory produced,int[] reused) {
        lines=new Line[sheet.bill.materials.length];
        for (int i=0;i<lines.length;i++) {
            var item=sheet.bill.materials[i];
            if (sheet.tool(i)!=null || FluidParcel.parcel(item)) continue;
            var line=lines[i]=new Line();
            long amount=(long)item.getQuantity()*batches;
            if (reused!=null) amount-=(long)reused[i]*(batches-1);
            line.needed=Math.clamp(amount,1,Integer.MAX_VALUE);
            line.add(supply(item));
            for (var other:sheet.options(i)) line.add(supply(other));
        }
        for (var e:stock) add(e.sample(),e.amount());
        if (used!=null) for (var e:used.entries) add(e.sample(),-e.amount());
        if (produced!=null) for (var e:produced.entries) add(e.sample(),e.amount());
        int pass=0;
        for (var line:Arrays.stream(lines).filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparingInt(l->l.choices.size())).toList()) {
            while (line.needed>0) {
                int moved=line.claim(line.needed,++pass);
                if (moved==0) break;
                line.needed-=moved;
            }
        }
    }

    boolean assigned(int i) { return lines[i]!=null; }
    long reserved(ItemStack item) {
        var types=index.get(item.getItemId());
        if (types!=null) for (var s:types) if (s.sample.isStackableWith(item)) {
            long remaining=0;
            for (var use:s.uses) remaining+=use.quantity;
            return remaining;
        }
        return 0;
    }

    List<ItemStack> take(int i,int maximum) {
        var items=new ArrayList<ItemStack>();
        for (var use:lines[i].choices) if (use.quantity>0) {
            int paid=Math.min(maximum,use.quantity);
            items.add(use.supply.sample.withQuantity(paid));
            use.quantity-=paid;
            maximum-=paid;
            if (maximum==0) break;
        }
        return items;
    }
}
