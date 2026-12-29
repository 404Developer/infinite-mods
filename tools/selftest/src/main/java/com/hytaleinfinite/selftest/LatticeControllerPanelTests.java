package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Console;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Check the block console with an ordinary visitor and no held Network Tool. */
record LatticeControllerPanelTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String text) { test.expect(ok,"Lattice routing • "+text); }
    void visit(PretendPlayer player,Runnable done) {
        String[] line={"Creative_Energy_Cell","Controller","Smart_Cable","Interface"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],UP);
        player.stand(x+1.5,y+1,z+.5);
        test.later(20,()->{
            player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
            test.later(48,()->rates(player,done));
        });
    }
    private void rates(PretendPlayer p,Runnable done) {
        check(p.text("Summary").contains("4 of 4 online") && p.text("Detail").startsWith("1 / 1")
            && p.slots("Index").contains("1 Lattice_Interface") && p.slots("Index").contains("1 Lattice_Controller"),
            "read local devices and channels "+p.text("Summary")+" "+p.text("Detail")+" "+p.slots("Index"));
        // One channel uses two nodes and two connections, or 4/128 E per tick.
        check(p.text("Selection").contains(" E stored") && p.text("Cost").startsWith("Incoming")
            && p.text("CostMore").endsWith("E/s") && !p.text("CostMore").endsWith(" 0.00 E/s")
            && p.text("Hint").endsWith("0.63 E/s") && p.seen().contains("#Mode"),
            "meter "+p.text("Selection")+" "+p.text("Cost")+" "+p.text("CostMore")+" "+p.text("Hint"));
        p.click("Mode");
        test.later(10,()->{
            check(p.text("ModeText").equals("Per second") && p.text("CostMore").endsWith("E/tick")
                && p.text("Cost").endsWith("E/tick") && p.text("Hint").endsWith("0.03 E/tick"),
                "switch rate units "+p.text("CostMore")+" "+p.text("Hint"));
            test.place(x+4,y,z,"Lattice_Controller",UP);
            test.later(14,()->{
                check(p.hasPage() && p.text("Detail").contains("Conflicting controller") && p.text("Hint").endsWith("0.00 E/tick")
                    && "Conflict".equals(Blocks.state(world,x+1,y,z)),"live "+p.text("Detail")+" / "+p.text("Hint")+" / "+p.text("State")+" / "+p.text("Summary")+" / "+Blocks.state(world,x+1,y,z)+" / "+com.hytaleinfinite.lattice.Device.at(world,x+1,y,z).networkStatus());
                check(java.util.stream.IntStream.range(0,36).anyMatch(i->p.seen().contains("#Count"+i)
                    && "! 1".equals(p.text("Count"+i))),"missing channel count marked on the grid");
                test.place(x+4,y,z,"air",UP);
                test.later(14,()->{
                    check(p.hasPage() && p.text("Hint").endsWith("0.03 E/tick") && p.text("Detail").startsWith("1 / 1")
                        && "Running".equals(Blocks.state(world,x+1,y,z)),"readout follows a repair "+p.text("Detail"));
                    check(java.util.stream.IntStream.range(0,36).noneMatch(i->p.seen().contains("#Count"+i)),
                        "channel warning clears on repair");
                    var network=com.hytaleinfinite.lattice.Device.at(world,x+1,y,z).network();
                    network.forceChannelMode(com.hytaleinfinite.lattice.ChannelMode.X2);
                    test.later(18,()->{
                        check(p.hasPage() && p.text("Detail").endsWith("Fixed x2"),"show local override "+p.text("Detail"));
                        network.forceChannelMode(null);
                        test.later(18,()->{
                            check(p.hasPage() && p.text("Detail").endsWith("assigned here"),"restore the server display");
                            p.click("Mode");
                            test.later(5,()->{
                                check(p.text("Hint").endsWith("0.63 E/s"),"restore per second on the repaired Controller");
                                p.click("Close");
                                test.later(5,done);
                            });
                        });
                    });
                });
            });
        });
    }
}
