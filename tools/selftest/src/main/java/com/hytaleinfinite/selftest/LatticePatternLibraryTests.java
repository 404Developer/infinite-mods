package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Write an actual pattern, cross the item codec boundary and advertise
 * only the restored pattern. Include every station and duplicate output. */
record LatticePatternLibraryTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice library • "+label); }
    private Device writer() { return Device.at(world,x,y,z); }
    private Device provider() { return Device.at(world,x+2,y,z); }
    private Device terminal() { return Device.at(world,x+3,y,z); }
    private Device chest() { return Device.at(world,x+4,y,z); }

    private boolean online() {
        return writer()!=null && provider()!=null && terminal()!=null && chest()!=null
            && writer().online() && provider().online() && terminal().online() && chest().online();
    }

    void run(Runnable done) {
        var list=CraftingRecipe.getAssetMap().getAssetMap().values().stream()
            .filter(r->r.getId().startsWith("Lattice_") && r.getPrimaryOutput()!=null
                && r.getPrimaryOutput().getItemId()!=null && r.getPrimaryOutput().getItemId().startsWith("Lattice_"))
            .sorted(Comparator.comparing(CraftingRecipe::getId)).toList();
        if (!check(list.size()==786,"catalogue of "+list.size()+" pack recipes")) { done.run(); return; }
        var finishes=Crafting.facadeRecipes();
        long variants=com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAssetMap()
            .keySet().stream().filter(k->k.startsWith("Lattice_Facade_Tile_")).count();
        if (!check(finishes.size()==5+variants,"all "+finishes.size()+" wall material batches")) { done.run(); return; }
        var full=new ArrayList<>(list);
        full.addAll(finishes);
        test.place(x,y,z,"Lattice_Pattern_Terminal",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_Pattern_Provider",UP);
        test.place(x+3,y,z,"Lattice_Crafting_Terminal",UP);
        test.place(x+4,y,z,"Lattice_Cell_Chest",UP);
        test.when(this::online,120,()->{
            chest().configure(UP,null,0,0);
            if (!check(online(),"live writer and provider")) {
                done.run();
                return;
            }
            chest().bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_4K"),false);
            chest().changed();
            test.later(10,()->batch(full,0,new ArrayList<>(),done));
        });
    }

    private void batch(List<CraftingRecipe> list,int first,List<String> issues,Runnable done) {
        var source=writer();
        var target=provider();
        int end=Math.min(first+12,list.size());
        var blanks=new ItemStack("Lattice_Blank_Pattern",end-first);
        source.bays().setItemStackForSlot(SLOT,blanks,false);
        for (int i=first;i<end;i++) {
            var r=list.get(i);
            boolean ok=Crafting.encode(source,r.getId());
            var pattern=source.result().getItemStack(SLOT);
            if (ok && !ItemStack.isEmpty(pattern)) {
                ok=relay(source,target,r,pattern);
                source.result().clear();
                source.changed();
            } else ok=false;
            if (!ok) issues.add(r.getId());
            check(ok,"write, reload and find "+r.getId());
            if (r.getBenchRequirement()[0].type!=BenchType.Processing) {
                String problem=terminalTrial(r);
                check(problem.isEmpty(),"craft "+r.getId()+problem);
                if (!problem.isEmpty()) {
                    issues.add(r.getId()+" "+problem);
                    chest().bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_4K"),false);
                    chest().changed();
                }
            }
        }
        check(source.bays().isEmpty() && Crafting.craftable(source).isEmpty(),"no left-over blanks or stale pattern at "+end);
        if (end<list.size()) test.later(1,()->batch(list,end,issues,done));
        else {
            check(issues.isEmpty(),"all registered patterns received, "+issues.size()+" mismatches "+issues.stream().limit(5).toList());
            done.run();
        }
    }

    private String terminalTrial(CraftingRecipe recipe) {
        ItemPort port=chest().port(UP);
        var bill=MachineRecipes.ingredients(recipe);
        for (int i=0;i<bill.size();i++) {
            var part=bill.get(i);
            int count=part.getQuantity()-(i==bill.size()-1 ? 1 : 0);
            if (count>0 && port.insert(new ItemStack(part.getItemId(),count),false)!=count)
                return " rejected "+part.getItemId();
        }
        if (Crafting.craft(terminal(),recipe.getId()).isEmpty()) return " made with short inventory";
        var last=new ItemStack(bill.getLast().getItemId());
        if (port.insert(last,false)!=1) return " rejected "+last.getItemId();
        String reply=Crafting.craft(terminal(),recipe.getId());
        if (!reply.isEmpty()) return " "+reply;
        var product=MachineRecipes.possible(recipe).getFirst();
        var made=port.extract(1000,product::isStackableWith,false);
        if (!product.equals(made)) return " wrong result "+made;
        return ItemStack.isEmpty(port.extract(1,s->true,true)) ? "" : " unspent materials";
    }

    @SuppressWarnings("deprecation")
    private boolean relay(Device source,Device target,CraftingRecipe recipe,ItemStack pattern) {
        var expected=MachineRecipes.possible(recipe).getFirst();
        ItemMetadataValidation.requireValid(pattern.getMetadata());
        var copy=ItemStack.CODEC.decode(ItemStack.CODEC.encode(pattern,new ExtraInfo()),new ExtraInfo());
        var type=recipe.getBenchRequirement()[0].type;
        if (type==BenchType.Processing && !copy.getItemId().equals("Lattice_Processing_Pattern")
                || type==BenchType.StructuralCrafting && !copy.getItemId().equals("Lattice_Stonecutting_Pattern")) return false;
        if (!pattern.equals(copy) || !expected.equals(Crafting.patternIcon(copy))) return false;
        target.bays().setItemStackForSlot(SLOT,copy,false);
        target.changed();
        var offered=Crafting.craftable(source);
        var choices=Crafting.ordersFor(source,expected);
        boolean exact=offered.size()==1 && expected.equals(offered.get(recipe.getId()))
            && choices.equals(List.of(recipe.getId()));
        if (recipe.getId().startsWith("Lattice_Workshop_Portable_"))
            exact &= Crafting.ordersFor(source,new ItemStack(expected.getItemId())).isEmpty();
        target.bays().clear();
        target.changed();
        return exact;
    }
}
