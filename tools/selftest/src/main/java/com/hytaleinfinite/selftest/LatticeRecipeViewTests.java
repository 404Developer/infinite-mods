package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** A direct recipe can only spend the material variants shown by this terminal's View Cells. */
record LatticeRecipeViewTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final String RECIPE="Lattice_Cut_Facade_Rock_Stone";
    private static final ItemStack ANCHOR=new ItemStack("Lattice_Cable_Anchor"),STONE=new ItemStack("Rock_Stone"),
        COVER=new ItemStack("Lattice_Facade_Tile_Rock_Stone"),BASALT=new ItemStack("Rock_Basalt"),
        BEECH=new ItemStack("Wood_Beech_Trunk"),OAK=new ItemStack("Wood_Oak_Trunk"),
        BENCH=new ItemStack("Bench_WorkBench"),VIEW=new ItemStack("Lattice_View_Cell");
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort bank() { return at(3).port(UP); }
    private long energy() { return at(2).network().power().stored(); }
    private void check(boolean pass,String what) { test.expect(pass,"Lattice recipe views • "+what); }
    private int count(ItemStack key) {
        var stack=bank().extract(100,key::isStackableWith,true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    private ItemStack view(boolean invert,ItemStack... keys) {
        var bench=Device.at(world,x,y,z+2);
        bench.bays().setItemStackForSlot(ZERO,VIEW,false);
        for (var key:keys) {
            bench.configure(UP,key,0,0);
            String result=CellWorkbench.apply(bench);
            if (!result.endsWith("filters saved")) throw new AssertionError(result);
        }
        if (invert) {
            bench.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Inverter_Card"),false);
            if (!CellWorkbench.apply(bench).equals("Upgrade installed")) throw new AssertionError("Cannot invert");
        }
        var item=bench.bays().getItemStack(ZERO);
        bench.bays().clear();
        return item;
    }
    private void install(ItemStack... cells) {
        at(2).bays().clear();
        for (short i=0;i<cells.length;i++) at(2).bays().setItemStackForSlot(i,cells[i],false);
        at(2).changed();
    }
    void visit(PretendPlayer p,Runnable done) {
        var types=new String[]{"Energy_Cell","Drive","Crafting_Terminal","Interface","Storage_Bus"};
        for (int i=0;i<types.length;i++) test.place(x+i,y,z,"Lattice_"+types[i],UP);
        test.place(x,y,z+2,"Lattice_Cell_Workbench",UP);
        test.place(x+4,y,z+1,"Lattice_Sky_Stone_Chest",UP);
        test.later(12,()->{
            EnergyLookup.find(world,x,y,z,UP).insert(100000,false);
            at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(4).configure(EAST,null,0,0);
            test.when(()->at(2).online() && at(4).online(),150,()->browse(p,done));
        });
    }
    private void resetStock(ItemStack... items) {
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        for (var stack:items) if (bank().insert(stack,false)!=stack.getQuantity()) throw new AssertionError("Stock setup");
    }
    private void browse(PretendPlayer p,Runnable done) {
        var anchors=view(false,ANCHOR);
        var stone=view(false,STONE);
        install(anchors);
        check(bank().insert(ANCHOR.withQuantity(16),false)==16 && bank().insert(STONE.withQuantity(4),false)==4,
            "prepare four batches in one Drive");
        p.stand(x+2.5,y+1,z+2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
        test.later(8,()->{
            check(p.slots("Index").contains("16 "+ANCHOR.getItemId()) && !p.slots("Index").contains("4 "+STONE.getItemId()),
                "filtered stock shows the anchors and hides the Stone");
            p.click("ChooseRecipe");
        });
        test.later(16,()->p.type("Search","Stone Facade"));
        test.later(24,()->{
            check(p.text("RecipeName0").equals("Stone Facade") && !p.text("RecipeCount0").contains("Ready"),
                "hidden ingredient cannot make a recipe Ready "+p.text("RecipeCount0"));
            p.click("Pick0");
        });
        test.later(32,()->{
            check(p.text("Have0").equals("16 / 4") && p.text("Have1").equals("0 / 1") && !p.seen().contains("#Action")
                && p.text("Shortage").contains("View Cell"),"bill explains missing Stone "+p.text("Have1")+" "+p.text("Shortage"));
            long before=energy();
            String reply=Crafting.craft(at(2),RECIPE);
            check(!reply.isEmpty() && energy()==before && count(ANCHOR)==16 && count(STONE)==4 && count(COVER)==0,
                "direct action rejects hidden inputs with no fee "+reply);
            if (count(STONE)!=4) resetStock(ANCHOR.withQuantity(16),STONE.withQuantity(4));
            p.click("ReadyFilter");
        });
        test.later(40,()->{
            check(p.seen().contains("#Nothing") && !p.seen().contains("#Pick0") && p.text("Nothing").contains("Show all recipes"),"Have ingredients excludes the hidden recipe");
            install(anchors,stone);
            p.click("ReadyFilter");
        });
        test.later(48,()->{
            check(p.text("RecipeCount0").contains("Ready"),"two View Cells combine with unchanged stock");
            p.click("Pick0");
        });
        test.later(56,()->{
            check(p.text("Have1").equals("4 / 1") && p.seen().contains("#Action"),"second View Cell restores the live bill");
            install(anchors);
            p.click("Action");
        });
        test.later(64,()->{
            check(count(ANCHOR)==16 && count(STONE)==4 && count(COVER)==0 && !p.seen().contains("#Action"),
                "a view change before payment cannot spend hidden stock "+p.text("Reply"));
            if (count(STONE)!=4) resetStock(ANCHOR.withQuantity(16),STONE.withQuantity(4));
            install(anchors,stone);
            p.click("Pick0");
        });
        test.later(72,()->p.click("Action"));
        test.later(80,()->{
            check(count(ANCHOR)==12 && count(STONE)==3 && count(COVER)==4
                && p.text("Reply").contains("View Cell") && p.text("BrowseStockText").equals("Back to items"),
                "result stored with a clear explanation when hidden "+p.text("Reply")+" "+p.text("BrowseStockText"));
            p.dismiss();
            test.later(8,()->merged(p,done));
        });
    }

    private void merged(PretendPlayer p,Runnable done) {
        var anchors=view(false,ANCHOR);
        var stone=view(false,STONE);
        var hideStone=view(true,STONE);
        var hideAnchors=view(true,ANCHOR);
        install(anchors,hideStone);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
        test.later(5,()->{
            p.click("Tab0");
            p.type("Search","");
        });
        test.later(16,()->{
            check(only(p,ANCHOR,12),"an exclusion cannot admit unlisted covers • "+p.text("Page"));
            install(hideStone,stone,VIEW,anchors);
        });
        test.later(34,()->{
            check(only(p,ANCHOR,12),"excluded Stone overrides the positive list in a different slot • "+p.text("Page"));
            long before=energy();
            check(!Crafting.craft(at(2),RECIPE).isEmpty() && energy()==before && count(STONE)==3
                && count(ANCHOR)==12 && count(COVER)==4,"overlapping filters block payment and preserve both inputs");
            if (count(STONE)!=3) resetStock(ANCHOR.withQuantity(12),STONE.withQuantity(3),COVER.withQuantity(4));
            install(hideStone,hideAnchors);
        });
        test.later(52,()->{
            check(only(p,COVER,4),"two exclusions retain only the unlisted cover • "+p.text("Page"));
            install(anchors,stone,hideAnchors,hideStone,VIEW);
        });
        test.later(70,()->{
            check(p.text("Page").startsWith("0 results"),"all positives excluded, blank fifth cell stays neutral • "+p.text("Page"));
            p.dismiss();
            test.later(7,()->variants(done));
        });
    }
    private static boolean only(PretendPlayer p,ItemStack key,int n) {
        return p.text("Page").equals("1 result") && p.slots("Index").contains(n+" "+key.getItemId());
    }

    private void variants(Runnable done) {
        var recipe=MachineRecipes.automatic(BenchType.Crafting).stream()
            .filter(r->r.getOutputs()!=null && r.getOutputs().length>0 && BENCH.getItemId().equals(r.getOutputs()[0].getItemId()))
            .findFirst().orElseThrow().getId();
        resetStock(BASALT.withQuantity(3),OAK.withQuantity(4),STONE.withQuantity(3),BEECH.withQuantity(4));
        install(view(false,STONE,BEECH,BENCH));
        check(Crafting.craft(at(2),recipe).isEmpty() && count(BENCH)==1 && count(OAK)==4 && count(BASALT)==3
            && count(STONE)==0 && count(BEECH)==0,"a Workbench spends only the visible rock and trunk variants");
        resetStock(BENCH,BASALT.withQuantity(3),OAK.withQuantity(4));
        long before=energy();
        check(!Crafting.craft(at(2),recipe).isEmpty() && count(BENCH)==1 && count(OAK)==4 && count(BASALT)==3
            && before==energy(),"no fallback to hidden materials when only hidden choices remain");
        resetStock(BENCH,BASALT.withQuantity(3),OAK.withQuantity(4));
        install(VIEW);
        check(Crafting.craft(at(2),recipe).isEmpty() && CellContents.read(at(1).bays().getItemStack(ZERO)).count(BENCH)==2,"a blank View Cell leaves all choices available");
        at(1).bays().clear();
        at(4).configure(SOUTH,null,0,0);
        var chest=ItemLookup.find(world,x+4,y,z+1,UP);
        check(chest.insert(ANCHOR.withQuantity(4),false)==4 && chest.insert(STONE,false)==1
            && count(ANCHOR)==4 && count(STONE)==1,"switch to a chest on a Storage Bus");
        install(view(true,STONE));
        before=energy();
        check(!Crafting.craft(at(2),RECIPE).isEmpty() && count(ANCHOR)==4 && count(STONE)==1 && count(COVER)==0
            && before==energy(),"an inverted View Cell leaves hidden chest stock and power untouched");
        if (count(COVER)>0) {
            chest.extract(4,COVER::isStackableWith,false);
            chest.insert(ANCHOR.withQuantity(4),false);
            chest.insert(STONE,false);
        }
        install();
        check(Crafting.craft(at(2),RECIPE).isEmpty() && count(ANCHOR)==0 && count(STONE)==0 && count(COVER)==4,
            "removing the View Cell reopens the chest recipe");
        at(2).bays().clear();
        chest.extract(4,COVER::isStackableWith,false);
        for (int i=0;i<5;i++) Blocks.place(world,x+i,y,z,"air",UP);
        Blocks.place(world,x,y,z+2,"air",UP);
        Blocks.place(world,x+4,y,z+1,"air",UP);
        test.later(6,done);
    }
}
