package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

/** Turns the local hitboxes and arm mesh together. The six fitting slots and
 * network edges always use world faces, independently of the drawing. */
final class CableShape {
    private record Shell(int key,RotationTuple rotation) {}
    private static final Shell[] SHAPES=shapes();

    private static Shell[] shapes() {
        var result=new Shell[4096];
        for (var frame:BlockFrame.all()) {
            var r=frame.rotation();
            int[] turn=new int[64];
            for (var local:Direction.ALL) {
                int bit=1<<local.ordinal(), moved=1<<local.toWorld(r).ordinal();
                for (int mask=1;mask<64;mask++) if ((mask&bit)!=0) turn[mask]|=moved;
            }
            for (int caps=1;caps<64;caps++) for (int arms=0;arms<64;arms++) {
                if ((caps&arms)!=caps) continue;
                int key=caps<<6|arms, index=turn[caps]<<6|turn[arms];
                var other=result[index];
                if (other==null || key<other.key) result[index]=new Shell(key,r);
            }
        }
        return result;
    }

    /** Colour belongs to the cable, while all covers and fittings drop separately. */
    static void harvest(World world,long pos,Device d) {
        if (!d.cable() || d.setting<1 || d.setting>16 || StorageTransfer.moving(world,pos)) return;
        String base="Lattice_"+d.kind;
        String item=base+"_"+Paint.shell(d.setting);
        BlockDrops.prepare(world,pos,s->s.getItemId().equals(base),s->new ItemStack(item));
    }

    /** Preview just a cable's physical joins on the next world tick. Read
     * the neighbours directly since new blocks may have no grid yet. */
    static void refresh(World w,long pos) {
        int x=BlockPos.x(pos), y=BlockPos.y(pos), z=BlockPos.z(pos);
        if (y<0 || y>=com.hypixel.hytale.math.util.ChunkUtil.HEIGHT) return;
        var d=Device.at(w,x,y,z);
        if (d==null) return;
        boolean screen=SurfaceDisplays.screen(d);
        if (!screen && !(d.cable() || d.fibre())) return;
        int mask=0;
        for (var side:Direction.ALL) {
            int nx=x+side.dx,ny=y+side.dy,nz=z+side.dz;
            if (ny<0 || ny>=com.hypixel.hytale.math.util.ChunkUtil.HEIGHT) continue;
            var other=Device.at(w,nx,ny,nz);
            if (screen && (other==null || !(other.cable() || other.fibre()))) continue;
            if (other==null) {
                if (GridInlet.wired(w,x,y,z,d,side)) mask|=1<<side.ordinal();
                continue;
            }
            if (CableBus.connection(d,side,other,true)==CableBus.Path.NONE) continue;
            var back=side.opposite();
            if (other.isolatedSide()!=back && (Power.sockets(other.kind,w,nx,ny,nz)&1<<back.ordinal())!=0)
                mask|=1<<side.ordinal();
        }
        if (screen) {
            display(w,x,y,z,mask);
            return;
        }
        int fittings=d.fittings();
        draw(w,x,y,z,d,mask,fittings);
        if (d.grid!=null && d.pos==pos && d.mounted!=fittings) SurfaceDisplays.cable(w,d);
    }

    // Cable sockets rotate with the pedestal. Never rotate the display or
    // show a lead for an ordinary adjacent machine or a blocked cable face.
    static void display(World w,int x,int y,int z,int worldMask) {
        var rotation=Blocks.rotation(w,x,y,z);
        int mask=Direction.turnMask(worldMask,side->side.toLocal(rotation));
        Blocks.setState(w,x,y,z,mask==0 ? Blocks.DEFAULT_STATE : "Port"+mask);
    }

    static void draw(World w,int x,int y,int z,Device d,int mask,int fittings) {
        d.drawnArms=mask;
        boolean climbs=(fittings & (60<<12))!=0;
        int caps=fittings>>6&63;
        String tint=d.cable() && d.setting>0 && d.setting<=16 ? "C"+d.setting : "";
        String suffix=climbs ? "Rung" : "";
        String state;
        var rotation=RotationTuple.NONE;
        if (caps!=0) {
            var shell=SHAPES[caps<<6|caps|mask];
            state=tint+"Shell"+shell.key+suffix;
            rotation=shell.rotation;
        } else state=mask==0 && !climbs && tint.isEmpty() ? Blocks.DEFAULT_STATE : tint+"Join"+mask+suffix;
        // A dyed stack starts as a stand-alone placement block. Adopt the
        // shared join state in place, preserving its inventory and references.
        var current=Blocks.type(w,x,y,z);
        if (d.cable() && current!=null && !current.isState()
                && current.getId().startsWith("Lattice_"+d.kind+"_")) {
            var section=Blocks.sectionRef(w,x,y,z);
            var base=BlockType.getAssetMap().getAsset("Lattice_"+d.kind);
            if (section!=null && base!=null)
                BlockOperations.setBlockInteractionState(w.getChunkStore(),section,x,y,z,base,state,true);
        } else Blocks.setState(w,x,y,z,state);
        if (!rotation.equals(Blocks.rotation(w,x,y,z))) Blocks.reorient(w,x,y,z,rotation);
    }
}
