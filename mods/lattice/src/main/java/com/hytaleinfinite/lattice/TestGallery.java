package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Four independent experiments per work area. Build the whole page or
 * pick one by name. All writes remain inside WorkArea's checked transaction. */
final class TestGallery {
    private TestGallery() {}
    @FunctionalInterface private interface Load { void run(Device d) throws IOException; }
    private record Part(int x,int y,int z,String kind,Load load) {}
    private record Row(String key,List<Part> parts) {
        Row(String name) { this(name,new ArrayList<>()); }
        Row at(int x,int y,int z,String kind,Load load) {
            if (x<0 || x>=16 || y<0 || y>=16 || z< -1 || z>1
                    || parts.stream().anyMatch(p->p.x==x && p.y==y && p.z==z))
                throw new IllegalArgumentException("Invalid layout "+key+" "+x+", "+y+", "+z);
            parts.add(new Part(x,y,z,kind,load));
            return this;
        }
        Row add(String kind,Load load) {
            int x=parts.stream().filter(p->p.y==0 && p.z==0).mapToInt(p->p.x).max().orElse(0);
            return at(x+1,0,0,kind,load);
        }
        Row add(String... kinds) {
            for (String kind:kinds) add(kind,null);
            return this;
        }
        Row powered() { return add("Creative_Energy_Cell"); }
        Row stock() { return powered().add("Drive",TestGallery.sample()).add("Crafting_Terminal"); }
        Row crafting(String size) { return stock().add("Crafting_Storage_"+size); }
        // A directional provider isolates its output face. Feed the assembler
        // from behind so the power does not reconnect the two networks.
        Row assembler(Direction output) {
            var provider=parts.getLast();
            int x=provider.x+output.dx, y=provider.y+output.dy;
            return at(x,y,0,"Assembler",null).at(x,y,-1,"Creative_Energy_Cell",null);
        }
        Row provider(int lock) {
            return add("Pattern_Provider",d->{
                d.configure(Direction.EAST,null,lock,0);
                facade(d);
            }).assembler(Direction.EAST);
        }
        // The machine face is isolated. Keep providers side by side on
        // the grid and give each its own machine above the shared row.
        Row overhead(int priority) {
            add("Pattern_Provider",d->{
                d.configure(Direction.UP,null,0,0);
                d.priority=priority;
                facade(d);
            });
            return assembler(Direction.UP);
        }
        Row sample(String kind,String key) { return add(kind,d->d.configure(Direction.NORTH,item(key),10,0)); }
        Row charged(String name) { return add("Charger",feed(name)); }
        Row press(String family,String input) {
            return add("Inscriber",d->{ bay(d,0,item(family+"_Press")); bay(d,1,item(input)); });
        }
        Row port(boolean fill,boolean liquid,int access,int speed) {
            return add("IO_Port",d->{
                d.mode=fill ? 1 : 0;
                d.access=access;
                for (int i=0;i<speed;i++) card(d,i,"Speed");
                bay(d,0,cell(liquid,"1K",fill ? 0 : liquid ? 27000 : 512));
            });
        }
    }
    private static ItemStack item(String name) {
        return new ItemStack(name.startsWith("Ingredient_") || name.startsWith("Rock_") || name.equals("Metal_Iron")
            ? name : "Lattice_"+name);
    }
    private static void bay(Device d,int slot,ItemStack item) throws IOException {
        if (ItemStack.isEmpty(item) || !IndexEntry.known(item) || slot>=d.bays().getCapacity()
            || !d.bays().setItemStackForSlot((short)slot,item,false).succeeded())
            throw new IOException("Cannot stock "+d.kind+" slot "+slot+" with "+item);
    }
    private static void card(Device d,int slot,String kind) throws IOException {
        var card=item(kind+"_Card");
        if (!IndexEntry.known(card) || d.card()==null || slot>=d.card().getCapacity()
            || !d.card().setItemStackForSlot((short)slot,card,false).succeeded())
            throw new IOException("Cannot install "+kind+" on "+d.kind);
    }
    private static void facade(Device d) throws IOException {
        bay(d,0,Crafting.encode("Lattice_Cut_Facade_Rock_Stone"));
    }
    private static ItemStack cell(boolean liquid,String size,int amount) throws IOException {
        var blank=item((liquid ? "Fluid" : "Item")+"_Cell_"+size);
        if (amount==0) return blank;
        var cell=Cell.read(blank);
        if (cell==null || cell.add(liquid ? null : item("Rock_Stone"),liquid ? "Water" : null,amount)!=amount)
            throw new IOException("Cannot prepare "+size+" cell");
        return cell.save(blank);
    }
    private static Load sample() {
        return d->{
            var blank=item("Item_Cell_4K");
            var cell=Cell.read(blank);
            for (String id:List.of("Rock_Stone","Cable_Anchor","Prism","Ingredient_Bar_Copper","Silicon","Sky_Stone"))
                if (cell==null || cell.add(item(id),null,64)!=64) throw new IOException("Cannot seed "+id);
            bay(d,0,cell.save(blank));
            if (!d.chest()) bay(d,1,cell(true,"4K",64000));
        };
    }
    private static Load feed(String name) { return d->bay(d,0,item(name)); }
    private static Load speed(int n) { return d->{ for (int i=0;i<n;i++) card(d,i,"Speed"); }; }
    private static Load request(int count) {
        return d->{
            for (int i=0;i<count;i++) if (!d.requestStock(i,item(List.of("Rock_Stone","Prism","Cable_Anchor").get(i)),false,8*(i+1)))
                throw new IOException("Cannot prepare Interface");
        };
    }
    private static Load link(int address,boolean input) {
        return d->d.configure(input ? Direction.WEST : Direction.EAST,null,address,input ? 0 : 1);
    }
    private static final Map<String,List<Row>> PAGES=new LinkedHashMap<>();
    private static final Map<String,Row> SINGLE=new LinkedHashMap<>();
    private static Row row(String key) { return new Row(key); }
    private static void page(String key,Row a,Row b,Row c,Row d) {
        var rows=List.of(a,b,c,d);
        if (PAGES.put(key,rows)!=null) throw new IllegalArgumentException(key);
        for (var row:rows) if (SINGLE.put(row.key,row)!=null) throw new IllegalArgumentException(row.key);
    }

    static {
        page("cells",
            row("large-drive").powered().add("Drive",d->{ for (int i=0;i<10;i++) bay(d,i,cell(false,"256K",1000*(i+1))); }).add("Terminal"),
            row("mixed-drive").stock().add("Storage_Monitor","Cell_Workbench"),
            row("water-chest").powered().add("Cell_Chest",d->bay(d,0,cell(true,"16K",8000))).add("Terminal"),
            row("stone-chest").powered().add("Cell_Chest",sample()).add("Crafting_Terminal"));
        page("io",
            row("unload-items").stock().port(false,false,0,0),
            row("fill-items").stock().port(true,false,0,0),
            row("unload-water").stock().port(false,true,0,0),
            row("fill-water").stock().port(true,true,0,0));
        page("io-rules",
            row("hold-full").stock().port(true,false,2,1),
            row("hold-empty").stock().port(false,true,1,1),
            row("fast-unload").stock().port(false,false,0,3),
            row("fast-fill").stock().port(true,true,0,3));
        page("printing",
            row("logic-print").powered().press("Logic","Ingredient_Bar_Gold"),
            row("silicon-print").powered().press("Silicon","Silicon"),
            row("calculation-print").powered().press("Calculation","Prism"),
            row("engineering-print").powered().press("Engineering","Ingredient_Bar_Iron"));
        page("dies",
            row("logic-die").powered().press("Logic","Blank_Die"),
            row("silicon-die").powered().press("Silicon","Metal_Iron"),
            row("calculation-die").powered().press("Calculation","Blank_Die"),
            row("engineering-die").powered().press("Engineering","Metal_Iron"));
        page("processors",
            processor("Logic"),processor("Calculation"),processor("Engineering"),
            row("alternate-print").powered().press("Engineering","Rock_Gem_Diamond"));
        page("powders",
            row("prism-grinding").powered().add("Inscriber",feed("Prism")),
            row("phase-grinding").powered().add("Inscriber",feed("Phase_Crystal")),
            row("sky-grinding").powered().add("Inscriber",feed("Sky_Stone")),
            row("rift-grinding").powered().add("Inscriber",feed("Phase_Pearl")));
        page("charging",
            row("crank-power").add("Crank").charged("Prism"),
            row("charge-tool").powered().charged("Colour_Applicator"),
            row("charge-book").powered().charged("Blank_Book"),
            row("charge-compass").powered().charged("Survey_Compass"));
        page("interfaces",
            row("interface-blank").stock().add("Interface"),
            row("interface-one").stock().add("Interface",request(1)),
            row("interface-three").stock().add("Interface",request(3)),
            row("interface-buffer").stock().add("Interface",d->d.mode=2));
        page("subnets",
            subnet("shared-interface",0,0),subnet("local-interface",1,0),
            subnet("stocked-interface",0,1),subnet("buffered-interface",2,3));
        page("providers",
            row("basic-provider").crafting("1K").provider(0),
            row("parallel-provider").crafting("4K").add("Crafting_Accelerator").overhead(0).overhead(0),
            row("provider-access").crafting("4K").overhead(0).add("Pattern_Access_Terminal"),
            row("provider-all-sides").crafting("16K").add("Pattern_Provider",d->{facade(d);d.unfiltered=true;}).add("Assembler")
                .at(5,1,0,"Assembler",null).at(5,0,1,"Assembler",null));
        page("locks",
            row("lock-high").crafting("1K").provider(1),row("lock-low").crafting("1K").provider(2),
            row("lock-pulse").crafting("1K").provider(3),row("lock-return").crafting("1K").provider(4));
        page("dispatch",
            row("lock-after-pulse").crafting("1K").provider(5),row("lock-after-product").crafting("1K").provider(6),
            row("mixed-delivery").crafting("1K").add("Pattern_Provider",d->{facade(d);d.face=Direction.EAST;d.mode=1;}).add("Assembler"),
            row("priority-provider").crafting("4K").overhead(0).overhead(100));
        page("cpus",
            row("cpu-small").crafting("1K").add("Crafting_Monitor").provider(0),
            row("cpu-parallel").crafting("4K").add("Crafting_Accelerator","Crafting_Accelerator","Crafting_Monitor").provider(0),
            row("cpu-bank").crafting("64K").add("Crafting_Storage_256K","Crafting_Unit","Crafting_Monitor").provider(0),
            row("cpu-choice").crafting("1K").add("Smart_Cable","Crafting_Storage_16K","Crafting_Monitor").provider(0));
        page("patterns",
            row("encode").stock().add("Pattern_Terminal",d->bay(d,0,item("Blank_Pattern").withQuantity(8))),
            row("missing-stock").powered().add("Drive",feed("Item_Cell_1K")).add("Crafting_Terminal","Crafting_Storage_1K").provider(0),
            row("no-machine").crafting("1K").add("Pattern_Provider",TestGallery::facade),
            row("multiple-pages").crafting("16K").add("Pattern_Access_Terminal","Controller")
                .overhead(0).overhead(0).overhead(0).overhead(0).overhead(0));
        page("displays",
            row("count-stone").stock().sample("Storage_Monitor","Rock_Stone"),
            row("convert-prism").stock().sample("Conversion_Monitor","Prism"),
            row("above-ten").stock().sample("Level_Emitter","Rock_Stone"),
            row("below-ten").stock().add("Level_Emitter",d->d.configure(Direction.NORTH,item("Sky_Dust"),10,1)));
        page("energy",
            row("external-power").add("Energy_Acceptor","Energy_Cell","Terminal"),
            row("power-storage").powered().add("Dense_Energy_Cell","Energy_Cell","Energy_Emitter"),
            row("generate").add("Vibration_Chamber","Power_Fibre","Energy_Cell","Charger"),
            row("resonance").add("Resonance_Generator","Energy_Cell","Energy_Emitter","Terminal"));
        page("radios",radio("base-range",0),radio("four-boosters",4),radio("half-stack",32),radio("full-stack",64));
        page("routing",
            row("split-colours").powered().add("Smart_Cable_Red","Smart_Cable_Blue","Terminal"),
            row("colour-bridge").powered().add("Smart_Cable_Red","Glass_Cable","Smart_Cable_Blue","Terminal"),
            row("dense-feed").powered().add("Controller","Smart_Dense_Cable","Smart_Cable","Terminal"),
            row("controller-conflict").powered().add("Controller","Covered_Cable","Controller","Terminal"));
        page("capacity",limit("channel-limit",8,false),limit("channel-starved",9,false),
            limit("thin-branch",9,true),row("channel-fork").powered().add("Controller","Smart_Cable","Terminal")
                .at(3,1,0,"Terminal",null).at(3,0,-1,"Terminal",null).at(3,0,1,"Terminal",null));
        page("ports",
            bus("slow-export","Export_Bus","Interface",0),bus("fast-export","Export_Bus","Interface",4),
            bus("automatic-press","Export_Bus","Inscriber",2),bus("automatic-charge","Export_Bus","Charger",1));
        page("imports",
            row("from-chest").stock().add("Import_Bus",d->d.face=Direction.EAST).add("Cell_Chest",sample()),
            row("from-interface").stock().add("Import_Bus",d->d.face=Direction.EAST).add("Interface",request(1)),
            row("from-press").stock().add("Import_Bus",d->d.face=Direction.EAST).press("Logic","Ingredient_Bar_Gold"),
            row("from-charger").stock().add("Import_Bus",d->d.face=Direction.EAST).charged("Prism"));
        page("tunnels",tunnel("items","Item",1),tunnel("fluids","Fluid",1),
            tunnel("light","Light",1),tunnel("signals","Signal",1));
        page("trunks",tunnel("energy-link","Power",1),tunnel("network-link","Network",1),
            tunnel("item-fanout","Item",2),tunnel("network-fanout","Network",2));
        page("switches",
            row("normally-open").powered().add("Toggle_Bus","Terminal"),
            row("normally-closed").powered().add("Inverted_Toggle_Bus","Terminal"),
            row("light-sensor").powered().add("Light_Detector","Glass_Cable","Bright_Panel"),
            row("panels").powered().add("Dark_Panel","Illuminated_Panel","Bright_Panel"));
        page("spatial",
            row("pylon-straight").powered().add("Spatial_IO_Port","Spatial_Pylon","Spatial_Pylon","Spatial_Pylon"),
            row("pylon-corner").powered().add("Spatial_IO_Port","Spatial_Pylon","Spatial_Pylon").at(4,1,0,"Spatial_Pylon",null),
            row("pylon-post").powered().add("Spatial_IO_Port",feed("Spatial_Cell_2"))
                .add("Spatial_Pylon").at(3,1,0,"Spatial_Pylon",null),
            row("anchor").powered().add("Controller","Spatial_Anchor","Drive","Terminal"));
        page("bridge",ring("ring-horizontal",false,true),ring("ring-upright",true,true),
            ring("ring-incomplete",true,false),row("ring-link-only").powered().add("Quantum_Link","Terminal"));
    }

    private static Row processor(String family) {
        return row(family.toLowerCase(Locale.ROOT)+"-chip").powered().add("Inscriber",d->{
            bay(d,0,item(family+"_Print"));
            bay(d,1,item("Ingredient_Bar_Copper"));
            bay(d,2,item("Silicon_Print"));
        });
    }
    private static Row radio(String name,int boosters) {
        return row(name).stock().add("Wireless_Access_Point",d->{
            if (boosters>0) bay(d,0,item("Wireless_Booster").withQuantity(boosters));
        });
    }
    private static Row subnet(String key,int mode,int samples) {
        return row(key).stock().add("Interface",d->{ d.mode=mode; request(samples).run(d); })
            .add("Storage_Bus",d->{d.face=Direction.WEST; d.isolatedFace=Direction.WEST;})
            .add("Creative_Energy_Cell","Terminal");
    }
    private static Row limit(String key,int count,boolean controller) {
        var row=row(key).powered();
        if (controller) row.add("Controller");
        row.add("Smart_Cable");
        for (int i=0;i<count;i++) row.add("Terminal");
        return row;
    }
    private static Row bus(String key,String bus,String target,int upgrades) {
        return row(key).stock().add(bus,d->{
            d.configure(Direction.EAST,item("Prism"),0,0);
            speed(upgrades).run(d);
        }).add(target,d->{ if (d.interfaceUnit()) d.mode=2; });
    }
    private static Row tunnel(String key,String medium,int outputs) {
        String kind=medium+"_Tunnel";
        var row=row(key).add(kind,link(77,true)).powered().add("Smart_Cable").add(kind,link(77,false));
        if (medium.equals("Light")) row.at(0,0,0,"Bright_Panel",null);
        boolean network=medium.equals("Network");
        if (network) row.at(0,0,0,"Controller",null).at(0,1,0,"Creative_Energy_Cell",null);
        if (network || medium.equals("Item")) {
            String target=network ? "Terminal" : "Interface";
            Load local=network ? null : d->d.mode=2;
            row.add(target,local).powered();
            // An air gap keeps the receivers' grids separate from each other.
            if (outputs>1) row.at(3,1,0,"Smart_Cable",null).at(3,2,0,kind,link(77,false))
                .at(4,2,0,target,local).at(5,2,0,"Creative_Energy_Cell",null);
        } else if (outputs>1) row.at(3,1,0,kind,link(77,false));
        return row;
    }
    private static Row ring(String name,boolean vertical,boolean complete) {
        var row=row(name).powered().add("Smart_Cable");
        for (int x=3;x<=5;x++) for (int h=0;h<=2;h++) {
            if (!complete && x==5 && h==2) continue;
            row.at(x,vertical ? h : 0,vertical ? 0 : h-1,x==4 && h==1 ? "Quantum_Link" : "Quantum_Ring",null);
        }
        return row;
    }

    static List<String> pages() { return List.copyOf(PAGES.keySet()); }
    static List<String> names() { return List.copyOf(SINGLE.keySet()); }
    private static List<Row> select(String key) {
        var name=key.toLowerCase(Locale.ROOT);
        var row=SINGLE.get(name);
        return row==null ? PAGES.get(name) : List.of(row);
    }
    static String title(String key) {
        var rows=select(key);
        if (rows==null || rows.size()==1) return key;
        return key+"   /   "+String.join(", ",rows.stream().map(Row::key).toList());
    }
    static SpatialContents layout(String name,SpatialField area) throws IOException {
        var rows=select(name);
        if (rows==null) return null;
        var contents=new SpatialContents(area.volume());
        var blocks=BlockType.getAssetMap();
        for (int i=0;i<rows.size();i++) for (var part:rows.get(i).parts) {
            int index=blocks.getIndexOrDefault("Lattice_"+part.kind,-1);
            if (index<=0 || !SpatialTransfer.supported(blocks.getAsset(index)))
                throw new IOException("Unavailable test block "+part.kind);
            contents.states[256*part.y+16*(2+i*4+part.z)+part.x]=SpatialContents.state(index,RotationTuple.NONE_INDEX,0);
        }
        return contents;
    }

    static boolean equip(World w,SpatialField area,String key) throws IOException {
        var rows=select(key);
        if (rows==null) return false;
        for (int i=0;i<rows.size();i++) for (var part:rows.get(i).parts) {
            var d=Device.at(w,area.x()+part.x,area.y()+part.y,area.z()+2+i*4+part.z);
            if (d==null || !d.kind.equals(part.kind) && !d.cable()) throw new IOException("Missing test block "+part.kind);
            if (part.load!=null) part.load.run(d);
            d.changed();
        }
        return true;
    }
}
