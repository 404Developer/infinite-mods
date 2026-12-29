package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Engraving;

import static com.hytaleinfinite.api.world.Direction.*;

/** The idle reference has identical grid demand. Only the work pulses are
 * different. The last two machines lose power on opposite sides of contact. */
record LatticePressTests(SelfTest test,World world,int x,int y,int z) {
    private static final short FIRST=0, SECOND=1;
    private static final String[] LABELS={"Silicon","Logic","Engineering","Calculation","Silicon"};
    private static final String[] STOCK={"Lattice_Silicon","Ingredient_Bar_Gold","Ingredient_Bar_Iron","Lattice_Prism","Lattice_Silicon"};
    private static final int[] ENERGY={2020,2010,2050,2100,2500};
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Copper");
    private Device press(int i) { return Device.at(world,x+2*i,y,z); }
    private EnergyStorage energy(int i) { return EnergyLookup.find(world,x+2*i,y,z,UP); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice press • "+msg); }
    private ItemStack result(int i) { return press(i).result().getItemStack(FIRST); }
    private ItemStack die(int i) { return new ItemStack("Lattice_"+LABELS[i]+"_Press"); }
    private String state(int i) { return Blocks.state(world,x+2*i,y,z); }

    static void speed(Device d,int n) {
        for (short i=0;i<n;i++) d.card().setItemStackForSlot(i,new ItemStack("Lattice_Speed_Card"),false);
        d.changed();
    }

    void run(boolean resume) {
        for (var name:new String[]{"Run","Press","Strike"}) {
            check(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Lattice_Inscriber_"+name,-1)>=0,
                "registered positional sound for "+name);
        }
        if (!resume) {
            for (int i=0;i<10;i++) test.place(x+i*2,y,z,"Lattice_Inscriber",UP);
            test.place(x+16,y+1,z,"Lattice_Sky_Stone_Chest",UP);
            test.place(x+16,y-1,z,"Lattice_Creative_Energy_Cell",UP);
            for (int i=0;i<9;i++) {
                test.place(x+i*2,y,z+3,"Lattice_Inscriber",UP);
                if (i>=4) test.place(x+i*2,y-1,z+3,"Lattice_Creative_Energy_Cell",UP);
            }
        }
        test.later(21,()->test.when(()->press(7)!=null && energy(7)!=null && press(7).networkEnergy().getCapacity()>0,90,()->{
            if (resume) {
                for (int i=6;i<8;i++) restore(i);
                return;
            }
            for (int i=0;i<4;i++) reverse(i);
            for (int i=0;i<5;i++) batch(i);
            push();
            interrupt();
            for (int i=0;i<8;i++) {
                var d=press(i);
                if (!check(d!=null && d.card().getCapacity()==4 && energy(i).insert(4000,false)==4000,
                        "four real sockets and independent 4000 E supply for machine "+i)) return;
                if (i<5) print(i);
                if (i>5) name(i);
            }
        }));
    }
    private void print(int i) {
        var d=press(i);
        speed(d,i);
        var material=new ItemStack(STOCK[i]);
        d.configure(DOWN,null,0,1);
        var face=i%2==0 ? UP : DOWN;
        check(d.port(face).insert(die(i),false)==1 && d.port(EAST).insert(material,false)==1,
            "fit "+LABELS[i]+" on "+face+" with "+i+" Speed Cards");
        test.when(()->d.pressStroke()>0,world.getTps()*7,()->{
            long cost=energy(5).getAmount()-energy(i).getAmount();
            check(d.pressStroke()>0 && d.pressStroke()<9 && cost==ENERGY[i] && state(i).equals("Pressing")
                && ItemStack.isEmpty(result(i)) && material.equals(d.bays().getItemStack(SECOND))
                && ItemStack.isEmpty(d.port(face).extract(1,s->true,false)) && d.port(EAST).insert(material,true)==0,
                "speed "+i+" spends "+cost+" E and closes the inputs until the head returns (phase "+d.pressStroke()+", "+state(i)+")");
            test.when(()->d.pressStroke()>=9,world.getTps(),()->{
                var expected=new ItemStack("Lattice_"+LABELS[i]+"_Print");
                check(expected.equals(result(i)) && ItemStack.isEmpty(d.bays().getItemStack(SECOND))
                    && die(i).equals(d.bays().getItemStack((short)(face==UP ? 0 : 2)))
                    && expected.equals(d.port(EAST).extract(1,s->true,true))
                    && ItemStack.isEmpty(d.port(face).extract(1,s->true,true)),
                    "strike "+i+" exposes the result while the die is still locked");
                test.when(()->d.pressStroke()==0,world.getTps(),()->check(!state(i).equals("Pressing")
                    && expected.equals(d.port(EAST).extract(10,s->true,false)) && d.result().isEmpty()
                    && energy(5).getAmount()-energy(i).getAmount()==ENERGY[i],"one product after retraction "+i));
            });
        });
    }
    private void batch(int i) {
        var d=Device.at(world,x+8+i*2,y,z+3);
        var label=i==4 ? "named iron" : LABELS[i];
        var top=i==4 ? Engraving.press("Spare parts") : die(i);
        var pair=new ItemStack(i==4 ? "Ingredient_Bar_Iron" : STOCK[i],2);
        speed(d,d.card().getCapacity());
        d.configure(DOWN,null,0,1);
        check(d.port(UP).insert(top,false)==1 && d.port(EAST).insert(pair,false)==2,
            "load a pair into the "+label+" press");
        test.when(()->d.pressStroke()==0 && !d.result().isEmpty() && d.result().getItemStack(FIRST).getQuantity()==2,
            world.getTps()*7,()->{
                var out=d.result().getItemStack(FIRST);
                var name=ItemStack.isEmpty(out) ? null : out.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
                check(!ItemStack.isEmpty(out) && out.getQuantity()==2 && d.pressStroke()==0
                    && (i==4 ? out.getItemId().equals(pair.getItemId()) && name!=null && name.getName()!=null
                        && "Spare parts".equals(name.getName().getRawText()) : out.equals(new ItemStack("Lattice_"+label+"_Print",2)))
                    && top.equals(d.bays().getItemStack(FIRST)) && ItemStack.isEmpty(d.bays().getItemStack(SECOND))
                    && ItemStack.isEmpty(d.bays().getItemStack((short)2)),
                    "two "+label+" outputs with the exact top die and empty middle and bottom");
            });
    }

    private void reverse(int i) {
        var d=Device.at(world,x+i*2,y,z+3);
        speed(d,4);
        var face=i%2==0 ? DOWN : UP;
        d.configure(DOWN,null,0,1);
        var socket=EnergyLookup.find(world,x+i*2,y,z+3,UP);
        if (!check(socket.insert(4000,false)==4000 && d.port(face).insert(die(i),false)==1
            && d.port(WEST).insert(new ItemStack(STOCK[i]),false)==1,"reverse "+LABELS[i]+" with tool on "+face)) return;
        test.when(()->d.pressStroke()>=9,world.getTps()*3,()->{
            var print=new ItemStack("Lattice_"+LABELS[i]+"_Print");
            var product=d.port(SOUTH).extract(20,s->true,false);
            check(d.pressStroke()>=9 && print.equals(product) && d.result().isEmpty()
                && ItemStack.isEmpty(d.port(face).extract(1,s->true,false))
                && d.port(WEST).insert(new ItemStack(STOCK[i]),false)==0,
                "withdraw "+LABELS[i]+" while retracting, still holding tool and stock ports shut");
            test.when(()->d.pressStroke()==0,world.getTps(),()->check(d.result().isEmpty()
                && die(i).equals(d.port(face).extract(1,s->true,false)) && d.bays().isEmpty(),
                "recover "+LABELS[i]+" tooling after the stroke without a second print"));
        });
    }
    private void push() {
        var d=press(8);
        speed(d,4);
        d.configure(DOWN,null,0,1);
        d.eject(true);
        var plate=Engraving.press("Two bars");
        var above=ItemLookup.find(world,x+16,y+1,z,DOWN);
        if (!check(d.port(UP).insert(plate,false)==1 && d.port(WEST).insert(BAR.withQuantity(2),false)==2,
            "place two bars below a tooling port and an empty receiver")) return;
        test.when(()->!ItemStack.isEmpty(result(8)) && result(8).getQuantity()==2 && d.pressStroke()==0,world.getTps()*4,()->{
            var pair=result(8);
            if (!check(pair!=null && !BAR.isStackableWith(pair) && pair.getQuantity()==2
                && ItemStack.isEmpty(above.extract(10,s->true,true)) && plate.equals(d.bays().getItemStack(FIRST))
                && ItemStack.isEmpty(d.bays().getItemStack(SECOND)),"two named bars cannot eject through the tooling port")) return;
            d.configure(DOWN,null,0,0);
            test.when(()->d.result().isEmpty(),world.getTps(),()->check(pair.equals(above.extract(10,s->true,false))
                && plate.equals(d.bays().getItemStack(FIRST)),"combined ports let exactly two named bars out through the top"));
        });
    }
    private void interrupt() {
        var d=press(9);
        speed(d,4);
        if (!check(energy(9).insert(4000,false)==4000 && d.port(NORTH).insert(die(0),false)==1
            && d.port(NORTH).insert(new ItemStack(STOCK[0]),false)==1,"prepare external tooling removal")) return;
        test.when(()->d.pressStroke()>0,world.getTps()*3,()->{
            d.bays().removeItemStackFromSlot(FIRST,1);
            d.changed();
            check(d.pressStroke()==0 && d.processingSteps()==0 && !state(9).equals("Pressing")
                && d.result().isEmpty() && new ItemStack(STOCK[0]).equals(d.bays().getItemStack(SECOND)),
                "an external tool removal before contact releases the head and preserves the workpiece");
        });
    }
    // Simulate disconnection at the input. A grid extraction must never
    // remove power from a machine's own working buffer.
    @SuppressWarnings("unchecked")
    private long disconnect(int i) {
        var type=(com.hypixel.hytale.component.ComponentType<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore,
            com.hytaleinfinite.lattice.Power>)com.hypixel.hytale.server.core.universe.world.storage.ChunkStore.REGISTRY
            .getData().getComponentType("LatticeEnergy");
        var ref=com.hypixel.hytale.server.core.modules.block.BlockModule.getBlockEntity(world,x+2*i,y,z);
        long amount=energy(i).getAmount();
        ref.getStore().replaceComponent(ref,type,new com.hytaleinfinite.lattice.Power());
        return amount;
    }

    private void name(int i) {
        var d=press(i);
        speed(d,4);
        var inlet=d.port(SOUTH);
        check(inlet.insert(Engraving.press("Reserve"),false)==1 && inlet.insert(BAR.withQuantity(2),false)==2,
            "start two bars with a reusable name plate "+i);
        test.when(()->d.pressStroke()>=(i==6 ? 1 : 9),world.getTps()*3,()->{
            long remaining=disconnect(i);
            test.later(world.getTps()/2,()->check(!d.online() && remaining>0 && (i==6 ? d.pressStroke()>0 && d.pressStroke()<9
                && ItemStack.isEmpty(result(i)) : d.pressStroke()>=9 && !ItemStack.isEmpty(result(i))),
                "stop "+i+" "+(i==6 ? "before" : "after")+" contact (phase "+d.pressStroke()+")"));
        });
    }
    private void restore(int i) {
        var d=press(i);
        if (!check(!d.online() && (i==6 ? d.pressStroke()>0 && d.pressStroke()<9 : d.pressStroke()>=9)
            && d.bays().getItemStack(SECOND).getQuantity()==(i==6 ? 2 : 1) && ItemStack.isEmpty(result(i))==(i==6)
            && energy(i).insert(80,false)==80,"recover the same half-stroke "+i+" with less than one work payment")) return;
        test.when(()->d.pressStroke()==0 && d.online(),world.getTps()*2,()->{
            var out=d.port(SOUTH).extract(10,s->true,false);
            check(!ItemStack.isEmpty(out) && out.getQuantity()==1 && BAR.getItemId().equals(out.getItemId()) && !BAR.isStackableWith(out)
                && d.result().isEmpty() && BAR.equals(d.bays().getItemStack(SECOND))
                && Engraving.press("Reserve").equals(d.bays().getItemStack(FIRST)),
                "one labelled bar and exactly one untouched bar after restart "+i);
        });
    }
}
