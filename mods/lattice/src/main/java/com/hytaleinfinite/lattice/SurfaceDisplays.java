package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** Non-pickable display props have no persistence. The cable itself owns one
 * physical part on each face. A fresh connection mesh never consumes a part. */
final class SurfaceDisplays {
    // The client draws a stationary 32-unit item at half block size.
    // Covers must span exactly one block, including on vertical faces.
    private static final float COVER_SCALE=2f;
    static final double COVER_HALF_DEPTH=1.0/32;
    static final double COVER_CENTER=.5-COVER_HALF_DEPTH;
    private static final ItemDisplays MODELS=new ItemDisplays();
    private final CableMeters meters=new CableMeters();
    private final RackLights racks=new RackLights();
    private final AddressLights addresses=new AddressLights();
    private final List<Device> mounted=new ArrayList<>();
    private final List<Device> monitors=new ArrayList<>();

    static boolean facade(ItemStack item) {
        return !ItemStack.isEmpty(item) && (item.getItemId().equals("Lattice_Facade")
            || item.getItemId().startsWith("Lattice_Facade_"));
    }

    static boolean screen(Device part) {
        return part!=null && (part.display() || part.kind.endsWith("Terminal"));
    }

    static boolean accessory(ItemStack item) {
        if (ItemStack.isEmpty(item)) return false;
        String id=item.getItemId();
        return CableBus.accepts(item) || id.equals("Lattice_Cable_Anchor") || facade(item);
    }

    void index(World w,Iterable<Device> nodes) {
        racks.index(nodes);
        meters.index(nodes);
        addresses.index(nodes);
        mounted.clear();
        monitors.clear();
        for (var d:nodes) {
            if (d.cable() && d.fittings()!=0) mounted.add(d);
            if (d.conversion() || d.kind.equals("Storage_Monitor") || d.kind.equals("Crafting_Monitor")) monitors.add(d);
        }
        long[] present=new long[mounted.size()+monitors.size()];
        int i=0;
        for (var d:mounted) present[i++]=d.pos;
        for (var d:monitors) present[i++]=d.pos;
        MODELS.keep(w,present);
    }

    void show(World w) {
        var eyes=new ArrayList<Vector3d>();
        for (var viewer:w.getPlayerRefs()) {
            var ref=viewer.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=w.getEntityStore().getStore()) continue;
            var pose=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
            if (pose!=null) eyes.add(new Vector3d(pose.getPosition()));
        }
        racks.show(w,eyes);
        meters.show(w,eyes);
        addresses.show(w,eyes);
        for (Device d:mounted) cable(w,d);
        for (Device d:monitors) monitor(w,d);
    }

    static void cable(World w,Device d) {
        var centre=new Vector3d(BlockPos.x(d.pos)+.5,BlockPos.y(d.pos)+.5,BlockPos.z(d.pos)+.5);
        var faces=new ItemDisplays.Shown[18];
        for (var side:Direction.ALL) {
            int i=side.ordinal();
            var item=d.bays().getItemStack((short)i);
            var cover=d.bays().getItemStack((short)(6+i));
            float yaw=side.dy==0 ? (float)Math.atan2(side.dx,side.dz) : 0;
            float pitch=(float)(-side.dy*Math.PI/2);
            if (facade(cover))
                faces[6+i]=new ItemDisplays.Shown(FacadeFinishes.display(cover,side),along(centre,side,COVER_CENTER),yaw,pitch,COVER_SCALE);
            if (!accessory(item)) continue;
            var part=d.part(side);
            double span=part!=null ? .37 : .415;
            var p=along(centre,side,span);
            if (part!=null && part.panel()) {
                // The flat panel model occupies the rear six units of a full block.
                // Move that rear plate to the cable rim, leaving the centre clear.
                p=along(centre,side,.72);
                if (side.dy==0) p.y-=.39;
                else p.z+=side.dy*.39;
                var panel=part.online() ? faceplate(d,part) : item;
                faces[i]=new ItemDisplays.Shown(panel,p,yaw,pitch,ItemDisplays.blockScale(.78));
            } else if (screen(part)) {
                if (side.dy!=0) yaw=(part.setting&3)*(float)(Math.PI/2);
                var panel=faceplate(d,part);
                faces[i]=new ItemDisplays.Shown(panel,p,yaw,pitch,ItemDisplays.blockScale(.78));
            } else if (part!=null) {
                var fitting=new ItemStack("*"+IndexEntry.ENTRY+"_State_"+part.medium()+"_"+style(part));
                var mount=along(centre,side,.33);
                faces[i]=new ItemDisplays.Shown(fitting,mount,yaw,pitch,ItemDisplays.blockScale(1));
            } else faces[i]=new ItemDisplays.Shown(item,p,yaw,pitch,ItemDisplays.blockScale(1));
            if (part==null || !part.online() || !(part.conversion() || part.kind.equals("Storage_Monitor"))
                    || ItemStack.isEmpty(part.filter)) continue;
            var front=along(centre,side,.565);
            if (side.dy==0) front.y-=.05;
            faces[i+12]=new ItemDisplays.Shown(part.filter,front,yaw,pitch,.31f);
        }
        MODELS.show(w,d.pos,faces);
        for (int i=0;i<6;i++) {
            boolean covered=faces[6+i]!=null;
            if (covered) FacadeView.mark(MODELS.live(w,d.pos,6+i),true,true);
            if (faces[i]!=null) FacadeView.mark(MODELS.live(w,d.pos,i),covered,false);
            if (faces[12+i]!=null) FacadeView.mark(MODELS.live(w,d.pos,12+i),covered,false);
        }
        if (d.parts!=null) for (Device part:d.parts)
            if (part!=null && (part.panel() || part.medium().equals("Light_Tunnel"))) illuminate(w,part);
        for (int i=0;i<6;i++) if (faces[12+i]!=null) {
            Device part=d.parts[i];
            caption(w,part,12+i,part.measured,part.measuredFluid);
        }
    }

    private static ItemStack faceplate(Device host,Device part) {
        return new ItemStack("*"+IndexEntry.ENTRY+"_State_"+part.kind+"_"+Paint.shell(host.setting));
    }

    private static String style(Device part) {
        if (part.tunnel()) return switch (part.lamp) {
            case SEND -> "Send";
            case RECEIVE -> "Receive";
            case CLASH -> "Clash";
            case IDLE -> part.mode==0 ? "IdleSend" : "IdleReceive";
        };
        if (part.toggle()) return part.closed ? "Off" : "On";
        if (part.emitter()) return part.online() && part.emission>0 ? "Active" : "Idle";
        return "Face";
    }

    static BlockType lamp(Device part) {
        if (!part.online()) return null;
        String state;
        if (part.panel()) state="Lit"+Math.clamp(part.host.setting,0,16);
        else if (part.emission>0) state="Glow"+part.emission;
        else return null;
        var type=BlockType.getAssetMap().getAsset("Lattice_"+part.medium());
        return type==null ? null : type.getBlockForState(state);
    }

    private static void illuminate(World w,Device part) {
        var model=MODELS.live(w,part.pos,part.face.ordinal());
        if (model==null) return;
        var key=DynamicLight.getComponentType();
        var store=model.getStore();
        var current=store.getComponent(model,key);
        var block=lamp(part);
        var source=block==null ? null : block.getLight();
        if (source==null) {
            if (current!=null) store.removeComponent(model,key);
            return;
        }
        var beam=new ColorLight(source);
        beam.radius=(byte)Math.max(beam.red,Math.max(beam.blue,beam.green));
        if (current==null) {
            current=new DynamicLight();
            store.putComponent(model,key,current);
        }
        if (!beam.equals(current.getColorLight())) current.setColorLight(beam);
    }

    static int light(World w,Device cable) {
        int level=0;
        if (cable!=null && cable.parts!=null) for (Device part:cable.parts) {
            if (part==null || !part.online() || !(part.panel() || part.medium().equals("Light_Tunnel"))) continue;
            var model=MODELS.live(w,cable.pos,part.face.ordinal());
            if (model==null) continue;
            var lamp=model.getStore().getComponent(model,DynamicLight.getComponentType());
            if (lamp!=null) level=Math.max(level,lamp.getColorLight().radius);
        }
        return level;
    }

    private static Vector3d along(Vector3d centre,Direction side,double distance) {
        return new Vector3d(centre).add(side.dx*distance,side.dy*distance,side.dz*distance);
    }

    private static void monitor(World w,Device d) {
        ItemStack sample=d.filter;
        long count=d.measured;
        var cpu=d.processor!=null && d.online() ? d.processor.owner() : null;
        if (d.kind.equals("Crafting_Monitor"))
            Paint.displayMonitor(w,d,cpu);
        if (cpu!=null) {
            var recipe=cpu.pending>0 ? Crafting.resolve(cpu.grid,cpu.job) : null;
            sample=recipe==null ? null : Crafting.output(recipe);
            count=recipe==null ? 0L : (long)sample.getQuantity()*cpu.pending;
            if (recipe!=null && cpu.expected!=null && cpu.job.equals(cpu.process)) {
                long requested=(long)sample.getQuantity()*Math.min(cpu.pending,cpu.inFlight());
                count-=Math.max(0,requested-cpu.expected.count(sample));
            }
        }
        if (!d.online() || ItemStack.isEmpty(sample)) {
            MODELS.show(w,d.pos);
            return;
        }
        int x=BlockPos.x(d.pos), y=BlockPos.y(d.pos), z=BlockPos.z(d.pos);
        var face=Direction.SOUTH.toWorld(Blocks.rotation(w,x,y,z));
        var origin=new Vector3d(x+.5+face.dx*.24,y+.55,z+.5+face.dz*.24);
        MODELS.show(w,d.pos,new ItemDisplays.Shown(sample,origin,(float)Math.atan2(face.dx,face.dz),.52f));
        caption(w,d,0,count,cpu==null ? d.measuredFluid : FluidParcel.parcel(sample));
    }

    private static void caption(World w,Device d,int index,long count,boolean fluid) {
        var model=MODELS.live(w,d.pos,index);
        if (model==null) return;
        var key=Nameplate.getComponentType();
        var label=model.getStore().getComponent(model,key);
        var cpu=d.processor==null ? null : d.processor.owner();
        boolean craft=cpu==null && count==0 && !ItemStack.isEmpty(d.filter) && d.online()
            && Crafting.catalog(d.grid).values().stream().anyMatch(r->Monitor.matches(d,Crafting.output(r)));
        String value=craft ? "Craft" : Long.toString(count)+(fluid ? " mB" : "");
        if (cpu!=null && cpu.schedule!=null) value+="   /   "+cpu.schedule.parts(100)+"%";
        if (label==null || !value.equals(label.getText())) model.getStore().putComponent(model,key,new Nameplate(value));
    }

    static String face(World world,long pos,Direction side) {
        return appearance(world,pos,side.ordinal());
    }

    static String appearance(World world,long pos,int slot) {
        var shown=MODELS.shown(world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
        var item=slot<shown.size() ? shown.get(slot) : null;
        return ItemStack.isEmpty(item) ? "" : item.getItemId();
    }

    static String reading(World world,long pos,Direction side) {
        var model=MODELS.live(world,pos,side==null ? 0 : side.ordinal()+12);
        if (model==null) return "";
        var label=model.getStore().getComponent(model,Nameplate.getComponentType());
        return label==null ? "" : label.getText();
    }

    static int count(World w,int x,int y,int z) {
        return (int)MODELS.shown(w,x,y,z).stream().filter(item->!ItemStack.isEmpty(item)).count();
    }
}
