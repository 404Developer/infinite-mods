package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.ArrayList;
import java.util.Collections;

/** A Memory Card describes a layout. Every fitted card or pattern substrate
 * must already exist in the destination, player inventory or Network Tool. */
final class MemoryLayout {
    static final BuilderCodec<MemoryLayout> CODEC=BuilderCodec.builder(MemoryLayout.class,MemoryLayout::new)
        .append(new KeyedCodec<>("Upgrades",Codec.STRING_ARRAY),(s,v)->s.cards=v,s->s.cards).add()
        .append(new KeyedCodec<>("Patterns",SimpleItemContainer.CODEC),(s,v)->s.patterns=v,s->s.patterns).add()
        .build();
    private String[] cards;
    private SimpleItemContainer patterns;

    static boolean upgrades(Device d) {
        return d.interfaceUnit() || d.assembler() || d.io() || d.bus() || d.fabricator()
            || d.kind.equals("Level_Emitter") || d.kind.equals("Vibration_Chamber");
    }

    static MemoryLayout capture(Device d) {
        var layout=new MemoryLayout();
        if (d.provider()) {
            layout.patterns=new SimpleItemContainer(d.bays().getCapacity());
            Containers.copy(d.bays(),layout.patterns);
        } else if (upgrades(d)) {
            layout.cards=new String[d.upgradeSlots()];
            for (short i=0;i<layout.cards.length;i++) {
                var item=d.card().getItemStack(i);
                layout.cards[i]=ItemStack.isEmpty(item) ? "" : item.getItemId();
            }
        } else return null;
        return layout;
    }

    String install(Device d,ItemContainer pockets,Device source,java.util.List<String> missing) {
        boolean shared=source!=null;
        if (!d.attached()) return "Device changed";
        if (patterns!=null && d.provider()) return installPatterns(d,pockets,missing);
        if (cards==null || !upgrades(d) || cards.length!=(shared ? source : d).upgradeSlots()) return "Incompatible layout";
        var carried=new SlotEdit(pockets);
        var slots=new SlotEdit(d.card());
        var available=new ArrayList<ItemStack>();
        for (int i=0;i<slots.size();i++) {
            var stack=slots.get(i);
            if (!ItemStack.isEmpty(stack)) {
                if (!UpgradeKit.upgrade(stack.getItemId()) || stack.getQuantity()!=1) return "Check installed cards";
                // Preserve cards specific to the destination, including their slots.
                if (shared && !source.fitsCard(stack)) continue;
                available.add(stack);
            }
            slots.put(i,null);
        }
        var fitted=new ArrayList<String>();
        for (int i=0;i<cards.length;i++) {
            String id=cards[i];
            if (id==null) return "Check saved upgrades";
            if (id.isEmpty()) continue;
            if (!UpgradeKit.upgrade(id)) return "Incompatible upgrade";
            if (!d.fitsCard(new ItemStack(id))) {
                if (shared) continue;
                return "Incompatible upgrade";
            }
            int slot=i;
            if (shared) {
                slot=0;
                while (slot<slots.size() && !ItemStack.isEmpty(slots.get(slot))) slot++;
                if (slot==slots.size()) { missing.add("card space"); break; }
            }
            String error=d.upgradeError(id,Collections.frequency(fitted,id));
            // A shared layout may exceed a per-type limit even with an empty slot.
            // Skip the excess before spending anything, just like an incompatible card.
            if (error!=null) {
                if (shared) continue;
                return error;
            }
            fitted.add(id);
            var found=available.stream().filter(s->id.equals(s.getItemId())).findFirst().orElse(null);
            if (found!=null) available.remove(found);
            else found=UpgradeKit.pay(carried,id);
            if (found==null) {
                missing.add(id.substring(8).replace('_',' '));
                continue;
            }
            slots.put(slot,found);
        }
        for (var old:available) if (!UpgradeKit.refund(carried,old)) return "Make room for returned cards";
        return SlotEdit.commit(carried,slots) ? null : "Inventory changed";
    }

    private String installPatterns(Device d,ItemContainer pockets,java.util.List<String> missing) {
        if (patterns.getCapacity()!=d.bays().getCapacity()) return "Check saved patterns";
        if (d.waitPulse || d.waitProduct!=null || QuantumProcess.locked(d) || d.grid.nodes.stream().anyMatch(cpu->
                cpu.cpu() && cpu.progress>0 && cpu.awaitingPort(ProviderRules.identity(d)))) return "Provider busy";
        var carried=new SlotEdit(pockets);
        var slots=new SlotEdit(d.bays());
        int blanks=0;
        for (short i=0;i<slots.size();i++) {
            var wanted=patterns.getItemStack(i);
            var old=slots.get(i);
            if (!ItemStack.isEmpty(old)) {
                if (old.getQuantity()!=1 || !Crafting.encoded(old) || Containers.holdsItems(old)) return "Check installed patterns";
                blanks++;
            }
            if (!ItemStack.isEmpty(wanted)) {
                if (wanted.getQuantity()!=1 || !d.accepts(wanted) || Containers.holdsItems(wanted)) return "Check saved recipes";
                blanks--;
            }
            slots.put(i,wanted);
        }
        var blank=new ItemStack("Lattice_Blank_Pattern");
        for (int i=0;i<carried.size() && blanks<0;i++) {
            while (blanks<0 && !ItemStack.isEmpty(carried.get(i)) && blank.isStackableWith(carried.get(i))) {
                carried.take(i);
                blanks++;
            }
        }
        if (blanks<0) {
            missing.add((-blanks)+(blanks==-1 ? " blank pattern" : " blank patterns"));
            // Pay for earlier slots first. Reapplying the layout can use the installed
            // substrates again, so one additional blank restores one additional entry.
            for (int i=slots.size()-1;i>=0 && blanks<0;i--) {
                if (ItemStack.isEmpty(slots.get(i))) continue;
                slots.put(i,null);
                blanks++;
            }
        }
        while (blanks-->0) if (!carried.give(blank)) return "Make room for blank patterns";
        return SlotEdit.commit(carried,slots) ? null : "Inventory changed";
    }
}
