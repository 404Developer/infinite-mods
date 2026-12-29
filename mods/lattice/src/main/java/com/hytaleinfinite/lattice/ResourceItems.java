package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import java.util.ArrayList;
import java.util.List;
import org.bson.BsonArray;
import org.bson.BsonDocument;

/** Lossless import of native item documents for detached inventories. An
 * unavailable item gets a non-storable icon. Saving the icon writes the
 * original document so a later install can read it normally. */
public final class ResourceItems {
    private ResourceItems() {}

    private static final KeyedCodec<BsonDocument> ORIGINAL=new KeyedCodec<>("LatticeMissingStack",Codec.BSON_DOCUMENT);
    private static final KeyedCodec<String> REASON=new KeyedCodec<>("LatticeStackProblem",Codec.STRING);

    public static String issue(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !IndexEntry.MISSING.equals(stack.getItemId())) return "";
        var reason=stack.getFromMetadataOrNull(REASON);
        return reason==null ? "" : reason;
    }

    /** Use the native format for every recognized item, including its quantity. */
    public static BsonDocument save(ItemStack stack) {
        if (IndexEntry.MISSING.equals(stack.getItemId())) {
            var original=stack.getFromMetadataOrNull(ORIGINAL);
            if (original!=null) return original.clone();
        }
        return ItemStack.CODEC.encode(stack,new ExtraInfo()).asDocument();
    }

    public static ItemStack read(BsonDocument data) {
        String error;
        try {
            var stack=ItemStack.CODEC.decode(data.clone(),new ExtraInfo());
            check(stack);
            return stack;
        } catch (IllegalArgumentException e) {
            error=e.getMessage();
        } catch (RuntimeException e) {
            error="Unreadable item data";
        }
        return new ItemStack(IndexEntry.MISSING).withMetadata(ORIGINAL,data.clone())
            .withMetadata(REASON,error==null ? "Unreadable item data" : error);
    }

    /** Fail explicitly when a caller requires the item to be usable now.
     * The outer count may represent a request. Nested stacks occupy physical
     * slots and must fit the native stack limit of their item. */
    public static void check(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) throw new IllegalArgumentException("Missing item");
        if (!IndexEntry.known(stack) || IndexEntry.marker(stack.getItemId()))
            throw new IllegalArgumentException("Unavailable Item key "+stack.getItemId());
        checkSlots(stack,0);
    }

    private static void checkSlots(ItemStack stack,int depth) {
        var contents=stack.getFromMetadataOrNull(ItemStackItemContainer.CONTAINER_CODEC);
        if (depth>=com.hypixel.hytale.server.core.inventory.ItemMetadataValidation.MAX_JSON_DEPTH)
            throw new IllegalArgumentException("Nested containers exceed the metadata depth limit");
        if (contents==null) return;
        var slots=ItemStackItemContainer.ITEMS_CODEC.getOrNull(contents,new ExtraInfo());
        if (slots==null) return;
        for (var item:slots) {
            if (ItemStack.isEmpty(item)) continue;
            if (!IndexEntry.known(item) || IndexEntry.marker(item.getItemId()))
                throw new IllegalArgumentException("Unavailable nested item "+item.getItemId());
            int max=item.getItem().getMaxStack();
            if (item.getQuantity()>max)
                throw new IllegalArgumentException("Nested "+item.getItemId()+" quantity "+item.getQuantity()+" exceeds "+max);
            checkSlots(item,depth+1);
        }
    }

    public static BsonArray saveList(List<ItemStack> items) {
        var data=new BsonArray();
        for (var item:items) data.add(save(item));
        return data;
    }

    public static List<ItemStack> readList(BsonArray data) {
        var items=new ArrayList<ItemStack>(data.size());
        for (var row:data) items.add(read(row.asDocument()));
        return List.copyOf(items);
    }
}
