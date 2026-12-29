package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.packets.buildertools.BuilderToolPrefabPreview;
import com.hypixel.hytale.protocol.packets.interface_.BlockChange;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.LinkedHashMap;
import java.util.Map;

/** A read-only, client-local prefab. No clipboard, world placement,
 * claims, inventory access or builder permissions are involved. */
final class GuideModel {
    private final Map<Integer,BlockChange> blocks=new LinkedHashMap<>();
    private static int key(int x,int y,int z) { return x+64*y+4096*z; }
    private void aim(int x,int y,int z,Direction front) {
        var b=blocks.get(key(x,y,z));
        b.rotation=(byte)BlockFrame.facing(front,0).rotation().index();
    }
    private void put(int x,int y,int z,String name) {
        place(x,y,z,"Lattice_"+name,RotationTuple.NONE_INDEX);
    }
    private void point(int x,int y,int z,String name,Direction face) {
        put(x,y,z,name);
        aim(x,y,z,face);
    }
    private void place(int x,int y,int z,String id,int rotation) {
        int index=BlockType.getAssetMap().getIndexOrDefault(id,-1);
        if (index>0) blocks.put(key(x,y,z),new BlockChange(x,y,z,index,(byte)rotation));
    }
    // Render a pack machine when installed. In a standalone world show
    // the Lattice side of the connection and leave the host space empty.
    private void host(int x,int y,int z,String id,Direction top) {
        place(x,y,z,id,Blocks.rotationFacing(top));
    }
    private void row(int x,int y,int z,String... ids) {
        for (String name:ids) put(x++,y,z,name);
    }
    private void base(String... ids) { row(-ids.length/2,0,0,ids); }
    private void power(int x,int y) { put(x,y,-1,"Energy_Cell"); }
    private void ring(int x) {
        for (int i=-1;i<=1;i++) for (int j=0;j<3;j++)
            put(x+i,j,0,i==0 && j==1 ? "Quantum_Link" : "Quantum_Ring");
    }
    private void pair() { ring(-2); ring(2); }
    private void cpu() {
        base("Crafting_Unit","Crafting_Accelerator","Crafting_Unit");
        row(-1,1,0,"Crafting_Storage_1K","Crafting_Monitor","Crafting_Storage_4K");
    }
    private void workshop() {
        base("Vibration_Chamber","Energy_Cell","Drive","Drive","Crafting_Terminal");
        row(-1,1,0,"Smart_Cable","Controller","Drive");
    }
    private void printing() {
        for (int x=-2;x<=2;x+=2) {
            put(x,0,0,"Inscriber");
            point(x,0,-1,"Pattern_Provider",Direction.SOUTH);
        }
        row(-2,1,-1,"Smart_Cable","Crafting_Storage_4K","Drive","Controller","Pattern_Terminal");
        power(1,0);
    }
    private void hoppers() {
        put(0,0,0,"Sky_Stone_Chest");
        host(0,1,0,"Signals_Hopper",Direction.UP);
        for (int x=-2;x<=2;x+=2) {
            put(x,2,0,"Inscriber");
            power(x,2);
            host(x,3,0,"Signals_Hopper",Direction.UP);
        }
        host(-1,2,0,"Signals_Hopper",Direction.WEST);
        host(1,2,0,"Signals_Hopper",Direction.EAST);
    }
    private void process(String machine,String memory) {
        base("Pattern_Terminal","Drive","Pattern_Provider",machine);
        aim(0,0,0,Direction.EAST);
        row(-1,1,0,"Controller","Crafting_Storage_"+memory);
        power(-1,0);
    }
    private void farm(String source,String crop) {
        // Three independent routes. Only the west face grows a harvestable bud.
        put(0,-2,0,"Energy_Cell"); put(0,-1,0,"Growth_Accelerator");
        put(0,0,0,source); host(-1,0,0,"Lattice_"+crop,Direction.WEST);
        put(0,1,0,"Prism_Glass"); put(0,0,-1,"Prism_Glass");
        row(-5,0,0,"Sky_Stone_Chest","Storage_Bus","Energy_Cell","Annihilation_Plane");
        aim(-4,0,0,Direction.WEST); aim(-2,0,0,Direction.EAST);
        row(1,0,0,"Formation_Plane","Energy_Cell","Import_Bus","Sky_Stone_Chest");
        aim(1,0,0,Direction.WEST); aim(3,0,0,Direction.EAST);
        point(0,0,1,"Annihilation_Plane",Direction.NORTH);
        put(0,0,2,"Energy_Cell");
        point(0,0,3,"Storage_Bus",Direction.SOUTH);
        put(0,0,4,"Sky_Stone_Chest");
    }
    private void trough(String device) {
        base("Sky_Stone","Sky_Stone","Sky_Stone","Sky_Stone","Sky_Stone");
        for (int x:new int[]{-2,2}) put(x,1,0,"Prism_Glass");
        for (int z:new int[]{-1,1}) row(-1,1,z,"Radiant_Glass","Radiant_Glass","Radiant_Glass");
        point(0,2,0,device,Direction.DOWN); put(0,2,-1,"Glass_Cable");
        row(0,2,-2,"Drive","Energy_Cell");
    }
    // Parallel pylon runs at diagonally opposite corners enclose exactly
    // width x height x depth spaces. Route the supply outside the field.
    private void field(int width,int height,int depth) {
        int left=-(width+1)/2,back=-(depth+1)/2,right=left+width+1,front=back+depth+1;
        for (int x=left;x<=right;x++) {
            put(x,0,back,"Spatial_Pylon");
            put(x,height+1,front,"Spatial_Pylon");
        }
        for (int z=back;z<=front;z++) put(left-1,0,z,"Smart_Cable");
        for (int y=1;y<=height+1;y++) put(left-1,y,front,"Smart_Cable");
        row(left-1,0,front+1,"Controller","Spatial_IO_Port","Dense_Energy_Cell");
    }

    // Alternate views compare two working arrangements, or show a fault
    // alongside the repair. The text and item selection stay on the topic.
    static int variants(int topic) {
        return switch (topic) {
            case 1,2,3,6,7,9,10,11,17,19,23,27,30,36,42,44,45,46,47,51,59,64,69,73,79,82,92,95,
                100,107,110,113,114,116,117,118,124,125 -> 2;
            default -> 1;
        };
    }

    private void display(int topic,boolean other) {
        switch (topic) {
            case 1 -> {
                base("Vibration_Chamber","Cell_Chest");
                if (other) put(1,0,0,"Terminal");
            }
            case 2 -> {
                if (other) printing();
                else base("Vibration_Chamber","Inscriber","Sky_Stone_Chest");
            }
            case 3 -> {
                base("Cell_Workbench","IO_Port","Drive","Terminal");
                if (other) { row(0,1,0,"Fluid_Export_Bus","Sky_Stone_Tank"); aim(0,1,0,Direction.EAST); }
                power(0,0);
            }
            case 4 -> { base("Controller","Smart_Dense_Cable","Smart_Cable","Drive","Terminal"); power(-2,0); }
            case 5 -> { workshop(); put(0,2,0,"Wireless_Access_Point"); }
            case 6 -> {
                if (other) base("Sky_Stone_Tank","Fluid_Import_Bus","Drive","Fluid_Export_Bus","Sky_Stone_Tank");
                else base("Sky_Stone_Chest","Import_Bus","Drive","Export_Bus","Sky_Stone_Chest");
                row(-1,1,0,"Terminal","Controller","Energy_Cell");
                aim(-1,0,0,Direction.WEST); aim(1,0,0,Direction.EAST);
            }
            case 7 -> {
                farm("Flawless_Budding_Prism",other ? "Small_Prism_Bud" : "Prism_Cluster");
            }
            case 8 -> { process("Assembler","1K"); put(-2,1,0,"Crafting_Terminal"); }
            case 9 -> {
                cpu();
                if (other) row(-1,0,-1,"Drive","Controller","Crafting_Terminal");
                power(-1,0);
            }
            case 10 -> process(other ? "Charger" : "Inscriber","4K");
            case 11 -> {
                if (other) { ring(0); put(0,0,-1,"Energy_Acceptor"); }
                else { pair(); put(-2,0,-1,"Drive"); put(2,0,-1,"Terminal"); }
                if (!other) { power(-2,1); power(2,1); }
            }
            case 12 -> { field(2,2,2); row(0,1,0,"Sky_Stone_Chest","Inscriber"); }
            case 13 -> { base("Charger","Inscriber","Crafting_Terminal","Pattern_Terminal"); power(0,0); }
            case 14 -> { base("Meteor_Core","Inscriber","Cell_Chest","Drive","Controller"); power(2,0); }
            case 15 -> { process("Assembler","16K"); put(1,1,0,"Crafting_Monitor"); }
            case 16 -> base("Cell_Workbench","Cell_Chest");
            case 17 -> {
                base("Crank","Drive","Glass_Cable","Terminal");
                if (other) put(-1,1,0,"Energy_Cell");
            }
            case 18 -> { put(0,0,0,"Charger"); put(0,0,-1,"Energy_Acceptor"); }
            case 19 -> {
                base("Resonance_Generator","Cell_Chest","Power_Fibre","Cell_Chest");
                if (other) put(2,0,0,"Dense_Energy_Cell");
            }
            case 20 -> { base("Vibration_Chamber","Energy_Cell","Dense_Energy_Cell"); put(0,1,0,"Energy_Emitter"); }
            case 21 -> base("Resonance_Generator","Energy_Acceptor","Controller","Drive","Charger");
            case 22 -> { put(0,0,0,"Charger"); power(0,0); row(-1,-1,0,"Prism_Block","Prism_Block","Prism_Block"); }
            case 23 -> {
                for (int z=-1;z<=1;z++) row(-2,0,z,"Sky_Stone","Sky_Stone","Sky_Stone","Sky_Stone","Sky_Stone");
                row(-2,1,0,"Flawless_Budding_Prism","Prism_Block",other ? "Spent_Core" : "Meteor_Core",
                    "Prism_Block","Flawed_Budding_Prism");
                put(-2,2,0,"Large_Prism_Bud"); put(2,2,0,"Prism_Cluster");
            }
            case 24 -> base("Meteor_Core","Sky_Stone_Chest","Inscriber","Energy_Cell");
            case 25 -> base("Inscriber","Energy_Cell","Inscriber");
            case 26 -> {
                base("Inscriber","Smart_Cable","Inscriber"); power(0,0);
                host(1,0,0,"Lattice_Inscriber",Direction.EAST);
            }
            case 27 -> {
                hoppers();
                if (other) {
                    point(1,0,0,"Import_Bus",Direction.WEST);
                    row(2,0,0,"Drive","Energy_Cell");
                }
            }
            case 28 -> base("Charger","Vibration_Chamber","Inscriber");
            case 29 -> { base("Smooth_Prism","Smooth_Prism_Slab","Prism_Brick","Prism_Brick_Slab"); put(0,1,0,"Prism_Brick_Stairs"); }
            case 30 -> {
                base("Sky_Stone_Brick","Smooth_Sky_Stone","Smooth_Sky_Stone","Sky_Stone_Brick");
                row(-2,1,0,"Sky_Stone_Wall","Prism_Glass",other ? "Radiant_Glass" : "Prism_Glass","Sky_Stone_Wall");
                row(-2,2,0,"Sky_Stone_Slab","Sky_Stone_Slab","Sky_Stone_Slab","Sky_Stone_Slab");
            }
            case 31 -> { base("Charger","Phase_Block","Crafting_Terminal"); row(-1,0,-1,"Energy_Cell","Glass_Cable","Drive"); }
            case 32 -> { base("Energy_Cell","Charger","Sky_Stone_Chest"); put(-1,1,0,"Crank"); }
            case 33 -> base("Condenser","Charger","Smooth_Sky_Stone_Chest");
            case 34 -> { base("Smart_Cable","Smart_Cable_Red","Smart_Cable_Light_Blue"); host(0,0,1,"Soil_Clay",Direction.UP); }
            case 35 -> {
                base("Sky_Stone_Chest","Cell_Chest","Energy_Cell");
                host(0,1,0,"Circuitry_Item_Pipe",Direction.UP); host(-1,1,0,"Circuitry_Item_Pipe",Direction.UP);
            }
            case 36 -> {
                base("IO_Port","Drive","Terminal"); power(0,0);
                if (other) row(-1,1,0,"IO_Port","Drive","Drive");
            }
            case 37 -> { base("Sky_Stone_Chest","IO_Port","Drive","IO_Port","Sky_Stone_Chest"); power(0,0); }
            case 38 -> { base("Cell_Workbench","Drive","Storage_Monitor"); power(0,0); }
            case 39 -> { base("Cell_Workbench","Drive","Cell_Chest"); power(0,0); }
            case 40 -> { base("Cell_Workbench","Cell_Chest","Storage_Monitor"); power(0,0); }
            case 41 -> { base("Cell_Chest","IO_Port","Drive","Terminal"); power(0,0); }
            case 42 -> {
                base(other ? "Sky_Stone_Tank" : "Sky_Stone_Chest",other ? "Fluid_Export_Bus" : "Export_Bus","Condenser");
                row(-1,1,0,"Storage_Bus","Drive","Energy_Cell");
                aim(-1,1,0,Direction.DOWN); aim(0,0,0,Direction.EAST);
            }
            case 43 -> {
                for (int i=-2;i<=2;i++) {
                    put(i,0,0,"Smart_Cable");
                    put(i,1,0,"Terminal");
                    if (i<2) put(i,0,-1,"Drive");
                }
                put(2,0,-1,"Vibration_Chamber");
            }
            case 44 -> {
                base("Drive","Controller",other ? "Controller" : "Glass_Cable",other ? "Glass_Cable" : "Controller","Terminal");
                power(-1,0);
            }
            case 45 -> {
                base("Controller",other ? "Smart_Dense_Cable" : "Smart_Cable","Smart_Cable","Smart_Cable","Smart_Cable");
                for (int z:new int[]{-1,1}) row(-1,0,z,"Terminal","Terminal","Terminal");
                row(-1,1,0,"Terminal","Terminal","Terminal");
                power(-2,0);
            }
            case 46 -> {
                base("Controller",other ? "Smart_Dense_Cable" : "Smart_Cable","Drive");
                row(0,1,0,"Storage_Monitor","Interface"); power(-1,0);
            }
            case 47 -> {
                for (int x=-2;x<2;x++) {
                    put(x,0,0,other ? "Smart_Cable_Light_Blue" : "Smart_Cable_Red");
                    put(x,0,-1,other ? "Glass_Cable_Light_Blue" : "Glass_Cable_Red");
                }
            }
            case 48 -> {
                base("Drive","Smart_Cable","Terminal");
                put(0,0,-1,"Smart_Cable"); put(0,0,2,"Interface"); power(-1,0);
            }
            case 49 -> {
                for (int y=0;y<=2;y++) row(-1,y,0,"Sky_Stone","Sky_Stone","Sky_Stone");
                put(0,1,0,"Crafting_Terminal");
                row(-1,1,-1,"Drive","Covered_Cable","Energy_Cell");
            }
            case 50 -> {
                base("Import_Bus","Glass_Cable","Export_Bus");
                put(0,1,0,"Drive"); power(0,0);
                put(-2,0,0,"Sky_Stone_Chest"); put(2,0,0,"Smooth_Sky_Stone_Chest");
                aim(-1,0,0,Direction.WEST); aim(1,0,0,Direction.EAST);
            }
            case 51 -> {
                base("Smart_Cable","Smart_Cable","Smart_Cable");
                row(-1,1,0,"Bright_Panel","Dark_Panel","Illuminated_Panel");
                if (other) put(0,0,-1,"Vibration_Chamber");
            }
            case 52 -> {
                base("Export_Bus","Interface","Storage_Bus");
                row(-1,1,0,"Sky_Stone_Chest","Drive","Smooth_Sky_Stone_Chest");
                aim(-1,0,0,Direction.UP); aim(1,0,0,Direction.UP); power(0,0);
            }
            case 53 -> { workshop(); put(1,2,0,"Storage_Monitor"); }
            case 54 -> base("Charger","Energy_Cell","Wireless_Access_Point");
            case 55 -> base("Cell_Workbench","Charger","Cell_Chest");
            case 56 -> { base("Terminal","Glass_Cable","Drive","Storage_Monitor"); power(-1,0); }
            case 57 -> { base("Drive","Crafting_Terminal","IO_Port","Sky_Stone_Chest"); power(-1,0); }
            case 58 -> { base("Drive","Cell_Workbench","IO_Port","Charger"); row(-2,0,-1,"Energy_Cell","Glass_Cable","Glass_Cable"); }
            case 59 -> {
                process("Assembler","4K");
                put(-2,1,0,other ? "Storage_Monitor" : "Conversion_Monitor");
            }
            case 60 -> {
                base("Energy_Acceptor","Controller","Drive");
                row(-1,1,0,"Energy_Cell","Smart_Cable","Wireless_Access_Point");
            }
            case 61 -> { base("Drive","Export_Bus","Sky_Stone_Chest"); power(-1,0); aim(0,0,0,Direction.EAST); }
            case 62 -> { base("Terminal","Drive","Import_Bus","Sky_Stone_Chest"); power(-1,0); aim(0,0,0,Direction.EAST); }
            case 63 -> {
                base("Sky_Stone_Chest","Storage_Bus","Drive","Export_Bus","Smooth_Sky_Stone_Chest");
                put(0,1,0,"Cell_Workbench"); power(0,0);
                aim(-1,0,0,Direction.WEST); aim(1,0,0,Direction.EAST);
            }
            case 64 -> {
                base("Interface",other ? "Export_Bus" : "Import_Bus","Sky_Stone_Chest");
                row(-1,1,0,"Drive","Energy_Cell");
                aim(0,0,0,Direction.EAST);
            }
            case 65 -> {
                base("Drive","Export_Bus","Interface","Fluid_Export_Bus","Sky_Stone_Tank");
                aim(-1,0,0,Direction.EAST); aim(1,0,0,Direction.EAST);
                power(-2,0); power(1,0);
            }
            case 66 -> {
                base("Sky_Stone_Tank","Fluid_Import_Bus","Drive","Export_Bus","Interface");
                put(0,1,0,"Energy_Cell");
                aim(-1,0,0,Direction.WEST); aim(1,0,0,Direction.EAST);
            }
            case 67 -> { process("Assembler","1K"); row(-1,0,1,"Export_Bus","Sky_Stone_Chest"); aim(-1,0,1,Direction.EAST); }
            case 68 -> {
                base("Interface","Smart_Cable","Drive","Terminal");
                row(-2,1,0,"Storage_Monitor","Energy_Cell","Storage_Monitor");
            }
            case 69 -> {
                base("Sky_Stone_Chest","Storage_Bus","Drive","Terminal"); power(0,0);
                aim(-1,0,0,Direction.WEST);
                if (other) { row(0,1,0,"Storage_Bus","Smooth_Sky_Stone_Chest"); aim(0,1,0,Direction.EAST); }
            }
            case 70 -> {
                row(-1,0,0,"Drive","Level_Emitter"); power(-1,0);
                host(1,0,0,"Signals_Lamp",Direction.UP);
                put(-1,1,0,"Storage_Monitor");
                aim(0,0,0,Direction.EAST);
            }
            case 71 -> {
                base("Drive","Interface","Smart_Cable","Terminal","Crafting_Storage_1K");
                power(-2,0);
                point(0,1,0,"Level_Emitter",Direction.UP);
                point(0,0,1,"Level_Emitter",Direction.SOUTH);
                host(0,0,2,"Signals_Lamp",Direction.UP);
            }
            case 72 -> {
                base("Sky_Stone_Tank","Export_Bus","Drive","Export_Bus","Sky_Stone_Tank");
                row(-1,1,0,"Crafting_Storage_1K","Controller","Crafting_Storage_4K");
                power(0,0);
                aim(-1,0,0,Direction.WEST); aim(1,0,0,Direction.EAST);
            }
            case 73 -> {
                base("Sky_Stone","Sky_Stone","Sky_Stone"); row(-1,1,0,"Drive","Formation_Plane");
                if (other) put(1,1,0,"Sky_Stone_Chest");
                aim(0,1,0,Direction.EAST); power(-1,1);
            }
            case 74 -> {
                process("Assembler","1K");
                put(2,0,0,"Annihilation_Plane");
                row(1,1,0,"Smart_Cable","Smart_Cable");
                aim(2,0,0,Direction.WEST);
            }
            case 75 -> { base("Drive","Annihilation_Plane","Flawless_Budding_Prism"); power(-1,0); aim(0,0,0,Direction.EAST); }
            case 76 -> {
                for (int z=-1;z<=1;z++) {
                    point(-1,0,z,"Formation_Plane",Direction.EAST);
                    point(1,0,z,"Annihilation_Plane",Direction.WEST);
                }
                for (int x:new int[]{-2,2}) {
                    put(x,0,-1,"Sky_Stone_Chest");
                    point(x,0,0,x<0 ? "Import_Bus" : "Storage_Bus",Direction.NORTH);
                    put(x,0,1,"Energy_Cell");
                }
            }
            case 77 -> trough("Annihilation_Plane");
            case 78 -> { trough("Annihilation_Plane"); host(0,1,0,"Rock_Stone_Cobble",Direction.UP); }
            case 79 -> {
                base("Prism_Block",other ? "Flawed_Budding_Prism" : "Damaged_Budding_Prism","Charger");
                put(0,1,0,other ? "Large_Prism_Bud" : "Small_Prism_Bud");
            }
            case 80 -> {
                for (var side:new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST})
                    put(side.dx,0,side.dz,"Radiant_Glass");
                put(0,0,0,"Flawed_Budding_Prism");
                point(0,1,0,"Formation_Plane",Direction.DOWN);
                row(0,1,-1,"Energy_Cell","Interface");
                point(1,0,-1,"Pattern_Provider",Direction.UP);
                row(2,0,-1,"Drive","Energy_Cell","Crafting_Storage_1K","Pattern_Terminal");
                point(0,-1,0,"Annihilation_Plane",Direction.UP);
                row(0,-1,-1,"Energy_Cell","Storage_Bus");
                aim(1,-1,-1,Direction.UP);
            }
            case 81 -> { trough("Formation_Plane"); put(0,1,0,"Phase_Block"); }
            case 82 -> {
                put(0,-2,0,"Energy_Cell"); put(0,-1,0,"Growth_Accelerator");
                host(0,0,0,PrismGrowth.AMETHYST,Direction.UP);
                host(1,0,0,other ? "Lattice_Amethyst_Cluster" : "Rock_Crystal_Purple_Small",Direction.EAST);
            }
            case 83 -> { base("Drive","Crafting_Terminal","Cell_Chest"); power(0,0); }
            case 84 -> { process("Assembler","1K"); put(-1,2,0,"Crafting_Terminal"); }
            case 85 -> { base("Charger","Crafting_Terminal","Wireless_Access_Point"); power(0,0); }
            case 86 -> { base("Phase_Block","Crafting_Terminal","Prism_Block"); power(0,0); }
            case 87 -> { process("Assembler","1K"); row(1,0,1,"Prism_Brick","Prism_Brick_Slab"); }
            case 88 -> { base("Pattern_Terminal","Pattern_Access_Terminal","Pattern_Provider"); power(-1,0); }
            case 89 -> { process("Assembler","1K"); row(-2,0,1,"Prism_Block","Chiseled_Prism"); }
            case 90 -> { base("Terminal","Pattern_Access_Terminal","Pattern_Provider","Pattern_Provider"); power(-1,0); }
            case 91 -> { process("Assembler","1K"); put(1,1,0,"Crafting_Monitor"); }
            case 92 -> {
                cpu();
                if (other) row(3,0,0,"Crafting_Storage_16K","Crafting_Accelerator","Crafting_Monitor");
                else put(3,0,0,"Crafting_Storage_1K");
                row(1,0,-1,"Controller","Terminal","Smart_Cable"); power(0,0);
            }
            case 93 -> { cpu(); row(-1,0,-1,"Drive","Smart_Cable","Terminal"); put(0,0,-2,"Energy_Cell"); }
            case 94 -> { process("Interface","4K"); put(1,1,0,"Crafting_Monitor"); }
            case 95 -> {
                base("Assembler","Pattern_Provider","Pattern_Access_Terminal","Pattern_Provider","Assembler");
                row(-1,1,0,"Crafting_Storage_4K","Controller","Drive");
                if (other) row(-1,1,-1,"Pattern_Provider","Pattern_Provider","Pattern_Provider");
                put(0,2,0,"Energy_Cell"); aim(-1,0,0,Direction.WEST); aim(1,0,0,Direction.EAST);
            }
            case 96 -> { process("Assembler","1K"); put(0,2,0,"Crafting_Accelerator"); }
            case 97 -> { base("Vibration_Chamber","Assembler","Sky_Stone_Chest"); host(0,1,0,"Signals_Hopper",Direction.UP); }
            case 98 -> process("Sky_Stone_Chest","4K");
            case 99 -> {
                process("Interface","1K");
                row(1,0,1,"Import_Bus","Sky_Stone_Chest");
                aim(1,0,1,Direction.EAST);
            }
            case 100 -> {
                base("Pattern_Terminal","Drive","Pattern_Provider");
                String furnace=other ? "Circuitry_Powered_Furnace" : "Bench_Furnace";
                host(1,0,1,furnace,Direction.UP);
                if (!blocks.containsKey(key(1,0,1))) host(1,0,1,"Bench_Furnace",Direction.UP);
                if (other) host(1,1,1,"Circuitry_Heating_Coil",Direction.UP);
                row(-1,1,0,"Crafting_Storage_1K","Controller"); power(0,0);
                row(0,-1,0,"Glass_Cable","Glass_Cable");
                point(1,-1,1,"Import_Bus",Direction.UP);
                if (other) put(-1,-1,0,"Energy_Acceptor");
            }
            case 101 -> { process("Sky_Stone_Chest","1K"); row(0,1,-1,"Storage_Monitor","Storage_Monitor"); }
            case 102 -> {
                process("Inscriber","1K");
                point(1,0,1,"Import_Bus",Direction.NORTH);
                put(0,0,1,"Smart_Cable");
            }
            case 103 -> process("Sky_Stone_Tank","4K");
            case 104 -> {
                process("Interface","4K");
                put(1,0,1,"Energy_Cell");
                put(2,0,1,"Smart_Cable");
                point(2,0,0,"Storage_Bus",Direction.EAST);
                place(3,0,0,"Signals_Utility_Dispenser",BlockFrame.facing(Direction.EAST,0).rotation().index());
                if (!blocks.containsKey(key(3,0,0))) put(3,0,0,"Sky_Stone_Chest");
                row(2,-1,1,"Glass_Cable","Glass_Cable");
                point(3,-1,0,"Storage_Bus",Direction.UP);
                row(3,0,1,"Glass_Cable","Formation_Plane");
                aim(4,0,1,Direction.NORTH);
                put(4,-1,0,"Sky_Stone");
                put(4,0,-1,"Prism_Glass"); put(5,0,0,"Prism_Glass");
            }
            case 105 -> {
                base("Pattern_Provider","Controller","Pattern_Provider");
                host(-2,0,0,"Circuitry_Refinery",Direction.UP);
                host(2,0,0,"Circuitry_Industrial_Chiller",Direction.UP);
                row(-1,1,0,"Drive","Crafting_Storage_1K","Pattern_Terminal");
                row(-1,0,-1,"Sky_Stone_Tank","Energy_Acceptor","Sky_Stone_Tank");
            }
            case 106 -> {
                base("Drive","Interface","Fluid_Export_Bus","Sky_Stone_Tank");
                row(-2,1,0,"Crafting_Storage_1K","Pattern_Provider");
                host(0,1,0,"Circuitry_Refinery",Direction.UP);
                aim(0,0,0,Direction.EAST); power(-2,0);
            }
            case 107 -> {
                for (int x=-1;x<=1;x++) {
                    put(x,0,0,"Inscriber"); point(x,1,0,"Pattern_Provider",Direction.DOWN); put(x,1,-1,"Smart_Cable");
                    if (other) point(x,0,-1,"Import_Bus",Direction.SOUTH);
                }
                row(-1,2,-1,"Crafting_Storage_4K","Controller","Drive");
                put(0,2,-2,"Energy_Cell");
            }
            case 108 -> {
                pair();
                for (int x:new int[]{-2,2}) {
                    put(x,0,-1,"Energy_Acceptor"); put(x,0,-2,"Energy_Cell"); put(x,0,-3,"Vibration_Chamber");
                }
            }
            case 109 -> {
                pair(); put(-2,0,1,"Terminal"); row(2,0,1,"Storage_Bus","Sky_Stone_Chest");
                power(-2,0); power(2,0);
                aim(2,0,1,Direction.EAST);
            }
            case 110 -> {
                pair(); row(-5,1,0,"Controller","Smart_Dense_Cable");
                row(4,1,0,other ? "Smart_Cable" : "Smart_Dense_Cable","Drive");
                power(-2,0); power(2,0);
            }
            case 111 -> {
                for (int x:new int[]{-6,-2,2,6}) { ring(x); power(x,0); }
                put(0,1,0,"Smart_Dense_Cable"); put(-6,0,1,"Drive"); put(6,0,1,"Terminal");
            }
            case 112 -> {
                pair(); row(-3,0,1,"Crafting_Storage_4K","Drive","Terminal");
                row(2,0,1,"Pattern_Provider","Assembler"); power(2,0);
                power(-2,0); aim(2,0,1,Direction.EAST);
            }
            case 113 -> {
                for (int x:new int[]{-1,1}) {
                    put(x,0,0,other ? "Sky_Stone_Tank" : "Sky_Stone_Chest");
                    point(x,1,0,other ? "Fluid_Tunnel" : "Item_Tunnel",Direction.DOWN);
                }
                put(0,1,0,"Smart_Cable"); power(0,1);
            }
            case 114 -> {
                String tunnel=other ? "Signal_Tunnel" : "Light_Tunnel";
                base(tunnel,"Glass_Cable",tunnel,"Glass_Cable",tunnel);
                put(-2,-1,0,other ? "Level_Emitter" : "Radiant_Glass"); power(0,0);
                for (int x:new int[]{-2,0,2}) aim(x,0,0,Direction.DOWN);
            }
            case 115 -> {
                base("Drive","Network_Tunnel","Glass_Cable","Network_Tunnel","Terminal");
                aim(-1,0,0,Direction.WEST); aim(1,0,0,Direction.EAST);
                put(-1,1,0,"Resonance_Generator"); power(-2,0); power(0,0); power(2,0);
            }
            case 116 -> {
                if (other) {
                    for (int y=-1;y<=2;y++) { put(-1,y,-1,"Spatial_Pylon"); put(2,y,2,"Spatial_Pylon"); }
                    put(-2,-1,-1,"Spatial_IO_Port"); row(-2,-1,-2,"Energy_Cell","Smart_Cable","Smart_Cable","Smart_Cable","Smart_Cable");
                    for (int z=-1;z<=2;z++) put(3,-1,z,"Smart_Cable");
                    put(3,-1,-2,"Smart_Cable");
                } else field(2,2,2);
            }
            case 117 -> field(other ? 3 : 2,2,other ? 2 : 3);
            case 118 -> {
                field(3,2,2);
                if (!other) { row(-1,1,0,"Energy_Cell","Drive","Terminal"); put(0,2,0,"Charger"); }
                put(0,0,3,"Sky_Stone_Chest");
            }
            case 119 -> { field(2,3,2); put(0,1,0,"Bright_Panel"); }
            case 120 -> { field(2,2,2); put(0,1,0,"Smooth_Sky_Stone_Chest"); }
            case 121 -> { field(3,3,2); row(-1,1,0,"Vibration_Chamber","Dense_Energy_Cell","Drive"); }
            case 122 -> { base("Drive","Controller","Spatial_Anchor"); put(-1,1,0,"Dense_Energy_Cell"); }
            case 123 -> { field(2,2,2); row(1,1,0,"Sky_Stone_Chest","Sky_Stone_Chest"); }
            case 124 -> {
                base("Lab_Dynamo","Smart_Cable","Lab_Node");
                if (other) { row(-1,1,0,"Lab_Supply","Storage_Bus","Lab_Builder"); aim(0,1,0,Direction.WEST); }
            }
            case 125 -> {
                if (other) { hoppers(); row(-2,0,2,"Lab_Builder","Lab_Supply","Lab_Dynamo"); }
                else { workshop(); row(-2,0,2,"Lab_Builder","Lab_Node","Lab_Supply","Lab_Dynamo"); }
            }
            default -> throw new IllegalArgumentException("Unknown guide topic "+topic);
        }
    }

    // A prefab never gets the world's neighbour updates. Read the device
    // templates without mutating them and select each connected cable model.
    private static Device template(BlockChange part) {
        return Blocks.template(BlockType.getAssetMap().getAsset(part.block),Device.type);
    }
    private void wire() {
        var assets=BlockType.getAssetMap();
        // A joined state's template has the base colour. Take the original
        // placement colours before replacing any block in the packet.
        var templates=new java.util.HashMap<Integer,Device>();
        blocks.forEach((key,part)->templates.put(key,template(part)));
        for (var b:blocks.values()) {
            var cable=templates.get(key(b.x,b.y,b.z));
            if (cable==null || !cable.cable() && !cable.fibre()) continue;
            int mask=0;
            for (var side:Direction.ALL) {
                int neighbor=key(b.x+side.dx,b.y+side.dy,b.z+side.dz);
                var peer=templates.get(neighbor);
                if (peer==null || peer.standalone() || peer.kind.equals("Lab_Node") && !peer.eject) continue;
                if (peer.cable() && cable.cable() && peer.setting>0 && cable.setting>0 && peer.setting!=cable.setting) continue;
                var turn=RotationTuple.get(blocks.get(neighbor).rotation);
                if ((Power.sockets(peer.kind,turn)&1<<side.opposite().ordinal())==0) continue;
                if ((peer.storageBus() || peer.tunnel()) && Direction.SOUTH.toWorld(turn)==side.opposite()) continue;
                mask|=1<<side.ordinal();
            }
            if (mask==0 && cable.setting==0) continue;
            String tint=cable.setting==0 ? "" : "C"+cable.setting;
            var base=assets.getAsset("Lattice_"+cable.kind);
            var connected=base.getBlockForState(tint+"Join"+mask);
            if (connected!=null) b.block=assets.getIndexOrDefault(connected.getId(),b.block);
        }
    }

    static BuilderToolPrefabPreview packet(int topic,int variant) {
        var scene=new GuideModel();
        scene.display(topic,variant==1);
        scene.wire();
        var packet=new BuilderToolPrefabPreview();
        packet.blocksChange=scene.blocks.values().toArray(BlockChange[]::new);
        packet.tilt=22;
        packet.spinSpeed=12;
        packet.previewScale=topic==111 ? 65 : 95;
        return packet;
    }
}
