package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two parallel dense trunks feed all four screens, two stock readouts and
 * three lamps per colour. Look at live display entities, not item recipes. */
record LatticeWallTests(SelfTest test,World world,int x,int y,int z) {
    private static final String[] COLOUR={"Default","White","Orange","Magenta","Light_Blue","Yellow","Lime","Pink",
        "Gray","Light_Gray","Cyan","Purple","Blue","Brown","Green","Red","Black"};
    private static final String[] FACES={"Terminal","Crafting_Terminal","Pattern_Terminal","Pattern_Access_Terminal",
        "Storage_Monitor","Conversion_Monitor","Bright_Panel","Illuminated_Panel","Dark_Panel"};
    private static final ItemStack LOG=new ItemStack("Wood_Oak_Trunk");
    private static final ItemStack TOOL=new ItemStack("Lattice_Phase_Pickaxe");
    private static final short ZERO=0;
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice wall • "+msg); }
    private void put(int i,int j,int k,String id) { test.place(x+i,y+j,z+k,"Lattice_"+id,UP); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private int dx(int colour,int n) { return colour<9 ? 1+n : -n; }
    private Device host(int colour,int n) { return at(dx(colour,n),0,colour%9); }
    private Device drive() { return at(1,-1,4); }
    private Device access() { return at(0,-1,4); }
    private void fit(Device d,Direction side,String kind) {
        d.bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+kind),false);
    }

    void run(boolean resume) {
        if (!resume) {
            for (int k=0;k<9;k++) {
                for (int i=0;i<2;i++) put(i,0,k,k==4 ? "Controller" : "Covered_Dense_Cable");
            }
            for (int c=0;c<COLOUR.length;c++) for (int n=1;n<=9;n++) put(dx(c,n),0,c%9,"Glass_Cable");
            put(1,-1,0,"Creative_Energy_Cell");
            put(1,-1,4,"Drive");
            put(0,-1,4,"Interface");
            put(1,-1,6,"Cell_Workbench");
        }
        test.later(24,()->{
            var enhanced=Glyph.HARVEST.raise(TOOL,false);
            if (!resume) install(enhanced);
            test.when(()->access()!=null && access().online() && host(16,9).part(UP)!=null && host(16,9).part(UP).online(),150,()->{
                if (!check(access().online() && drive().online(),"two controllers span the entire wall")) return;
                var port=access().port(SOUTH);
                if (!resume && !check(port.insert(TOOL.withQuantity(10),false)==10 && port.insert(enhanced.withQuantity(1234),false)==1234,
                    "ten plain and 1234 enchanted tools fit alongside a creative log supply")) return;
                test.when(()->"1234".equals(host(16,5).displayedLabel(UP)),world.getTps()*3,()->verify(resume,enhanced));
            });
        });
    }

    private void install(ItemStack enhanced) {
        var bench=at(1,-1,6);
        bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Creative_Cell"),false);
        bench.configure(DOWN,LOG,0,0);
        var rack=drive();
        check(CellWorkbench.apply(bench).endsWith("filters saved")
            && Containers.move(bench.bays(),ZERO,rack.bays(),ZERO,1)==1,"move one configured creative cell to the drive");
        bench.changed();
        rack.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Item_Cell_64K"),false);
        rack.changed();
        for (int k=0;k<9;k++) if (k!=4) {
            var trunk=at(1,0,k);
            fit(trunk,WEST,"Cable_Anchor");
            trunk.changed();
        }
        for (int c=0;c<COLOUR.length;c++) for (int n=1;n<=9;n++) {
            var d=host(c,n);
            fit(d,UP,FACES[n-1]);
            if (c==0) fit(d,SOUTH,"Cable_Anchor");
            d.configure(DOWN,null,c,0);
            if (n==5 || n==6) {
                var monitor=d.part(UP);
                monitor.configure(UP,n==5 ? enhanced : LOG,0,0);
                monitor.eject(true);
            }
        }
    }
    private void verify(boolean resume,ItemStack enhanced) {
        for (int c=0;c<COLOUR.length;c++) {
            String problem="";
            for (int n=1;n<=9;n++) {
                var d=host(c,n);
                var part=d.part(UP);
                String actual=d.displayedFace(UP);
                String expected="*Lattice_Index_Entry_State_"+FACES[n-1]+"_"+COLOUR[c];
                var asset=Item.getAssetMap().getAsset(actual);
                String stem=n<=6 ? "Panel_"+FACES[n-1] : FACES[n-1]+"_"+(c==0 ? "Clear" : COLOUR[c]);
                if (!expected.equals(actual) || part==null || !part.online() || asset==null
                    || !asset.getModel().endsWith("/"+stem+".blockymodel")
                    || !asset.getTexture().endsWith("/"+stem+(n<=6 ? "_"+COLOUR[c] : "")+".png")) {
                    problem=expected+" received "+actual+" ("+(asset==null ? "missing item" : asset.getModel())+") on "+d.networkStatus();
                    break;
                }
                if (n==5 || n==6) {
                    String amount=n==5 ? "1234" : Integer.toString(Integer.MAX_VALUE);
                    if (!amount.equals(d.displayedLabel(UP)) || !part.status().contains("Locked")) {
                        problem=expected+" read "+d.displayedLabel(UP)+" / "+part.status();
                        break;
                    }
                }
            }
            int channels=host(c,1).channelsTo(host(c,0));
            check(problem.isEmpty() && channels==5,COLOUR[c]+" nine mounted faces, five channels, two locked readings"
                +(resume ? " restored" : "")+(problem.isEmpty() && channels==5 ? "" : " ("+channels+" channels, "+problem+")"));
        }
        var port=access().port(EAST);
        if (resume) {
            var actual=port.extract(1,enhanced::isStackableWith,false);
            check(enhanced.equals(actual),"withdraw an enchanted tool without touching the plain tools");
            test.when(()->"1233".equals(host(0,5).displayedLabel(UP)),world.getTps()*2,()->{
                int updated=0;
                for (int c=0;c<COLOUR.length;c++) if ("1233".equals(host(c,5).displayedLabel(UP))
                    && "2147483647".equals(host(c,6).displayedLabel(UP))) updated++;
                check(updated==17,updated+" pairs of live labels tracked the change and kept the log count");
            });
        }
    }
}
