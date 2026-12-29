package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** The CPU and its provider share no cable or power with the receiving assembler. */
record LatticePairedTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack PRISM=new ItemStack("Lattice_Prism"), COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack FIBRE=new ItemStack("Lattice_Glass_Fibre");

    void run(boolean resume) {
        new Pair(x,false).run(resume);
        new Pair(x+9,true).run(resume);
    }

    private final class Pair {
        final int origin;
        final boolean flat;
        Pair(int base,boolean part) { origin=base; flat=part; }
        private boolean check(boolean ok,String label) {
            return test.expect(ok,"Lattice paired "+(flat ? "part" : "block")+" • "+label);
        }
        private Device at(int i) { return Device.at(world,origin+i,y,z); }
        private Device cpu() { return at(3); }
        private Device provider() { return flat ? at(4).part(EAST) : at(4); }
        private Device machine() { return at(5); }
        private long count(ItemStack key) {
            try (var cells=at(1).beginCellTransaction()) { return cells.count(key); }
        }
        private String fit(Device d,ItemStack key) {
            var recipe=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
                && key.getItemId().equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
                .findFirst().orElseThrow().getId();
            if (!Crafting.encode(at(2),recipe) || Containers.move(at(2).result(),ZERO,d.bays(),ZERO,1)!=1) return "";
            d.changed();
            at(2).changed();
            return recipe;
        }
        private void run(boolean resume) {
            if (!resume) {
                var row=List.of("Creative_Energy_Cell","Drive","Pattern_Terminal","Crafting_Storage_1K",
                    flat ? "Glass_Cable" : "Pattern_Provider","Assembler","Energy_Cell");
                for (int i=0;i<row.size();i++) test.place(origin+i,y,z,"Lattice_"+row.get(i),UP);
                test.place(origin+2,y+1,z,"Lattice_Pattern_Provider",UP);
                test.later(10,()->{
                    if (flat) {
                        at(4).bays().setItemStackForSlot((short)EAST.ordinal(),new ItemStack("Lattice_Pattern_Provider"));
                        at(4).changed();
                    } else provider().configure(EAST,null,6,0);
                    at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
                    at(1).changed();
                });
            }
            test.later(35,()->{
                if (resume) { restore(); return; }
                machine().networkEnergy().insert(10000,false);
                test.later(16,this::start);
            });
        }

        private void start() {
            if (!check(provider().online() && machine().online() && at(4).channelsTo(machine())<0,
                    "separately powered assembler on the output face")) return;
            at(2).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",2));
            var other=fit(Device.at(world,origin+2,y+1,z),PRISM);
            var id=fit(provider(),FIBRE);
            check(!other.isEmpty() && !id.isEmpty() && Crafting.request(at(2),other,1).equals("Add an assembler"),
                "the unrelated provider cannot borrow this machine");
            try (var t=at(1).beginCellTransaction()) {
                check(t.insert(PRISM,2)==2 && t.insert(COPPER,2)==2 && t.commit(),"store materials for two crafts");
            }
            var request=Crafting.request(at(2),id,2);
            if (!check(request.startsWith("Queued") && cpu().reserved(PRISM)==2,"one shipment fits only the adjacent pattern ("+request+")")) return;
            test.when(()->machine().processingSteps()>=30,100,()->{
                machine().networkEnergy().extract(Long.MAX_VALUE,false);
                check(machine().processingSteps()==30 && machine().bays().isEmpty() && cpu().reserved(PRISM)==1
                    && cpu().reserved(COPPER)==1 && cpu().awaiting(FIBRE)==4 && count(FIBRE)==0,
                    "one unfitted batch stops at 30 percent without publishing products");
                if (flat) check(Crafting.cancelJob(cpu()) && cpu().pending()==0 && cpu().awaiting(FIBRE)==0
                    && count(PRISM)==1 && count(COPPER)==1,"release CPU and refund only the unstarted batch");
            });
        }

        private void restore() {
            if (!check(!machine().online() && machine().processingSteps()==30 && cpu().awaiting(FIBRE)==(flat ? 0 : 4)
                && cpu().pending()==(flat ? 0 : 2) && cpu().reserved(PRISM)==(flat ? 0 : 1),
                "restore exactly one paid batch and its destination")) return;
            machine().networkEnergy().insert(10000,false);
            test.when(()->cpu().pending()==0 && count(FIBRE)>0,130,()->{
                if (check(cpu().pending()==0 && machine().processingSteps()==0
                && count(FIBRE)==(flat ? 4 : 8) && count(COPPER)==(flat ? 1 : 0) && count(PRISM)==(flat ? 1 : 0)
                && provider().returnSlotsUsed()==0 && machine().bays().isEmpty() && machine().result().isEmpty()
                && machine().craftingGrid().isEmpty() && at(4).channelsTo(machine())<0,
                "isolated receipts balance both machines and all unused materials")) test.later(4,this::interrupt);
            });
        }

        private void interrupt() {
            int n=flat ? 1 : 2;
            try (var t=at(1).beginCellTransaction()) {
                check(t.insert(COPPER,n)==n && t.insert(PRISM,n)==n && t.commit(),"supply two more batches");
            }
            var id=Crafting.ordersFor(at(2),FIBRE).getFirst();
            if (!check(Crafting.request(at(2),id,2).startsWith("Queued"),"order before machine replacement")) return;
            test.when(()->machine().processingSteps()>=30,80,()->{
                if (!check(machine().processingSteps()==30 && cpu().reserved(PRISM)==1,"one paid shipment in progress")) return;
                if (!flat) { dismantle(); return; }
                // Remove the return path while the assembler still has power.
                at(4).bays().clear();
                at(4).changed();
                test.later(28,()->{
                    check(machine().processingSteps()==0 && machine().status().contains("Waiting for provider")
                        && count(FIBRE)==4 && cpu().awaiting(FIBRE)==4,"hold the completed product without a provider");
                    dismantle();
                });
            });
        }

        private void dismantle() {
            var drops=new ArrayList<ItemStack>();
            ScatterOnBreak.collect(world,BlockPos.pack(origin+5,y,z),()->Blocks.place(world,origin+5,y,z,"air",UP),drops::add);
            test.place(origin+5,y,z,"Lattice_Assembler",UP);
            check(flat ? drops.equals(List.of(FIBRE.withQuantity(4))) :
                drops.size()==2 && drops.containsAll(List.of(PRISM,COPPER)),
                "replacement drops only "+(flat ? "the completed product" : "the unprocessed ingredients")+" "+drops);
            test.when(()->cpu().pending()==0 && count(COPPER)==1,70,()->check(cpu().pending()==0
                && count(COPPER)==1 && count(PRISM)==1 && count(FIBRE)==(flat ? 4 : 8)
                && cpu().awaiting(FIBRE)==0 && machine().processingSteps()==0,
                "an empty replacement retires the receipt and returns only queued stock"));
        }
    }
}
