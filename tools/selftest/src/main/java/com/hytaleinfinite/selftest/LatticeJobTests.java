package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;

record LatticeJobTests(SelfTest test,World world,int x,int y,int z) {
    private static final String COPPER="Ingredient_Bar_Copper", CYAN="Ingredient_Crystal_Cyan", BLUE="Ingredient_Crystal_Blue";
    private static final String OUTPUT="Lattice_Glass_Fibre";
    private void check(boolean ok,String text) { test.expect(ok,"Lattice order • "+text); }
    private Device node(int index) { return Device.at(world,x+index,y,z); }
    private ItemPort stock() { return ItemLookup.find(world,x+2,y,z,null); }
    private ItemPort chest() { return ItemLookup.find(world,x+8,y-1,z,null); }
    private int count(String id) {
        var s=stock().extract(99,item->item.getItemId().equals(id),true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }
    void build() {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider","Assembler",
            "Crafting_Storage_1K","Crafting_Terminal","Storage_Bus"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        test.place(x+8,y-1,z,"Lattice_Sky_Stone_Chest",Direction.UP);
        test.place(x+1,y+1,z,"Lattice_Crafting_Storage_4K",Direction.UP);
        test.place(x+4,y+1,z,"Lattice_Controller",Direction.UP);
        test.place(x+4,y+1,z+1,"Lattice_Terminal",Direction.UP);
    }
    private void supply() {
        stock().insert(new ItemStack(BLUE),false);
        stock().insert(new ItemStack(CYAN),false);
        chest().insert(new ItemStack(COPPER,4),false);
    }
    private void move(int from,short source,int to,short target) {
        check(Containers.move(node(from).bays(),source,node(to).bays(),target,1)==1,"transfer a physical pattern");
        node(from).changed();
        node(to).changed();
    }
    void enqueue(String prism,String fibre,String block) {
        node(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        node(1).changed();
        node(3).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern",4),false);
        short slot=0;
        // The first way to get a Prism requires a block made from Prisms.
        // The second consumes crystals and is the only possible route here.
        for (var id:new String[]{"Lattice_Unpack_Prism",fibre,prism,block}) {
            check(Crafting.encode(node(3),id) && Containers.move(node(3).result(),(short)0,node(4).bays(),slot++,1)==1,
                "install alternate chain step "+id);
        }
        node(4).changed();
        supply();
        priority(fibre);
        check(Crafting.request(node(7),fibre,4).startsWith("Queued") && count(CYAN)==0 && count(BLUE)==0 && count(COPPER)==0
            && node(6).reserved(new ItemStack(COPPER))==4 && node(6).reserved(new ItemStack(CYAN))==1,
            "skip a pack/unpack cycle and reserve one crystal batch plus four copper");
        check(Crafting.cancelJob(node(6)) && !Crafting.cancelJob(node(6)) && count(COPPER)==4 && count(CYAN)==1 && count(BLUE)==1
            && count(OUTPUT)==0,"cancellation releases exact inputs once, including external stock");
        check(Crafting.request(node(7),fibre,4).startsWith("Queued"),"reserve the same order again");
        move(4,(short)1,3,(short)0);
    }
    private int drive(ItemStack key) {
        return CellContents.read(node(1).bays().getItemStack((short)0)).count(key);
    }
    private void priority(String recipe) {
        var copper=new ItemStack(COPPER);
        node(1).priority(20);
        node(8).priority(-10);
        check(copper.withQuantity(2).equals(chest().extract(2,copper::isStackableWith,false))
            && stock().insert(copper.withQuantity(6),false)==6 && count(COPPER)==8 && drive(copper)==6
            && copper.withQuantity(2).equals(chest().extract(99,copper::isStackableWith,true)),
            "preview includes the two loose bars and six in the preferred drive");
        check(Crafting.request(node(7),recipe,4).startsWith("Queued") && node(6).reserved(copper)==4
            && ItemStack.isEmpty(chest().extract(1,copper::isStackableWith,true)) && count(COPPER)==4 && drive(copper)==4,
            "pay two from the chest before taking two from the higher priority drive");
        check(Crafting.cancelJob(node(6)) && count(COPPER)==8 && count(CYAN)==1 && count(BLUE)==1,
            "cancellation puts all eight bars into the preferred drive");
        node(8).priority(40);
        check(stock().insert(copper.withQuantity(4),false)==4 && count(COPPER)==12 && drive(copper)==8
            && Crafting.request(node(7),recipe,4).startsWith("Queued") && node(6).reserved(copper)==4
            && drive(copper)==4 && copper.withQuantity(4).equals(chest().extract(99,copper::isStackableWith,true)),
            "reversing priorities spends drive stock before external stock");
        check(Crafting.cancelJob(node(6)) && drive(copper)==4 && count(COPPER)==12
            && copper.withQuantity(4).equals(stock().extract(4,copper::isStackableWith,false)) && drive(copper)==0
            && copper.withQuantity(4).equals(chest().extract(4,copper::isStackableWith,false))
            && count(COPPER)==4 && count(CYAN)==1 && count(BLUE)==1,
            "reversed cancellation returns the exact balance to the chest");
        node(1).priority(0);
        node(8).priority(0);
    }
    void restart() {
        var cpu=node(6);
        check(cpu.pending()==4 && cpu.reserved(new ItemStack(COPPER))==4 && cpu.reserved(new ItemStack(BLUE))==1
            && count(COPPER)==0 && count(OUTPUT)==0,"an absent pattern leaves real inputs reserved across a restart");
        move(3,(short)0,4,(short)1);
    }
    void visit(PretendPlayer player,String fibre,Runnable done) {
        player.orderNotices.clear();
        check(node(6).pending()==0 && count(OUTPUT)==16 && count(COPPER)==0 && count("Lattice_Prism")==0,
            "the reserved alternate recipe survives restart and finishes exactly sixteen fibre");
        supply();
        player.stand(x+7.5,y+1,z+.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+7,y,z)));
        for (int n=1;n<=3;n++) test.later(n*4,()->player.click("Source"));
        test.later(16,()->{
            int i=player.slots("Index").indexOf("4 "+OUTPUT);
            check(i>=0,"choose the fibre pattern");
            if (i>=0) player.click("Index",i,false);
        });
        test.later(20,()->player.click("Face"));
        test.later(24,()->player.click("Face"));
        test.later(28,()->player.click("Traffic"));
        test.later(32,()->{
            check(player.text("SourceText").equals("Use") && player.text("Summary").contains("5 operations")
                && player.slots("Index").contains("4 "+COPPER) && player.slots("Index").contains("1 "+BLUE)
                && count(CYAN)==1 && count(COPPER)==4,"preview includes intermediate costs only once and takes nothing");
            player.type("Search","*ingredient_bar_copper");
        });
        test.later(34,()->{
            check(player.slots("Index").contains("4 "+COPPER) && !player.slots("Index").contains("1 "+BLUE),
                "Use filters to the Copper input");
            player.click("Source");
        });
        test.later(36,()->{
            check(player.text("Search").isEmpty(),"switching to Make releases the input filter");
            check(player.text("SourceText").equals("Make") && player.slots("Index").contains("16 "+OUTPUT)
                && player.slots("Index").contains("4 Lattice_Prism"),"preview lists output and intermediates");
            stock().extract(1,s->s.getItemId().equals(COPPER),false);
            player.click("Sort");
        });
        test.later(40,()->{
            check(player.text("SourceText").equals("Missing") && player.slots("Index").contains("1 "+COPPER),
                "refresh shows the exact shortage after another consumer withdraws one");
            player.click("Face");
        });
        test.later(44,()->{
            check(player.text("CostMore").contains("3 batches") && player.text("SourceText").equals("Use")
                && player.slots("Index").contains("3 "+COPPER) && count(COPPER)==3 && count(CYAN)==1 && node(6).pending()==0,
                "fit three nested batches with no withdrawal");
            player.click("Plus");
        });
        test.later(48,()->{
            check(player.text("SourceText").equals("Missing") && player.text("FaceText").equals("Fit stock"),
                "raise the request back to four and keep its shortage");
            player.click("Action");
        });
        test.later(55,()->{
            check(node(6).pending()==4 && count(CYAN)==1 && count(COPPER)==3 && count(OUTPUT)==16,
                "a short order waits without partial payment");
            stock().insert(new ItemStack(COPPER),false);
            player.dismiss();
            test.when(()->node(6).pending()==0,200,()->{
                check(node(6).pending()==0 && count(OUTPUT)==32 && count(COPPER)==0 && count(CYAN)==0,
                    "restocking a missing ingredient starts the whole job once");
                check(player.orderNotices.size()==1 && player.orderNotices.getFirst().startsWith("4 batches"),
                    "one completion notice after leaving the terminal "+player.orderNotices);
                selectProcessor(player,fibre,done);
            });
        });
    }
    private void selectProcessor(PretendPlayer player,String fibre,Runnable done) {
        Device large=Device.at(world,x+1,y+1,z);
        large.requests(2);
        check(Crafting.request(node(7),fibre,1).startsWith("Queued"),"queue a waiting job for the stock page");
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+7,y,z)));
        test.later(3,()->{
            check(player.seen().contains("#Pinned0") && player.slots("Index").getFirst().equals("32 "+OUTPUT),
                "requested product has a pin on the next terminal visit");
            check(player.seen().contains("#Working0"),"active order marked on its pinned product");
            check(player.text("Page").endsWith("1 job"),"job count on the stock page ("+player.text("Page")+")");
            check(Crafting.cancelJob(node(6)),"return the waiting CPU for the selection test");
        });
        for (int i=1;i<=4;i++) test.later(i*4,()->player.click("Source"));
        test.later(20,()->{
            var choices=player.slots("Index");
            int pos=choices.indexOf("1 Lattice_Crafting_Storage_4K");
            check(pos>=0 && choices.contains("1 Lattice_Crafting_Storage_1K"),"jobs tab lists two independent CPUs");
            if (pos>=0) player.click("Index",pos,false);
        });
        test.later(22,()->player.type("Search","*lattice_crafting_storage_4k"));
        test.later(24,()->{
            check(player.slots("Index").contains("1 Lattice_Crafting_Storage_4K")
                && !player.slots("Index").contains("1 Lattice_Crafting_Storage_1K"),"Jobs filters to the selected 4K CPU");
            check(player.text("Summary").startsWith("4K at ") && player.text("ResetText").equals("Cancel selected job"),
                "a manual choice is bound to the selected CPU");
            player.click("Action");
        });
        test.later(28,()->{
            int i=player.slots("Index").indexOf("4 "+OUTPUT);
            check(player.text("Search").isEmpty(),"Choose pattern releases the CPU filter");
            check(i>=0,"choosing a pattern returns to the available recipes");
            if (i>=0) player.click("Index",i,false);
        });
        test.later(32,()->player.click("Action"));
        test.later(36,()->{
            check(large.pending()==1 && node(6).pending()==0,"explicit selection routes to the automation 4K CPU");
            check(Crafting.request(node(7),fibre,3).startsWith("Queued") && node(6).pending()==3,
                "automatic selection uses the free 1K CPU");
            check(player.text("ResetText").isEmpty(),"no destructive job control on the pattern list");
            player.click("Reset");
        });
        test.later(41,()->{
            check(large.pending()==1 && node(6).pending()==3,"a hidden reset event cannot cancel either job");
            player.click("Source");
        });
        test.later(46,()->{
            check(player.text("SourceText").equals("Jobs") && player.text("ModeText").equals("Suspend job"),
                "job controls are scoped to the selected order");
            player.click("Mode");
        });
        test.later(52,()->{
            check(large.jobSuspended() && !node(6).jobSuspended() && player.text("ModeText").equals("Resume job"),
                "suspend only the selected job");
            player.click("Mode");
        });
        test.later(58,()->{
            check(!large.jobSuspended() && large.pending()==1,"resume without a second request");
            player.click("Reset");
        });
        test.later(64,()->{
            large.requests(0);
            check(large.pending()==0 && node(6).pending()==3 && Crafting.cancelJob(node(6)),
                "cancel only the selected job");
            checkDetailSearch(player,()->basic(player,fibre,done));
        });
    }

    private void checkDetailSearch(PretendPlayer player,Runnable done) {
        String query="*lattice_crafting_storage_1k";
        player.type("Search",query);
        test.later(4,()->player.click("Traffic"));
        test.later(8,()->{
            check(player.text("Search").isEmpty() && player.text("ActionText").equals("Show in transit"),
                "held stock opens without the CPU filter");
            player.type("Search","*ingredient_bar_copper");
        });
        test.later(12,()->player.click("Face"));
        test.later(16,()->{
            var shown=player.slots("Index");
            check(query.equals(player.text("Search")) && shown.contains("1 Lattice_Crafting_Storage_1K")
                && !shown.contains("1 Lattice_Crafting_Storage_4K"),"Automatic restores the Jobs search after inspecting held stock");
            player.dismiss();
            test.later(4,done);
        });
    }

    private void basic(PretendPlayer player,String fibre,Runnable done) {
        player.stand(x+4.5,y+2,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+4,y+1,z+1)));
        test.later(4,()->{
            int slot=player.slots("Index").indexOf("32 "+OUTPUT);
            if (slot>=0) player.middleClick("Index",slot);
        });
        test.later(8,()->{
            check(player.text("SourceText").equals("Patterns") && player.text("ActionText").equals("Request batches")
                && player.text("Reply").startsWith("Set batches") && count(OUTPUT)==32 && node(6).pending()==0,
                "middle-click a stocked output to choose its order without withdrawing or queuing");
            player.dismiss();
            test.later(4,()->basicOrder(player,fibre,done));
        });
    }
    private void basicOrder(PretendPlayer player,String fibre,Runnable done) {
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+4,y+1,z+1)));
        player.orderNotices.clear();
        test.later(4,()->player.type("Search","@lattice ^lattice_(glass|prism).*fibre$"));
        test.later(8,()->{
            check(player.slots("Index").contains("32 "+OUTPUT) && player.text("Page").startsWith("1 result"),
                "pack selector and regular expression find a stored item");
            player.click("Sort");
        });
        test.later(12,()->{
            check(player.text("SortText").equals("Count -"),"sort by descending quantity");
            player.click("Sort");
        });
        test.later(16,()->{
            check(player.text("SortText").equals("Pack +"),"sort by source pack");
            player.click("Action");
        });
        test.later(20,()->player.click("Index",0,true));
        test.later(24,()->{
            check(count(OUTPUT)==16,"half-stack withdrawal is available on a basic terminal ("+count(OUTPUT)+")");
            player.click("Traffic");
        });
        test.later(26,()->player.type("Search",""));
        test.later(28,()->{
            int slot=player.slots("Index").indexOf("1 "+OUTPUT);
            check(player.text("TrafficText").contains("Craftable") && slot>=0 && "+".equals(player.text("Count"+slot)),
                "craftable view marks the product with a plus instead of a stored batch "+player.text("TrafficText")+" / "+player.slots("Index").stream().limit(5).toList());
            if (slot>=0) player.click("Index",slot,false);
        });
        test.later(32,()->{
            check(player.text("SourceText").equals("Patterns") && player.text("ActionText").equals("Request batches"),
                "click the product to set up an order without a crafting terminal");
            player.click("Action");
        });
        test.later(37,()->{
            check(node(6).pending()==1 && Crafting.cancelJob(node(6)),"basic terminal submits a real CPU job");
            player.dismiss();
            test.later(4,()->{
                check(player.orderNotices.isEmpty(),"no completion notice for cancellation");
                stock().insert(new ItemStack("Lattice_Prism_Block"),false);
                stock().insert(new ItemStack(COPPER,4),false);
                check(Crafting.request(node(7),fibre,4).startsWith("Queued")
                    && node(6).reserved(new ItemStack("Lattice_Prism_Block"))==1,"choose unpacking when a real block exists");
                test.when(()->node(6).pending()==0,200,()->{
                    check(node(6).pending()==0 && count(OUTPUT)==32 && count("Lattice_Prism_Block")==0,
                        "four batches consume the packed block exactly once");
                    done.run();
                });
            });
        });
    }
}
