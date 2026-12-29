package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;

/** Small read-only receipt for native patterns. The server recipe and the
 * player's material choices are still the only source of executable work. */
final class RecipeNotes {
    private RecipeNotes() {}
    private static final KeyedCodec<String[]> BILL=new KeyedCodec<>("LatticeRecipeNotes",Codec.STRING_ARRAY);

    // Flat strings keep even long recipes within the item metadata depth limit.
    private static String[] describe(CraftingRecipe r) {
        var lines=new ArrayList<String>();
        lines.add(r instanceof RecipePattern variant ? variant.policy() : "any/item");
        lines.add(Integer.toString(r.getOutputs().length));
        add(lines,r,r.getOutputs());
        add(lines,r,r.getInput());
        return lines.toArray(String[]::new);
    }

    private static void add(ArrayList<String> lines,CraftingRecipe r,MaterialQuantity[] list) {
        for (var q:list) {
            var liquid=r instanceof RecipePattern variant ? variant.measure(q) : null;
            if (liquid!=null) {
                lines.add("Fluid");
                lines.add(FluidParcel.fluid(liquid));
            } else if (q.getItemId()!=null) {
                lines.add("Item");
                lines.add(q.getItemId());
            } else {
                lines.add("Group");
                lines.add(Objects.toString(q.getResourceTypeId(),"Matching material"));
            }
            lines.add(Integer.toString(q.getQuantity()));
        }
    }

    private static void line(Message text,String type,String id,String amount) {
        if ("Fluid".equals(type)) {
            text.insert("\n"+amount+" mB   "+IndexEntry.title(FluidContainers.name(id)));
            return;
        }
        text.insert("\n"+amount+" × ");
        var item="Item".equals(type) ? Item.getAssetMap().getAsset(id) : null;
        if (item!=null && item!=Item.UNKNOWN) text.insert(item.getTranslationMessage());
        else text.insert(IndexEntry.title(id.replace('_',' ')));
    }

    private static void section(Message text,ItemStack[] stacks) {
        for (var stack:stacks) {
            var id=FluidParcel.fluid(stack);
            line(text,id==null ? "Item" : "Fluid",id==null ? stack.getItemId() : id,Integer.toString(stack.getQuantity()));
        }
    }

    // Optional display metadata must never crowd out the executable bill.
    @SuppressWarnings("deprecation")
    static ItemStack describe(ItemStack pattern,CraftingRecipe recipe) {
        try {
            var display=pattern.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            var text=Message.raw("Inputs");
            if (recipe instanceof ProcessSheet sheet) {
                section(text,sheet.bill.materials);
                text.insert("\nOutputs");
                section(text,sheet.bill.products);
            } else {
                var bill=describe(recipe);
                int split=2+3*Integer.parseInt(bill[1]);
                for (int i=split;i<bill.length;i+=3) line(text,bill[i],bill[i+1],bill[i+2]);
                text.insert("\nOutputs");
                for (int i=2;i<split;i+=3) line(text,bill[i],bill[i+1],bill[i+2]);
            }
            if (display.getDescription()!=null) text.insert("\n").insert(display.getDescription());
            var result=pattern.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(display.getName(),text));
            ItemMetadataValidation.requireValid(result.getMetadata());
            return result;
        } catch (RuntimeException tooLarge) { return pattern; }
    }

    @SuppressWarnings("deprecation")
    static ItemStack attach(ItemStack pattern,CraftingRecipe recipe) {
        try {
            var result=pattern.withMetadata(BILL,describe(recipe));
            ItemMetadataValidation.requireValid(result.getMetadata());
            return describe(result,recipe);
        } catch (RuntimeException tooLarge) {
            // Recipes supplied by other packs can exceed the optional note budget.
            return pattern;
        }
    }

    static CraftingRecipe check(ItemStack pattern,CraftingRecipe recipe) {
        if (recipe==null) return null;
        try {
            var saved=pattern.getFromMetadataOrNull(BILL);
            if (saved==null) return recipe; // pre-receipt pattern
            if (!Arrays.equals(saved,describe(recipe))) return null;
            for (int i=2;i<saved.length;i+=3) {
                if (saved[i].equals("Fluid") && !IndexEntry.knownFluid(saved[i+1])) return null;
                if (saved[i].equals("Item")) {
                    var item=Item.getAssetMap().getAsset(saved[i+1]);
                    if (item==null || item==Item.UNKNOWN) return null;
                }
            }
            return recipe;
        } catch (RuntimeException malformed) { return null; }
    }

    static void inspect(ItemStack stack,PatternIssue issue) {
        var saved=stack.getFromMetadataOrNull(BILL);
        if (saved==null || saved.length<5 || (saved.length-2)%3!=0) return;
        int n=(saved.length-2)/3, outputs=Integer.parseInt(saved[1]);
        if (outputs<1 || outputs>n) return;
        for (int i=0;i<n;i++) {
            int pos=2+3*i;
            issue.add(i<outputs ? "Output" : "Input",i<outputs ? i+1 : i+1-outputs,
                saved[pos],saved[pos+1],Integer.parseInt(saved[pos+2]));
        }
        var policy=saved[0].split("/",2);
        if (policy.length==2) issue.note((policy[0].equals("fixed") ? "Locked materials" : "Matching materials")
            +"   /   "+RecipePattern.Supply.of(policy[1]).label);
    }
}
