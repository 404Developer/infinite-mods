package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.energy.ItemEnergy;
import java.util.ArrayList;
import java.util.List;

/** Shapeless upgrades whose output depends on the actual item in the tray.
 * Device upgrades take one item per square. A returned part replaces the
 * unstackable device in its own square, including on a wireless grid. */
record GridRefit(ItemStack output,int deviceSlot,ItemStack remainder,int crystals) {
    private GridRefit(ItemStack output,int deviceSlot,ItemStack remainder) {
        this(output,deviceSlot,remainder,0);
    }
    private static final String ENERGY="Lattice_Energy_Card";

    static GridRefit match(List<ItemStack> slots) {
        var restored=repair(slots);
        if (restored!=null) return restored;
        int slot=-1;
        var parts=new ArrayList<String>();
        for (int i=0;i<slots.size();i++) {
            var item=slots.get(i);
            if (ItemStack.isEmpty(item)) continue;
            if (Handheld.wireless(item) || Cell.tier(item)>0 || Cell.view(item)) {
                if (slot>=0 || item.getQuantity()!=1) return null;
                slot=i;
            } else {
                var id=item.getItemId();
                if (!id.equals("Bench_WorkBench") && !id.equals("Lattice_Calculation_Processor")
                        && !id.endsWith("_Card") && !id.startsWith("Lattice_Memory_")) return null;
                if (!item.withQuantity(1).equals(new ItemStack(id))) return null;
                parts.add(id);
            }
        }
        if (slot<0) return null;
        var device=slots.get(slot);
        if (Handheld.wireless(device)) return radio(slot,device,parts);
        var cell=Cell.read(device);
        if (cell==null) return null;
        if (parts.isEmpty()) {
            if (cell.rules.cards.isEmpty()) return null;
            String id=cell.rules.cards.getFirst();
            if (!CellWorkbench.canRemove(device,cell,id)) return null;
            cell.rules.cards.removeFirst();
            return new GridRefit(new ItemStack(id),slot,cell.save(device));
        }
        if (parts.size()==1 && parts.getFirst().startsWith("Lattice_Memory_")) {
            int old=Cell.tier(device), next=Cell.memoryTier(new ItemStack(parts.getFirst()));
            if (old<=0 || next<=old || !cell.magazine.isEmpty()) return null;
            var result=cell.upgrade(device,next);
            return result==null ? null : new GridRefit(result,slot,new ItemStack("Lattice_Memory_"+old+"K"));
        }
        for (var part:parts) if (!cell.rules.fit(cell,part).isEmpty()) return null;
        return new GridRefit(cell.save(device),slot,null);
    }

    private static GridRefit radio(int slot,ItemStack device,List<String> parts) {
        if (!Handheld.emptyTray(device)) return null;
        if (parts.size()==2 && device.getItemId().equals("Lattice_Wireless_Terminal")
                && parts.contains("Bench_WorkBench") && parts.contains("Lattice_Calculation_Processor")) {
            var result=Handheld.rebuild(device,true);
            return result==null ? null : new GridRefit(result,slot,null);
        }
        for (var part:parts) if (!part.equals(ENERGY)) return null;
        int count=Handheld.batteries(device)+(parts.isEmpty() ? -1 : parts.size());
        var result=Handheld.withBatteries(device,count);
        if (result==null) return null;
        return parts.isEmpty() ? new GridRefit(new ItemStack(ENERGY),slot,result) : new GridRefit(result,slot,null);
    }

    // One crystal restores a quarter of the actual durability cap. Repair
    // the stack in place so its name, upgrades and fractional wear survive.
    private static GridRefit repair(List<ItemStack> slots) {
        int index=-1;
        for (int i=0;i<slots.size();i++) {
            var s=slots.get(i);
            if (ItemStack.isEmpty(s) || s.getMaxDurability()<=0) continue;
            if (index>=0 || s.getQuantity()!=1) return null;
            index=i;
        }
        if (index<0) return null;
        var tool=slots.get(index);
        double max=tool.getMaxDurability(),current=tool.getDurability();
        if (!Double.isFinite(max) || !(current>=0 && current<max)) return null;
        var id=tool.getItemId();
        String family=switch(id) {
            case "Lattice_Prism_Sword","Lattice_Prism_Pickaxe","Lattice_Prism_Axe","Lattice_Prism_Hoe",
                 "Lattice_Prism_Shovel","Lattice_Prism_Knife" -> "Lattice_Prism";
            case "Lattice_Ember_Sword","Lattice_Ember_Pickaxe","Lattice_Ember_Axe","Lattice_Ember_Hoe",
                 "Lattice_Ember_Shovel","Lattice_Ember_Knife" -> "Lattice_Ember_Prism";
            case "Lattice_Phase_Sword","Lattice_Phase_Pickaxe","Lattice_Phase_Axe","Lattice_Phase_Hoe",
                 "Lattice_Phase_Shovel" -> "Lattice_Phase_Crystal";
            default -> null;
        };
        if (family==null) return null;
        int available=0;
        for (int i=0;i<slots.size();i++) {
            var part=slots.get(i);
            if (i==index || ItemStack.isEmpty(part)) continue;
            var key=part.getItemId();
            if (!family.equals(key) && !(family.equals("Lattice_Prism") && key.equals("Lattice_Charged_Prism"))) return null;
            if (!new ItemStack(key).equals(part.withQuantity(1))) return null;
            available+=Math.min(part.getQuantity(),4);
        }
        if (available==0) return null;
        int cost=Math.min(available,(int)Math.ceil((max-current)/(max/4)));
        return new GridRefit(tool.withDurability(Math.min(max,current+cost*(max/4))),index,null,cost);
    }

    List<ItemStack> after(List<ItemStack> before) {
        var next=new ArrayList<ItemStack>(before);
        int left=crystals;
        for (int i=0;i<before.size();i++) {
            var item=before.get(i);
            if (ItemStack.isEmpty(item)) continue;
            int take=1;
            if (crystals>0 && i!=deviceSlot) {
                take=Math.min(left,item.getQuantity());
                left-=take;
            }
            if (take>0) next.set(i,item.getQuantity()==take ? ItemStack.EMPTY : item.withQuantity(item.getQuantity()-take));
        }
        if (remainder!=null) next.set(deviceSlot,remainder);
        return next;
    }
}
