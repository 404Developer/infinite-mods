package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** Each lane only knows one processing pattern. Furnace fuel is external to
 * the order and may arrive after the single bill has been dispatched. */
record LatticeSmeltingTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final List<String> LINE=List.of("Creative_Energy_Cell","Drive","Pattern_Terminal",
        "Crafting_Storage_1K","Pattern_Provider");
    private static ItemStack item(String id) { return new ItemStack("Lattice_"+id); }

    void run() {
        var feed=List.of("Prism_Dust","Sky_Dust","Sky_Stone");
        var outputs=List.of("Silicon","Sky_Stone","Smooth_Sky_Stone");
        for (int i=0;i<feed.size();i++) {
            var raw=item(feed.get(i));
            var out=item(outputs.get(i));
            test.expect(Airing.BLASTING.result(raw).equals(List.of(out)),"Lattice furnace • Kinetic blasting "+out.getItemId());
            for (boolean electric:new boolean[]{false,true}) new Lane(x+8*i,z+(electric ? 5 : 0),raw,out,electric).build();
        }
    }

    private final class Lane {
        final int a,b;
        final ItemStack input,output;
        final boolean electric;
        final String machine;
        Lane(int a,int b,ItemStack raw,ItemStack product,boolean electric) {
            this.a=a;
            this.b=b;
            input=raw;
            output=product;
            this.electric=electric;
            machine=electric ? "Circuitry_Powered_Furnace" : "Bench_Furnace";
        }

        private boolean check(boolean ok,String msg) {
            return test.expect(ok,"Lattice furnace • "+machine+" "+output.getItemId()+" "+msg);
        }
        private Device at(int offset) { return Device.at(world,a+offset,y,b); }
        private long stored(ItemStack key) {
            try (var tx=at(1).beginCellTransaction()) { return tx.count(key); }
        }

        private void build() {
            for (int i=0;i<LINE.size();i++) test.place(a+i,y,b,"Lattice_"+LINE.get(i),UP);
            // The native furnace occupies its own block and the one west of it.
            for (int i=3;i<=4;i++) test.place(a+i,y-1,b+1,"Rock_Stone",UP);
            test.place(a+4,y,b+1,machine,UP);
            if (electric) test.place(a+4,y+1,b+1,"Circuitry_Heating_Coil",UP);
            test.later(12,()->{
                at(1).bays().setItemStackForSlot(ZERO,item("Item_Cell_1K"),false);
                at(1).changed();
                at(4).configure(SOUTH,null,6,0);
            });
            test.later(3*world.getTps(),this::start);
        }

        private void start() {
            if (!check(Assemblies.isReady(world,a+4,y,b+1) && ItemLookup.find(world,a+4,y,b+1,NORTH)!=null,
                    "working north face")) return;
            var recipe=MachineRecipes.find("Furnace",input);
            if (!check(recipe!=null && recipe.getTimeSeconds()==10 && MachineRecipes.possible(recipe).equals(List.of(output)),
                    "single registered result")) return;
            at(2).bays().setItemStackForSlot(ZERO,item("Blank_Pattern"),false);
            if (!check(Crafting.encode(at(2),recipe.getId()) && at(2).result().getItemStack(ZERO).getItemId().equals("Lattice_Processing_Pattern")
                && Containers.move(at(2).result(),ZERO,at(4).bays(),ZERO,1)==1,"encode and install smelting pattern")) return;
            at(4).changed();
            at(2).changed();
            try (var tx=at(1).beginCellTransaction()) {
                if (!check(tx.insert(input,2)==2 && tx.commit(),"two ingredients in the cell")) return;
            }
            String reply=Crafting.request(at(2),recipe.getId(),1);
            if (!check(reply.startsWith("Queued"),"queue one ("+reply+")")) return;
            test.later(3*world.getTps(),()->{
                check(stored(input)==1 && stored(output)==0 && at(3).awaiting(output)==1,
                    "unpowered furnace holds one delivery ["+at(3).status()+"]");
                if (electric) {
                    var socket=EnergyLookup.find(world,a+4,y,b+1,EAST);
                    if (!check(socket!=null && socket.insert(10000,true)==256 && socket.getAmount()==0,
                            "256 E per transfer with no preview debit")) return;
                    // A five-second powered smelt is 100 steps at 32 E. Respect
                    // the stock socket's 256 E limit on every transfer.
                    long[] supplied={0};
                    for (int i=0;i<13;i++) test.later(i*3+1,()->supplied[0]+=socket.insert(3200-supplied[0],false));
                    test.later(9*world.getTps(),()->check(supplied[0]==3200 && socket.getAmount()==0,
                        "spent exactly 3200 E over one powered smelt ("+supplied[0]+", left "+socket.getAmount()+")"));
                } else {
                    var fuel=ItemLookup.find(world,a+4,y,b+1,EAST);
                    check(fuel!=null && fuel.insert(new ItemStack("Ingredient_Charcoal",2),false)==2,
                        "accept charcoal after delivery");
                }
                test.later(14*world.getTps(),()->check(stored(input)==1 && stored(output)==1
                    && at(3).pending()==0 && at(3).awaiting(output)==0,
                    "smelt and collect one "+recipe.getId()+" ["+at(3).status()+"]"));
            });
        }
    }
}
