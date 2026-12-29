package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.PassengerMount;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

/** Never serialize a player or recreate an NPC. Exchange coordinates only.
 * The source world keeps ownership until Hytale performs the teleport. */
final class SpatialPassengers {
    record Landing(double x,double y,double z,UUID player) {}
    private record Rider(Ref<EntityStore> ref,Vector3d offset,Rotation3f facing,UUID player) {}
    private final List<Rider> riders=new ArrayList<>();

    static boolean present(World world,SpatialField field) {
        var low=new Vector3d(field.x(),field.y(),field.z());
        var high=new Vector3d(low).add(field.width(),field.height(),field.depth());
        return !Creatures.touching(world,low,high).isEmpty();
    }

    static SpatialPassengers collect(World w,Vector3d low,Vector3d high,UUID actor,boolean live) throws IOException {
        var group=new SpatialPassengers();
        var store=w.getEntityStore().getStore();
        for (var ref:Creatures.touching(w,low,high)) {
            if (!live) throw new IOException("Use a live room to move creatures");
            var pose=store.getComponent(ref,TransformComponent.getComponentType());
            var bounds=store.getComponent(ref,BoundingBox.getComponentType());
            if (pose==null || bounds==null || !PassengerMount.available(w,ref,true))
                throw new IOException("Busy or mounted passenger");
            var box=bounds.getBoundingBox();
            var point=pose.getPosition();
            var a=new Vector3d(point).add(box.min);
            var b=new Vector3d(point).add(box.max);
            if (!a.isFinite() || !b.isFinite() || a.x<low.x-.001 || a.y<low.y-.001 || a.z<low.z-.001
                    || b.x>high.x+.001 || b.y>high.y+.001 || b.z>high.z+.001)
                throw new IOException("Passenger crosses the field edge");
            var user=store.getComponent(ref,PlayerRef.getComponentType());
            check(w,new Vector3d(point),actor);
            group.riders.add(new Rider(ref,new Vector3d(point).sub(low),new Rotation3f(pose.getRotation()),user==null ? null : user.getUuid()));
        }
        return group;
    }

    static void check(World w,Vector3d point,UUID actor) throws IOException {
        if (!MachinePermissions.registered()) return;
        int x=(int)Math.floor(point.x),y=(int)Math.floor(point.y),z=(int)Math.floor(point.z);
        var touch=new MachinePermissions.Contact(w,actor,x,y,z,Direction.UP,MachinePermissions.Kind.USE,
            "Lattice_Spatial_IO_Port",Blocks.type(w,x,y,z),ItemStack.EMPTY,"Passenger");
        if (MachinePermissions.check(touch)==MachinePermissions.Decision.DENY) throw new IOException("Access denied");
    }

    // Only coordinates and identity cross world threads. Check the operator
    // and each incoming player before either world votes to commit.
    List<Landing> landings() {
        return riders.stream().map(r->new Landing(r.offset.x,r.offset.y,r.offset.z,r.player)).toList();
    }

    static void arrivals(World world,SpatialField f,UUID actor,List<Landing> offsets) throws IOException {
        for (var offset:offsets) {
            var point=new Vector3d(offset.x+f.x(),offset.y+f.y(),offset.z+f.z());
            check(world,point,actor);
            if (offset.player!=null && !offset.player.equals(actor)) check(world,point,offset.player);
        }
    }

    void depart(World target,SpatialField f) {
        for (var rider:riders) {
            var point=new Vector3d(rider.offset).add(f.x(),f.y(),f.z());
            var move=rider.player!=null ? Teleport.createForPlayer(target,point,rider.facing) : new Teleport(target,point,rider.facing);
            if (rider.player!=null && SpatialPocket.isRoomWorld(target)) {
                var visitor=rider.ref.getStore().getComponent(rider.ref,PlayerRef.getComponentType());
                var arrival=new java.util.concurrent.CompletableFuture<Void>();
                move.setOnComplete(arrival);
                arrival.thenRun(()->LatticeProgress.entered(visitor));
            }
            rider.ref.getStore().putComponent(rider.ref,Teleport.getComponentType(),move);
        }
    }
}
