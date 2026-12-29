package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.Crafting;
import java.util.List;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeGroupTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String label) {test.expect(ok,"Lattice provider targets • "+label);}
    private Device at(int dx) {return Device.at(world,x+dx,y,z);}
    void visit(PretendPlayer p,Runnable done) {
        String[] blocks={"Creative_Energy_Cell","Pattern_Access_Terminal","Pattern_Provider","Interface","Pattern_Provider"};
        for(int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],UP);
        test.place(x+2,y+1,z,"Rock_Stone",UP);
        for (int dz:new int[]{1,-1}) test.place(x+2,y,z+dz,"Lattice_Assembler",UP);
        test.place(x+4,y+1,z,"Lattice_Inscriber",UP);
        test.place(x+4,y,z+1,"Lattice_Assembler",UP);
        test.place(x+4,y,z-1,"Circuitry_Fluid_Tank",UP);
        test.place(x-1,y,z,"Lattice_Pattern_Terminal",UP);
        p.stand(x+1.5,y+1,z+2.5);
        test.when(()->at(1)!=null && at(1).online() && at(4).online(),160,()->{
            at(2).configure(null,null,0,0);
            at(4).configure(null,null,0,0);
            var ref=p.ref().getReference();
            var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
            bag.clear();
            short zero=0;
            at(-1).bays().setItemStackForSlot(zero,new ItemStack("Lattice_Blank_Pattern"),false);
            check(Crafting.encodeProcess(at(-1),List.of(new ItemStack("Ingredient_Bar_Iron")),List.of(new ItemStack("Ingredient_Bar_Copper")))
                && Containers.move(at(-1).result(),zero,bag,zero,1)==1,"physical processing card");
            var card=bag.getItemStack(zero);
            p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
            test.later(8,()->{
                check(p.text("Provider0Title").startsWith("Assembler") && p.text("Provider1Title").startsWith("Pattern Provider"),
                    "identical machines group, mixed stay distinct, same-grid interface ignored "+p.text("Provider0Title")+" | "+p.text("Provider1Title"));
                p.click("Provider0",0,false);
            });
            test.later(16,()->{
                check(p.text("Summary").equals("Assembler") && p.slots("Focus").toString().contains("Lattice_Assembler"),
                    "machine icon on empty slot "+p.slots("Focus"));
                p.click("Provider1",0,false);
            });
            test.later(24,()->{
                check(p.text("CostMore").contains("3 machines") && p.slots("Focus").toString().contains("Lattice_Pattern_Provider"),
                    "mixed targets and provider icon "+p.text("CostMore")+" "+p.slots("Focus"));
                p.type("Search","Inscriber");
            });
            test.later(35,()->{
                check(p.text("Page").startsWith("1 providers") && p.text("Provider0Title").contains("Pattern Provider"),
                    "search for one member of mixed group "+p.text("Page"));
                p.click("Storage",0,true);
            });
            test.later(43,()->{
                check(bag.isEmpty() && !ItemStack.isEmpty(card) && card.equals(at(4).bays().getItemStack(zero))
                    && at(2).bays().isEmpty(),"processing quick move into mixed group "+p.text("Reply"));
                p.type("Search","");
            });
            test.later(50,()->at(4).configure(NORTH,null,0,0));
            test.later(63,()->{
                check(p.text("Provider1Title").contains("Circuitry Fluid Tank"),"native fluid target "+p.text("Provider1Title"));
                at(4).configure(UP,null,0,0);
            });
            test.later(70,()->{
                check(p.text("Provider1Title").contains("Inscriber"),"single face refreshes in place "+p.text("Provider1Title"));
                at(2).configure(UP,null,0,0);
            });
            test.later(90,()->{
                check(p.text("Provider1Title").contains("Pattern Provider") && p.text("Provider0Title").contains("Inscriber"),
                    "plain rock cannot name a group "+p.text("Provider0Title")+" | "+p.text("Provider1Title"));
                p.click("Provider0",0,false);
            });
            test.later(98,()->p.type("ProviderName","Tools"));
            test.later(106,()->p.click("Set"));
            test.later(118,()->{
                check(p.text("Provider1Title").contains("Tools") && p.text("CostMore").isEmpty(),
                    "custom name overrides the machine "+p.text("Provider1Title"));
                p.dismiss();
                test.later(5,done);
            });
        });
    }
}
