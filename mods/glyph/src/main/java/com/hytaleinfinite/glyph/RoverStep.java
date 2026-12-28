package com.hytaleinfinite.glyph;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import org.joml.Vector3d;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Only move bystanders and release cover drops after the Rover has actually landed. */
record RoverStep(BlockMotion.Surface surface,Runnable displacement,boolean fluid) {
    private RoverStep(BlockMotion.Surface surface,Runnable displacement) { this(surface,displacement,false); }
    static RoverStep plan(World w,Machine m,long to,Direction direction) {
        int x=x(to),y=y(to),z=z(to);
        if (KineticPlacement.isInWheel(w,new Vector3i(x,y,z))) return null;
        var surface=BlockMotion.surface(w,to);
        if (surface!=null) {
            if (surface.covered() && !m.allows(w,to,direction,Kind.BREAK,null,"")) return null;
            return new RoverStep(surface,null);
        }
        if (Blocks.type(w,x,y,z)==BlockType.EMPTY && Fluids.fluid(w,x,y,z)!=null) {
            var liquid=BlockMotion.printSurface(w,to);
            if (liquid!=null && !liquid.covered()) return new RoverStep(liquid,null,true);
        }
        if ("false".equalsIgnoreCase(System.getProperty("infinite.glyph.roverPush"))
                || Blocks.type(w,x,y,z)!=BlockType.EMPTY || Fluids.fluid(w,x,y,z)!=null) return null;
        var occupants=inside(w,new Vector3d(x,y,z),new Vector3d(x+1,y+1,z+1));
        if (occupants.isEmpty()) return null;
        for (var ref:occupants) {
            var npc=ref.getStore().getComponent(ref,NPCComponent.getComponentType());
            if (npc!=null && (npc.isReserved() || npc.isDespawning())) return null;
        }
        Runnable shift=direction==Direction.UP?push(w,m,to,occupants,direction):BlockMotion.stepAside(w,Set.of(to),occupants);
        if (shift==null && direction.axis()!=1) shift=push(w,m,to,occupants,direction);
        return shift==null?null:new RoverStep(null,shift);
    }

    static Set<Ref<EntityStore>> inside(World w,Vector3d low,Vector3d high) {
        var found=new LinkedHashSet<>(Creatures.touching(w,low,high));
        var store=w.getEntityStore().getStore();
        for (var player:w.getPlayerRefs()) {
            var ref=player.getReference();
            if (ref!=null && ref.isValid() && ref.getStore()==store && Creatures.isIn(store,ref,low,high)) found.add(ref);
        }
        return found;
    }

    /** A tracked body has several colliders. A passenger's feet can be below the top
     * of the block. Keep their offset as the body rises and check the whole swept box. */
    private static Runnable push(World w,Machine m,long to,Set<Ref<EntityStore>> passengers,Direction dir) {
        var targets=new LinkedHashMap<Ref<EntityStore>,Vector3d>();
        var store=w.getEntityStore().getStore();
        for (var ref:passengers) {
            var transform=store.getComponent(ref,TransformComponent.getComponentType());
            var bounds=store.getComponent(ref,BoundingBox.getComponentType());
            var player=store.getComponent(ref,Player.getComponentType());
            var states=Pushing.states(store,ref);
            if (transform==null || bounds==null || bounds.getBoundingBox()==null ||
                player!=null && player.getMountEntityId()>0 ||
                MountPlugin.getInstance()!=null && MountedComponent.getComponentType()!=null &&
                    store.getComponent(ref,MountedComponent.getComponentType())!=null ||
                store.getComponent(ref,DeathComponent.getComponentType())!=null ||
                store.getComponent(ref,Teleport.getComponentType())!=null ||
                store.getComponent(ref,PendingTeleport.getComponentType())!=null ||
                states!=null && (states.sleeping || states.passenger || states.sitting || states.mounting)) return null;
            var at=transform.getPosition();
            var low=new Vector3d(at).add(bounds.getBoundingBox().min);
            var high=new Vector3d(at).add(bounds.getBoundingBox().max);
            double step=1;
            if (dir.axis()==0) step=dir.dx>0?x(to)+1.001-low.x:high.x-x(to)+.001;
            if (dir.axis()==2) step=dir.dz>0?z(to)+1.001-low.z:high.z-z(to)+.001;
            if (step<=0 || step>2) return null;
            var end=new Vector3d(at).add(step*dir.dx,step*dir.dy,step*dir.dz);
            low.min(new Vector3d(end).add(bounds.getBoundingBox().min));
            high.max(new Vector3d(end).add(bounds.getBoundingBox().max));
            if (!low.isFinite() || !high.isFinite() || high.x-low.x>6 || high.y-low.y>9 || high.z-low.z>6 ||
                    low.y<y(to)-.6 || low.y>=y(to)+1) return null;
            for (int x=(int)Math.floor(low.x);x<high.x;x++)
                for (int y=(int)Math.floor(low.y+.001);y<high.y;y++)
                    for (int z=(int)Math.floor(low.z);z<high.z;z++) {
                        long cell=pack(x,y,z);
                        if (cell==m.node.pos || cell==to) continue;
                        if (!Blocks.isClear(Blocks.type(w,x,y,z)) || BlockMotion.partOfLoad(w,cell)
                            || Fluids.fluid(w,x,y,z)!=null || KineticPlacement.isInWheel(w,new Vector3i(x,y,z))
                            || !m.accessible(w,cell,dir)) return null;
                    }
            if (!passengers.containsAll(inside(w,low,high))) return null;
            targets.put(ref,end);
        }
        return ()->targets.forEach((ref,target)->Creatures.put(w,ref,target));
    }

    boolean prepare(World w) { return surface==null || (fluid?surface.clearForPrint(w):surface.clear(w)); }
    void restore(World w) { if (surface!=null) surface.restore(w); }
    void finish(World w) {
        if (surface!=null) surface.complete(w);
        if (displacement!=null) displacement.run();
    }
}
