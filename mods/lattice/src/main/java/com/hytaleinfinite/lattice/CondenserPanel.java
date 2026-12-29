package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import java.util.List;

/** A virtual inlet. Material is handed to the machine only after the
 * destination and the current mode have both been checked on its world. */
final class CondenserPanel {
    private final Device d;
    private int mode=-1, credit=-1;
    private Condenser.Discard disposal;
    private boolean online, details;
    private ItemStack component, output;
    static final String CHANGED="Mode changed. Check before feeding";

    CondenserPanel(Device device) { d=device; }

    boolean modeChanged() { return mode>=0 && (mode!=d.mode || disposal!=d.discard); }

    String feed(ItemContainer items,short from,int count,ItemContainer pockets) {
        if (modeChanged()) return CHANGED;
        var held=items.getItemStack(from);
        if (ItemStack.isEmpty(held) || count<1) return "Slot changed";
        if (d.accepts(held)) return "Fit the component in Memory";
        var port=new Condenser(d);
        if (FluidParcel.parcel(held))
            return FluidParcel.deposit(port.fluids(),items,from,held).replaceFirst("^Stored ","Consumed ");
        if (LiquidMeasure.drain(held)!=null || TankExchange.reservoir(held))
            return FluidContainers.exchange(port.fluids(),items,from,held,pockets) ? "Emptied" : "Cannot empty here";
        int n=Containers.move(items,from,port,count);
        return n>0 ? "Consumed "+n : "No input accepted";
    }

    static void arrange(View v,boolean details) {
        v.visible("#Flow",!details);
        v.visible("#SlotLegend",true);
        v.visible("#Focus",true);
        v.slots("#Focus",List.of(ItemStack.EMPTY));
        v.text("#BayTitle","Memory");
        v.text("#SlotLegend",details ? "Feed" : "Feed (consumed)");
        if (details) {
            v.bounds("#BayTitle",529,77,80,26);
            v.bounds("#SlotLegend",636,77,70,26);
            v.bounds("#SlotsText",730,77,55,26);
            v.bounds("#Bay0",533,112,48,48);
            v.bounds("#Focus",631,112,48,48);
            v.bounds("#Output",731,112,48,48);
            v.bounds("#WorkStatus",529,165,256,26);
            v.bounds("#WorkTrack",529,194,256,16);
            v.bounds("#Summary",529,215,256,26);
            v.bounds("#Detail",529,243,256,26);
        } else {
            v.bounds("#BayTitle",40,54,96,26);
            v.bounds("#SlotLegend",179,54,151,26);
            v.bounds("#SlotsText",408,54,80,26);
            v.bounds("#Bay0",44,92,48,48);
            v.bounds("#Focus",216,92,48,48);
            v.bounds("#Flow",324,101,30,30);
            v.bounds("#Output",408,92,48,48);
            v.bounds("#WorkStatus",24,154,464,26);
            v.bounds("#WorkTrack",24,184,464,20);
            v.bounds("#Summary",24,215,464,26);
            v.bounds("#Detail",24,246,464,26);
        }
    }

    void update(View v) {
        var memory=d.bays().getItemStack((short)0);
        var result=d.result().getItemStack((short)0);
        if (!modeChanged() && credit==d.progress && component==memory && output==result
                && online==d.online() && details==v.shown("#Side")) return;
        mode=d.mode;
        disposal=d.discard;
        credit=d.progress;
        component=memory;
        output=result;
        online=d.online();
        details=v.shown("#Side");
        var gauge=Condenser.gauge(d);
        v.text("#WorkStatus",gauge.state());
        v.text("#Summary",gauge.balance());
        v.text("#Detail",gauge.hint());
        MachineMeters.bar(v,"#Work",details ? 256 : 464,details ? 16 : 20,gauge.percent(),
            "#34dcf5",gauge.stopped());
    }
}
