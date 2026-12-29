package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.LightReading;
import static com.hytaleinfinite.api.world.Direction.*;

/** A carrier at its ad hoc limit. The two endpoints have separate data
 * inventories. The outlet must lose access when its carrier loses a channel. */
record LatticeCarrierTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold",9);
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice carrier • "+msg); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort port(int i) { return ItemLookup.find(world,x+i,y,z,Direction.UP); }
    private void put(int i,int j,int k,String id) { test.place(x+i,y+j,z+k,"Lattice_"+id,UP); }
    private boolean has(int i,int n) {
        var stack=port(i).extract(100,GOLD::isStackableWith,true);
        return n==0 ? ItemStack.isEmpty(stack) : GOLD.withQuantity(n).equals(stack);
    }

    void run(boolean resume) {
        if (!resume) {
            put(-1,0,0,"Interface");
            put(-1,0,1,"Creative_Energy_Cell");
            put(-1,0,2,"Drive");
            put(0,0,0,"Network_Tunnel");
            put(1,0,0,"Creative_Energy_Cell");
            for (int i=2;i<8;i++) put(i,0,0,i==4 ? "Wireless_Access_Point" : "Interface");
            put(8,0,0,"Network_Tunnel");
            put(9,0,0,"Interface");
            put(12,0,0,"Light_Tunnel");
            put(13,0,0,"Creative_Energy_Cell");
            for (int i=14;i<23;i++) put(i,0,0,"Glass_Cable");
            put(23,0,0,"Light_Tunnel");
            test.later(10,()->{
                var drive=Device.at(world,x-1,y,z+2);
                drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
                drive.changed();
                at(0).configure(WEST,null,82,0);
                at(8).configure(EAST,null,82,1);
                at(12).configure(UP,null,82,0);
                at(23).configure(UP,null,82,1);
            });
        }
        test.later(15,()->test.when(()->at(9)!=null && at(9).online() && at(23).online(),100,()->{
            if (!check(at(9)!=null && at(9).online() && at(0).channels()==8 && at(8).online(),
                "exactly eight on carrier and a working remote outlet")) return;
            check(at(0).transferPeriod()>=5 && at(0).transferPeriod()<=20
                && at(8).transferPeriod()>=5 && at(8).transferPeriod()<=20,
                "both carrier ends observe routes on their own 5 to 20 tick clocks");
            var report=String.join(" ",com.hytaleinfinite.api.inspect.Inspector.inspect(world,x,y,z));
            check(report.contains("Network Tunnel") && report.contains("Send") && report.contains("Frequency   /   82")
                && report.contains("receivers"),"probe reads the tunnel type, role, frequency and connection count "+report);
            var receiver=String.join(" ",com.hytaleinfinite.api.inspect.Inspector.inspect(world,x+8,y,z));
            check(report.contains("Carried channels   /   3") && receiver.contains("Carried channels   /   3"),
                "both tunnel ends report three branch channels, separate from eight on the carrier "+report+" / "+receiver);
            check("Send_Network_Tunnel".equals(Blocks.state(world,x,y,z)) && "Receive_Network_Tunnel".equals(Blocks.state(world,x+8,y,z)),
                "paired network tunnel indicators");
            check(at(4).online() && "Broadcast".equals(Blocks.state(world,x+4,y,z)),
                "the carrier radio has both power and a channel");
            if (resume) {
                check(has(-1,9) && has(9,9) && has(2,0),"only the carried network retains the nine bars");
                check(GOLD.equals(port(9).extract(9,GOLD::isStackableWith,false)) && has(-1,0),
                    "withdraw the same nine bars after a restart");
            } else {
                check(port(9).insert(GOLD,false)==9 && has(-1,9) && has(2,0),"write through the outlet into the isolated drive");
                overload(port(9));
            }
        }));
    }

    private void overload(ItemPort handle) {
        var oldTank=at(9).fluidPort(UP);
        put(4,0,1,"Interface");
        check(at(23).online(),"a carrier edit leaves a separate powered light circuit live during the same tick");
        test.when(()->at(0).channels()==9 && !at(9).online() && at(-1).online() && at(-1).channels()==2,100,()->{
            check(at(0).channels()==9 && !at(0).online() && !at(8).online() && !at(9).online()
                && at(-1).online() && at(-1).channels()==2 && has(-1,9),
                "ninth device disables only the carrier and disconnects the remote branch");
            check(String.join(" ",com.hytaleinfinite.api.inspect.Inspector.inspect(world,x,y,z))
                .contains("Carried channels   /   0"),"the channel counter clears on carrier loss");
            check(!at(4).online() && "Waiting".equals(Blocks.state(world,x+4,y,z)) && at(4).channelLoad()==0
                && at(4).channels()==9 && at(4).channelsTo(at(5))==0,
                "powered radio waits and no cable traffic is billed for the nine requested channels");
            check(handle.insert(GOLD,true)==0 && handle.insert(GOLD,false)==0
                && ItemStack.isEmpty(handle.extract(9,GOLD::isStackableWith,false)) && has(-1,9),
                "a retained outlet cannot spend or deposit after channel loss");
            check(oldTank.insert("Water",250,false)==0 && port(9).insert(GOLD,true)==9 && at(9).fluidPort(UP).insert("Water",250,true)==250,
                "newly resolved local slots remain available while stale item and fluid routes reject payment");
            test.place(x+4,y,z+1,"air",UP);
            test.when(()->at(9).online(),100,()->{
                check(at(0).channels()==8 && at(8).online() && at(9).online() && at(-1).channels()==3
                    && has(9,9) && has(2,0),"freeing the ninth channel reconnects without retuning either end");
                check(at(4).online() && "Broadcast".equals(Blocks.state(world,x+4,y,z)),
                    "the radio recovers after the overload clears");
                light();
            });
        });
    }

    private void light() {
        int initial=at(23).signal();
        put(12,1,0,"Radiant_Glass");
        test.when(()->at(23).signal()==15,80,()->{
            check(initial<15 && at(23).signal()==15 && "Glow15".equals(Blocks.state(world,x+23,y,z)),
                "adding a lamp makes the remote housing emit full light from "+initial);
            test.place(x+12,y+1,z,"air",UP);
            // The initial section may still be awaiting propagated sky light.
            // Match the *current* ambient at the now-empty input and its model.
            test.when(()->{
                var current=LightReading.at(world,x+12,y+1,z);
                return at(23).online() && current.source()==0 && current.level()<15 && at(23).signal()==current.level();
            },120,()->{
                var current=LightReading.at(world,x+12,y+1,z);
                int level=at(23).signal();
                String expected=level==0 ? "Receive_Light_Tunnel" : "Glow"+level;
                check(at(23).online() && current.source()==0 && level<15 && level==Math.max(current.sky(),current.spread())
                    && expected.equals(Blocks.state(world,x+23,y,z)),
                    "the light receiver returns to ambient after source removal ("+level+" vs "+current+")");
            });
        });
    }
}
