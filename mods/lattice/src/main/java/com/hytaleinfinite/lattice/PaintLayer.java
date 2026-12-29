package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.universe.world.chunk.heightmap.HeightmapColumn;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Arrays;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The newest blot is the native, targetable block. Earlier hits keep
 * their own pigment, face and contact point in the same open voxel. */
public final class PaintLayer implements Component<ChunkStore> {
    static ComponentType<ChunkStore,PaintLayer> type;
    private static final int LIMIT=20;
    private static final ItemDisplays BLOTS=new ItemDisplays();
    static final BuilderCodec<PaintLayer> CODEC=BuilderCodec.builder(PaintLayer.class,PaintLayer::new)
        .append(new KeyedCodec<>("Hits",Codec.INT_ARRAY),(m,v)->m.hits=Arrays.stream(v)
            .filter(PaintLayer::valid).limit(LIMIT).toArray(),m->m.hits).add().build();

    private int[] hits=new int[0];
    private ItemDisplays.Shown[] visuals;
    private boolean verifyLight=true;
    @Override public PaintLayer clone() {
        var copy=new PaintLayer();
        copy.hits=hits.clone();
        return copy;
    }

    public static PaintLayer at(World world,int x,int y,int z) {
        return BlockEntities.get(type,world,x,y,z);
    }
    public int count() { return hits.length; }
    public int count(Direction side) {
        int n=0;
        for (int h:hits) if (face(h)==side) n++;
        return n;
    }

    private static boolean valid(int h) { return (h>>>24)==0 && (h&7)<6; }
    private static Direction face(int h) { return Direction.ALL[h&7]; }
    // A separate suffix controls the block's emitted light. It must never
    // become part of a sampled pigment name or of a saved hit's colour.
    static String pigment(String state) {
        return state.endsWith("_L12") || state.endsWith("_L15") ? state.substring(0,state.length()-4) : state;
    }

    private static String displayed(int[] dots,int size) {
        String top=state(dots[size-1]);
        int lit=0;
        for (int i=0;i<size;i++) if ((dots[i]&128)!=0 && ++lit==2) return top+"_L15";
        return lit==1 && top.startsWith("Ink_") ? top+"_L12" : top;
    }

    private static int tint(String state) {
        state=pigment(state);
        int mark=state.indexOf('_');
        int colour=Paint.colour("Lattice_Paintball_"+state.substring(mark+1));
        return Math.max(0,colour-1)+(state.startsWith("Lumen_") ? 16 : 0);
    }
    private static String state(int h) {
        return ((h&128)!=0 ? "Lumen_" : "Ink_")+Paint.shell(1+((h>>3)&15));
    }
    private static int point(double value) { return Math.clamp(Math.round(value*255),0,255); }
    private static int blot(Direction side,Vector3d hit,Vector3i p,String state) {
        int u=point(side.dx==0 ? hit.x-p.x : hit.z-p.z);
        int v=point(side.dy==0 ? hit.y-p.y : hit.z-p.z);
        return side.ordinal() | tint(state)<<3 | u<<8 | v<<16;
    }

    static boolean splash(World w,Vector3i p,Direction side,Vector3d end,String paint) {
        var old=at(w,p.x,p.y,p.z);
        int[] history=old==null ? new int[0] : old.hits;
        var block=Blocks.type(w,p.x,p.y,p.z);
        if (block!=BlockType.EMPTY && history.length==0) {
            var before=Direction.UP.toWorld(Blocks.rotation(w,p.x,p.y,p.z));
            history=new int[]{blot(before,new Vector3d(p.x+.5,p.y+.5,p.z+.5),p,Blocks.state(w,p.x,p.y,p.z))};
        }
        int[] updated=Arrays.copyOfRange(history,Math.max(0,history.length+1-LIMIT),history.length+1);
        updated[updated.length-1]=blot(side,end,p,paint);
        paint=displayed(updated,updated.length);
        var mark=BlockType.getAssetMap().getAsset("Lattice_Paint").getBlockForState(paint);
        if (mark==null) return false;
        if (old==null || Direction.UP.toWorld(Blocks.rotation(w,p.x,p.y,p.z))!=side) {
            if (!PrismGrowth.replace(w,p.x,p.y,p.z,mark.getId(),Blocks.rotationFacing(side))) return false;
        } else if (!Blocks.setState(w,p.x,p.y,p.z,paint)) return false;
        var next=at(w,p.x,p.y,p.z);
        if (next==null) return false;
        next.hits=updated;
        next.dirty(w,p);
        return true;
    }

    static boolean repaint(World world,Vector3i p,String paint) {
        if (paint.equals(pigment(Blocks.state(world,p.x,p.y,p.z)))) return false;
        var layer=at(world,p.x,p.y,p.z);
        if (layer==null || layer.hits.length==0) return Blocks.setState(world,p.x,p.y,p.z,paint);
        int[] updated=layer.hits.clone();
        int last=updated.length-1;
        updated[last]=(updated[last]&~248) | tint(paint)<<3;
        if (!Blocks.setState(world,p.x,p.y,p.z,displayed(updated,updated.length))) return false;
        layer=at(world,p.x,p.y,p.z);
        if (layer==null) return false;
        layer.hits=updated;
        layer.dirty(world,p);
        return true;
    }

    private void dirty(World w,Vector3i p) {
        visuals=null;
        verifyLight=false;
        BlockEntities.markChanged(w,p.x,p.y,p.z);
    }

    private static double offset(int b) { return .15+.70*((b&255)/255.0); }
    private ItemDisplays.Shown[] models(int x,int y,int z) {
        if (visuals!=null) return visuals;
        visuals=new ItemDisplays.Shown[Math.max(0,hits.length-1)];
        for (int i=0;i<visuals.length;i++) {
            int h=hits[i];
            var s=face(h);
            double u=offset(h>>8),v=offset(h>>16),depth=.498-i*.0007;
            var at=new Vector3d(x+(s.dx==0 ? u : .5-s.dx*depth),
                y+(s.dy==0 ? v : .5-s.dy*depth),z+(s.dz!=0 ? .5-s.dz*depth : s.dx!=0 ? u : v));
            float yaw=s.dy==0 ? (float)Math.atan2(s.dx,s.dz) : 0;
            float pitch=(float)Math.acos(s.dy);
            String id="*"+IndexEntry.ENTRY+"_State_Paint_"+state(h);
            visuals[i]=new ItemDisplays.Shown(new ItemStack(id),at,yaw,pitch,ItemDisplays.blockScale(.38));
        }
        return visuals;
    }

    // A mark's stored normal points out of the wall. Validate each backing
    // face only once. A sleeping neighbour is unknown, not an empty cell.
    private PaintLayer supported(World w,long pos,int x,int y,int z,boolean rainCheck) {
        boolean wash=rainCheck && rain(w,x,y,z);
        // Direct placements and legacy saves have a native face but no shot history.
        int checked=0,remove=0;
        for (int i=0;i<Math.max(1,hits.length);i++) {
            var side=hits.length==0 ? Direction.UP.toWorld(Blocks.rotation(w,x,y,z)) : face(hits[i]);
            int bit=1<<side.ordinal();
            if ((checked&bit)!=0) continue;
            checked|=bit;
            if (Blocks.type(w,x-side.dx,y-side.dy,z-side.dz)!=null &&
                    !PrismGrowth.backed(w,pos,side.opposite())) remove|=bit;
        }
        if (remove!=0 || wash) {
            if (!retain(w,x,y,z,wash ? -1 : remove)) return this;
            return at(w,x,y,z);
        }
        // Old saves may still display only the last mark's light.
        if (verifyLight && hits.length>1) {
            String desired=displayed(hits,hits.length);
            if (!desired.equals(Blocks.state(w,x,y,z))) {
                if (!Blocks.setState(w,x,y,z,desired)) return this;
                return at(w,x,y,z);
            }
            verifyLight=false;
        }
        return this;
    }

    static boolean clean(World w,Vector3i p,Direction side) {
        var layer=at(w,p.x,p.y,p.z);
        if (layer==null || layer.hits.length==0) {
            return Direction.UP.toWorld(Blocks.rotation(w,p.x,p.y,p.z))==side
                && PrismGrowth.replace(w,p.x,p.y,p.z,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX);
        }
        return layer.count(side)>0 && layer.retain(w,p.x,p.y,p.z,1<<side.ordinal());
    }

    /** Keep the order and positions of every mark on the surviving faces.
     * Removing the native top mark also restores the next mark's rotation. */
    private boolean retain(World w,int x,int y,int z,int remove) {
        int[] keep=new int[hits.length];
        int n=0;
        for (int h:hits) if ((remove&(1<<face(h).ordinal()))==0) keep[n++]=h;
        if (n==0) return PrismGrowth.replace(w,x,y,z,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX);
        int top=keep[n-1];
        String paint=displayed(keep,n);
        if (face(top)!=face(hits[hits.length-1])) {
            var mark=BlockType.getAssetMap().getAsset("Lattice_Paint").getBlockForState(paint);
            if (mark==null || !PrismGrowth.replace(w,x,y,z,mark.getId(),Blocks.rotationFacing(face(top)))) return false;
        } else if (!Blocks.setState(w,x,y,z,paint)) return false;
        var layer=at(w,x,y,z);
        if (layer==null) return false;
        layer.hits=Arrays.copyOf(keep,n);
        layer.dirty(w,new Vector3i(x,y,z));
        return true;
    }

    private static boolean rain(World w,int x,int y,int z) {
        var resource=WeatherResource.getResourceType();
        if (resource==null) return false;
        var weather=w.getEntityStore().getStore().getResource(resource);
        if (weather==null) return false;
        int index=weather.getForcedWeatherIndex();
        if (index==0) {
            var section=Blocks.sectionRef(w,x,y,z);
            if (section==null) return false;
            var env=section.getStore().getComponent(section,EnvironmentSection.getComponentType());
            if (env==null) return false;
            int mask=ChunkUtil.SIZE_MASK;
            index=weather.getEffectiveWeatherIndex(env.get(x&mask,y&mask,z&mask));
        }
        var asset=index==0 ? null : Weather.getAssetMap().getAsset(index);
        var drops=asset==null ? null : asset.getParticle();
        if (drops==null || drops.systemId==null ||
                !(drops.systemId.equals("Rain") || drops.systemId.startsWith("Rain_"))) return false;
        var heights=w.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x,z),HeightmapColumn.getComponentType());
        return heights!=null && heights.getCollisionHeight(x,z)<=y;
    }

    static void setup(JavaPlugin plugin) {
        var registry=plugin.getChunkStoreRegistry();
        type=registry.registerComponent(PaintLayer.class,"LatticePaintLayer",CODEC);
        var tracker=new BlockTracker(type) {};
        registry.registerSystem(tracker);
        WorldTicks.register(w->{
            if (WorldTicks.steps(w.getTick(),w.getTps(),4)==0) return;
            var eyes=new ArrayList<Vector3d>();
            for (var viewer:w.getPlayerRefs()) {
                var ref=viewer.getReference();
                if (ref==null || !ref.isValid() || ref.getStore()!=w.getEntityStore().getStore()) continue;
                var transform=ref.getStore().getComponent(ref,
                    com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType());
                if (transform!=null) eyes.add(new Vector3d(transform.getPosition()));
            }
            var positions=tracker.positions(w);
            BLOTS.keep(w,positions);
            boolean rainCheck=WorldTicks.steps(w.getTick(),w.getTps(),1)>0;
            for (long pos:positions) {
                int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
                var layer=at(w,x,y,z);
                if (layer!=null) layer=layer.supported(w,pos,x,y,z,rainCheck);
                if (layer==null || layer.hits.length<2 || eyes.stream().noneMatch(e->e.distanceSquared(x+.5,y+.5,z+.5)<24*24))
                    BLOTS.show(w,pos);
                else BLOTS.show(w,pos,layer.models(x,y,z));
            }
        });
    }
}
