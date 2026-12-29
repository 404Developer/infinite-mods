package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Nine physical upgrade slots per Network Tool. Only plain, single cards can be packed. */
final class UpgradeKit {
    static final String TOOL="Lattice_Network_Tool";
    static final KeyedCodec<String[]> KEY=new KeyedCodec<>("LatticeToolCards",Codec.STRING_ARRAY);
    private static final int SIZE=9;
    private UpgradeKit() {}

    static boolean upgrade(String id) {
        return id!=null && LatticeAddons.upgrade(id)!=null || CellRules.CARDS.contains(id) || "Lattice_Signal_Card".equals(id)
            || "Lattice_Crafting_Card".equals(id) || "Lattice_Capacity_Card".equals(id);
    }

    static boolean tool(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.getQuantity()==1 && TOOL.equals(stack.getItemId());
    }

    private static String[] contents(ItemStack stack) {
        if (!tool(stack)) return null;
        var cards=stack.getFromMetadataOrNull(KEY);
        if (cards==null) {
            cards=new String[SIZE];
            Arrays.fill(cards,"");
            return cards;
        }
        if (cards.length!=SIZE) return null;
        for (String id:cards) if (id==null || !id.isEmpty() && !upgrade(id)) return null;
        return cards.clone();
    }

    static List<ItemStack> icons(ItemStack stack) {
        var ids=contents(stack);
        var entries=new ArrayList<ItemStack>();
        if (ids!=null) for (String id:ids) entries.add(id.isEmpty() ? ItemStack.EMPTY : new ItemStack(id));
        return entries;
    }

    static int find(ItemContainer items,ItemStack expected) {
        for (short i=0;i<items.getCapacity();i++) {
            var stack=items.getItemStack(i);
            if ((expected==null || stack==expected) && tool(stack)) return i;
        }
        return -1;
    }

    static ItemStack pull(SlotEdit carried,int tool,int index) {
        var item=carried.get(tool);
        var ids=contents(item);
        if (ids==null || index<0 || index>=SIZE || ids[index].isEmpty()) return null;
        var card=new ItemStack(ids[index]);
        ids[index]="";
        carried.put(tool,item.withMetadata(KEY,ids));
        return card;
    }

    static boolean push(SlotEdit carried,int tool,ItemStack card) { return push(carried,tool,card,-1); }

    static boolean push(SlotEdit carried,int tool,ItemStack card,int target) {
        if (ItemStack.isEmpty(card) || !upgrade(card.getItemId()) || !card.equals(new ItemStack(card.getItemId()))) return false;
        var item=carried.get(tool);
        var ids=contents(item);
        if (ids==null) return false;
        for (int i=0;i<SIZE;i++) if (ids[i].isEmpty() && (target<0 || i==target)) {
            ids[i]=card.getItemId();
            carried.put(tool,item.withMetadata(KEY,ids));
            return true;
        }
        return false;
    }

    static ItemStack pay(SlotEdit carried,String id) {
        for (int i=0;i<carried.size();i++) {
            var ids=contents(carried.get(i));
            if (ids!=null) for (int j=0;j<SIZE;j++) if (ids[j].equals(id)) return pull(carried,i,j);
        }
        for (int i=0;i<carried.size();i++) {
            var item=carried.get(i);
            if (!ItemStack.isEmpty(item) && id.equals(item.getItemId())) return carried.take(i);
        }
        return null;
    }

    /** Select a specific tool, so a newly equipped tool never receives a stale click. */
    static final class Tray {
        ItemStack selected;

        boolean valid(ItemContainer inventory) {
            return selected!=null && find(inventory,selected)>=0;
        }

        void select(ItemContainer inventory) {
            int index=find(inventory,null);
            selected=index<0 ? null : inventory.getItemStack((short)index);
        }

        String move(ItemContainer inventory,int from,int to) {
            if (!valid(inventory)) return "Tool moved";
            int at=find(inventory,selected);
            var ids=contents(selected);
            if (ids==null || from<0 || from>=SIZE || to<0 || to>=SIZE) return "Choose a valid slot";
            var items=new SlotEdit(inventory);
            var card=ids[from];
            ids[from]=ids[to];
            ids[to]=card;
            items.put(at,selected.withMetadata(KEY,ids));
            return finish(items,at,inventory);
        }

        String put(ItemContainer inventory,ItemStack stack) { return put(inventory,stack,-1); }

        String put(ItemContainer inventory,ItemStack stack,int to) {
            if (!valid(inventory)) return "Tool moved";
            if (!upgrade(stack.getItemId())) return "Choose an upgrade card";
            var items=new SlotEdit(inventory);
            int at=find(inventory,selected);
            for (int i=0;i<items.size();i++) if (items.get(i)==stack) {
                if (!push(items,at,items.take(i),to)) return "Tool full or card modified";
                return finish(items,at,inventory);
            }
            return "Card moved";
        }

        String remove(ItemContainer inventory,int index,Device device) {
            return remove(inventory,index,device,null,-1);
        }

        String remove(ItemContainer inventory,int index,Device device,ItemContainer destination,int to) {
            if (!valid(inventory)) return "Tool moved";
            int at=find(inventory,selected);
            var items=new SlotEdit(inventory);
            var card=pull(items,at,index);
            if (card==null) return "Select a card";
            if (destination!=null) {
                var bag=new CraftTarget(destination,to).stage(List.of(card));
                if (bag==null || !SlotEdit.commit(items,bag)) return "Choose a slot with room";
                selected=inventory.getItemStack((short)at);
                return "Card moved";
            }
            if (device==null) {
                if (!items.give(card)) return "Inventory full";
                return finish(items,at,inventory);
            }
            if (!device.fitsCard(card)) return "Incompatible upgrade";
            var slots=new SlotEdit(device.card());
            String id=card.getItemId();
            int count=0,empty=-1;
            for (int i=0;i<slots.size();i++) {
                var old=slots.get(i);
                if (ItemStack.isEmpty(old)) {
                    if (empty<0 && (to<0 || i==to)) empty=i;
                } else if (id.equals(old.getItemId())) count++;
            }
            String refusal=device.upgradeError(id,count);
            if (refusal!=null) return refusal;
            if (empty<0) return "Upgrade slots full";
            slots.put(empty,card);
            if (!SlotEdit.commit(items,slots)) return "Inventory changed";
            selected=inventory.getItemStack((short)at);
            device.changed();
            return "Card fitted";
        }

        private String finish(SlotEdit items,int at,ItemContainer inventory) {
            if (!SlotEdit.commit(items)) return "Inventory changed";
            selected=inventory.getItemStack((short)at);
            return "Card moved";
        }
    }

    static boolean refund(SlotEdit carried,ItemStack card) {
        for (int i=0;i<carried.size();i++)
            if (tool(carried.get(i)) && push(carried,i,card)) return true;
        return carried.give(card);
    }
}
