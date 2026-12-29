package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.machine.SawCuts;
import com.hytaleinfinite.kinetic.machine.Saws;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.Comparator;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise every alternate masonry route through the game's Builder's
 * Workbench, a real pattern writer and a filtered Kinetic table saw. */
record LatticeCutTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice cuts • "+msg); }
    private Vector3i table(int i) { return new Vector3i(x+4*(i%7),y,z+4*(i/7)); }

    void visit(PretendPlayer player,Runnable done) {
        var recipes=MachineRecipes.structural("Builders").stream()
            .filter(r->r.getId().startsWith("Lattice_Cut_"))
            .sorted(Comparator.comparing(CraftingRecipe::getId)).toList();
        if (!check(recipes.size()==39,"all 39 native cuts registered ("+recipes.size()+")")) { done.run(); return; }
        for (int i=0;i<recipes.size();i++) {
            var p=table(i);
            test.place(p.x-1,y,p.z,"Kinetic_Creative_Motor",EAST);
            test.place(p.x,y,p.z,"Kinetic_Mechanical_Saw",UP);
            for (int side:new int[]{-1,1}) test.place(p.x,y,p.z+side,"Kinetic_Depot",UP);
        }
        for (int i=-2;i<=2;i++) test.place(x+i,y-1,z+24,"Rock_Stone",UP);
        test.place(x,y,z+24,"Bench_Builders",UP);
        test.place(x+4,y,z+24,"Lattice_Pattern_Terminal",UP);
        test.place(x+5,y,z+24,"Lattice_Creative_Energy_Cell",UP);
        test.later(25,()->start(player,recipes,done));
    }

    private void start(PretendPlayer user,List<CraftingRecipe> list,Runnable done) {
        var actor=user.ref().getReference();
        var store=actor.getStore();
        var bag=InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var before=new SimpleItemContainer(bag.getCapacity());
        Containers.copy(bag,before);
        var pos=new Vector3d(store.getComponent(actor,TransformComponent.getComponentType()).getPosition());
        var bench=new CraftingManager();
        var writer=Device.at(world,x+4,y,z+24);
        try {
            user.stand(x+.5,y,z+26.5);
            bench.setBench(world.getChunkStore(),x,y,z+24,Blocks.type(world,x,y,z+24));
            check(bench.hasBenchSet() && writer.online(),"Builder's Workbench and writer ready");
            var trials=new LatticeRecipeTests(test,user,bench,bag);
            writer.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern",list.size()),false);
            for (int i=0;i<list.size();i++) {
                var r=list.get(i);
                var p=table(i);
                String id=r.getId();
                ItemStack out=MachineRecipes.possible(r).getFirst();
                String key=out.getItemId();
                var in=new ItemStack(r.getInput()[0].getItemId());
                check(r.getInput().length==1 && r.getInput()[0].getQuantity()==1
                    && out.getQuantity()==(key.endsWith("_Slab") ? 2 : 1)
                    && trials.trial(r,true) && trials.trial(r,false),"Builders "+id+" -> "+key);
                check(Crafting.encode(writer,id) && writer.result().getItemStack((short)0).getItemId()
                        .equals("Lattice_Stonecutting_Pattern"),"write "+id);
                writer.result().clear();
                writer.changed();
                KineticSource.set(world,p.x-1,y,p.z,128);
                var port=ItemLookup.find(world,p.x,y,p.z,UP);
                check(SawCuts.matching(in,key).stream().anyMatch(c->c.getId().equals(id))
                    && Saws.filter(world,p,out.withQuantity(1)) && port!=null && port.insert(in,true)==1
                    && port.insert(in,false)==1 && out.equals(Saws.at(world,p.x,y,p.z).planned()),"saw preview "+id);
            }
            check(writer.bays().isEmpty(),"the writer used 39 blanks");
        } finally {
            bag.clear();
            Containers.copy(before,bag);
            user.stand(pos.x,pos.y,pos.z);
        }
        test.later(5*world.getTps(),()->{
            for (int i=0;i<list.size();i++) {
                var p=table(i);
                var r=list.get(i);
                var expected=MachineRecipes.possible(r).getFirst();
                int count=0;
                for (int side:new int[]{-1,1}) {
                    var depot=ItemLookup.find(world,p.x,y,p.z+side,UP);
                    var piece=depot==null ? null : depot.extract(100,s->true,false);
                    if (!ItemStack.isEmpty(piece)) count+=piece.isStackableWith(expected) ? piece.getQuantity() : -100;
                }
                check(count==expected.getQuantity() && Saws.at(world,p.x,y,p.z).contents().isEmpty(),
                    "saw delivery "+r.getId()+" x"+count);
            }
            done.run();
        });
    }
}
