package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A terminal remembers its last design, including incomplete ones. These
 * are references for the encoder only. Never expose them as physical slots
 * to automation, inventory drops or network storage. Replace the whole
 * snapshot on edits so other viewers can detect a change by identity. */
final class EncodingDraft {
    private static final int LIMIT=ProcessSheet.INPUTS*(InputOptions.LIMIT+1)+ProcessSheet.OUTPUTS;
    private static final ArrayCodec<ItemStack> STACKS=new ArrayCodec<>(ItemStack.CODEC,n->{
        if (n>LIMIT) throw new IllegalArgumentException("Oversized pattern draft");
        return new ItemStack[n];
    });
    static final BuilderCodec<EncodingDraft> CODEC=BuilderCodec.builder(EncodingDraft.class,EncodingDraft::new)
        .append(new KeyedCodec<>("Mode",Codec.STRING),(d,v)->d.mode=v,d->d.mode).add()
        .append(new KeyedCodec<>("Recipe",Codec.STRING),(d,v)->d.recipe=v,d->d.recipe).add()
        .append(new KeyedCodec<>("Original",Codec.STRING),(d,v)->d.original=v,d->d.original).add()
        .append(new KeyedCodec<>("Rules",Codec.STRING_ARRAY),(d,v)->d.rules=v,d->d.rules).add()
        .append(new KeyedCodec<>("Exact",Codec.BOOLEAN),(d,v)->d.exact=v,d->d.exact).add()
        .append(new KeyedCodec<>("Positions",Codec.INT_ARRAY),(d,v)->d.positions=v,d->d.positions).add()
        .append(new KeyedCodec<>("Samples",STACKS),(d,v)->d.samples=v,d->d.samples).add().build();

    private String mode="",recipe="",original="";
    private String[] rules;
    private boolean exact;
    private int[] positions=new int[0];
    private ItemStack[] samples=new ItemStack[0];

    private EncodingDraft() {}
    EncodingDraft(String mode,String recipe,RecipePattern.Editor choices,PatternTray tray) {
        this.mode=mode;
        this.recipe=recipe;
        if (choices!=null) {
            rules=choices.rules();
            exact=choices.exact();
        }
        if (tray.current()!=null) {
            var card=Crafting.pattern(tray.current());
            if (card!=null) original=card.getId();
        }
    }

    String mode() {return mode;}
    String recipe() {return recipe;}
    boolean matches(PatternTray tray) {
        if (tray.current()==null) return true;
        var card=Crafting.pattern(tray.current());
        return card!=null && card.getId().equals(original);
    }
    void apply(RecipePattern.Editor editor) {
        if (rules!=null) editor.restore(rules,exact);
    }

    void collect(List<ItemStack[]> rows) {
        var slots=new ArrayList<Integer>();
        var stacks=new ArrayList<ItemStack>();
        int index=0;
        for (var row:rows) for (var stack:row) {
            if (!ItemStack.isEmpty(stack)) {
                slots.add(index);
                stacks.add(stack);
            }
            index++;
        }
        positions=slots.stream().mapToInt(Integer::intValue).toArray();
        samples=stacks.toArray(ItemStack[]::new);
    }
    void restore(List<ItemStack[]> rows) {
        int start=0,slot=0;
        for (var row:rows) {
            Arrays.fill(row,null);
            while (slot<positions.length && slot<samples.length && positions[slot]<start+row.length) {
                if (positions[slot]>=start && !ItemStack.isEmpty(samples[slot])) row[positions[slot]-start]=samples[slot];
                slot++;
            }
            start+=row.length;
        }
    }
    boolean same(EncodingDraft old) {
        return old!=null && mode.equals(old.mode) && recipe.equals(old.recipe) && original.equals(old.original)
            && exact==old.exact && Arrays.equals(rules,old.rules)
            && Arrays.equals(positions,old.positions) && Arrays.equals(samples,old.samples);
    }
}
