package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.ui.BlockScreen.View;

/** Read the machine's actual work, including remote CPU assignments.
 * Only the meter changes between renders, leaving all drag targets in place. */
final class MachineMeters {
    private static final String CYAN="#34dcf5", GREEN="#61e79e", AMBER="#ffb353", FUEL="#ff9841";
    private MachineMeters() {}

    static boolean supported(Device d) {
        return d.assembler() || d.condenser() || d.kind.equals("Charger") || d.kind.equals("Vibration_Chamber");
    }

    static void arrange(View v,Device d,boolean details) {
        boolean chamber=d.kind.equals("Vibration_Chamber");
        v.visible("#WorkStatus",true);
        v.visible("#WorkTrack",true);
        v.visible("#FuelTrack",chamber);
        if (d.condenser()) {
            CondenserPanel.arrange(v,details);
        } else if (d.assembler()) {
            // The two rows of nine stay in place in both layouts.
            v.visible("#StockHeader",false);
            v.bounds("#WorkStatus",24,46,212,26);
            v.bounds("#WorkTrack",240,50,248,18);
        } else if (details) {
            if (chamber) {
                v.visible("#BayTitle",false);
                v.bounds("#WorkStatus",529,77,256,26);
                v.bounds("#Summary",529,212,256,20);
                v.bounds("#FuelTrack",529,232,256,10);
                v.bounds("#Detail",529,244,256,20);
                v.bounds("#WorkTrack",529,265,256,10);
            } else {
                v.bounds("#WorkStatus",529,214,256,24);
                v.bounds("#WorkTrack",529,239,256,14);
                v.bounds("#Summary",529,254,256,24);
                v.visible("#Detail",false);
            }
        } else {
            v.text("#BayTitle",chamber ? "Fuel" : "Input");
            v.bounds("#BayTitle",44,45,64,26);
            v.bounds("#SlotsText",351,45,54,26);
            v.bounds("#Bay0",44,129,48,48);
            v.bounds("#Output",353,129,48,48);
            if (chamber) {
                v.visible("#Flow",false);
                v.bounds("#WorkStatus",115,69,219,26);
                v.bounds("#Summary",115,98,219,23);
                v.bounds("#FuelTrack",115,123,219,14);
                v.bounds("#Detail",115,148,219,23);
                v.bounds("#WorkTrack",115,173,219,14);
                v.visible("#SlotLegend",true);
                v.bounds("#SlotLegend",24,235,464,26);
            } else {
                v.bounds("#Flow",312,138,30,30);
                v.bounds("#WorkStatus",119,106,218,26);
                v.bounds("#WorkTrack",119,142,184,22);
            }
        }
    }

    static void draw(View v,Device d,EnergyDisplay energy) {
        if (d.assembler()) assembler(v,d);
        else if (d.kind.equals("Charger")) charger(v,d);
        else if (d.kind.equals("Vibration_Chamber")) chamber(v,d,energy);
    }

    static int fraction(long value,long max) {
        if (value<=0 || max<=0) return 0;
        if (value>=max) return 100;
        return Math.clamp((int)(100.0*value/max),1,99);
    }

    static void bar(View v,String name,int width,int height,int pct,String colour,boolean stopped) {
        v.background(name+"Track",stopped ? "#713e19" : "#091621");
        v.background(name+"Fill",stopped ? AMBER : colour);
        v.visible(name+"Fill",pct>0);
        if (pct>0) v.bounds(name+"Fill",2,2,Math.max(1,(width-4)*pct/100),height-4);
    }

    private static void work(View v,String state,int pct,boolean stopped,boolean ready,int width,int height) {
        v.text("#WorkStatus",state+(pct>0 ? "   "+pct+"%" : ""));
        bar(v,"#Work",width,height,pct,ready ? GREEN : CYAN,stopped);
    }

    private static void assembler(View v,Device d) {
        boolean provider=d.assembly!=null, cpu=d.sharedWork!=null;
        boolean delivery=provider && d.assembly.returning();
        int pct=delivery ? 100 : Math.clamp(d.processingSteps(),0,100);
        boolean ready=!provider && !cpu && !d.assemblyBlocked && !d.result().isEmpty() && pct==0;
        boolean stopped=!d.online() || d.assemblyBlocked;
        String state;
        if (delivery) state="Provider busy";
        else if (!d.online() && !ready) state="Paused";
        else if (d.assemblyBlocked) state=switch (d.status) {
            case "Collect products" -> "Output full";
            case "Waiting for processor link" -> "CPU offline";
            case "Waiting for processor area" -> "CPU unloaded";
            default -> d.status;
        };
        else if (ready) state="Ready";
        else if (cpu) state=pct<100 ? "CPU batch" : "Waiting for CPU";
        else if (provider) state="Provider order";
        else if (pct>0) state="Assembling";
        else if (d.status.equals("Waiting for two matching tools")) state="Pair two tools";
        else if (!d.bays().isEmpty()) state="Needs ingredients";
        else state=d.craftingGrid().isEmpty() ? "Available to CPUs" : "Fit a pattern";
        work(v,state,ready ? 100 : pct,stopped && !ready,ready,248,18);
    }

    private static void charger(View v,Device d) {
        boolean details=v.shown("#Side");
        var input=d.bays().getItemStack((short)0);
        boolean empty=ItemStack.isEmpty(input), ready=empty && !d.result().isEmpty();
        var tool=Rechargeable.find(input);
        var recipe=empty || tool!=null ? null : Machines.selection(d);
        long target=tool==null ? Machines.chargeCost(d) : tool.capacity();
        long stored=tool!=null ? tool.stored() : Machines.chargeAvailable(d,target);
        boolean blocked=recipe!=null ? recipe.blocked() : tool!=null && stored==target && !d.result().isEmpty();
        boolean invalid=recipe!=null && recipe.product()==null;
        int cycle=tool==null ? ChargerCycle.percent(d) : 0;
        boolean paused=!empty && (!d.online() || !d.charging && stored<target);
        String state,hint;
        if (ready) { state="Ready"; hint="Take the result"; }
        else if (empty) { state="Idle"; hint="Add a Prism, a book or a rechargeable item"; }
        else if (blocked) { state="Output full"; hint="Clear the result slot to continue"; }
        else if (invalid) { state="Check input"; hint="Choose a Charger recipe"; }
        else if (paused) { state="Paused"; hint="Supply power or turn the Crank"; }
        else if (tool==null && cycle==0) { state="Starting"; hint="Preparing the next item"; }
        else { state="Charging"; hint=tool==null ? "Processing one item" : "Filling the item battery"; }
        // Only a completed recipe shows a full work bar. Before the clock
        // can start, a stopped socket reports its available power in amber.
        boolean reserve=cycle==0 && tool==null && !empty && !invalid && (paused || blocked);
        if (reserve) state+=" power";
        int pct=ready ? 100 : empty || invalid ? 0 : reserve || tool!=null ? fraction(stored,target) : cycle;
        work(v,state,pct,blocked || paused || invalid,ready,details ? 256 : 184,details ? 14 : 22);
        v.text("#Summary",ready ? hint : (tool!=null ? "Battery   " : empty ? "Buffer   " : "Power   ")+stored+" / "+target+" E");
        v.text("#Detail",ready ? "" : hint);
    }

    private static void chamber(View v,Device d,EnergyDisplay energy) {
        boolean details=v.shown("#Side");
        boolean blocked=ChamberBurn.blocked(d);
        int width=details ? 256 : 219, height=details ? 10 : 14;
        int pct=ChamberBurn.fuelPercent(d);
        int rate=fraction(1000L*ChamberBurn.current(d),ChamberBurn.ceiling(d));
        v.text("#WorkStatus",blocked ? "Output full" : d.fuelRemaining()==0 ? "Add fuel" : rate==0 ? "Standby" : "Generating");
        v.text("#Summary",ChamberBurn.summary(d,energy));
        v.text("#Detail",ChamberBurn.detail(d,energy,blocked));
        v.text("#SlotLegend",blocked ? "Remove the empty canisters to burn more lava"
            : "Orange shows fuel left. Cyan shows generation rate.");
        bar(v,"#Fuel",width,height,pct,FUEL,blocked);
        bar(v,"#Work",width,height,rate,CYAN,blocked);
    }
}
