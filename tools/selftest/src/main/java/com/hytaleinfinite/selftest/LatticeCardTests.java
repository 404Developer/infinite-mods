package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Monitor;
import com.hytaleinfinite.lattice.NetworkTool;
import java.util.List;
import java.util.Objects;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeCardTests(SelfTest test,World world,int x,int y,int z) {
    private static final String WOOD="Ingredient_Stick";
    private static final String WATER="Infinite_Canister_Water";
    private static final String BLANK="Lattice_Blank_Pattern";
    private static final List<String> CARDS=List.of("Signal","Fuzzy","Crafting","Capacity","Fuzzy");
    private static final short ZERO=0;
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private Device source() { return at(1).part(NORTH); }
    private Device target() { return at(1).part(SOUTH); }
    private static ItemStack card(int i) { return new ItemStack("Lattice_"+CARDS.get(i)+"_Card"); }
    private void check(boolean ok,String label) { test.expect(ok,"Lattice card • "+label); }

    private static boolean equal(ItemContainer a,ItemContainer b) {
        if (a.getCapacity()!=b.getCapacity()) return false;
        for (short i=0;i<a.getCapacity();i++) if (!Objects.equals(a.getItemStack(i),b.getItemStack(i))) return false;
        return true;
    }

    private void open(PretendPlayer p,int i,Direction face) {
        if (face==null) p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+i,y,z)));
        else check(Monitor.use(p.ref(),world,new Vector3i(x+i,y,z),face,false),"open "+i+" "+face);
    }

    private static String recipe(String name) {
        return MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && ("Lattice_"+name).equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
    }

    private void fit(int i,Direction face,String name) {
        at(i).bays().setItemStackForSlot((short)face.ordinal(),new ItemStack("Lattice_"+name),false);
        at(i).changed();
    }

    void visit(PretendPlayer p,Runnable done) {
        String[] blocks={"Creative_Energy_Cell","Smart_Cable","Interface","Glass_Cable","Pattern_Terminal","Pattern_Provider"};
        for (int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],UP);
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var bag=store.getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        var all=InventoryComponent.getCombined(store,actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var previous=new ItemStack[all.getCapacity()];
        for (short i=0;i<previous.length;i++) previous[i]=all.getItemStack(i);
        all.clear();
        p.stand(x+2.5,y+1,z+.5);
        bar.setItemStackForSlot(slot,new ItemStack("Lattice_Network_Tool"),false);
        bag.setItemStackForSlot(ZERO,new ItemStack("Lattice_Memory_Card"),false);
        for (short i=0;i<5;i++) bag.setItemStackForSlot((short)(1+i),card(i),false);
        bag.setItemStackForSlot((short)6,new ItemStack(WATER),false);
        bag.setItemStackForSlot((short)7,new ItemStack(WOOD),false);
        test.later(8,()->{
            fit(1,NORTH,"Export_Bus");
            fit(1,SOUTH,"Export_Bus");
            fit(3,NORTH,"Interface");
            fit(3,SOUTH,"Pattern_Provider");
        });
        test.later(36,()->{
            for (short i=0;i<4;i++) source().card().setItemStackForSlot(i,card(i),false);
            source().configure(NORTH,null,25,3);
            source().eject(true);
            source().access(2,false);
            at(2).requestStock(0,new ItemStack(WOOD),false,1);
            at(2).requestStock(1,new ItemStack(WATER),true,1);
            at(2).card().setItemStackForSlot(ZERO,card(1),false);
            at(2).changed();
            p.open(NetworkTool.open(p.ref(),bar,slot,new Vector3i(x,y,z)));
        });
        for (int i=1;i<=5;i++) {
            int index=i;
            test.later(38+3*i,()->p.click("Storage",index,false));
        }
        test.later(58,()->{
            check(p.slots("Kit").stream().filter(s->s.contains("_Card")).count()==5,
                "five upgrades in tool "+p.slots("Kit"));
            p.dismiss();
        });
        test.later(62,()->open(p,1,NORTH));
        test.later(67,()->p.click("Storage",6,true));
        test.later(71,()->p.click("Storage",7,false));
        test.later(75,()->p.click("Storage",0,false));
        test.later(80,p::dismiss);
        test.later(84,()->open(p,1,SOUTH));
        test.later(89,()->p.click("Storage",0,true));
        test.later(94,()->{
            check(equal(source().card(),target().card()) && Containers.stacks(target().card()).size()==4
                && p.text("ModeText").equals("Pulse") && p.text("TrafficText").equals("Random")
                && p.text("ActionText").equals("Craft only") && p.text("Value").contains("25"),
                "four cards and pulse, random, craft only, 25 percent "+p.text("Reply")+" "+p.text("Value"));
            check(p.slots("Index").contains("1 "+WATER) && p.slots("Index").contains("1 "+WOOD)
                && p.text("Detail").equals("Fluid   /   Water"),"stick and liquid filter "+p.text("Detail"));
            p.dismiss();
            copyInterface(p,()->copyProvider(p,bag,()->{
                for (short i=0;i<previous.length;i++) all.setItemStackForSlot(i,previous[i],false);
                done.run();
            }));
        });
    }

    private void copyInterface(PretendPlayer p,Runnable next) {
        test.later(4,()->open(p,2,null));
        test.later(9,()->p.click("Face"));
        test.later(13,()->p.click("Face"));
        test.later(17,()->p.type("Amount","25"));
        test.later(21,()->p.click("Set"));
        test.later(25,()->p.click("Storage",0,false));
        test.later(30,p::dismiss);
        test.later(34,()->open(p,3,NORTH));
        test.later(39,()->p.click("Storage",0,true));
        test.later(44,()->p.click("Face"));
        test.later(48,()->p.click("Face"));
        test.later(53,()->{
            var requested=at(3).part(NORTH).stockTargets();
            check(equal(at(2).card(),at(3).part(NORTH).card()) && p.text("Value").contains("25")
                && requested.get(0).equals(com.hytaleinfinite.lattice.ResourceStack.item(new ItemStack(WOOD),1))
                && requested.get(1).equals(com.hytaleinfinite.lattice.ResourceStack.fluid("Water",1))
                && p.slots("Targets").get(0).equals("1 "+WOOD) && p.slots("Targets").get(1).equals("1 "+WATER),
                "fitted interface has paid Fuzzy, 25 percent, stick and 1 mB "+p.text("Reply")+" "+p.text("Value")+" "+p.slots("Targets"));
            p.dismiss();
            next.run();
        });
    }

    private void copyProvider(PretendPlayer p,ItemContainer bag,Runnable done) {
        var writer=at(4);
        var src=at(5).bays();
        var dst=at(3).part(SOUTH).bays();
        writer.bays().setItemStackForSlot(ZERO,new ItemStack(BLANK,3),false);
        check(Crafting.encodeProcess(writer,List.of(Crafting.fluidSample("Water",1)),List.of(Crafting.fluidSample("Lava",1)))
            && Containers.move(writer.result(),ZERO,src,ZERO,1)==1,"one mB water to one mB lava");
        check(Crafting.encode(writer,recipe("Glass_Fibre")) && Containers.move(writer.result(),ZERO,src,(short)1,1)==1
            && Crafting.encode(writer,recipe("Prism")),"two different crafting patterns");

        for (short i=0;i<3;i++) dst.setItemStackForSlot(i,writer.result().getItemStack(ZERO),false);
        writer.result().clear();
        bag.setItemStackForSlot((short)1,new ItemStack(BLANK,64),false);
        test.later(4,()->open(p,5,null));
        test.later(9,()->p.click("Storage",0,false));
        test.later(14,p::dismiss);
        test.later(18,()->open(p,3,SOUTH));
        test.later(23,()->p.click("Storage",0,true));
        test.later(28,()->{
            check(equal(src,dst) && Containers.stacks(src).size()==2 && Containers.stacks(bag).stream()
                .filter(s->s.getItemId().equals(BLANK)).mapToInt(ItemStack::getQuantity).sum()==65,
                "all nine slots match, exact blank balance "+p.text("Reply"));
            p.dismiss();
            test.later(4,done);
        });
    }
}
