package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.CraftingEstimate;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PatternDispatch;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Observe which copy really supplied the craft via its wait-after-send lock. */
record LatticeAssemblyTurnTests(SelfTest test,World world,int x,int y,int z,boolean shared) {
    private static final short ZERO=0;
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper"),PRISM=new ItemStack("Lattice_Prism");
    private static final ItemStack FIBRE=new ItemStack("Lattice_Glass_Fibre");
    private static final int[] EXPECTED={0,1,2,1,2,0,0,2,0,1};
    private boolean check(boolean ok,String message) {
        return test.expect(ok,"Lattice assembly turns • "+(shared?"shared ":"isolated ")+message);
    }
    private Device at(int dx,int dz) {return Device.at(world,x+dx,y,z+dz);}
    private Device supplier(int i) {return at(i-1,1);}
    private void arm(int i) {
        var side=shared ? null : SOUTH;
        supplier(i).configure(side,null,0,0);
        supplier(i).configure(side,null,5,0);
    }
    private boolean put(int dx,int dz,String kind) {
        if (Blocks.place(world,x+dx,y,z+dz,"Lattice_"+kind,UP)) return true;
        return check(false,"could not place "+kind+" at "+dx+","+dz+" / "+Blocks.type(world,x+dx,y,z+dz));
    }
    private boolean settled(int n) {
        if (at(0,0).pending()!=0) return false;
        try (var cells=at(-1,0).beginCellTransaction()) {
            return cells.count(FIBRE)==4*n && cells.count(PRISM)==0 && cells.count(COPPER)==0;
        }
    }
    void run(Runnable done) {
        boolean built=put(-2,0,"Creative_Energy_Cell") && put(-1,0,"Drive") && put(0,0,"Crafting_Storage_4K")
            && put(1,0,"Interface") && put(2,0,"Pattern_Terminal");
        if (shared) built&=put(0,-1,"Assembler");
        for (int i=-1;i<=1;i++) {
            built&=put(i,1,"Pattern_Provider");
            if (!shared) built&=put(i,2,"Assembler") && put(i,3,"Creative_Energy_Cell");
        }
        if (!check(built,"three providers")) {done.run();return;}
        at(-1,0).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
        at(-1,0).changed();
        at(1,0).configure(UP,null,0,0);
        for (int i=0;i<3;i++) {
            supplier(i).priority(3-i);
            arm(i);
        }
        test.when(()->at(2,0).online() && supplier(2).online() && at(0,shared?-1:2).online(),200,()->{
            String recipe=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
                && FIBRE.getItemId().equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
                .findFirst().orElseThrow().getId();
            var writer=at(2,0);
            writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
            if (!check(Crafting.encode(writer,recipe),"encode glass fibre")) {done.run();return;}
            var paper=writer.result().getItemStack(ZERO);
            writer.result().clear();
            writer.changed();
            for (int i=0;i<3;i++) {
                supplier(i).bays().setItemStackForSlot(ZERO,paper,false);
                supplier(i).changed();
            }
            step(0,recipe,paper,done);
        });
    }

    private void step(int n,String recipe,ItemStack pattern,Runnable done) {
        if (n==EXPECTED.length) {
            check(settled(n),"ten batches of four, no excess");
            done.run();
            return;
        }
        // A temporary lock skips one turn. Removing or adding a provider
        // changes the membership and restarts the cycle.
        if (n==3) supplier(0).configure(shared?null:SOUTH,null,1,0);
        if (n==4) arm(0);
        if (n==6 || n==8) {
            if (n==6) supplier(1).bays().clear();
            else supplier(1).bays().setItemStackForSlot(ZERO,pattern,false);
            supplier(1).changed();
        }
        var outlet=at(1,0).port(UP);
        var writer=at(2,0);
        boolean ready=outlet.insert(COPPER,false)==1 && outlet.insert(PRISM,false)==1;
        for (int i=0;i<=n%3;i++) {
            var quote=CraftingEstimate.preview(writer,recipe,1,false,0);
            ready&=quote!=null && quote.ready();
        }
        if (!check(ready && Crafting.request(writer,recipe,1).startsWith("Queued"),"fund batch "+n)) {done.run();return;}
        test.when(()->settled(n+1),240,()->{
            int mask=0;
            for (int i=0;i<3;i++) if (PatternDispatch.lock(supplier(i))==PatternDispatch.Lock.NEXT_PULSE) mask|=1<<i;
            if (!check(settled(n+1) && mask==(1<<EXPECTED[n]),"batch "+n+" uses "+EXPECTED[n]+" alone, mask "+mask
                    +" / "+at(0,0).status())) {done.run();return;}
            arm(EXPECTED[n]);
            test.later(3,()->step(n+1,recipe,pattern,done));
        });
    }
}
