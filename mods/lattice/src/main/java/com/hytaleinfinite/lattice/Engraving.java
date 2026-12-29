package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.Containers;

public final class Engraving {
    static final KeyedCodec<String> LETTERS=new KeyedCodec<>("LatticeLetters",Codec.STRING);
    static final String PLATE="Lattice_Name_Press";
    private Engraving() {}

    static boolean knife(ItemStack item) {
        return !ItemStack.isEmpty(item) && (item.getItemId().equals("Lattice_Prism_Knife")
            || item.getItemId().equals("Lattice_Ember_Knife"));
    }

    public static ItemStack press(String text) {
        if (text==null || text.isBlank() || text.length()>32 || text.chars().anyMatch(Character::isISOControl)) return null;
        String name=text.strip();
        return new ItemStack(PLATE).withMetadata(LETTERS,name).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Name Press   /   "+name),Message.raw("Reusable Inscriber plate")));
    }

    static String cut(Handheld.Handle handle,ItemContainer pockets,ItemStack sample,String text) {
        if (!handle.valid() || !knife(handle.original) || handle.original.isBroken()) return "Check knife";
        var press=press(text);
        if (press==null) return "Type a name of 1 to 32 characters";
        return shape(handle,pockets,sample,press,"Press engraved");
    }

    static String anchors(Handheld.Handle handle,ItemContainer pockets,ItemStack sample) {
        if (!handle.valid() || !knife(handle.original) || handle.original.isBroken()) return "Check knife";
        return shape(handle,pockets,sample,new ItemStack("Lattice_Cable_Anchor",4),"Cut 4 anchors");
    }

    private static String shape(Handheld.Handle handle,ItemContainer pockets,ItemStack sample,ItemStack product,String reply) {
        if (ItemStack.isEmpty(sample) || !sample.getItemId().startsWith("Ingredient_Bar_")) return "Select a metal bar";
        for (short i=0;i<pockets.getCapacity();i++) {
            var stack=pockets.getItemStack(i);
            if (ItemStack.isEmpty(stack) || !stack.isStackableWith(sample)) continue;
            if (stack.getQuantity()==1) {
                if (!pockets.replaceItemStackInSlot(i,stack,product).succeeded()) return "Bar moved";
            } else {
                if (!pockets.canAddItemStack(product,false,true)) return "Free a slot";
                var rest=stack.withQuantity(stack.getQuantity()-1);
                if (!pockets.replaceItemStackInSlot(i,stack,rest).succeeded()) return "Bar moved";
                if (!pockets.addItemStack(product,true,false,true).succeeded()) {
                    pockets.replaceItemStackInSlot(i,rest,stack);
                    return "No room";
                }
            }
            var worn=handle.original.withDurability(Math.max(0,handle.original.getDurability()-1));
            if (handle.bar.replaceItemStackInSlot(handle.slot,handle.original,worn).succeeded()) handle.original=handle.bar.getItemStack(handle.slot);
            return reply;
        }
        return "No matching bar";
    }

    static boolean accepts(Device d,ItemStack item) {
        if (PLATE.equals(item.getItemId())) return item.getFromMetadataOrNull(LETTERS)!=null;
        return Containers.stacks(d.bays()).stream().anyMatch(s->s.getItemId().equals(PLATE));
    }

    static InscriberCycle.Task operation(Device d) {
        StringBuilder label=new StringBuilder();
        short target=-1;
        for (short i=0;i<3;i++) {
            var stack=d.bays().getItemStack(i);
            if (ItemStack.isEmpty(stack)) continue;
            if (!PLATE.equals(stack.getItemId())) {
                if (target!=-1) return null;
                target=i;
                continue;
            }
            String letters=stack.getFromMetadataOrNull(LETTERS);
            if (letters==null || press(letters)==null) return null;
            if (!label.isEmpty()) label.append(' ');
            label.append(letters);
        }
        if (label.isEmpty() || target<0) return null;
        var stack=d.bays().getItemStack(target);
        var info=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var named=stack.withQuantity(1).withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(
            Message.raw(label.toString()),info==null ? null : info.getDescription()));
        int[] spent=new int[3];
        spent[target]=1;
        return new InscriberCycle.Task("Name/"+label+"/"+stack.getItemId(),spent,named);
    }
}
