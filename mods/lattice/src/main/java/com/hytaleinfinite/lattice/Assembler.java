package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;

/** Unfitted assemblers serve CPUs. A fitted pattern dedicates the machine to
 * local ingredients. Only registered deterministic crafting recipes can run. */
record Assembler(Device owner) implements ItemPort {
    static boolean free(Device d) {
        return d.assembler() && d.assembly==null && ItemStack.isEmpty(d.bays().getItemStack((short)0))
            && d.craftingGrid().isEmpty() && d.result().isEmpty();
    }

    static CraftingRecipe recipe(ItemStack pattern) {
        var recipe=Crafting.pattern(pattern);
        if (recipe instanceof ToolRepair) return recipe;
        if (recipe instanceof RecipePattern p) return p.physical();
        return recipe!=null && Crafting.recipes().get(recipe.getId())==recipe ? recipe : null;
    }

    private static CraftingRecipe recipe(Device d) { return recipe(d.bays().getItemStack((short)0)); }

    boolean accepts(ItemStack stack) {
        if (!owner.attached() || !Cell.storable(stack)) return false;
        var r=recipe(owner);
        if (r instanceof ToolRepair repair) return repair.accepts(stack);
        return r!=null && MachineRecipes.ingredients(r).stream().anyMatch(q->CraftingManager.matches(q.clone(1),stack));
    }

    @Override public boolean canInsertAll(List<ItemStack> stacks) {
        return stacks.stream().allMatch(this::accepts) && new ItemWindow(owner.craftingGrid()).canInsertAll(stacks);
    }
    @Override public int insert(ItemStack stack,boolean simulate) {
        if (!accepts(stack)) return 0;
        int n=new ItemWindow(owner.craftingGrid()).insert(stack,simulate);
        if (!simulate && n>0) owner.changed();
        return n;
    }
    @Override public ItemStack extract(int n,Predicate<ItemStack> filter,boolean simulate) {
        if (!owner.attached()) return null;
        var moved=ContainerPort.of(owner.result()).extract(n,filter,simulate);
        if (!simulate && !ItemStack.isEmpty(moved)) owner.changed();
        return moved;
    }

    private record Operation(String key,int[] take,List<ItemStack> products) {}

    static void ran(Device d) {
        // Four network updates are one rail cycle, including short CPU jobs.
        d.assemblyFlash=4;
        d.assemblyBlocked=false;
    }

    static String display(Device d) {
        if (!d.online()) {
            d.assemblyFlash=0;
            d.assemblyBlocked=false;
            return com.hytaleinfinite.api.world.Blocks.DEFAULT_STATE;
        }
        if (d.assemblyBlocked) {
            d.assemblyFlash=0;
            return "Stalled";
        }
        if (d.assemblyFlash>0) {
            d.assemblyFlash--;
            return "Printing";
        }
        return d.result().isEmpty() ? "Online" : "Ready";
    }

    static int advance(Device d) {
        return switch (d.upgrades("Speed")) {
            case 1 -> 13;
            case 2 -> 17;
            case 3 -> 20;
            case 4 -> 25;
            case 5 -> 50;
            default -> 10;
        };
    }

    static long pulseCost(int speed) { return Power.operatingCost((long)speed*speed); }

    private static Operation plan(Device d,CraftingRecipe r) {
        var contents=Containers.stacks(d.craftingGrid());
        if (r instanceof ToolRepair repair) {
            var pair=repair.pair(contents);
            return pair==null ? null : new Operation(r.getId(),pair.usage(contents.size()),List.of(pair.result()));
        }
        var take=MachineRecipes.take(MachineRecipes.ingredients(r),contents);
        return take==null ? null : new Operation(r.getId(),take,MachineRecipes.possible(r));
    }

    static void validate(Device d) {
        var recipe=recipe(d);
        if (recipe==null || !recipe.getId().equals(d.job) || plan(d,recipe)==null) reset(d);
    }

    private static void reset(Device d) {
        d.progress=0;
        d.job="";
        d.persist();
    }

    /** Fitted patterns use the local trays. Each paid pulse advances the
     * recipe while its actual inputs remain present. Nothing moves until the
     * final payment and a successful preview of every output. */
    static void tick(Device d,int pulses) {
        if (d.grid==null || !d.online()) return;
        d.assemblyBlocked=false;
        if (d.assembly!=null) { d.assembly.tick(d,pulses); return; }
        if (d.sharedWork!=null) { d.sharedWork.tick(d,pulses); return; }
        if (d.mode==0 && !d.result().isEmpty()) push(d);
        if (d.progress>0 && d.craftingGrid().isEmpty()) reset(d);
        if (free(d)) { d.status="Available to crafting CPUs"; return; }
        if (d.craftingGrid().isEmpty()) {
            d.status=d.bays().isEmpty() ? "Fit a crafting pattern" : "Waiting for ingredients";
            return;
        }
        for (int i=0;i<pulses && d.online();i++) {
            var r=recipe(d);
            var op=r==null ? null : plan(d,r);
            if (d.progress>0 && (op==null || !d.job.equals(op.key))) reset(d);
            if (op==null) {
                d.status=r==null ? "Fit a crafting pattern" : r instanceof ToolRepair
                    ? "Waiting for two matching tools" : "Waiting for ingredients";
                return;
            }
            if (op.products.isEmpty() || !Containers.fits(d.result(),op.products)) {
                d.assemblyBlocked=true;
                d.status="Collect products";
                return;
            }
            int speed=advance(d);
            if (!d.grid.pay(pulseCost(speed))) { d.assemblyBlocked=true; d.status="Waiting for power"; return; }
            ran(d);
            if (d.progress<100-speed) {
                d.job=op.key;
                d.progress+=speed;
                d.status="Assembling   /   "+d.progress+"%";
                d.persist();
                continue;
            }
            finish(d,op);
            if (d.mode==0) push(d);
        }
    }

    private static void finish(Device d,Operation op) {
        var in=d.craftingGrid();
        int index=0;
        for (short i=0;i<in.getCapacity();i++) {
            if (ItemStack.isEmpty(in.getItemStack(i))) continue;
            int amount=op.take[index++];
            if (amount>0) in.removeItemStackFromSlot(i,amount);
        }
        for (var product:op.products) ContainerPort.of(d.result()).insert(product,false);
        d.status="Assembled";
        d.progress=0;
        d.job="";
        d.changed();
    }

    private static void push(Device d) {
        var w=d.grid.world;
        for (int i=0;i<6 && !d.result().isEmpty();i++) {
            var dir=Direction.ALL[(d.cursor+i)%6];
            if (d.access==1 && dir!=d.face) continue;
            long pos=BlockPos.offset(d.pos,dir);
            var port=ItemLookup.find(w,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos),dir.opposite());
            if (port==null || !port.canInsert()) continue;
            if (Machines.move(w,d.pos,ContainerPort.of(d.result()),port,Integer.MAX_VALUE,s->true)>0) {
                d.cursor=(dir.ordinal()+1)%6;
                d.changed();
                break;
            }
        }
    }
}
