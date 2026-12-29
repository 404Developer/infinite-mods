package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.BlockFrame;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Check both a fresh cable lookup and a connection cached before rotation. */
record LatticePowerFaceTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String detail) { test.expect(ok,"Lattice power faces • "+detail); }
    private Device machine() { return Device.at(world,x,y,z); }
    private Device growth() { return Device.at(world,x+2,y,z); }
    private void rotate(int i,BlockFrame frame) {
        if (!frame.equals(BlockFrame.of(Blocks.rotation(world,x+i,y,z))))
            Blocks.reorient(world,x+i,y,z,frame.rotation());
    }

    void run(boolean resume) {
        if (resume) {
            test.later(30,()->check(isolated() && !growth().online()
                && EnergyLookup.find(world,x,y,z,DOWN)==null && EnergyLookup.find(world,x+2,y,z,DOWN)==null,
                "closed faces still isolate both cells on restart"));
            return;
        }
        test.place(x,y,z,"Lattice_Charger",UP);
        test.place(x+2,y,z,"Lattice_Growth_Accelerator",UP);
        for (int i:new int[]{0,2}) test.place(x+i,y-1,z,"Lattice_Creative_Energy_Cell",UP);
        test.later(20,()->{
            check(machine().online() && growth().online(),"both lower connections are live");
            test.when(()->EnergyLookup.find(world,x,y,z,DOWN).getAmount()==1600,3*world.getTps(),this::rotateCharged);
        });
    }

    private boolean isolated() {
        var input=EnergyLookup.find(world,x,y,z,UP);
        return machine().networkEnergy().getAmount()==0 && input!=null && input.getAmount()>=800 && machine().online();
    }

    private void rotateCharged() {
        check(EnergyLookup.find(world,x,y,z,DOWN).getAmount()==1600,"fully prepared before rotation");
        sweep(0,"charger",new ItemStack("Lattice_Prism"),1600);
        sweep(2,"growth",null,0);
        var sideways=new BlockFrame(DOWN,EAST);
        rotate(0,sideways);
        rotate(2,sideways);
        test.later(16,()->{
            check(isolated() && !growth().online(),"turning both sockets away leaves only private Charger power");
            var crystal=new ItemStack("Lattice_Prism");
            var feed=ItemLookup.find(world,x,y,z,DOWN);
            check(feed.insert(crystal,false)==1 && ItemStack.isEmpty(feed.extract(1,s->true,true)),
                "the front takes an input and hides it from automation");
            rotate(0,new BlockFrame(EAST,UP));
            rotate(2,new BlockFrame(EAST,DOWN));
            // Like the charge recipe test, allow for independent completion rolls after filling the socket.
            test.when(()->!machine().result().isEmpty(),70*world.getTps(),()->{
                var product=feed.extract(1,s->true,false);
                check(machine().online() && growth().online() && !ItemStack.isEmpty(product)
                    && product.getItemId().equals("Lattice_Charged_Prism") && machine().bays().isEmpty(),
                    "rotating back charges and releases only the finished Prism "+machine().status());
                rotate(0,sideways);
                rotate(2,sideways);
            });
        });
    }

    private boolean wire(boolean connected) {
        int mask=(1<<DOWN.ordinal()) | (connected ? 1<<UP.ordinal() : 0);
        return ("Join"+mask).equals(Blocks.state(world,x,y-1,z))
            && (EnergyLookup.find(world,x,y,z,DOWN)!=null)==connected
            && machine().online()==connected && (machine().networkEnergy().getAmount()>0)==connected;
    }

    // An arm under the press should retract when facing the tray. Item ports
    // still reach the die, workpiece and output, including after a restart.
    void inscriber(boolean resume,Runnable done) {
        var open=new BlockFrame(SOUTH,EAST);
        var closed=new BlockFrame(DOWN,EAST);
        var die=new ItemStack("Lattice_Silicon_Press");
        var part=new ItemStack("Lattice_Silicon");
        var print=new ItemStack("Lattice_Silicon_Print");
        if (resume) {
            test.later(30,()->{
                var output=ItemLookup.find(world,x,y,z,DOWN);
                check(closed.equals(BlockFrame.of(Blocks.rotation(world,x,y,z))) && wire(false)
                    && print.equals(output.extract(1,s->true,false)) && machine().result().isEmpty()
                    && die.equals(machine().port(EAST).extract(1,s->true,true)),
                    "saved press still isolates the cable and releases one print through its front");
                done.run();
            });
            return;
        }
        test.place(x,y,z,"Lattice_Inscriber",UP);
        test.place(x,y-1,z,"Lattice_Smart_Cable",UP);
        test.place(x,y-2,z,"Lattice_Creative_Energy_Cell",UP);
        test.later(20,()->{
            check(wire(true),"cable feeds the bottom of the press");
            sweep(0,"inscriber",part,0);
            var press=machine();
            press.configure(DOWN,null,0,1);
            rotate(0,closed);
            test.later(18,()->{
                check(wire(false),"front-facing cable retracts and cannot power the press");
                var front=ItemLookup.find(world,x,y,z,DOWN);
                var end=ItemLookup.find(world,x,y,z,EAST);
                check(end.insert(die,false)==1 && front.insert(part,false)==1
                    && ItemStack.isEmpty(front.extract(1,s->true,true)),"feed the die from the end and Silicon through the front");
                test.later(30,()->{
                    check(press.processingSteps()==0 && press.pressStroke()==0 && press.result().isEmpty()
                        && part.equals(press.bays().getItemStack((short)1)),"no free work through a disconnected front");
                    rotate(0,open);
                    test.when(()->!press.result().isEmpty() && press.pressStroke()==0,10*world.getTps(),()->{
                        check(wire(true) && print.equals(front.extract(1,s->true,true))
                            && die.equals(end.extract(1,s->true,true)),"rotating away reconnects the arm and prints once");
                        rotate(0,closed);
                        test.later(18,()->{
                            check(wire(false) && print.equals(front.extract(1,s->true,true))
                                && die.equals(end.extract(1,s->true,true)),"isolated tray keeps its print and die");
                            done.run();
                        });
                    });
                });
            });
        });
    }

    private void sweep(int i,String kind,ItemStack feed,long stored) {
        EnergyStorage[] saved=new EnergyStorage[6];
        for (var frame:BlockFrame.all()) {
            rotate(i,frame);
            boolean pass=frame.equals(BlockFrame.of(Blocks.rotation(world,x+i,y,z)));
            for (var face:Direction.ALL) {
                boolean open=feed!=null ? frame.front()!=face : frame.top().axis()==face.axis();
                var p=EnergyLookup.find(world,x+i,y,z,face);
                pass &= (p!=null)==open && EnergyLookup.connects(world,x+i,y,z,face)==open
                    && (EnergyLookup.forWrench(world,x+i,y,z,face)!=null)==open;
                if (p!=null) {
                    pass &= p.insert(3,true)==3 && p.getAmount()==stored;
                    if (saved[face.ordinal()]==null) saved[face.ordinal()]=p;
                }
                var held=saved[face.ordinal()];
                if (held!=null) pass &= held.canInsert()==open && held.insert(3,true)==(open ? 3 : 0);
                if (feed!=null) {
                    var items=ItemLookup.find(world,x+i,y,z,face);
                    pass &= items!=null && items.insert(feed,true)==1;
                }
            }
            check(pass,kind+" "+frame.front()+"/"+frame.top()+" sockets and previews");
        }
    }
}
