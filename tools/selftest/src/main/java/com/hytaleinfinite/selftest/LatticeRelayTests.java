package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Separate data networks occupying the same chunk. Stock and power are
 * checked at the physical destination, not on a simulated outlet. */
record LatticeRelayTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack STONE=new ItemStack("Rock_Stone");
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private static final String CABLE="Glass_Cable",POWER="Creative_Energy_Cell",CHEST="Sky_Stone_Chest";
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice relay • "+msg); }
    private Device at(int i,int h,int k) { return Device.at(world,x+i,y+h,z+k); }
    private Device node(int i,int k) { return at(i,0,k); }
    private void put(int i,int h,int k,String name) { test.place(x+i,y+h,z+k,"Lattice_"+name,UP); }
    private void place(int i,int k,String name) { put(i,0,k,name); }
    private ItemPort port(int i,int h,int k,Direction side) { return ItemLookup.find(world,x+i,y+h,z+k,side); }
    private Device fit(int i,int k,Direction side,String item) {
        var d=node(i,k);
        d.bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+item),false);
        d.changed();
        return d.part(side);
    }
    private Device tunnel(int i,int k,Direction face,String medium,boolean sender) {
        var part=fit(i,k,face,medium+"_Tunnel");
        part.configure(face,null,76,sender ? 0 : 1);
        if (sender) part.eject(true);
        return part;
    }
    private void disk(Device d) {
        d.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        d.changed();
    }

    void run(boolean resume) { run(resume,()->{}); }

    void run(boolean resume,Runnable sectionReady) {
        var ref=world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x,y,z);
        test.when(ref::isDone,180,()->{
            var section=ref.getNow(null);
            if (!check(section!=null,"load the tunnel test section")) return;
            section.getStore().getComponent(section,ChunkSection.getComponentType()).addKeepLoaded();
            sectionReady.run();
            if (resume) {
                test.later(40,()->check(credits()==6000 && linked() && node(8,0).network()!=node(8,1).network(),
                    "the five tunnel groups and six delivered bars survive restart"));
                return;
            }
            cascade();
            subnet();
            item();
            network();
            power();
        });
    }

    private int credits() {
        int total=0;
        for (int k=24;k<30;k++) total+=at(0,-2,k).condenserCredit();
        return total;
    }

    private boolean linked() {
        for (int k=0;k<30;k++) {
            var hub=node(0,k);
            if (hub==null || hub.part(DOWN)==null || !hub.part(DOWN).online()) return false;
            if (k%6==0 && (hub.part(NORTH)==null || !hub.part(NORTH).online()
                || k>0 && node(0,k-1).network()==hub.network())) return false;
        }
        return true;
    }

    private void cascade() {
        for (int k=0;k<30;k++) {
            place(0,k,CABLE);
            test.place(x,y-1,z+k,"Signals_Hopper",UP);
            put(0,-2,k,"Condenser");
            if (k%6==0 || k%6==5) put(0,1,k,CABLE);
        }
        put(0,2,0,POWER);
        test.later(12,()->{
            for (int k=0;k<30;k++) {
                tunnel(0,k,DOWN,"Item",false);
                if (k%6==0) tunnel(0,k,NORTH,"Item",true);
                if (k%6==5) tunnel(0,k,SOUTH,"Item",false);
                if (k%6==0 || k%6==5) fit(0,k,UP,"Power_Fibre");
                if (k>=24) {
                    var sink=at(0,-2,k);
                    sink.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Memory_1K"),false);
                    sink.changed();
                }
            }
            test.when(this::linked,120,this::deliver);
        });
    }

    private void deliver() {
        if (!check(linked(),"five separate six-cable networks each reuse one frequency across eight item tunnels")) return;
        // Force all six items through every recursive inlet. The first 24
        // hoppers are full and their condensers have no memory installed.
        int closed=0;
        for (int k=0;k<24;k++) {
            var hopper=port(0,-1,k,null);
            var bulk=STONE.withQuantity(STONE.getItem().getMaxStack());
            for (int n=0;n<12 && hopper.insert(bulk,false)>0;n++) {}
            if (hopper.insert(BAR,true)==0) closed++;
        }
        var origin=port(0,0,0,NORTH);
        var six=BAR.withQuantity(6);
        check(closed==24 && origin.insert(six,true)==6 && credits()==0 && origin.insert(six,false)==6,
            "six bars traverse five successive item links past 24 full hoppers");
        test.when(()->credits()==6000,150,()->{
            boolean exact=true;
            for (int k=0;k<30;k++) exact &= at(0,-2,k).condenserCredit()==(k<24 ? 0 : 1000);
            check(exact,"only the last six hoppers feed one bar each to a condenser");
        });
    }

    private void subnet() {
        for (int i=8;i<=9;i++) for (int k=0;k<=1;k++) place(i,k,CABLE);
        put(8,-1,0,POWER);
        put(8,1,1,"Drive");
        test.later(12,()->{
            fit(8,0,NORTH,"Terminal");
            fit(8,0,SOUTH,"Storage_Bus");
            fit(8,0,EAST,"Power_Fibre");
            fit(8,0,WEST,"Interface").configure(WEST,null,0,0);
            var peer=fit(8,1,NORTH,"Interface");
            check(peer.fluidPorts(NORTH).size()==9,"newly fitted subnet inlet defaults to nine slots");
            peer.configure(NORTH,null,0,0);
            disk(at(8,1,1));
            test.when(()->node(8,0).part(WEST).online() && node(8,1).part(NORTH).online(),90,()->{
                var main=port(8,0,0,WEST);
                var remote=port(8,0,1,NORTH);
                check(node(8,0).network()!=node(8,1).network() && main.insert(BAR,false)==1
                    && BAR.equals(main.extract(64,s->true,true)) && BAR.equals(remote.extract(64,s->true,true)),
                    "one bar visible on both sides of a mounted storage bus and fibre subnet");
                test.later(10,()->check(BAR.equals(main.extract(64,s->true,true)) && BAR.equals(main.extract(1,s->true,false))
                    && ItemStack.isEmpty(remote.extract(1,s->true,true)),"the same bar remains after ten ticks and can be withdrawn once"));
            });
        });
    }

    private void item() {
        for (int i=7;i<=9;i++) place(i,5,CABLE);
        put(8,-1,5,POWER);
        test.place(x+6,y,z+5,"Signals_Hopper",WEST);
        place(10,5,CHEST);
        test.later(10,()->{
            var input=tunnel(7,5,WEST,"Item",true);
            var output=tunnel(9,5,EAST,"Item",false);
            test.when(()->input.online() && output.online(),90,()->{
                var hopper=port(6,0,5,null);
                var destination=port(10,0,5,UP);
                check(hopper.insert(STONE,false)==1,"supply one block to a hopper facing a mounted item tunnel");
                test.when(()->!ItemStack.isEmpty(destination.extract(1,s->true,true)),90,()->check(
                    STONE.equals(destination.extract(64,s->true,false)) && ItemStack.isEmpty(destination.extract(64,s->true,true)),
                    "one hopper block reaches the far chest through mounted item tunnels"));
            });
        });
    }

    private void network() {
        for (int i=6;i<=10;i++) place(i,9,CABLE);
        place(5,9,CHEST);
        place(11,9,CHEST);
        put(8,-1,9,POWER);
        put(8,1,9,CHEST);
        for (int i=9;i<=10;i++) put(i,-1,9,CABLE);
        test.later(12,()->{
            tunnel(7,9,WEST,"Network",true);
            tunnel(9,9,EAST,"Network",false);
            fit(8,9,UP,"Storage_Bus").priority(10);
            var below=at(9,-1,9);
            below.bays().setItemStackForSlot((short)EAST.ordinal(),new ItemStack("Lattice_Power_Fibre"),false);
            below.changed();
            var pull=fit(6,9,WEST,"Import_Bus");
            var store=fit(10,9,EAST,"Storage_Bus");
            test.when(()->pull.online() && store.online(),120,()->{
                var from=port(5,0,9,UP);
                var to=port(11,0,9,UP);
                var middle=port(8,1,9,UP);
                check(pull.online() && store.online() && node(6,9).network()==node(10,9).network()
                    && node(6,9).network()!=node(8,9).network() && from.insert(STONE,false)==1,
                    "the two outer buses share data but the carrier chest has higher priority only on its own network");
                test.when(()->!ItemStack.isEmpty(to.extract(1,s->true,true)),90,()->check(
                    STONE.equals(to.extract(64,s->true,true)) && ItemStack.isEmpty(from.extract(64,s->true,true))
                    && ItemStack.isEmpty(middle.extract(64,s->true,true)),
                    "import through a network tunnel reaches the far chest without leaking into the carrier"));
            });
        });
    }

    private void power() {
        for (int i=7;i<=9;i++) place(i,13,CABLE);
        put(8,-1,13,POWER);
        test.place(x+6,y,z+13,"Circuitry_Battery",UP);
        place(10,13,"Energy_Acceptor");
        put(10,1,13,"Energy_Cell");
        test.later(12,()->{
            var input=tunnel(7,13,WEST,"Power",true);
            var output=tunnel(9,13,EAST,"Power",false);
            test.when(()->input.online() && output.online(),90,()->{
                var source=Batteries.at(world,x+6,y,z+13);
                check(BlockSides.setEnergy(world,x+6,y,z+13,EAST,SideMode.EXPORT),
                    "the real Circuitry battery exports to the mounted tunnel");
                source.setEnergy(50000);
                test.later(10,()->{
                    var socket=EnergyLookup.find(world,x+10,y+1,z+13,UP);
                    long first=socket.getAmount();
                    test.later(10,()->{
                        var bank=node(10,13).network();
                        check(socket.getAmount()>first && bank!=node(8,13).network()
                            && bank.power().received()+source.getAmount()==50000,
                            "the separate cell gains energy over ten ticks through the power tunnel and acceptor ("+first+" to "+socket.getAmount()+", "+source.getAmount()+" left)");
                    });
                });
            });
        });
    }
}
