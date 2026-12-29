package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeProviderPrefsTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String label) {return test.expect(ok,"Lattice provider preferences • "+label);}
    private Device at(int dx) {return Device.at(world,x+dx,y,z);}
    private void open(PretendPlayer p,int index) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+index,y,z)));
    }
    private boolean shows(PretendPlayer p,String filter,int height) {
        return p.text("SourceText").equals("Providers") && p.text("SortText").equals(filter)
            && p.text("TrafficText").endsWith("/   "+height);
    }
    void run(boolean resume,Runnable done) {
        var first=new PretendPlayer(48);
        var second=new PretendPlayer(49);
        first.join();
        second.join();
        String[] blocks={"Creative_Energy_Cell","Pattern_Access_Terminal","Pattern_Access_Terminal",
            "Pattern_Provider","Pattern_Provider","Pattern_Provider","Pattern_Provider","Pattern_Provider"};
        if (!resume) for (int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],UP);
        test.when(()->first.hasJoined() && second.hasJoined() && at(1)!=null && at(1).online() && at(7).online(),60*world.getTps(),()->{
            if (!check(first.hasJoined() && second.hasJoined() && at(7)!=null && at(7).online(),"two visitors and five providers")) {done.run();return;}
            first.keepUp(true);
            second.keepUp(true);
            var drafts=new LatticeDraftTests(test,world,x,y,z-7);
            var supplies=new LatticeRefillTests(test,world,x,y+8,z+5);
            var views=new LatticeEncoderViewTests(test,world,x,y,z-14);
            Runnable afterDrafts=resume ? ()->views.resume(first,done) :
                ()->test.later(10,()->supplies.visit(first,()->views.visit(first,done)));
            test.later(2*world.getTps(),()->observe(first,second,resume,()->drafts.run(resume,first,second,afterDrafts)));
        });
    }
    private void observe(PretendPlayer a,PretendPlayer b,boolean resume,Runnable done) {
        for (var p:java.util.List.of(a,b)) p.stand(x+1.5,y+1,z+2.5);
        test.later(10,()->{
            open(a,1);
            open(b,1);
            if (!resume) {
                test.later(8,()->{
                    check(shows(a,"Listed",3) && shows(b,"Listed",3),"default provider layout");
                    a.click("Traffic");
                });
                test.later(15,()->a.click("Sort"));
            }
            test.later(32,()->{
                check(shows(a,"Room",1) && shows(b,"Room",3) && a.text("Page").endsWith("1 of 5") && b.text("Page").endsWith("1 of 2"),
                    "one listing and two heights "+a.text("Page")+" "+a.text("TrafficText")+" "+b.text("TrafficText"));
                a.dismiss();
                b.dismiss();
            });
            test.later(40,()->{
                open(a,2);
                open(b,2);
            });
            test.later(48,()->{
                check(shows(a,"Listed",1) && shows(b,"Listed",3),"other block keeps its own filter");
                a.dismiss();
                b.dismiss();
            });
            test.later(56,()->{
                open(a,1);
                open(b,1);
            });
            test.later(65,()->{
                check(shows(a,"Room",1) && shows(b,"Room",3),"reopen each screen independently");
                a.click("Expand");
                b.click("BackTraffic");
            });
            test.later(72,()->{
                check(a.seen().contains("#ProviderBand4") && a.slots("Provider4").size()==9
                    && !a.seen().contains("#Pack") && a.text("Page").endsWith("1 of 1")
                    && shows(b,"Room",2) && b.seen().contains("#Pack"),"five scrollable providers and a separate compact visitor");
                a.click("Provider4",6,false);
                b.click("Traffic");
            });
            test.later(78,()->{
                check(a.text("Reply").contains("Slot 7") && a.text("Provider4Title").startsWith("> "),
                    "slot on fifth provider selected "+a.text("Reply"));
                a.click("Expand");
            });
            test.later(84,()->{
                check(a.seen().contains("#Pack") && a.text("Page").endsWith("5 of 5") && shows(b,"Room",3),
                    "collapsed inventory follows selected provider and restores height "+a.text("Page"));
                a.dismiss();
                b.dismiss();
                test.later(5,done);
            });
        });
    }
}
