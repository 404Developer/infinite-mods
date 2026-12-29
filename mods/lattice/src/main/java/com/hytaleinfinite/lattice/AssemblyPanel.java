package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

final class AssemblyPanel {
    private final Device d;
    private long revision=-1;
    private String activity;
    private List<ItemStack> materials,products;

    AssemblyPanel(Device d) { this.d=d; }
    boolean stale() { return revision!=d.inventoryRevision || !d.status.equals(activity); }

    private static List<ItemStack> stacks(ItemContainer tray) {
        var slots=new ArrayList<ItemStack>();
        for (short i=0;i<tray.getCapacity();i++) {
            var s=tray.getItemStack(i);
            slots.add(ItemStack.isEmpty(s) ? ItemStack.EMPTY : s);
        }
        return slots;
    }

    String select(String grid,int slot,boolean single,ItemContainer pockets) {
        if (d.assembly!=null) return "Provider order in progress";
        boolean output=grid.equals("OnHand");
        if (!output && !grid.equals("Targets") || slot<0 || slot>=9) return "";
        var tray=output ? d.result() : d.craftingGrid();
        var held=(output ? products : materials).get(slot);
        if (ItemStack.isEmpty(held) || held!=tray.getItemStack((short)slot)) return "Slot changed";
        if (Containers.move(tray,(short)slot,ContainerPort.of(pockets),single ? 1 : held.getQuantity())<=0)
            return "Inventory full";
        d.changed();
        return "";
    }

    String click(String button,int direction,ItemContainer pockets) {
        if (d.assembly!=null) return "Provider order in progress";
        switch (button) {
            case "Mode" -> d.mode=1-d.mode;
            case "Face" -> {
                int all=Direction.ALL.length;
                int index=Math.floorMod((d.access==0 ? all : d.face.ordinal())+direction,all+1);
                d.access=index==all ? 0 : 1;
                if (index!=all) d.face=Direction.ALL[index];
            }
            case "Action","Reset" -> {
                var tray=button.equals("Action") ? d.result() : d.craftingGrid();
                var port=ContainerPort.of(pockets);
                for (short i=0;i<tray.getCapacity();i++) Containers.move(tray,i,port,Integer.MAX_VALUE);
                d.changed();
                return tray.isEmpty() ? "" : "Inventory full";
            }
            default -> { return ""; }
        }
        d.changed();
        return "";
    }

    void show(BlockScreen.View view,String reply,Function<ItemStack,String> label) {
        revision=d.inventoryRevision;
        activity=d.status;
        var order=d.assembly;
        boolean cpu=d.sharedWork!=null;
        materials=order==null ? stacks(d.craftingGrid()) : order.display(false);
        products=order==null ? stacks(d.result()) : order.display(true);
        view.slots("#Targets",materials);
        view.slots("#OnHand",products);
        for (var key:List.of("Index","Previous","Next","Source","Search","Sort")) view.visible("#"+key,false);
        for (var key:List.of("Targets","OnHand","StockHeader","StockCaption","StockLabel","Bay0","Card","Mode","Face","Action","Reset"))
            view.visible("#"+key,true);
        view.text("#StockHeader","ASSEMBLY TRAY");
        view.text("#StockCaption",cpu ? "MATERIALS HELD BY CPU" : order==null ? "MATERIALS  /  CTRL-CLICK TO TAKE" : "MATERIALS  /  PROVIDER ORDER");
        view.text("#StockLabel",cpu ? "OUTPUT SENT TO CPU" : order==null ? "FINISHED PRODUCTS" : "RETURN TO PROVIDER");
        view.text("#Page",d.status);
        view.text("#BayTitle","PATTERN   /   SPEED CARDS");
        var r=Assembler.recipe(d.bays().getItemStack((short)0));
        view.text("#Summary",cpu ? "CPU batch" : order!=null ? "Provider order" : r==null ? "Fit a pattern or leave empty" : label.apply(Crafting.output(r)));
        int speed=Assembler.advance(d);
        view.text("#Detail",r==null && order==null && !cpu ? "Empty trays enable network jobs" :
            Math.ceilDiv(100,speed)+" ticks   /   "+Assembler.pulseCost(speed)+" E per tick");
        view.text("#ModeText",d.mode==0 ? "Auto push" : "Keep output");
        view.text("#FaceText",d.access==0 ? "All sides" : d.face.toString());
        view.text("#ActionText","Collect products");
        view.text("#ResetText","Return ingredients");
        if (order!=null || cpu) for (var key:List.of("Mode","Face","Action","Reset")) view.visible("#"+key,false);
        view.text("#Hint",cpu ? "The CPU manages these items" : order==null ? "Ctrl-click to load" : "Returns go to the sending provider");
        view.text("#Reply",reply);
    }
}
