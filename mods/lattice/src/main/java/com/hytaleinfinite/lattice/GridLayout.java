package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Optional 3 by 3 display layouts. A group lists the slots belonging to
 * one ingredient. Hytale still determines eligibility, cost and output. */
public final class GridLayout {
    private static final Map<String,GridLayout> PRODUCTS=new ConcurrentHashMap<>();
    private static final GridLayout STAIRS=new GridLayout(0,3,4,6,7,8);
    private static final GridLayout VERTICAL_PLANE=shape("21.31.21.");
    private final int[][] groups;
    private final int mask;

    /** A single material in zero-based reading order. */
    public GridLayout(int... positions) { this(new int[][]{positions.clone()}); }

    private GridLayout(int[][] groups) {
        this.groups=groups;
        int bits=0;
        for (var positions:groups) {
            if (positions.length==0) throw new IllegalArgumentException("Empty layout group");
            for (int i:positions) {
                if (i<0 || i>=9 || (bits & (1<<i))!=0) throw new IllegalArgumentException("Invalid slot "+i);
                bits|=1<<i;
            }
        }
        mask=bits;
    }

    static GridLayout shape(String key) {
        if (key.length()!=9 || !key.matches("[.1-9]+") || key.indexOf('1')<0) throw new IllegalArgumentException(key);
        int[][] groups=new int[key.chars().max().orElseThrow()-'0'][];
        for (int i=0;i<groups.length;i++) {
            char symbol=(char)('1'+i);
            int[] slots=new int[9];
            int n=0;
            for (int j=0;j<key.length();j++) if (key.charAt(j)==symbol) slots[n++]=j;
            groups[i]=Arrays.copyOf(slots,n);
        }
        return new GridLayout(groups);
    }

    /** Register during pack setup. Use null to restore the default. */
    public static void register(String output,GridLayout layout) {
        if (output.isBlank()) throw new IllegalArgumentException("Missing product");
        if (layout==null) PRODUCTS.remove(output);
        else PRODUCTS.put(output,layout);
    }

    static GridLayout forRecipe(CraftingRecipe recipe) {
        return forRecipe(recipe,null);
    }

    static GridLayout forRecipe(CraftingRecipe recipe,List<ItemStack> previous) {
        if (recipe instanceof FacadeFinishes) return FacadeFinishes.layout();
        String product=recipe.getOutputs()[0].getItemId();
        var layout=PRODUCTS.get(product);
        var needs=MachineRecipes.ingredients(recipe);
        String id=recipe.getId();
        if (layout==null && previous!=null && ("Lattice_Direct_Formation_Plane".equals(id)
                || "Lattice_Direct_Annihilation_Plane".equals(id)) && VERTICAL_PLANE.matches(previous))
            layout=VERTICAL_PLANE;
        if (layout==null && id!=null) layout=LatticeLayouts.find(id,needs.size());
        if (layout==null && product.endsWith("_Stairs")) layout=STAIRS;
        if (layout==null || layout.groups.length!=needs.size()) return null;
        return layout;
    }

    /** The fill planner has already paid for the tray in declaration order.
     * Keep its compact form if any ingredient splits into distinct variants.
     * Never borrow extra units just to fill a display position. */
    void arrange(List<ItemStack> slots) {
        // Unstackable ingredients such as eight Energy Cells arrive in
        // eight slots. Count equal neighbours without merging the items.
        var stock=new ItemStack[groups.length];
        int[] counts=new int[groups.length];
        int group=-1;
        for (var stack:slots) {
            if (ItemStack.isEmpty(stack)) continue;
            var unit=stack.withQuantity(1);
            if (group<0 || !unit.equals(stock[group])) {
                if (++group==groups.length) return;
                stock[group]=unit;
            }
            if ((long)counts[group]+stack.getQuantity()>Integer.MAX_VALUE) return;
            counts[group]+=stack.getQuantity();
        }
        for (int i=0;i<groups.length;i++) {
            if (counts[i]<groups[i].length || counts[i]>(long)groups[i].length*stock[i].getItem().getMaxStack()) return;
        }
        java.util.Collections.fill(slots,ItemStack.EMPTY);
        for (int i=0;i<groups.length;i++) {
            var positions=groups[i];
            int count=counts[i];
            int q=count/positions.length,r=count%positions.length;
            for (int j=0;j<positions.length;j++)
                slots.set(positions[j],stock[i].withQuantity(q+(j<r ? 1 : 0)));
        }
    }

    /** A single batch may leave surplus in several slots of a group. */
    boolean matches(List<ItemStack> slots) {
        if (slots.size()!=9) return false;
        for (int i=0;i<slots.size();i++)
            if (((mask & (1<<i))==0)!=ItemStack.isEmpty(slots.get(i))) return false;
        for (var positions:groups) {
            var sample=slots.get(positions[0]);
            for (int slot:positions) if (slot!=positions[0] && !sample.isStackableWith(slots.get(slot))) return false;
        }
        return true;
    }
}
