package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems.EntityViewer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Monitor;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.*;

/** Verify the server's tracked entities per viewer and route interaction to
 * the covered terminal only for the player holding the Network Tool. */
record LatticeViewerTests(SelfTest test,World world,int x,int y,int z) {
    private static final String PLATE="Lattice_Facade", SAMPLE="Ingredient_Bar_Copper", TOOL="Lattice_Network_Tool";
    private boolean check(boolean ok,String what) {return test.expect(ok,"Lattice visibility • "+what);}
    private Device cable() {return Device.at(world,x,y,z);}

    private String seen(PretendPlayer p) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var viewer=store.getComponent(actor,EntityViewer.getComponentType());
        if (viewer==null) return "no viewer";
        var names=new java.util.TreeSet<String>();
        int tones=0;
        for (var ref:viewer.visible) {
            if (!ref.isValid()) continue;
            var item=store.getComponent(ref,ItemComponent.getComponentType());
            if (item==null || ItemStack.isEmpty(item.getItemStack())) continue;
            var model=store.getComponent(ref,TransformComponent.getComponentType());
            if (model==null || model.getPosition().distanceSquared(x+.5,y+.5,z+.5)>1) continue;
            String id=item.getItemStack().getItemId();
            if (id.equals(PLATE)) names.add("plate");
            if (id.contains("_State_Tone_")) tones++;
            if (id.contains("Storage_Monitor")) names.add("screen");
            if (id.equals(SAMPLE)) names.add("sample");
        }
        if (tones>0) names.add("tones"+tones);
        return names.toString();
    }

    private void equip(PretendPlayer p,boolean off,boolean active) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var bar=off ? store.getComponent(actor,InventoryComponent.Utility.getComponentType()) :
            store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot()<0) bar.setActiveSlot((byte)0,actor,store);
        if (active) {
            var tool=new ItemStack(TOOL);
            if (off) check(tool.getItem().getUtility().isCompatible() && tool.getItem().getUtility().isUsable(),
                "the tool itself allows the utility hand");
            check(bar.getInventory().setItemStackForSlot(bar.getActiveSlot(),tool,true).succeeded(),
                "equip through a filtered "+(off?"utility":"main")+" slot");
        } else bar.getInventory().removeItemStackFromSlot(bar.getActiveSlot());
    }

    private void compare(PretendPlayer a,PretendPlayer b,String first,String second,String action,Runnable next) {
        test.when(()->first.equals(seen(a)) && second.equals(seen(b)),55,()->{
            check(first.equals(seen(a)) && second.equals(seen(b)),action+" "+seen(a)+" / "+seen(b));
            next.run();
        });
    }

    void run(PretendPlayer a,PretendPlayer b,Runnable done) {
        for (var p:java.util.List.of(a,b)) {p.keepUp(true);p.stand(x+.5,y+1,z+2.5);}
        test.place(x-1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x,y,z,"Lattice_Smart_Cable",UP);
        test.later(20,()->{
            var d=cable();
            short side=(short)SOUTH.ordinal();
            d.bays().setItemStackForSlot(side,new ItemStack("Lattice_Storage_Monitor"),false);
            d.bays().setItemStackForSlot((short)(side+6),new ItemStack(PLATE),false);
            d.bays().setItemStackForSlot((short)NORTH.ordinal(),new ItemStack("Lattice_Crafting_Terminal"),false);
            d.bays().setItemStackForSlot((short)(6+NORTH.ordinal()),new ItemStack(PLATE),false);
            d.bays().setItemStackForSlot((short)UP.ordinal(),new ItemStack("Lattice_Item_Tunnel"),false);
            d.bays().setItemStackForSlot((short)(6+UP.ordinal()),new ItemStack(PLATE),false);
            d.configure(NORTH,null,0,0);
            d.part(UP).configure(UP,null,414,0);
            d.part(SOUTH).configure(SOUTH,new ItemStack(SAMPLE),0,0);
            String wall="[plate]",inside="[sample, screen, tones4]";
            compare(a,b,wall,wall,"no tools",()->{
                equip(a,false,true);
                compare(a,b,inside,wall,"main hand",()->{
                    equip(b,true,true);
                    compare(a,b,inside,inside,"utility hand",()->{
                        equip(a,false,false);
                        compare(a,b,wall,inside,"one player puts the tool away",()->{
                            var p=new Vector3i(x,y,z);
                            check(Monitor.use(a.ref(),world,p,NORTH,false) && Monitor.use(b.ref(),world,p,NORTH,false),
                                "use the same covered face");
                            test.later(8,()->{
                                check("Open part".equals(a.text("ActionText")) && "VIEW CELLS".equals(b.text("BayTitle")),
                                    "only the inspector operates the terminal directly "+a.text("ActionText")+" / "+b.text("BayTitle"));
                                a.dismiss();
                                b.dismiss();
                                equip(b,true,false);
                                compare(a,b,wall,wall,"wall restored",()->{
                                    for (var face:java.util.List.of(NORTH,SOUTH,UP))
                                        cable().bays().removeItemStackFromSlot((short)(face.ordinal()+6));
                                    cable().changed();
                                    compare(a,b,inside,inside,"covers removed",done);
                                });
                            });
                        });
                    });
                });
            });
        });
    }
}
