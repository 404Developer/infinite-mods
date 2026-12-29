package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import org.joml.Vector3i;

/** Surface operations use the exact target found by the ray. Occupied fluid and block
 * layers cannot replace one another without an explicit conversion. */
final class Paint {
    private Paint() {}
    private static final String MARK="Lattice_Paint", CROP="Rootstock_", POWDER="_Pigment";
    private static final String NORMAL="Lattice_Paintball_", LUMEN="Lattice_Lumen_Paintball_";
    private static final List<String> PIGMENTS=List.of("White","Orange","Magenta","Light_Blue","Yellow","Lime","Pink",
            "Gray","Light_Gray","Cyan","Purple","Blue","Brown","Green","Red","Black");

    // The raw clay ids match Rootstock's dye crops. Smooth clay uses
    // different ids for the same display colours, including Orange for brown.
    private static final List<String> CLAY=List.of("White","Orange","Scarlet","Ocean","Yellow","Lime","Pink",
            "Grey","GreyLight","Cyan","Purple","Blue","Beige","Green","Red","Black");
    private static final List<String> SMOOTH=List.of("White","Yellow2","","","Yellow","Lime","Pink",
            "Grey","Grey2","Cyan","Purple","Blue","Orange","Green","Red2","Black");
    private static final List<String> WOOL=List.of("White","Orange","Purple_Light","Blue_Light","Yellow","Green_Light","Pink",
            "Gray","Gray_Light","Cyan","Purple","Blue","","Green","Red","Black");

    static ItemStack palette() {
        var tool=new ItemStack(PoweredTools.COLOUR);
        var cell=Cell.read(tool);
        if (cell==null) return null;
        for (String family:List.of(NORMAL,LUMEN)) for (String name:PIGMENTS)
            if (cell.add(new ItemStack(family+name),null,128)!=128) return null;
        if (cell.add(new ItemStack("Lattice_Solvent"),null,128)!=128) return null;
        for (int i=0;i<2;i++) if (!cell.rules.fit(cell,"Lattice_Energy_Card").isEmpty()) return null;
        long capacity=PoweredTools.baseCapacity(tool)*cell.batteries(0);
        return cell.save(PoweredTools.energize(tool,capacity,capacity));
    }

    static int colour(String id) {
        if (id.startsWith(CROP) && id.endsWith(POWDER) && id.length()>CROP.length()+POWDER.length())
            return 1+CLAY.indexOf(id.substring(CROP.length(),id.length()-POWDER.length()));
        int n=id.startsWith(NORMAL) ? NORMAL.length() : id.startsWith(LUMEN) ? LUMEN.length() : -1;
        return n<0 ? 0 : 1+PIGMENTS.indexOf(id.substring(n));
    }
    static boolean paintball(String id) { return !id.startsWith(CROP) && colour(id)>0; }
    static String dye(String id) {
        int colour=colour(id);
        if (colour>0) return PIGMENTS.get(colour-1);
        // The native snow layer is also the product of cooling flowing water.
        return id.equals("Lattice_Solvent") || id.equals("Soil_Snow_Half") ? "" : null;
    }
    static String shell(int index) { return index<1 || index>PIGMENTS.size() ? "Default" : PIGMENTS.get(index-1); }
    static boolean pigment(String name) { return PIGMENTS.contains(name); }

    private static String state(String id) {
        return (id.startsWith(LUMEN) ? "Lumen_" : "Ink_")+PIGMENTS.get(colour(id)-1);
    }
    private static boolean moving(Vector3i p, World w) {
        return BlockMotion.partOfLoad(w,BlockPos.pack(p.x,p.y,p.z));
    }
    private static Vector3i adjacent(ToolRay hit) {
        var f=hit.face();
        return new Vector3i(hit.block()).add(f.dx,f.dy,f.dz);
    }

    static void displayMonitor(World world,Device d,Device cpu) {
        String state=JobProgress.light(cpu);
        if (d.setting>0 && d.setting<=PIGMENTS.size()) state=(cpu==null ? "Dark" : state)+"_"+d.setting;
        Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),state);
    }

    static void displayChest(World world,Device d) {
        Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),
            d.online() ? "Lit"+Math.clamp(d.setting,0,16) : Blocks.DEFAULT_STATE);
    }

    static boolean apply(World w,PoweredTools.Use hand,ToolRay hit,String round) {
        var p=hit.block();
        int c=colour(round);
        if (moving(p,w) || !PoweredTools.allowed(w,hand,p,hit.face(),Kind.USE,round)) return false;
        var device=Device.at(w,p.x,p.y,p.z);
        // Clear a device's dye first. Once it is neutral the same action
        // can reach paint attached to its outward face.
        if (c==0 && device!=null && device.setting==0) return cleanAdjacent(w,hand,hit);
        if (device!=null && device.kind.equals("Crafting_Monitor")) {
            if (device.setting==c) return false;
            device.setting=c;
            device.persist();
            displayMonitor(w,device,device.processor!=null && device.online() ? device.processor.owner() : null);
            return true;
        }
        if (device!=null && device.chest()) {
            if (device.setting==c) return false;
            device.setting=c;
            device.persist();
            displayChest(w,device);
            return true;
        }
        if (device!=null && device.cable()) {
            if (device.setting==c) return false;
            device.setting=c;
            device.changed();
            Networks.changed(w,device.pos);
            return true;
        }
        var type=Blocks.type(w,p.x,p.y,p.z);
        String id=Blocks.withoutState(type).getId();
        if (id.equals(MARK)) {
            if (c==0) return PoweredTools.allowed(w,hand,p,hit.face(),Kind.BREAK,"")
                && PaintLayer.clean(w,p,Direction.UP.toWorld(Blocks.rotation(w,p.x,p.y,p.z)));
            return PaintLayer.repaint(w,p,state(round));
        }
        if (c==0) return cleanAdjacent(w,hand,hit);
        if (type.isState() || type.getBlockEntity()!=null) return false;
        String product=surface(id,c-1);
        if (product==null) return false;
        return !id.equals(product) && BlockType.getAssetMap().getAsset(product)!=null
            && convert(w,hand,hit,product,Blocks.rotation(w,p.x,p.y,p.z).index());
    }

    private static boolean cleanAdjacent(World w,PoweredTools.Use hand,ToolRay hit) {
        var p=adjacent(hit);
        var type=Blocks.withoutState(Blocks.type(w,p.x,p.y,p.z));
        return type!=null && MARK.equals(type.getId()) && !moving(p,w)
            && PoweredTools.allowed(w,hand,p,hit.face(),Kind.BREAK,"")
            && PaintLayer.clean(w,p,hit.face());
    }

    static int sample(World w,Vector3i p) {
        var d=Device.at(w,p.x,p.y,p.z);
        if (d!=null && (d.chest() || d.cable() || d.kind.equals("Crafting_Monitor")))
            return Math.clamp(d.setting,0,PIGMENTS.size());
        var block=Blocks.withoutState(Blocks.type(w,p.x,p.y,p.z));
        if (block==null) return -1;
        var id=block.getId();
        if (MARK.equals(id)) {
            var mark=PaintLayer.pigment(Blocks.state(w,p.x,p.y,p.z));
            return mark.startsWith("Lumen_") || mark.startsWith("Ink_")
                ? colour(NORMAL+mark.substring(mark.indexOf('_')+1)) : -1;
        }
        for (int i=0;i<PIGMENTS.size();i++) if (id.equals(surface(id,i))) return i+1;
        return -1;
    }

    private static String surface(String id,int index) {
        String suffix=id.endsWith("_Half") ? "_Half" : id.endsWith("_Stairs") ? "_Stairs" : "";
        String prefix;
        String shade;
        if (id.startsWith("Cloth_Block_Wool_")) {
            prefix="Cloth_Block_Wool_";
            shade=WOOL.get(index);
        } else if (id.startsWith("Soil_Clay_Smooth_")) {
            prefix="Soil_Clay_Smooth_";
            shade=SMOOTH.get(index);
        } else if (id.startsWith("Soil_Clay_") && CLAY.contains(id.substring("Soil_Clay_".length()))) {
            prefix="Soil_Clay_";
            shade=CLAY.get(index);
        } else return null;
        // Missing colours leave the surface, charge and pigment untouched.
        return shade.isEmpty() ? null : prefix+shade+suffix;
    }

    static boolean splash(World w,PoweredTools.Use hand,ToolRay hit,String round) {
        var base=hit.block();
        var type=Blocks.type(w,base.x,base.y,base.z);
        if (MARK.equals(Blocks.withoutState(type).getId())) return apply(w,hand,hit,round);
        var p=adjacent(hit);
        var room=Blocks.withoutState(Blocks.type(w,p.x,p.y,p.z));
        if (type==BlockType.EMPTY || moving(p,w) || moving(base,w) || room==null
                || room!=BlockType.EMPTY && (!MARK.equals(room.getId()) || !PoweredTools.allowed(w,hand,p,hit.face(),Kind.USE,round))
                || Fluids.fluid(w,p.x,p.y,p.z)!=null
                || !PoweredTools.allowed(w,hand,base,hit.face(),Kind.USE,MARK)
                || !PoweredTools.allowed(w,hand,p,hit.face(),Kind.PLACE,MARK)) return false;
        return PaintLayer.splash(w,p,hit.face(),hit.end(),state(round));
    }

    private static boolean convert(World w,PoweredTools.Use hand,ToolRay hit,String product,int rotation) {
        var p=hit.block();
        return PoweredTools.allowed(w,hand,p,hit.face(),Kind.BREAK,product)
            && (product.equals(BlockType.EMPTY_KEY) || PoweredTools.allowed(w,hand,p,hit.face(),Kind.PLACE,product))
            && PrismGrowth.replace(w,p.x,p.y,p.z,product,rotation);
    }
}
