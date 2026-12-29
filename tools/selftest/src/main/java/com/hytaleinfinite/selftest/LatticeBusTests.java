package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Monitor;
import org.joml.Vector3i;
import com.hytaleinfinite.lattice.Device;

/** One cable with three independent electronic fittings and two through connections. */
record LatticeBusTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron", COPPER="Ingredient_Bar_Copper";
    private void check(boolean pass,String message) { test.expect(pass,"Lattice cable • "+message); }
    private Device node(int dx) { return Device.at(world,x+dx,y,z); }
    private ItemPort port(int dx,int dz) { return ItemLookup.find(world,x+dx,y,z+dz,null); }
    private int count(int dx,int dz,String id) {
        var s=port(dx,dz).extract(100,stack->stack.getItemId().equals(id),true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    private void fit(Direction side,String id) {
        node(0).bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+id),false);
    }
    void build() {
        test.place(x-2,y,z,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x-1,y,z,"Lattice_Drive",Direction.UP);
        test.place(x,y,z,"Lattice_Smart_Cable",Direction.UP);
        test.place(x+1,y,z,"Lattice_Interface",Direction.UP);
        for (int dz:new int[]{-1,1}) test.place(x,y,z+dz,"Lattice_Sky_Stone_Chest",Direction.UP);
        test.later(9,()->{
            node(-1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(-1).changed();
            fit(Direction.NORTH,"Import_Bus");
            fit(Direction.SOUTH,"Export_Bus");
            fit(Direction.UP,"Crafting_Terminal");
            fit(Direction.DOWN,"Storage_Monitor");
            node(0).bays().setItemStackForSlot((short)7,new ItemStack("Lattice_Facade"),false);
            var cable=node(0);
            cable.configure(Direction.UP,null,0,0);
            cable.part(Direction.DOWN).configure(Direction.SOUTH,new ItemStack(IRON),0,0);
            var in=cable.part(Direction.NORTH);
            var out=cable.part(Direction.SOUTH);
            check(in!=null && out!=null && cable.part(Direction.UP)!=null,"three channel devices plus a monitor on one cable");
            in.configure(Direction.WEST,new ItemStack(IRON),0,0);
            in.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Capacity_Card"),false);
            in.card().setItemStackForSlot((short)1,new ItemStack("Lattice_Speed_Card"),false);
            in.changed();
            // Retain rapid-mode coverage for the old cable and its saved settings.
            in.adaptiveTransfers(false);
            out.adaptiveTransfers(false);
            out.configure(Direction.EAST,new ItemStack(IRON),0,0);
            port(0,-1).insert(new ItemStack(IRON,5),false);
            port(0,-1).insert(new ItemStack(COPPER,3),false);
        });
    }
    void verify() {
        var cable=node(0);
        var in=cable.part(Direction.NORTH);
        var out=cable.part(Direction.SOUTH);
        var screen=cable.part(Direction.UP);
        check(cable.visibleParts()==6 && !ItemStack.isEmpty(cable.bays().getItemStack((short)7)),
            "one face holds a terminal and cover, the monitor shows the sample ("+cable.visibleParts()+")");
        check(cable.channels()==5 && node(1).online() && in!=null && in.online() && out!=null && out.online()
            && screen!=null && screen.online(),"three working parts and two full blocks cost five channels ("+cable.channels()+")");
        check(in!=null && !ItemStack.isEmpty(in.card().getItemStack((short)0))
            && in.card().getItemStack((short)0).getItemId().equals("Lattice_Capacity_Card")
            && !ItemStack.isEmpty(in.card().getItemStack((short)1))
            && in.card().getItemStack((short)1).getItemId().equals("Lattice_Speed_Card")
            && out!=null && ItemStack.isEmpty(out.card().getItemStack((short)0)),"only the inbound face owns both cards");
        check(count(0,1,IRON)==5 && count(0,-1,IRON)==0 && count(0,-1,COPPER)==3 && count(1,0,IRON)==0,
            "import and export respect their actual mounted faces and samples");
    }
    void restart() {
        verify();
        port(0,-1).insert(new ItemStack(IRON,2),false);
    }
    void visit(PretendPlayer player,Runnable done) {
        var cable=node(0);
        var module=cable.part(Direction.UP);
        check(count(0,1,IRON)==7 && count(0,-1,COPPER)==3,"filters and transfers survive the restart");
        player.stand(x+.5,y+1,z+.5);
        var actor=player.ref().getReference();
        var inventory=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        inventory.setItemStackForSlot((short)0,new ItemStack("Lattice_Formation_Plane"),false);
        var frame=new ItemStack("*Lattice_Index_Entry_State_Crafting_Terminal_Cyan");
        check(frame.isValid() && frame.getItem().getModel().endsWith("Panel_Crafting_Terminal.blockymodel")
            && frame.getItem().getTexture().endsWith("Panel_Crafting_Terminal_Cyan.png")
            && port(1,0).insert(frame,true)==0,"cable face uses a colourable display-only model");
        check(Monitor.use(player.ref(),world,new Vector3i(x,y,z),Direction.UP,false),
            "using a covered face opens the cable controls");
        test.later(4,()->{
            check(player.text("ActionText").equals("Open part"),"the selected face can be opened");
            player.click("Action");
        });
        test.later(8,()->{
            check(player.text("BayTitle").equals("VIEW CELLS"),"open the embedded crafting terminal");
            player.click("Cable");
        });
        test.later(12,()->{
            check(player.slots("Fit1").contains("1 Lattice_Crafting_Terminal"),"return to the cable");
            player.click("Fit1",0,false);
        });
        test.later(24,()->{
            check(module!=null && !module.online() && cable.part(Direction.UP)==null && cable.channels()==4
                && cable.part(Direction.NORTH).online() && player.slots("Fit7").contains("1 Lattice_Facade"),"eject only one fitting and release its channel");
            player.click("Storage",0,false);
        });
        test.later(32,()->{
            var installed=cable.part(Direction.UP);
            check(installed!=null && installed.kind().equals("Formation_Plane")
                && player.ref().getUuid().equals(installed.builder()) && cable.builder()==null,
                "the player who fits a plane is its builder, independently of the cable");
            player.click("Fit1",0,false);
        });
        test.later(38,()->{
            player.dismiss();
            test.later(5,()->upgrades(player,done));
        });
    }

    private void upgrades(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var storage=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        storage.clear();
        storage.setItemStackForSlot((short)0,new ItemStack("Lattice_Fuzzy_Card"),false);
        storage.setItemStackForSlot((short)2,new ItemStack("Lattice_Fuzzy_Card"),false);
        storage.setItemStackForSlot((short)1,new ItemStack("Lattice_Inverter_Card"),false);
        var cable=node(0);
        cable.configure(Direction.NORTH,null,0,0);
        var input=cable.part(Direction.NORTH);
        check(Monitor.use(player.ref(),world,new Vector3i(x,y,z),Direction.NORTH,false),
            "using the uncovered inbound face opens that fitting directly");
        test.later(10,()->{
            check(player.slots("Card").contains("1 Lattice_Capacity_Card") && player.slots("Card1").contains("1 Lattice_Speed_Card"),
                "mounted upgrades retain their separate slots on restart");
            player.click("Storage",0,false);
        });
        test.later(14,()->player.click("Storage",2,false));
        test.later(18,()->{
            check(player.slots("Card2").contains("1 Lattice_Fuzzy_Card") && player.text("Reply").equals("Already fitted")
                && storage.getItemStack((short)2).getQuantity()==1,"refuse a second fuzzy upgrade without spending it");
            player.click("Storage",1,false);
        });
        test.later(30,()->{
            check(player.slots("Card3").contains("1 Lattice_Inverter_Card") && count(0,-1,COPPER)==0
                && count(1,0,COPPER)==3,"four cards work together on one face and inversion applies after fuzzy matching");
            player.click("Card1",0,false);
        });
        test.later(35,()->{
            check(ItemStack.isEmpty(input.card().getItemStack((short)1))
                && !ItemStack.isEmpty(input.card().getItemStack((short)0))
                && !ItemStack.isEmpty(input.card().getItemStack((short)2))
                && !ItemStack.isEmpty(input.card().getItemStack((short)3))
                && player.slots("Storage").contains("1 Lattice_Speed_Card"),
                "remove only the speed card into the player's inventory");
            player.dismiss();
            test.later(4,done);
        });
    }
}
