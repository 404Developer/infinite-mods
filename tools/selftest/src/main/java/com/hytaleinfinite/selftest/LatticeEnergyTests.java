package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Engraving;

/** No internal generators or shared batteries. Each endpoint must be able to
 * start alone on a real external transfer through the same API as Circuitry. */
record LatticeEnergyTests(SelfTest test,World world,int x,int y,int z) {
    private static final String[] TYPES={"Energy_Acceptor","Smart_Cable","Controller","Inscriber","Cell_Chest","Charger","Growth_Accelerator"};
    private int column(int i) { return x+2*i; }
    private Device node(int i) { return Device.at(world,column(i),y,z); }
    private EnergyStorage socket(int i) { return EnergyLookup.find(world,column(i),y,z,Direction.DOWN); }
    private void check(boolean ok,String text) { test.expect(ok,"Lattice external energy • "+text); }
    private boolean powered() { return "Powered".equals(Blocks.state(world,column(6),y,z)); }
    private boolean product(int i,String id) {
        var out=node(i).result().getItemStack((short)0);
        return !ItemStack.isEmpty(out) && out.getQuantity()==1 && out.getItemId().equals("Lattice_"+id);
    }

    void build() {
        for (int i=0;i<TYPES.length;i++) test.place(column(i),y,z,"Lattice_"+TYPES[i],Direction.UP);
        test.later(10,()->{
            node(1).bays().setItemStackForSlot((short)Direction.DOWN.ordinal(),new ItemStack("Lattice_Energy_Acceptor"),false);
            node(1).changed();
        });
        test.place(column(7),y,z,"Lattice_Inscriber",Direction.UP);
        test.later(47,this::power);
        test.later(47+world.getTps()*6,()->{
            test.place(column(5),y+1,z,"Lattice_Terminal",Direction.UP);
            test.place(column(6),y+1,z,"Lattice_Energy_Acceptor",Direction.UP);
            test.later(20,()->{
                var peer=Device.at(world,column(5),y+1,z);
                check(node(5).online() && node(5).networkStatus().startsWith("Local power")
                    && !peer.online() && peer.networkStatus().startsWith("Offline") && peer.networkEnergy().extract(1,false)==0,
                    "private charger remains live without waking a connected terminal");
                var inlet=EnergyLookup.find(world,column(6),y+1,z,Direction.UP);
                check(inlet.insert(5000,false)==5000 && socket(6).getAmount()==0,"feed the empty accelerator via an acceptor");
                var source=node(6).networkEnergy();
                test.when(()->source.getAmount()<5000,35,()->check(source.getAmount()==4968,
                    "accelerator with no mineral consumes 32 E ("+source.getAmount()+" left)"));
                test.later(20,()->{
                    check(node(6).online() && powered() && socket(6).getAmount()==0,
                        "empty accelerator falls back to grid power");
                    check(socket(6).insert(143,false)==143,"local deposit while the network supplies power");
                    test.when(()->socket(6).getAmount()!=143,2*world.getTps(),()->{
                        check(socket(6).getAmount()==63 && node(6).online(),
                            "a ten-tick pulse draws 80 E locally even with no mineral");
                        test.when(()->socket(6).getAmount()==0,2*world.getTps(),()->
                            check(socket(6).getAmount()==0 && node(6).online(),"next pulse drains 63 E without backfeed"));
                    });
                });
            });
        });
    }

    void beforeSave() {
        // The external supply may run dry while other worlds are still generating.
        // Refill the grid, leaving the machine's private socket untouched.
        var grid=node(6).networkEnergy();
        long before=grid.getAmount();
        grid.insert(5000,false);
        check(grid.getAmount()>=5000 && socket(6).getAmount()==0,
            "save with grid reserve "+before+" -> "+grid.getAmount()+" E and an empty socket");
    }

    void restart() {
        check(socket(6).getAmount()==0 && node(6).online() && !node(6).networkStatus().startsWith("Local power"),
            "the emptied socket stays separate from the powered network after restart ("
                +node(6).networkEnergy().getAmount()+" E grid / "+socket(6).getAmount()+" E socket / "+node(6).networkStatus()+")");
        check(node(5).networkStatus().startsWith("Local power") && !Device.at(world,column(5),y+1,z).online(),
            "restored local charger and offline terminal show different power states");
    }

    private void power() {
        var sample=new com.hytaleinfinite.lattice.Power();
        check(sample.insertForgeEnergy(1,true)==1 && sample.insertForgeEnergy(1,false)==1 && sample.getAmount()==0,
            "one FE is a half-unit and preview never adds a second half");
        var clone=sample.clone();
        check(clone.insertForgeEnergy(1,false)==1 && clone.getAmount()==1 && sample.getAmount()==0,
            "copied socket carries its paid half independently");
        long limit=2*sample.getCapacity()-1;
        check(sample.insertForgeEnergy(Long.MAX_VALUE,true)==limit && sample.insertForgeEnergy(Long.MAX_VALUE,false)==limit
            && sample.getAmount()==sample.getCapacity() && sample.insertForgeEnergy(1,false)==0,
            "FE preview and commit respect fractional headroom and capacity");
        toolChange();
        check(!powered() && !node(6).online(),"an unpowered growth accelerator starts with dark coils");
        var press=ItemLookup.find(world,column(3),y,z,Direction.NORTH);
        var charger=ItemLookup.find(world,column(5),y,z,Direction.NORTH);
        check(press.insert(new ItemStack("Lattice_Silicon_Press"),false)==1 && press.insert(new ItemStack("Lattice_Silicon"),false)==1
            && charger.insert(new ItemStack("Lattice_Prism"),false)==1,"press and charger accept idle inputs");
        node(4).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        node(4).changed();
        node(4).configure(Direction.UP,null,0,1);
        for (int i=0;i<TYPES.length;i++) {
            var socket=socket(i);
            long supply=i==6 ? 91 : 3000;
            check(socket!=null && socket.getAmount()==0 && !socket.canExtract() && socket.insert(supply,true)==supply
                && socket.getAmount()==0 && socket.insert(supply,false)==supply && socket.getAmount()==supply
                && socket.extract(1,false)==0,TYPES[i]+" supports preview then payment with no backfeed");
        }
        test.when(this::powered,world.getTps(),()->check(powered() && node(6).online() && node(6).networkEnergy().getAmount()==0
            && socket(6).getAmount()>0,"powered coils follow the actual power state"));
        // Check the isolated sockets before the timed connection at six
        // seconds, even when the random crystal conversion takes longer.
        test.later(3*world.getTps(),()->{
            for (int i=0;i<TYPES.length;i++) {
                var network=node(i).networkEnergy();
                if (i<3) check(network.getAmount()>0,TYPES[i]+" supplies the grid");
                else check(network.getAmount()==0 && network.extract(1000,false)==0 && (i==6 || socket(i).getAmount()>0),
                    TYPES[i]+" keeps direct energy off the grid");
            }
        });
        test.when(()->product(3,"Silicon_Print") && product(5,"Charged_Prism"),world.getTps()*70,this::verify);
        test.later(5*world.getTps(),()->check(!powered() && !node(6).online() && socket(6).getAmount()==0,
            "coils go dark again when the socket runs dry"));
    }

    private void toolChange() {
        var machine=node(7);
        var press=machine.port(Direction.NORTH);
        var plate=Engraving.press("Specimen");
        var blank=new ItemStack("Lattice_Silicon");
        var die=new ItemStack("Lattice_Silicon_Press");
        socket(7).insert(900,false);
        check(press.insert(die,false)==1 && press.insert(blank,false)==1,"start an independent print");
        test.when(()->machine.processingSteps()>0,world.getTps()*2,()->{
            int paid=machine.processingSteps();
            check(paid>0 && paid<5 && press.insert(plate,true)==0 && machine.processingSteps()==paid
                && ItemStack.isEmpty(machine.bays().getItemStack((short)2)),"a tooling preview preserves paid progress");
            check(press.insert(plate,false)==0 && machine.processingSteps()==paid && machine.result().isEmpty(),
                "an incompatible plate cannot interrupt paid work");
            machine.configure(Direction.DOWN,null,0,1);
            var bottom=machine.port(Direction.DOWN);
            var tooling=machine.port(Direction.UP);
            check(die.equals(tooling.extract(1,s->true,false)) && machine.processingSteps()==0
                && bottom.insert(plate,false)==1 && plate.equals(bottom.extract(1,s->true,false))
                && tooling.insert(die,false)==1,"replace the old die before fitting and retrieving the exact engraved plate");
            test.when(()->machine.processingSteps()>0,world.getTps(),()->{
                int restarted=machine.processingSteps();
                var top=machine.port(Direction.UP);
                check(restarted==2 && die.equals(top.extract(1,s->true,true)) && machine.processingSteps()==restarted,
                    "the restored print starts on its first paid tick and a simulated removal leaves it alone");
                check(die.equals(top.extract(1,s->true,false)) && machine.processingSteps()==0 && machine.result().isEmpty()
                    && blank.equals(machine.bays().getItemStack((short)1)),"taking away the die resets the new operation and leaves its input");
            });
        });
    }

    private void verify() {
        for (int i=0;i<6;i++) check(node(i).online() && (i<2 ? socket(i).getAmount()==3000 : socket(i).getAmount()<3000) && socket(i).getAmount()>0,
            TYPES[i]+" runs from its own socket");
        check(product(3,"Silicon_Print") && node(3).bays().getItemStack((short)0).getItemId().endsWith("_Press"),
            "the press survives printing one silicon");
        check(product(5,"Charged_Prism") && node(5).bays().isEmpty(),"one charged crystal from an isolated charger");
        var chest=ItemLookup.find(world,column(4),y,z,Direction.UP);
        var ingot=new ItemStack("Ingredient_Bar_Copper",7);
        check(chest.insert(ingot,false)==7 && ingot.equals(chest.extract(7,ingot::isStackableWith,false)),
            "the isolated chest runs its cartridge and terminal from imported power");
    }
}
