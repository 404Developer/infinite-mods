package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PatternDispatch;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.lattice.PatternDispatch.Result.*;

/** A full block can separate two powered subnets on the selected output side.
 * Test the original connection in both directions before and after a shipment. */
record LatticeDirectionTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"), GOLD=new ItemStack("Ingredient_Bar_Gold");
    private static final short ZERO=0;

    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice direction • "+msg); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private Device provider() { return at(3); }
    private boolean split() {
        return provider().online() && at(4).online() && provider().channelsTo(at(4))==-1 && at(4).channelsTo(provider())==-1;
    }
    private boolean joined() {
        return provider().online() && at(4).online() && provider().channelsTo(at(4))>=0 && at(4).channelsTo(provider())>=0;
    }
    private long count(int i,ItemStack key) {
        try (var cells=at(i).beginCellTransaction()) { return cells.count(key); }
    }

    void run(boolean resume) {
        if (!resume) {
            var row=List.of("Creative_Energy_Cell","Drive","Pattern_Terminal","Pattern_Provider","Interface","Drive","Creative_Energy_Cell");
            for (int i=0;i<row.size();i++) test.place(x+i,y,z,"Lattice_"+row.get(i),UP);
        }
        test.later(25,()->{
            if (resume) {
                check(split() && count(1,GOLD)==6 && count(5,GOLD)==0 && count(5,IRON)==2,
                    "saved output still separates the two drives");
                return;
            }
            if (!check(joined() && PatternDispatch.outputSide(provider())==null,"new block links every side")) return;
            for (int i:new int[]{1,5}) {
                at(i).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
                at(i).changed();
            }
            var encoder=at(2);
            encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
            check(Crafting.encodeProcess(encoder,List.of(IRON.withQuantity(2)),List.of(GOLD.withQuantity(6)))
                && Containers.move(encoder.result(),ZERO,provider().bays(),ZERO,1)==1,"install test shipment");
            var d=provider();
            boolean turns=true;
            for (var face:Direction.ALL) {
                turns &= PatternDispatch.turn(d,face) && PatternDispatch.outputSide(d)==face.opposite()
                    && PatternDispatch.turn(d,face) && PatternDispatch.outputSide(d)==face
                    && PatternDispatch.turn(d,face) && PatternDispatch.outputSide(d)==null;
            }
            check(turns,"wrench all six axes through the opposite, near and all-sides settings");
            check(PatternDispatch.turn(d,WEST) && PatternDispatch.turn(d,UP)
                && PatternDispatch.outputSide(d)==SOUTH && PatternDispatch.turn(d,DOWN)
                && PatternDispatch.outputSide(d)==EAST,"turn the output on a side face and reverse the turn");
            provider().configure(EAST,null,6,0);
            check(!provider().online() && !at(4).online(),"retire both old views when the face changes");
            test.later(16,this::send);
        });
    }

    private void send() {
        if (!check(split(),"east outlet separates the target grid")) return;
        try (var cells=at(1).beginCellTransaction()) {
            check(cells.insert(IRON,2)==2 && cells.commit(),"supply exactly one batch");
        }
        check(count(5,IRON)==0 && PatternDispatch.send(provider(),0,true)==READY
                && count(1,IRON)==2 && count(5,IRON)==0,"preview does not share storage");
        check(PatternDispatch.send(provider(),0,false)==SENT && count(1,IRON)==0 && count(5,IRON)==2,
            "send both bars across the isolated Interface");
        int accepted=0;
        for (var side:Direction.ALL) accepted+=provider().port(side).insert(GOLD,false);
        check(accepted==6 && provider().returnSlotsUsed()==1 && count(1,GOLD)==0 && count(5,GOLD)==0
            && PatternDispatch.lock(provider())==PatternDispatch.Lock.PRIMARY,
            "all six faces accept returns and keep the lock until storage receives them");
        test.when(()->PatternDispatch.lock(provider())==PatternDispatch.Lock.OPEN,60,this::reconnect);
    }

    private void reconnect() {
        check(split() && count(1,GOLD)==6 && count(5,GOLD)==0 && provider().returnSlotsUsed()==0
            && PatternDispatch.lock(provider())==PatternDispatch.Lock.OPEN,"deliver all six returns to source storage only");
        provider().access(0,true);
        test.later(16,()->{
            check(joined() && count(5,GOLD)==6 && count(1,IRON)==2,"All sides reconnects with the same last direction");
            provider().access(0,false);
            test.later(16,()->check(split() && count(5,GOLD)==0 && count(1,IRON)==0,
                "reselecting the outlet restores isolation"));
        });
    }
}
