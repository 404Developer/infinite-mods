package com.hytaleinfinite.lattice;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import org.joml.Vector3i;

/** Stage creative edits against loaded, dry, single-block terrain. No commands
 * or unpaid drops are emitted by the staging, commit or reversal paths. */
final class LabTerrain {
    private static final int LIMIT=64*64*64;
    private record Edit(long pos,long before,long after) {}
    private final ArrayList<Edit> edits=new ArrayList<>();
    private final World w;
    private final PlayerRef player;
    private final String tool;

    private LabTerrain(World world,PlayerRef player,String tool) {
        w=world;
        this.player=player;
        this.tool=tool;
    }

    private long read(int x,int y,int z) throws IOException {
        var pos=BlockPos.pack(x,y,z);
        if (y<=0 || BlockPos.y(pos)!=y || BlockPos.x(pos)!=x || BlockPos.z(pos)!=z) throw new IOException("Outside build area");
        var section=Blocks.section(w,x,y,z);
        if (section==null) throw new IOException("Load the entire test area first");
        int index=ChunkUtil.indexBlock(x&31,y&31,z&31);
        int id=section.get(index);
        var type=BlockType.getAssetMap().getAsset(id);
        if (type==null || type!=BlockType.EMPTY && !Planes.plain(type) && !(type.getRandomTickProcedure() instanceof PrismGrowth)
                || type.getBlockEntity()!=null || section.getFiller(index)!=FillerBlockUtil.NO_FILLER
                || Fluids.fluid(w,x,y,z)!=null || BlockMotion.partOfLoad(w,pos)) throw new IOException("Requires dry, plain blocks");
        var entities=w.getChunkStore().getStore().getComponent(Blocks.sectionRef(w,x,y,z),BlockComponentSection.getComponentType());
        if (entities!=null && entities.hasBlockComponents(index)) throw new IOException("Block has saved data");
        return SpatialContents.state(id,section.getRotationIndex(index),0);
    }

    private static long state(String id) throws IOException {
        int index=id==null ? -1 : BlockType.getAssetMap().getIndexOrDefault(id,-1);
        if (index<0) throw new IOException("Block unavailable");
        return SpatialContents.state(index,RotationTuple.NONE_INDEX,0);
    }

    private void add(int x,int y,int z,long next,boolean replace) throws IOException {
        long old=read(x,y,z);
        var map=BlockType.getAssetMap();
        var before=map.getAsset(SpatialContents.type(old));
        var after=map.getAsset(SpatialContents.type(next));
        if (!replace && before!=BlockType.EMPTY) throw new IOException("Clear the destination");
        if (old==next) return;
        long pos=BlockPos.pack(x,y,z);
        if (!SpatialTransfer.may(w,player.getUuid(),x,y,z,before,after,tool)) throw new IOException("Access denied");
        if (after!=BlockType.EMPTY && BlockMotion.occupied(w,pos)) throw new IOException("Move players and creatures clear");
        if (edits.size()>=LIMIT) throw new IOException("Area too large");
        edits.add(new Edit(pos,old,next));
    }

    private boolean write(Edit edit,long value) {
        var p=edit.pos;
        return SpatialTransfer.setBlock(w,BlockPos.x(p),BlockPos.y(p),BlockPos.z(p),value);
    }

    String apply() {
        if (!w.isInThread() || !Laboratory.creative(player,w)) return "Creative mode required";
        int done=0;
        try {
            for (var change:edits) {
                if (!write(change,change.after)) return "Change interrupted";
                done++;
            }
            return "Changed "+done+" blocks";
        } finally {
            if (done<edits.size()) for (int i=done-1;i>=0;i--) write(edits.get(i),edits.get(i).before);
        }
    }

    static String platform(World w,PlayerRef player,SpatialField area,boolean create) throws IOException {
        var plan=platformPlan(w,player,area,create);
        return create ? plan.apply() : "";
    }

    static LabTerrain platformPlan(World w,PlayerRef player,SpatialField area,boolean create) throws IOException {
        var edit=new LabTerrain(w,player,"Lattice_Lab_Builder");
        long floor=state("Lattice_Smooth_Sky_Stone");
        long west=state("Cloth_Block_Wool_Blue"), north=state("Cloth_Block_Wool_Red");
        for (int i=-1;i<area.width();i++) for (int k=-1;k<area.depth();k++) {
            if (i<0 && k<0) continue; // the operator's own block
            int x=area.x()+i,y=area.y()-1,z=area.z()+k;
            long target=i<0 ? west : k<0 ? north : floor;
            if (create) edit.add(x,y,z,target,false);
            else if (SpatialContents.type(edit.read(x,y,z))!=SpatialContents.type(target))
                throw new IOException("Stand at the northwest corner of an intact work area");
        }
        return edit;
    }

    static String cube(World w,PlayerRef player,int x,int y,int z,int edge,ItemStack sample) {
        if (!Laboratory.creative(player,w) || edge<3 || edge>64 || ItemStack.isEmpty(sample)
                || !sample.getItem().hasBlockType()) return "Choose a plain block";
        var block=sample.getItem().getBlockId();
        if (!Planes.plain(BlockType.getAssetMap().getAsset(block))) return "Choose a plain block";
        var plan=new LabTerrain(w,player,"Lattice_Lab_Builder");
        try {
            long value=state(block);
            for (int j=1;j<=edge;j++) for (int i=0;i<edge;i++) for (int k=0;k<edge;k++)
                plan.add(x+i-edge/2,y+j,z+k-edge/2,value,false);
            return plan.apply();
        } catch (IOException e) { return e.getMessage(); }
    }

    static String erase(World w,PlayerRef player,Vector3i p,boolean terrain) {
        var plan=new LabTerrain(w,player,"Lattice_Lab_Eraser");
        var type=Blocks.type(w,p.x,p.y,p.z);
        if (type==null || type==BlockType.EMPTY) return "Aim at a block";
        if (!terrain && type.getId().matches("^(Rock|Soil|Plant|Wood|Ore|Sand|Snow|Ice)_.*")) return "Enable terrain first";
        var seen=new HashSet<Long>();
        var open=new ArrayDeque<Long>();
        open.add(BlockPos.pack(p.x,p.y,p.z));
        try {
            long air=SpatialContents.state(BlockType.EMPTY_ID,RotationTuple.NONE_INDEX,0);
            while (!open.isEmpty()) {
                long pos=open.remove();
                if (!seen.add(pos)) continue;
                int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
                if (x<p.x-24 || x>=p.x+24 || y<p.y-24 || y>=p.y+24 || z<p.z-24 || z>=p.z+24
                        || Blocks.type(w,x,y,z)!=type) continue;
                plan.add(x,y,z,air,true);
                for (var dir:Direction.ALL) open.add(BlockPos.offset(pos,dir));
            }
            return plan.apply();
        } catch (IOException e) { return e.getMessage(); }
    }

    static String meteor(World w,PlayerRef player,Vector3i p,int mode) {
        var plan=new LabTerrain(w,player,"Lattice_Lab_Meteor");
        int cy=p.y+(mode==0 ? 5 : mode==1 ? 1 : -4);
        try {
            long shell=state("Lattice_Sky_Stone");
            long air=SpatialContents.state(BlockType.EMPTY_ID,RotationTuple.NONE_INDEX,0);
            for (int y=-4;y<=4;y++) for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) {
                int d=x*x+y*y+z*z;
                if (d>18 && (mode!=1 || d>30 || y< -1)) continue;
                long value=d>18 || d<5 && y>=0 ? air : shell;
                if (d==0) value=state(Meteorites.newCore());
                else if (d==4 && y==0) value=state(Meteorites.crystal(x,z));
                plan.add(p.x+x,cy+y,p.z+z,value,mode!=0);
            }
            var result=plan.apply();
            if (result.startsWith("Changed")) Meteorites.resurvey(w,new Vector3i(p.x,cy,p.z));
            return result;
        } catch (IOException e) { return e.getMessage(); }
    }

    static String copy(World w,PlayerRef player,int[] corners,Vector3i at,int repeats) {
        if (corners.length!=6 || repeats<1 || repeats>4) return "Select two corners";
        int[] length=new int[3], low=new int[3];
        long total=1;
        for (int a=0;a<3;a++) {
            long n=Math.abs((long)corners[a]-corners[a+3])+1;
            if (n>64 || (total*=n*repeats)>LIMIT) return "Selection too large";
            low[a]=Math.min(corners[a],corners[a+3]);
            length[a]=(int)n;
        }
        var plan=new LabTerrain(w,player,"Lattice_Lab_Copier");
        try {
            for (int j=0;j<length[1];j++) for (int k=0;k<length[2];k++) for (int i=0;i<length[0];i++) {
                int x=low[0]+i,y=low[1]+j,z=low[2]+k;
                long value=plan.read(x,y,z);
                if (SpatialContents.type(value)==BlockType.EMPTY_ID) continue;
                var type=BlockType.getAssetMap().getAsset(SpatialContents.type(value));
                if (MachinePermissions.check(new MachinePermissions.Contact(w,player.getUuid(),x,y,z,Direction.UP,
                        MachinePermissions.Kind.USE,plan.tool,type,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY)
                    return "Access denied";
                for (int a=0;a<repeats;a++) for (int b=0;b<repeats;b++) for (int c=0;c<repeats;c++)
                    plan.add(at.x+i+a*length[0],at.y+j+b*length[1],at.z+k+c*length[2],value,false);
            }
            return plan.apply();
        } catch (IOException e) { return e.getMessage(); }
    }
}
