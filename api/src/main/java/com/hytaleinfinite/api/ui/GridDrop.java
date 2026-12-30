package com.hytaleinfinite.api.ui;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bson.BsonDocument;
import org.bson.BsonValue;

/** A completed drop supplies Source* and ItemStack* fields. While dragging,
 * the same fields are prefixed with Drag. Bind the destination separately.
 * Only a matching, server-rendered source may supply the stack. */
record GridDrop(String source,int from,String target,int to,int count,boolean right,int section) {
    static final String TARGET="DropGrid", EVENT="DropEvent";
    boolean sameSlots(GridDrop other) {
        return other!=null && from==other.from && to==other.to
            && source.equals(other.source) && target.equals(other.target);
    }
    // Both themes declare sections 100..199. A new set of IDs gives
    // changed stacks their own source identity without changing the item.
    static final int FIRST_SECTION=100, SECTION_STRIDE=100;

    static String reportedItem(BsonDocument data) {
        var item=text(data,"DragItemStackId");
        return item!=null ? item : text(data,"ItemStackId");
    }

    static GridDrop read(BsonDocument data,List<String> names,Map<String,ItemGridView> grids) {
        var target=text(data,TARGET);
        if (target==null || !names.contains(target)) return null;
        int id=number(data,"SourceInventorySectionId");
        if (id<FIRST_SECTION) return null;
        int position=(id-FIRST_SECTION)%SECTION_STRIDE;
        if (position>=names.size()) return null;
        String source=names.get(position);
        var input=grids.get("#"+source);
        var output=grids.get("#"+target);
        int from=number(data,"SourceSlotId");
        int index=number(data,"SourceItemGridIndex");
        int to=number(data,"SlotIndex");
        if (input==null || output==null || !output.contains(to)) return null;
        var item=reportedItem(data);
        // Custom grids use a visual index. The inventory slot may be absent
        // or point at a different item, e.g. slot zero on a virtual store.
        if (!input.contains(from) || item!=null && !Objects.equals(input.stack(from).getItemId(),item)) from=index;
        if (!input.contains(from) || source.equals(target) && from==to) return null;
        var held=input.stack(from);
        if (ItemStack.isEmpty(held) || item!=null && !Objects.equals(held.getItemId(),item)) return null;
        boolean right=number(data,"PressedMouseButton")==3;
        int quantity=number(data,"ItemStackQuantity");
        int count=right ? 1 : quantity>0 ? quantity : held.getQuantity();
        return new GridDrop(source,from,target,to,Math.min(count,held.getItem().getMaxStack()),right,id);
    }

    // Workshop diagnostics contain only event and slot numbers. Never log
    // the event document, names, contents, search strings or stack metadata.
    static String summary(BsonDocument data,List<String> names) {
        String kind=text(data,EVENT);
        int event="Dropped".equals(kind) ? 1 : "SlotMouseDragCompleted".equals(kind) ? 2
            : "SlotClickReleaseWhileDragging".equals(kind) ? 3 : 0;
        String key=text(data,TARGET);
        return "event="+event+" section="+number(data,"SourceInventorySectionId")
            +" slot="+number(data,"SourceSlotId")+" gridIndex="+number(data,"SourceItemGridIndex")
            +" target="+(key==null ? -1 : names.indexOf(key))+" to="+number(data,"SlotIndex")
            +" button="+number(data,"PressedMouseButton");
    }

    private static String text(BsonDocument data,String key) {
        BsonValue v=data.get(key);
        return v!=null && v.isString() ? v.asString().getValue() : null;
    }

    private static int number(BsonDocument data,String key) {
        var v=data.get("Drag"+key);
        if (v==null) v=data.get(key);
        if (v==null) return -1;
        if (v.isNumber()) {
            long n=v.asNumber().longValue();
            return n>=0 && n<=Integer.MAX_VALUE && n==v.asNumber().doubleValue() ? (int)n : -1;
        }
        var s=v.isString() ? v.asString().getValue() : null;
        return s!=null && s.matches("[0-9]{1,9}") ? Integer.parseInt(s) : -1;
    }
}
