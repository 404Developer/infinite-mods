package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;
import org.joml.Vector3d;

/** Stage ordinary dropped items on the owning world thread. A rollback returns the
 * original holders, including transient pickup timers and entity components. */
final class SpatialDrops {
    static final int LIMIT=128;
    record Drop(Vector3d point,Vector3d speed,ItemStack stack) {
        boolean inside(SpatialField f) {
            return point.isFinite() && point.x>=0 && point.y>=0 && point.z>=0
                && point.x<f.width() && point.y<f.height() && point.z<f.depth();
        }

        void validate(SpatialField f) throws IOException {
            if (!inside(f) || !speed.isFinite() || speed.lengthSquared()>1_000_000
                    || ItemStack.isEmpty(stack) || !stack.isValid()) throw new IOException("Invalid loose stack");
        }

        void check(World world,SpatialField f,UUID actor) throws IOException {
            if (!MachinePermissions.registered()) return;
            int x=f.x()+(int)point.x,y=f.y()+(int)point.y,z=f.z()+(int)point.z;
            var contact=new MachinePermissions.Contact(world,actor,x,y,z,Direction.UP,MachinePermissions.Kind.USE,
                "Lattice_Spatial_IO_Port",Blocks.type(world,x,y,z),stack,stack.getItemId());
            if (MachinePermissions.check(contact)==MachinePermissions.Decision.DENY) throw new IOException("Access denied");
        }

        byte[] pack() {
            var doc=ItemStack.CODEC.encode(stack,new ExtraInfo()).asDocument();
            var buffer=new RawBsonDocument(doc,new BsonDocumentCodec()).getByteBuffer();
            var bytes=new byte[buffer.remaining()];
            buffer.get(bytes);
            return bytes;
        }

        void write(DataOutputStream out) throws IOException {
            out.writeDouble(point.x); out.writeDouble(point.y); out.writeDouble(point.z);
            out.writeDouble(speed.x); out.writeDouble(speed.y); out.writeDouble(speed.z);
            var data=pack();
            out.writeInt(data.length);
            out.write(data);
        }

        static Drop read(DataInputStream in,SpatialField field,int remaining) throws IOException {
            var point=new Vector3d(in.readDouble(),in.readDouble(),in.readDouble());
            var speed=new Vector3d(in.readDouble(),in.readDouble(),in.readDouble());
            int length=in.readInt();
            if (length<5 || length>remaining) throw new IOException("Invalid loose stack length");
            byte[] data=new byte[length];
            in.readFully(data);
            try {
                var doc=new RawBsonDocument(data).decode(new BsonDocumentCodec());
                var drop=new Drop(point,speed,ItemStack.CODEC.decode(doc,new ExtraInfo()));
                drop.validate(field);
                if (!ItemStack.CODEC.encode(drop.stack,new ExtraInfo()).equals(doc))
                    throw new IOException("Unsupported loose stack");
                return drop;
            } catch (RuntimeException invalid) { throw new IOException("Unreadable loose stack",invalid); }
        }
    }

    private final World world;
    private final Vector3d origin;
    private final ArrayList<Ref<EntityStore>> sources=new ArrayList<>();
    private final ArrayList<Holder<EntityStore>> removed=new ArrayList<>();
    private final ArrayList<Ref<EntityStore>> added=new ArrayList<>();

    SpatialDrops(World w,Vector3d low) { world=w; origin=low; }

    private Drop snapshot(Ref<EntityStore> ref) {
        if (!ref.isValid()) return null;
        var store=ref.getStore();
        var item=store.getComponent(ref,ItemComponent.getComponentType());
        var transform=store.getComponent(ref,TransformComponent.getComponentType());
        if (item==null || transform==null || item.isRemovedByPlayerPickup()
                || store.getComponent(ref,PickupItemComponent.getComponentType())!=null
                || store.getComponent(ref,PreventPickup.getComponentType())!=null) return null;
        var velocity=store.getComponent(ref,Velocity.getComponentType());
        var speed=velocity==null ? new Vector3d() : new Vector3d(velocity.getX(),velocity.getY(),velocity.getZ());
        return new Drop(new Vector3d(transform.getPosition()).sub(origin),speed,item.getItemStack());
    }

    void prepare(Vector3d high,SpatialField field,UUID actor,SpatialContents before) throws IOException {
        for (var ref:DroppedItems.within(world,origin,high)) {
            var drop=snapshot(ref);
            if (drop==null) throw new IOException("Item pickup in progress");
            if (!drop.inside(field)) continue;
            drop.validate(field);
            drop.check(world,field,actor);
            before.add(drop);
            sources.add(ref);
        }
    }

    boolean lift(List<Drop> expected) {
        for (int i=0;i<sources.size();i++) {
            var ref=sources.get(i);
            if (!expected.get(i).equals(snapshot(ref))) return false;
            var holder=ref.getStore().removeEntity(ref,RemoveReason.REMOVE);
            if (holder==null) return false;
            removed.add(holder);
        }
        return true;
    }

    boolean install(List<Drop> incoming) {
        for (var drop:incoming) {
            var ref=DroppedItems.spawn(world,new Vector3d(drop.point).add(origin),new Vector3d(drop.speed),drop.stack);
            if (ref==null || !ref.isValid()) return false;
            added.add(ref);
        }
        return true;
    }

    void clearInstalled() {
        for (var ref:added) if (ref.isValid()) ref.getStore().removeEntity(ref,RemoveReason.REMOVE);
    }

    void restore() {
        var store=world.getEntityStore().getStore();
        for (var holder:removed) store.addEntity(holder,AddReason.SPAWN);
    }
}
