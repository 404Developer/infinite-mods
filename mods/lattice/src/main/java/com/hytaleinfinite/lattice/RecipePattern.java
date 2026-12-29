package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.UUID;

/** Narrow a native crafting recipe to particular materials, or replace a
 * reversible container input and its matching return with the stored liquid.
 * The item records choices only. Rebuild and validate against current assets. */
final class RecipePattern extends CraftingRecipe {
    private static final String PREFIX="Lattice_Materials_";
    static final KeyedCodec<String[]> KEY=new KeyedCodec<>("LatticeMaterials",Codec.STRING_ARRAY);
    enum Supply {
        FILLED("item","Filled containers"), STORED("fluid","Stored liquid"), MIXED("mix","Mixed supply");
        final String token,label;
        Supply(String token,String label) { this.token=token; this.label=label; }
        static Supply of(String key) {
            for (var value:values()) if (value.token.equals(key)) return value;
            throw new IllegalArgumentException();
        }
    }
    record Exchange(ItemStack measure,ItemStack full,ItemStack empty,int unit) {}
    private final IdentityHashMap<MaterialQuantity,Exchange> measures=new IdentityHashMap<>();
    private final Supply supply;
    private final String[] choices;
    private final CraftingRecipe physical;
    private final boolean pinned;

    static boolean variant(String id) { return id!=null && id.startsWith(PREFIX); }

    static final class Editor {
        private final CraftingRecipe recipe;
        private final String[] selections;
        private boolean exact;
        private Supply supply=Supply.FILLED;
        Editor(CraftingRecipe r) {
            recipe=r;
            selections=new String[r.getInput().length+2];
            Arrays.fill(selections,"");
            selections[0]=r.getId();
        }
        Editor(RecipePattern saved) {
            this(Crafting.recipes().get(saved.choices[0]));
            System.arraycopy(saved.choices,0,selections,0,selections.length);
            exact=saved.pinned;
            supply=saved.supply;
        }
        String[] rules() {
            var copy=selections.clone();
            copy[1]=supply.token;
            return copy;
        }
        void restore(String[] rules,boolean fixed) {
            if (rules.length!=selections.length || !id().equals(rules[0])) return;
            exact=fixed && groups();
            Arrays.fill(selections,2,selections.length,"");
            if (exact) for (int i=2;i<rules.length;i++) {
                if (rules[i]==null || rules[i].isEmpty()) continue;
                var q=recipe.getInput()[i-2];
                if (q.getItemId()!=null) continue;
                var sample=new ItemStack(rules[i]);
                if (IndexEntry.known(sample) && CraftingManager.matches(q.clone(1),sample)) selections[i]=rules[i];
            }
            for (var variant:Supply.values()) if (variant.token.equals(rules[1])) supply(variant);
        }
        String id() { return recipe.getId(); }
        boolean groups() { return Arrays.stream(recipe.getInput()).anyMatch(q->q.getItemId()==null); }
        boolean exact() { return exact; }
        Supply supply() { return supply; }
        void supply(Supply value) { supply=value!=Supply.FILLED && supportsLiquid() ? value : Supply.FILLED; }
        boolean supportsLiquid() { return build(Supply.STORED)!=null; }
        void toggleItems() {
            exact=!exact;
            if (!exact) Arrays.fill(selections,2,selections.length,"");
            if (supply!=Supply.FILLED && !supportsLiquid()) supply=Supply.FILLED;
        }
        void lockSamples(java.util.List<ItemStack> samples) {
            if (!groups()) return;
            if (!exact) toggleItems();
            for (var sample:samples) if (!ItemStack.isEmpty(sample)) pick(sample,false);
            if (!ready()) toggleItems();
        }
        void toggleLiquids() {
            supply(switch (supply) {
                case FILLED -> Supply.STORED;
                case STORED -> Supply.MIXED;
                case MIXED -> Supply.FILLED;
            });
        }
        String pick(ItemStack sample,boolean remove) {
            int selected=-1;
            var inputs=recipe.getInput();
            for (int i=0;i<inputs.length;i++) {
                var q=inputs[i];
                if (q.getItemId()!=null || !CraftingManager.matches(q.clone(1),sample)) continue;
                selected=i+2;
                if (remove ? selections[selected].equals(sample.getItemId()) : selections[selected].isEmpty()) break;
            }
            if (selected<0) return "Choose a matching material";
            selections[selected]=remove ? "" : sample.getItemId();
            if (supply!=Supply.FILLED && !supportsLiquid()) supply=Supply.FILLED;
            return remove ? "Material unlocked" : "Material locked";
        }
        boolean ready() {
            if (!exact) return true;
            for (int i=0;i<recipe.getInput().length;i++) {
                if (recipe.getInput()[i].getItemId()==null && selections[i+2].isEmpty()) return false;
            }
            return true;
        }
        private RecipePattern build(Supply use) {
            String[] data=selections.clone();
            data[1]=use.token;
            try { return new RecipePattern(data); }
            catch (IllegalArgumentException invalid) { return null; }
        }
        CraftingRecipe preview() {
            if (!exact && supply==Supply.FILLED) return recipe;
            var variant=build(supply);
            return variant==null ? recipe : variant;
        }
        ItemStack encode() {
            if (!exact && supply==Supply.FILLED) return Crafting.encode(recipe.getId());
            var variant=ready() ? build(supply) : null;
            return variant==null ? null : variant.item();
        }
    }

    private RecipePattern(String[] data) {
        choices=data;
        if (data.length<3 || data.length>258)
            throw new IllegalArgumentException();
        var r=Crafting.recipes().get(data[0]);
        if (r==null || data.length!=r.getInput().length+2) throw new IllegalArgumentException();
        benchRequirement=r.getBenchRequirement();
        input=r.getInput().clone();
        var returns=new ArrayList<>(Arrays.asList(r.getOutputs()));
        supply=Supply.of(data[1]);
        boolean liquid=supply!=Supply.FILLED,fixed=false;
        for (int i=0;i<input.length;i++) {
            String pick=data[i+2];
            var q=input[i];
            if (!pick.isEmpty()) {
                if (pick.length()>255 || q.getItemId()!=null) throw new IllegalArgumentException();
                var sample=new ItemStack(pick);
                if (!IndexEntry.known(sample) || !CraftingManager.matches(q.clone(1),sample)) throw new IllegalArgumentException();
                fixed=true;
                input[i]=q=new MaterialQuantity(pick,null,null,q.getQuantity(),q.getMetadata());
            }
            if (liquid) {
                var measure=substitute(q,returns);
                if (measure!=null) {
                    input[i]=new MaterialQuantity(FluidParcel.ID,null,null,measure.measure().getQuantity(),null);
                    measures.put(input[i],measure);
                }
            }
        }
        pinned=fixed;
        if (liquid && measures.isEmpty() || !liquid && !pinned) throw new IllegalArgumentException();
        outputs=returns.toArray(MaterialQuantity[]::new);
        primaryOutput=outputs[0];
        // Fitted assemblers use physical containers. Fluid cells are only
        // available to network jobs, which hold their ingredients in escrow.
        if (liquid && pinned) {
            var physicalChoices=data.clone();
            physicalChoices[1]="item";
            physical=new RecipePattern(physicalChoices);
        } else physical=liquid ? r : this;
        id=PREFIX+UUID.nameUUIDFromBytes(String.join("\n",choices).getBytes(StandardCharsets.UTF_8));
    }

    private static Exchange substitute(MaterialQuantity q,ArrayList<MaterialQuantity> returns) {
        if (q.getItemId()==null) return null;
        var filled=new ItemStack(q.getItemId(),1,q.getMetadata());
        var exchange=LiquidMeasure.drain(filled);
        if (exchange==null || exchange.amount()<=0 || exchange.amount()>FluidParcel.LIMIT/q.getQuantity()) return null;
        var check=LiquidMeasure.fill(exchange.result(),exchange.liquid());
        if (check==null || check.amount()!=exchange.amount() || !filled.isStackableWith(check.result())) return null;
        // Never remove the primary result or award a container that wasn't paid for.
        for (int i=1;i<returns.size();i++) {
            var qOut=returns.get(i);
            if (qOut.getQuantity()<q.getQuantity() || !exchange.result().isStackableWith(MachineRecipes.product(qOut))) continue;
            if (qOut.getQuantity()==q.getQuantity()) returns.remove(i);
            else returns.set(i,qOut.clone(qOut.getQuantity()-q.getQuantity()));
            return new Exchange(FluidParcel.measure(exchange.liquid(),exchange.amount()*q.getQuantity()),
                filled,exchange.result().withQuantity(1),exchange.amount());
        }
        return null;
    }

    String baseId() { return choices[0]; }
    boolean stored() { return !measures.isEmpty(); }
    CraftingRecipe physical() { return physical; }
    ItemStack measure(MaterialQuantity q) {
        var exchange=measures.get(q);
        return exchange==null ? null : exchange.measure();
    }
    Exchange mixture(MaterialQuantity q) { return supply==Supply.MIXED ? measures.get(q) : null; }
    String policy() { return (pinned ? "fixed/" : "any/")+supply.token; }
    String description() {
        return (pinned ? "Locked materials" : "Matching materials")+(stored() ? "   /   "+supply.label : "");
    }

    @SuppressWarnings("deprecation")
    private ItemStack item() {
        try {
            var product=Crafting.output(this);
            var result=new ItemStack(Crafting.family(this).item).withMetadata(KEY,choices).withMetadata(Crafting.RECIPE,id)
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(product.getItem().getTranslationMessage(),
                    Message.raw(description()+"   /   "+choices[0])));
            ItemMetadataValidation.requireValid(result.getMetadata());
            return read(result,id)==null ? null : RecipeNotes.attach(result,this);
        } catch (RuntimeException bad) { return null; }
    }

    static RecipePattern read(ItemStack stack,String id) {
        try {
            var data=stack.getFromMetadataOrNull(KEY);
            if (data==null) return null;
            var r=new RecipePattern(data);
            return id.equals(r.getId()) && Crafting.family(r).item.equals(stack.getItemId()) ? r : null;
        } catch (RuntimeException bad) { return null; }
    }
}
