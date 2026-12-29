package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import java.util.List;

/**
 * One nine-column work surface, one player inventory. Coordinates are in Hytale UI
 * units relative to the top container. The optional inspector adds width without
 * scaling slots or moving the work area relative to the player's hotbar.
 */
final class ConsoleLayout {
    private ConsoleLayout() {}

    enum Face { STORAGE, TRAY, ENCODER, MATERIALS, MACHINE, LIST, DETAILS, RECIPE }

    private static final List<String> TOOLS=List.of("ExtraTools","Explain","Sort","Source","Expand",
        "Options","IOFaces","Partition","Traffic","ToolToggle","Pin","Cable","PickPlace","MountedMove");

    static void icon(View v,String id,String item) {
        // A one-slot ItemGrid consumes the centre click even with dragging off.
        String path="Pages/Infinite/Lattice/Buttons/Lattice_"+item+".png";
        v.background("#"+id+"Icon",path,new PatchStyle(Value.of(path)));
    }

    private static void rail(View v,boolean wide) {
        v.bounds("#Rail",wide ? 868 : 565,8,44,672);
        int y=0;
        for (String id:TOOLS) {
            String key="#"+id;
            if (!v.shown(key)) continue;
            v.bounds(key,0,y,42,42);
            String action=v.label(key+"Text");
            if (!action.isEmpty()) v.tooltip(key,action);
            switch (id) {
                case "ExtraTools" -> v.tooltip(key,action);
                case "Source" -> {
                    icon(v,"Source","Interface");
                    v.tooltip(key,"Change view  /  "+action);
                }
                case "Sort" -> {
                    v.tooltip(key,"Sort  /  "+action);
                    v.text("#SortMark",action.equals("Clear") ? "X" : action.startsWith("Name") ? action.endsWith("-") ? "Z-A" : "A-Z" : action);
                }
                case "Expand" -> v.text("#ExpandMark",action.equals("Inventory") ? "-" : "+");
                case "Options" -> icon(v,"Option","Terminal");
                case "IOFaces" -> icon(v,"Port","IO_Port");
                case "Partition" -> icon(v,"Partition","Cell_Workbench");
                case "Traffic" -> {
                    icon(v,"Traffic",action.startsWith("Show") ? "View_Cell" : "Smart_Cable");
                    v.tooltip(key,action.startsWith("Show") ? "Filter: "+action.substring(action.indexOf('/')+1).strip() : action);
                }
                case "ToolToggle" -> {
                    icon(v,"Tool","Network_Tool");
                    v.tooltip(key,v.label("#ToolText"));
                }
                case "Pin" -> icon(v,"Pin","Memory_Card");
                case "Cable" -> icon(v,"Cable","Glass_Cable");
                case "PickPlace","MountedMove" -> icon(v,id.equals("PickPlace") ? "Move" : "Mounted",
                    action.startsWith("Cancel") ? "Inverter_Card" : "Portable_Item_Cell_1K");
            }
            y+=46;
        }
    }

    static void arrange(View v,Device d,Face face,boolean expanded,boolean numeric,boolean grid) {
        boolean wide=face==Face.DETAILS || face==Face.RECIPE;
        // An open inspector does not remove the work grid on a pattern terminal.
        boolean tray=v.shown("#Middle");
        boolean trays=face==Face.MATERIALS, list=face==Face.LIST;
        boolean machine=face==Face.MACHINE, small=machine || list || trays;
        boolean amount=wide && numeric && face!=Face.RECIPE;
        int width=amount ? 1050 : wide ? 915 : 612;
        v.bounds("#Dock",(1096-width)/2,0,width,690);
        v.bounds("#WorkFrame",0,0,512,expanded ? 690 : 352);
        v.visible("#PackFrame",!expanded);
        v.visible("#Side",wide);
        v.visible("#DirectAmount",amount);
        v.visible("#Machine",small || face==Face.DETAILS || face==Face.ENCODER);
        v.visible("#FullPanel",face==Face.DETAILS);
        v.visible("#Coach",wide);
        v.text("#SideTitle",face==Face.RECIPE ? "Recipe" : v.label("#SourceText").isBlank() ? "Details" : v.label("#SourceText"));
        v.visible("#DeviceState",!v.shown("#BrowserBar"));
        v.text("#DeviceState",v.label("#State"));
        v.tooltip("#OpenInventory","Open the full Hytale inventory");
        rail(v,wide);

        boolean pages=!machine && !trays && !v.shown("#HelpSheet");
        v.visible("#Pagination",pages);
        boolean providers=list && v.shown("#ProviderList");
        int pager=expanded ? 635 : tray ? 213 : providers ? 193 : list ? 156 : 298;
        v.bounds("#Pagination",0,pager,505,36);
        v.bounds("#Previous",tray ? 274 : 24,0,tray ? 36 : 46,34);
        v.bounds("#Page",tray ? 316 : 82,4,tray ? 130 : 240,26);
        v.bounds("#Next",tray ? 452 : 442,0,tray ? 36 : 46,34);
        v.bounds("#IndexScroll",24,44,480,tray ? 157 : expanded ? 573 : list ? 105 : 209);
        v.bounds("#ProviderList",24,46,480,expanded ? 575 : providers ? 144 : 240);
        v.bounds("#PageControls",0,261,506,82);
        v.visible("#Flow",false);
        boolean press=d.inscriber() && (machine || face==Face.DETAILS);
        v.visible("#PressInputs",press && machine);
        v.visible("#PressStatus",press);
        v.visible("#PressTrack",press);
        if (press) {
            v.bounds("#PressStatus",machine ? 167 : 529,machine ? 107 : 217,machine ? 184 : 256,26);
            v.bounds("#PressTrack",machine ? 167 : 529,machine ? 142 : 247,machine ? 144 : 256,22);
            v.visible("#Summary",machine);
            v.visible("#Detail",machine);
        }
        v.visible("#SlotLegend",false);
        v.visible("#Upgrades",false);
        if (face==Face.STORAGE) {
            v.visible("#Action",false);
            v.visible("#Reset",false);
        }
        v.visible("#StockStatus",!tray && !wide && !small && !expanded);
        v.text("#StockStatus",v.label("#Summary").isBlank() ? v.label("#State") : v.label("#Summary"));
        if (face==Face.ENCODER) {
            // The real blank and the encoded pattern flank the encode button.
            v.visible("#BayTitle",false);
            v.visible("#Summary",false);
            v.visible("#Detail",false);
            v.visible("#SlotsText",false);
            for (int i=5;i<10;i++) v.visible("#Bay"+i,false);
            v.bounds("#Bay0",274,251,48,48);
            v.bounds("#Output",440,251,48,48);
            v.bounds("#Action",328,258,106,34);
            v.bounds("#StockLeft",250,91,42,32);
            v.bounds("#SampleCaption",300,94,110,26);
            v.bounds("#StockRight",422,91,42,32);
            v.bounds("#Draft",151,302,103,34);
            v.visible("#Mode",false);
            v.visible("#Face",false);
            v.visible("#Reset",false);
            v.visible("#StripLabel",false);
            return;
        }
        v.bounds("#Draft",585,289,200,34);
        v.visible("#BayTitle",true);
        if (!small) {
            inspector(v,grid);
            if (face==Face.DETAILS && MachineMeters.supported(d)) MachineMeters.arrange(v,d,true);
            return;
        }
        if (trays) materials(v,d);
        else if (providers) {
            v.visible("#BayTitle",false);
            v.bounds("#Focus",24,237,48,48);
            v.bounds("#Summary",86,232,402,26);
            v.bounds("#Detail",86,258,402,26);
        } else if (list) filters(v,d);
        else machine(v,d);
        if ((machine || trays) && MachineMeters.supported(d)) MachineMeters.arrange(v,d,false);
        controls(v);
    }

    private static void inspector(View v,boolean grid) {
        v.bounds("#BayTitle",529,77,256,26);
        v.bounds("#Focus",529,112,48,48);
        v.bounds("#Summary",529,219,256,26);
        v.bounds("#Detail",529,246,256,26);
        v.bounds("#SlotsText",585,293,146,26);
        v.bounds("#Output",529,282,48,48);
        // Keep the output and number field independently accessible when both are present.
        boolean output=v.shown("#Output");
        v.bounds("#Amount",output ? 585 : 529,289,output ? 64 : 120,34);
        for (int i=0;i<10;i++) v.bounds("#Bay"+i,529+52*(i%5),112+52*(i/5),48,48);
        fittings(v,524,112);
        for (int i=0;i<3;i++) v.bounds("#PortCard"+i,529+52*i,282,48,48);
        cards(v,529,164,false);
        v.bounds("#Mode",529,435,124,34);
        v.bounds("#Face",661,435,124,34);
        v.bounds("#Action",529,525,grid ? 124 : 256,38);
        v.bounds("#Reset",529,569,256,34);
        if (grid) v.bounds("#CraftSystem",661,525,124,38);
        // Reset positions when switching a custom pattern or stock panel back to the inspector.
        v.bounds("#StockHeader",24,46,317,26);
        v.bounds("#StockCaption",24,78,333,26);
        v.bounds("#Targets",24,106,464,48);
        v.bounds("#StockLabel",24,163,464,26);
        v.bounds("#OnHand",24,192,464,48);
    }

    private static void cards(View v,int x,int y,boolean vertical) {
        for (int i=0;i<5;i++) v.bounds(i==0 ? "#Card" : "#Card"+i,x+(vertical ? 0 : 52*i),y+(vertical ? 52*i : 0),48,48);
    }

    private static void fittings(View v,int x,int y) {
        for (int i=0;i<12;i++) v.bounds("#Fit"+i,x+45*(i%6),y+46*(i/6),42,42);
    }

    private static void controls(View v) {
        var buttons=List.of("#Mode","#Face","#Action","#Reset");
        int count=0;
        for (String button:buttons) if (v.shown(button)) count++;
        if (count==0) return;
        int step=470/count,x=24;
        for (String button:buttons) if (v.shown(button)) {
            v.bounds(button,x,298,step-6,36);
            x+=step;
        }
    }

    private static void materials(View v,Device d) {
        v.visible("#BayTitle",false);
        v.bounds("#StockHeader",24,46,464,26);
        v.bounds("#StockCaption",24,72,464,26);
        v.bounds("#Targets",24,99,464,48);
        v.bounds("#StockLabel",24,150,464,26);
        v.bounds("#OnHand",24,177,464,48);
        v.bounds("#Focus",24,237,48,48);
        v.bounds("#Bay0",24,237,48,48);
        cards(v,488-Math.max(1,d.upgradeSlots())*52+4,237,false);
        int width=400-Math.max(1,d.upgradeSlots())*52;
        v.bounds("#Summary",82,233,width,26);
        v.bounds("#Detail",82,260,width,26);
    }

    private static void filters(View v,Device d) {
        v.visible("#BayTitle",false);
        v.bounds("#Focus",24,210,48,48);
        if (d.chest()) {
            v.bounds("#Bay0",24,213,48,48);
            v.bounds("#Bay1",76,213,48,48);
            v.bounds("#Summary",139,210,349,26);
            v.bounds("#Detail",139,237,349,26);
        } else if (d.provider()) {
            for (int i=0;i<9;i++) v.bounds("#Bay"+i,24+52*i,198,48,48);
            v.bounds("#Summary",24,257,226,26);
            v.bounds("#Detail",256,257,232,26);
        } else {
            v.bounds("#Bay0",24,210,48,48);
            int first=v.shown("#Card") ? 492-52*Math.max(1,d.upgradeSlots()) : 492;
            cards(v,first,210,false);
            v.bounds("#Summary",84,208,first-90,26);
            v.bounds("#Detail",84,235,first-90,26);
        }
    }

    static void press(View v,Device d) {
        if (!v.shown("#PressTrack")) return;
        var progress=InscriberCycle.progress(d);
        int pct=progress.percent();
        v.text("#PressStatus",progress.state()+(pct>0 ? "   "+pct+"%" : ""));
        boolean compact=v.shown("#PressInputs");
        MachineMeters.bar(v,"#Press",compact ? 144 : 256,22,pct,pct==100 ? "#61e79e" : "#34dcf5",progress.stopped());
        if (compact) {
            v.text("#Summary",progress.hint());
            v.text("#Detail",d.stroke==0 && pct<100 ? InscriberCycle.detail(d) : "");
        }
    }

    private static void machine(View v,Device d) {
        boolean cards=v.shown("#Card");
        v.bounds("#Summary",24,235,464,26);
        v.bounds("#Detail",24,261,464,26);
        v.bounds("#BayTitle",24,48,378,26);
        v.bounds("#Focus",232,119,48,48);
        if (cards) {
            int n=Math.max(1,d.upgradeSlots());
            v.visible("#Upgrades",true);
            v.bounds("#Upgrades",405,48,83,26);
            cards(v,432,n==5 ? 47 : 77,true);
            if (n>=4) {
                v.bounds("#Summary",24,235,394,26);
                v.bounds("#Detail",24,261,394,26);
                v.visible("#Upgrades",false);
            }
        }
        if (d.cable() || d.io()) {
            v.bounds("#BayTitle",122,48,330,26);
            fittings(v,122,81);
            for (int i=0;i<3;i++) v.bounds("#PortCard"+i,180+52*i,180,48,48);
            return;
        }
        if (d.rack()) {
            int cols=d.chest() ? 2 : 5;
            int x=(516-52*cols)/2;
            v.bounds("#BayTitle",x,66,310,26);
            for (int i=0;i<cols*2;i++) v.bounds("#Bay"+i,x+52*(i%cols),100+52*(i/cols),48,48);
            return;
        }
        int n=d.bayCount();
        if (v.shown("#Output")) {
            v.visible("#Flow",true);
            v.visible("#SlotsText",true);
            if (d.inscriber()) {
                v.text("#BayTitle","Press inputs");
                v.bounds("#BayTitle",24,45,132,26);
                v.bounds("#SlotsText",355,45,64,26);
                v.bounds("#Flow",319,138,30,30);
                v.bounds("#Output",357,129,48,48);
                for (int i=0;i<3;i++) v.bounds("#Bay"+i,102,77+52*i,48,48);
                return;
            }
            v.text("#BayTitle","Input");
            v.bounds("#BayTitle",n>=4 ? 37 : 99,45,180,26);
            v.bounds("#SlotsText",307,45,85,26);
            v.bounds("#Flow",221,138,30,30);
            v.bounds("#Output",304,129,48,48);
            for (int i=0;i<n;i++) v.bounds("#Bay"+i,n==1 ? 102 : 46+52*(i%2),n==1 ? 129 : 98+52*(i/2),48,48);
        } else if (n>0) {
            int x=((cards ? 426 : 512)-52*Math.min(n,5)+4)/2;
            for (int i=0;i<n;i++) v.bounds("#Bay"+i,x+52*(i%5),n<=5 ? 119 : 94+52*(i/5),48,48);
        } else {
            v.bounds("#BayTitle",24,48,375,26);
            v.bounds("#Focus",24,88,48,48);
            v.bounds("#Summary",88,84,cards ? 335 : 400,26);
            v.bounds("#Detail",88,111,cards ? 335 : 400,26);
            v.visible("#SlotLegend",true);
            v.bounds("#SlotLegend",24,179,cards ? 385 : 464,26);
            String value=v.label("#Value");
            v.text("#SlotLegend",value.isBlank() ? v.label("#Selection") : value);
        }
    }
}
