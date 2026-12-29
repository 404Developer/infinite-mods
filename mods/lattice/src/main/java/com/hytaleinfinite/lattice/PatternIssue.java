package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;

/** Inspect only the saved bill of an unavailable pattern. No part of this
 * read-only view can authorize a delivery or replace the real stack. */
final class PatternIssue {
    final String recipe;
    private final ArrayList<String> lines=new ArrayList<>();
    private String missing="",where="";

    PatternIssue(ItemStack stack) {
        recipe=IndexEntry.missingPattern(stack).id();
        try {
            if (!ProcessSheet.custom(recipe)) {
                RecipeNotes.inspect(stack,this);
                return;
            }
            var bill=stack.getFromMetadataOrNull(ProcessSheet.KEY);
            if (bill==null || bill.products==null || bill.materials==null) return;
            var types=stack.getFromMetadataOrNull(ProcessSheet.MEDIA);
            inspect("Output",bill.products,types,0);
            inspect("Input",bill.materials,types,bill.products.length);
            if (bill.options!=null) for (var row:bill.options)
                if (row!=null && row.samples!=null) inspect("Choice for "+(row.input+1),row.samples,null,0);
        } catch (RuntimeException unreadable) {
            // The pattern remains removable by its saved recipe reference.
        }
    }

    private void inspect(String kind,ItemStack[] entries,String[] types,int offset) {
        for (int i=0;i<entries.length;i++) {
            var s=entries[i];
            if (ItemStack.isEmpty(s)) continue;
            String fluid=FluidParcel.fluid(s);
            String type=types!=null && offset+i<types.length ? types[offset+i] : fluid==null ? "Item" : "Fluid";
            add(kind,i+1,type,fluid==null ? s.getItemId() : fluid,s.getQuantity());
        }
    }

    void note(String text) { lines.add(IndexEntry.title(text)); }

    void add(String kind,int index,String type,String id,int quantity) {
        boolean lost=switch (type) {
            case "Fluid" -> !IndexEntry.knownFluid(id);
            case "Item" -> !IndexEntry.known(new ItemStack(id));
            case "Group" -> false;
            default -> true;
        };
        String key=IndexEntry.title(id);
        if (!type.equals("Item") && !type.equals("Fluid") && !type.equals("Group"))
            key+=" ("+IndexEntry.title(type)+")";
        String label=kind+" "+index+"   /   "+quantity+(type.equals("Fluid") ? " mB " : " × ");
        if (lost && missing.isEmpty()) {
            missing=key;
            where=label.strip();
        }
        lines.add(label+key+(lost ? " (missing)" : ""));
    }

    String key() { return missing.isEmpty() ? IndexEntry.title(recipe) : missing; }
    String detail() { return where.isEmpty() ? "Take pattern to recover the original" : where; }

    boolean matches(TerminalSearch query) {
        return query.matches(IndexEntry.MISSING,"Unavailable",recipe)
            || !lines.isEmpty() && query.matches(IndexEntry.MISSING,key(),String.join(" ",lines));
    }

    ItemStack icon() {
        var description=new StringBuilder(IndexEntry.title(recipe));
        for (var line:lines) {
            if (description.length()+line.length()>1800) {
                description.append("\n…");
                break;
            }
            description.append('\n').append(line);
        }
        return new ItemStack(IndexEntry.MISSING).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Unavailable   /   "+key()),Message.raw(description.toString())));
    }
}
