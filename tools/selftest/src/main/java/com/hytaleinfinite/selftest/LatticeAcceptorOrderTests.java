package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Console;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Two different live recipes for a single Energy Acceptor. Both need their
 * own Copper Bar. The four Glass Fibre must leave three in the Drive. */
record LatticeAcceptorOrderTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"),COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack PRISM=new ItemStack("Lattice_Prism"),PHASE=new ItemStack("Lattice_Phase_Crystal");
    private static final ItemStack FRAME=new ItemStack("Lattice_Frame"),FIBRE=new ItemStack("Lattice_Glass_Fibre");
    private static final ItemStack PRODUCT=new ItemStack("Lattice_Energy_Acceptor");
    private static final short ZERO=0;
    private boolean check(boolean ok,String text) {return test.expect(ok,"Acceptor order • "+text);}
    private Device at(int col,int row) {return Device.at(world,x+col,y,z+row);}
    private Device cpu() {return at(0,0);}
    private Device drive() {return at(-1,0);}
    private Device writer() {return at(2,0);}
    private Device head(int i) {return at(i,-1);}
    private Device provider(int i) {return at(i,1);}
    private void place(int col,int row,String kind) {test.place(x+col,y,z+row,"Lattice_"+kind,UP);}
    private String recipe(ItemStack result) {
        return MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && result.getItemId().equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
    }
    private boolean install(ItemStack result,int outlet,int bay) {
        var terminal=writer();
        terminal.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        var id=recipe(result);
        if (!check(Crafting.encode(terminal,id) && Containers.move(terminal.result(),ZERO,provider(outlet).bays(),(short)bay,1)==1,
                "encode "+id)) return false;
        provider(outlet).changed();
        return true;
    }
    private boolean fund() {
        try (var cells=drive().beginCellTransaction()) {
            return cells.insert(IRON,3)==3 && cells.insert(COPPER,2)==2 && cells.insert(PRISM,1)==1
                && cells.insert(PHASE,1)==1 && cells.commit();
        }
    }
    private boolean reserved() {
        return cpu().reserved(IRON)==3 && cpu().reserved(COPPER)==2 && cpu().reserved(PRISM)==1
            && cpu().reserved(PHASE)==1 && cpu().reserved(FRAME)==0 && cpu().reserved(FIBRE)==0;
    }
    // Read the real CPU page with the job suspended. The heads may be at
    // 100%, but no materials move until the CPU claims their results.
    void visit(PretendPlayer p,Runnable done) {
        if (cpu()==null) build();
        else {
            try (var cells=drive().beginCellTransaction()) {
                if (!check(cells.extract(PRODUCT,1)==1 && cells.commit(),"withdraw the previous Acceptor")) {done.run();return;}
            }
        }
        test.place(x-2,y+1,z,"Lattice_Controller",UP);
        place(-1,-1,"Level_Emitter");
        place(2,-1,"Level_Emitter");
        test.later(16,()->{
            at(-2,0).networkEnergy().insert(100000,false);
            for (int dx:new int[]{-1,2}) {
                var d=at(dx,-1);
                d.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
                d.configure(UP,dx<0?FIBRE:PRODUCT,0,0);
                d.watchIncoming(true);
            }
            test.when(()->writer().online() && at(-1,-1).online() && at(2,-1).online() && provider(1).online(),140,()->{
                if (provider(0).bays().isEmpty() && (!install(FRAME,0,0) || !install(FIBRE,1,0) || !install(PRODUCT,0,1) || !fund())) {done.run();return;}
                var answer=Crafting.request(writer(),recipe(PRODUCT),1);
                if (!check(answer.startsWith("Queued") && reserved(),"book display check / "+answer)) {done.run();return;}
                test.when(this::running,150,()->{
                    if (!check(running() && Crafting.suspendJob(cpu(),true),"pause both component recipes")) {done.run();return;}
                    test.later(24,()->view(p,false,done));
                });
            });
        });
    }

    private boolean rows(PretendPlayer p,String button,String... wanted) {
        var entries=p.slots("Index").stream().filter(s->!s.isEmpty()).sorted().toList();
        return check(button.equals(p.text("ActionText")) && entries.equals(java.util.Arrays.stream(wanted).sorted().toList()),
                button+" / "+entries);
    }

    private void view(PretendPlayer p,boolean finalStep,Runnable done) {
        int fibre=at(-1,-1).signal(),product=at(2,-1).signal();
        check(fibre==(finalStep?0:15) && product==(finalStep?15:0),"waiting only for active output / "+fibre+"+"+product);
        p.stand(x+.5,y+1,z+1.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x,y,z)));
        test.later(8,()->p.click("Traffic"));
        test.later(15,()->{
            rows(p,"Show in transit",finalStep?"3 Lattice_Glass_Fibre":"1 Lattice_Phase_Crystal");
            p.click("Action");
        });
        test.later(22,()->{
            if (finalStep) rows(p,"Show planned","1 Lattice_Energy_Acceptor");
            else rows(p,"Show planned","1 Lattice_Frame","4 Lattice_Glass_Fibre");
            p.click("Action");
        });
        test.later(29,()->{
            if (finalStep) rows(p,"Show held stock");
            else rows(p,"Show held stock","1 Lattice_Energy_Acceptor");
            check(finalStep ? cpu().reserved(FIBRE)==4 && cpu().reserved(FRAME)==1 : reserved(),"display leaves actual reservations intact "+finalStep);
            p.dismiss();
            if (!check(Crafting.suspendJob(cpu(),false),"resume after reading "+finalStep)) {done.run();return;}
            if (!finalStep) {
                test.when(()->cpu().reserved(FRAME)==1 && cpu().reserved(FIBRE)==4 && (head(0).processingSteps()>0 || head(1).processingSteps()>0),160,()->{
                    if (!check(Crafting.suspendJob(cpu(),true),"pause final recipe")) {done.run();return;}
                    test.later(24,()->view(p,true,done));
                });
            } else test.when(()->cpu().pending()==0,140,()->test.later(14,()->{
                try (var cells=drive().beginCellTransaction()) {
                    check(cpu().pending()==0 && cells.count(PRODUCT)==1 && cells.count(FIBRE)==3
                            && at(-1,-1).signal()==0 && at(2,-1).signal()==0,"one Acceptor and both delivery lights clear");
                }
                done.run();
            }));
        });
    }

    private void build() {
        place(-2,0,"Energy_Cell");
        place(-1,0,"Drive");
        place(0,0,"Crafting_Storage_4K");
        place(1,0,"Interface");
        place(2,0,"Pattern_Terminal");
        for (int i=0;i<2;i++) {
            place(i,-1,"Assembler");
            place(i,1,"Pattern_Provider");
            provider(i).configure(null,null,0,0);
        }
        drive().bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
        drive().changed();
    }
    private boolean running() {
        return head(0).processingSteps()>0 && head(1).processingSteps()>0;
    }
    private String progress() {
        return head(0).processingSteps()+"+"+head(1).processingSteps();
    }
    private boolean saved() {
        return cpu().jobSuspended() && cpu().pending()==1 && reserved() && !head(0).online() && !head(1).online()
            && Math.max(head(0).processingSteps(),head(1).processingSteps())==60
            && Math.min(head(0).processingSteps(),head(1).processingSteps())==20;
    }

    void run(boolean resume,Runnable done) {
        if (!resume) build();
        test.later(32,()->{
            if (resume && !check(saved(),"restored both component reservations / "+progress())) {done.run();return;}
            at(-2,0).networkEnergy().insert(100000,false);
            test.when(()->writer().online() && head(0).online() && head(1).online() && provider(1).online(),180,()->{
                if (!resume) start(done);
                else if (check(Crafting.suspendJob(cpu(),false),"resume both components")) finish(done);
                else done.run();
            });
        });
    }
    private void start(Runnable done) {
        if (!install(FRAME,0,0) || !install(FIBRE,1,0) || !install(PRODUCT,0,1)
                || !check(fund(),"fund one Frame, one Glass Fibre batch and one Phase Crystal")) {done.run();return;}
        var answer=Crafting.request(writer(),recipe(PRODUCT),1);
        if (!check(answer.startsWith("Queued") && reserved(),"reserved two Copper Bars / "+answer)) {done.run();return;}
        test.when(()->head(0).processingSteps()>=60 || head(1).processingSteps()>=60,180,()->{
            if (!check(running() && reserved() && Crafting.suspendJob(cpu(),true),
                    "both components in progress before either finishes / "+progress())) {done.run();return;}
            at(-2,0).networkEnergy().extract(Long.MAX_VALUE,false);
            test.later(30,()->{
                check(saved(),"saved both component reservations / "+progress());
                done.run();
            });
        });
    }
    private void finish(Runnable done) {
        test.when(()->cpu().pending()==0,230,()->{
            try (var cells=drive().beginCellTransaction()) {
                if (!check(cells.count(PRODUCT)==1 && cells.count(FIBRE)==3 && cells.count(FRAME)==0 && cells.count(IRON)==0
                        && cells.count(COPPER)==0 && cells.count(PRISM)==0 && cells.count(PHASE)==0,
                        "one Acceptor and three spare Glass Fibre / "+cpu().status())
                        || !check(cells.extract(FIBRE,3)==3 && cells.commit(),"clear the three spare fibres")) {done.run();return;}
            }
            if (!check(fund() && Crafting.request(writer(),recipe(PRODUCT),1).startsWith("Queued"),
                    "fund a second Acceptor for cancellation")) {done.run();return;}
            test.when(this::running,140,()->{
                if (!check(running() && reserved() && Crafting.cancelJob(cpu()),"cancel two working components / "+progress())) {
                    done.run();return;
                }
                test.later(70,()->{
                    try (var cells=drive().beginCellTransaction()) {
                        check(cells.count(PRODUCT)==1 && cells.count(FIBRE)==0 && cells.count(FRAME)==0
                            && cells.count(IRON)==3 && cells.count(COPPER)==2 && cells.count(PRISM)==1 && cells.count(PHASE)==1,
                            "cancellation returned exactly seven inputs and made no extra parts");
                    }
                    check(head(0).processingSteps()==0 && head(1).processingSteps()==0 && cpu().pending()==0,
                        "both Assemblers and CPU clear");
                    done.run();
                });
            });
        });
    }
}
