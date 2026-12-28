package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.*;
import static com.hytaleinfinite.glyph.Machine.*;

/** Pick an automatic, deterministic bench recipe. Plan a batch on a private copy before paying. */
final class Workbench {
    private Workbench() {}
    private static long version=-1;
    private static List<CraftingRecipe> recipes=List.of();

    private static synchronized List<CraftingRecipe> catalogue() {
        long revision=MachineRecipes.revision();
        if (version!=revision) {
            recipes=MachineRecipes.automatic(BenchType.Crafting).stream()
                .filter(r->r.getInput()!=null && r.getInput().length>0 && r.getOutputs()!=null && r.getOutputs().length>0
                    && !MachineRecipes.burnsFuel(r) && MachineRecipes.heat(r)==MachineRecipes.Heat.NONE
                    && Arrays.stream(r.getInput()).allMatch(q->q.getQuantity()>0)
                    && Arrays.stream(r.getOutputs()).allMatch(q->q.getItemId()!=null && q.getQuantity()>0 && MachineRecipes.chance(q)==1))
                .sorted(Comparator.comparing(CraftingRecipe::getId)).toList();
            version=revision;
        }
        return recipes;
    }

    private static int[] take(CraftingRecipe recipe,SimpleItemContainer tray) {
        List<ItemStack> items=new ArrayList<>();
        for (short slot=0;slot<16;slot++) {
            var stack=tray.getItemStack(slot);
            // Never consume a programmed computer, a packed container or a unique item as raw material.
            items.add(!ItemStack.isEmpty(stack) && !Containers.holdsItems(stack) && stack.isStackableWith(new ItemStack(stack.getItemId()))
                ? stack:ItemStack.EMPTY);
        }
        return MachineRecipes.take(MachineRecipes.ingredients(recipe),items);
    }

    static String[] craft(World w,GlyphNode d,String[] q) {
        int limit=arg(q,2).equals("all")?1600:integer(q,2,64,0,64);
        String product=arg(q,3);
        var bag=d.inventory();
        var book=Prints.bind(w,d,limit,product);
        if (book!=null) return book;
        var head=MakerHeads.craft(w,d,limit,product);
        if (head!=null) return head;
        var disk=DiskColours.craft(w,d,limit,product);
        if (disk!=null) return disk;
        var changed=Retrofit.craft(w,d,limit,product);
        if (changed!=null) return changed;
        if (product.equals("refit")) return result(false,"Check the part positions and empty mounts");
        for (var recipe:catalogue()) {
            if (!product.isEmpty() && !product.equals(recipe.getId()) && !product.equals(recipe.getOutputs()[0].getItemId())) continue;
            int[] costs=take(recipe,bag);
            if (costs==null) continue;
            if (limit==0) return result(true,0);
            var trial=bag.clone();
            int made=0;
            while (made<limit && costs!=null) {
                var next=trial.clone();
                for (short i=0;i<16;i++) if (costs[i]>0 && !next.removeItemStackFromSlot(i,costs[i]).succeeded())
                    return result(false,"Missing ingredients");
                boolean fits=true;
                for (var entry:recipe.getOutputs()) {
                    var stack=MachineRecipes.product(entry);
                    if (!stack.isValid() || RoverDrops.insert(next,d.selected,stack,false)!=stack.getQuantity()) {
                        fits=false;
                        break;
                    }
                }
                if (!fits) break;
                trial=next;
                made++;
                costs=take(recipe,trial);
            }
            if (made==0) return result(false,"No room for result");
            bag.clear();
            Containers.copy(trial,bag);
            d.changed(w);
            return result(true,made*recipe.getOutputs()[0].getQuantity());
        }
        return result(false,"No matching recipes");
    }
}
