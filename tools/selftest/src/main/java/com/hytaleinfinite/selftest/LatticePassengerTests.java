package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.SpatialTransfer;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.UUID;
import org.joml.Vector3d;

/** A one-block enclosure leaves no room for offsets to leak into the wall. */
record LatticePassengerTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final String CELL="Lattice_Spatial_Cell_2";
    private static final ItemStack DROP=new ItemStack("Rock_Volcanic").withMetadata("Lot",Codec.INTEGER,877);
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice passenger • "+text); }
    private void put(int i,int j,int k,String id) { test.place(x+i,y+j,z+k,id,Direction.UP); }
    private Device port() { return Device.at(world,x-1,y,z); }
    private boolean press() { return LeverInteraction.use(world,x-2,y,z); }
    private boolean output() { return !ItemStack.isEmpty(port().result().getItemStack(SLOT)); }

    void run(Runnable done) {
        put(0,0,0,"Lattice_Creative_Energy_Cell");
        put(-1,0,0,"Lattice_Spatial_IO_Port");
        for (int i=1;i<=2;i++) {
            put(i,0,0,"Lattice_Spatial_Pylon");
            put(0,i,0,"Lattice_Spatial_Pylon");
            put(0,0,i,"Lattice_Spatial_Pylon");
        }
        put(1,0,1,"Rock_Stone");
        put(1,2,1,"Rock_Stone");
        for (var d:Direction.ALL) if (d.dy==0)
            for (int j=1;j<=2;j++) put(1+d.dx,j,1+d.dz,"Lattice_Prism_Glass");
        put(-2,-1,0,"Rock_Stone");
        check(Blocks.place(world,x-2,y,z,"Signals_Button",SignalPlacement.along(0,1)),"install a push button");
        test.when(()->port()!=null && port().online() && SpatialTransfer.energyCost(port())>0,120,()->prepare(done));
    }

    private static boolean dropAt(World w,int x,int y,int z) {
        var items=DroppedItems.within(w,new Vector3d(x,y,z),new Vector3d(x+1,y+1,z+1));
        if (items.size()!=1) return false;
        var entity=items.getFirst();
        var item=entity.getStore().getComponent(entity,ItemComponent.getComponentType());
        return item!=null && DROP.equals(item.getItemStack());
    }

    private boolean here(UUID id) {
        return world.getEntityStore().getRefFromUUID(id)!=null && dropAt(world,x+1,y+1,z+1);
    }

    private void prepare(Runnable done) {
        if (!check(port()!=null && port().online() && SpatialTransfer.field(port()).contains("1 × 1 × 1"),
                "three pairs of pylons span a one-block enclosure")) { done.run();return; }
        port().configure(Direction.UP,null,0,1);
        port().bays().setItemStackForSlot(SLOT,new ItemStack(CELL),false);
        var store=world.getEntityStore().getStore();
        var bird=NPCPlugin.get().spawnNPC(store,"Chicken",null,new Vector3d(x+1.5,y+1.01,z+1.5),new Rotation3f());
        var loose=DroppedItems.spawn(world,new Vector3d(x+1.5,y+1.3,z+1.5),new Vector3d(),DROP);
        if (!check(bird!=null && loose!=null,"spawn a chicken and one marked volcanic rock")) { done.run();return; }
        var id=store.getComponent(bird.first(),UUIDComponent.getComponentType()).getUuid();
        // Hytale randomizes chickens between 0.72 and 1.08 blocks tall.
        // Check both ends of that range using the native model and collision box.
        var model=store.getComponent(bird.first(),ModelComponent.getComponentType()).getModel();
        var asset=ModelAsset.getAssetMap().getAsset(model.getModelAssetId());
        var large=Model.createScaledModel(asset,asset.getMaxScale(),model.getRandomAttachmentIds());
        store.putComponent(bird.first(),ModelComponent.getComponentType(),new ModelComponent(large));
        store.getComponent(bird.first(),BoundingBox.getComponentType()).setBoundingBox(large.getBoundingBox());
        test.later(3,()->{
            SpatialTransfer.swap(port(),null);
            test.when(()->port().status().equals("Passenger crosses the field edge") || output(),360,()->{
                if (!check(large.getBoundingBox().max.y>1 && here(id) && !output()
                    && port().status().equals("Passenger crosses the field edge")
                    && new ItemStack(CELL).equals(port().bays().getItemStack(SLOT)),
                    "too tall for the field leaves the bird, rock and unused cell in place ("+port().status()+")")) {
                    done.run();
                    return;
                }
                var small=Model.createScaledModel(asset,asset.getMinScale(),model.getRandomAttachmentIds());
                store.putComponent(bird.first(),ModelComponent.getComponentType(),new ModelComponent(small));
                store.getComponent(bird.first(),BoundingBox.getComponentType()).setBoundingBox(small.getBoundingBox());
                com.hytaleinfinite.api.entity.Creatures.put(world,bird.first(),new Vector3d(x+1.5,y+1.01,z+1.5));
                capture(id,done);
            });
        });
    }

    private void capture(UUID id,Runnable done) {
        test.later(5,()->{
            if (!check(here(id) && press(),"button captures the occupied field after five ticks")) { done.run();return; }
            test.when(this::output,480,()->{
                var remote=Universe.get().getWorld("lattice_spatial");
                if (!check(remote!=null && output() && world.getEntityStore().getRefFromUUID(id)==null
                        && DroppedItems.within(world,new Vector3d(x+1,y+1,z+1),new Vector3d(x+2,y+2,z+2)).isEmpty(),
                        "no passenger or drop is left in the original field ("+port().status()+")")) { done.run();return; }
                var room=new org.joml.Vector3i();
                PeerWorld.await(test,remote,200,()->{
                    var passenger=remote.getEntityStore().getRefFromUUID(id);
                    if (passenger==null) return null;
                    var where=passenger.getStore().getComponent(passenger,TransformComponent.getComponentType()).getPosition();
                    room.set((int)Math.floor(where.x),(int)Math.floor(where.y),(int)Math.floor(where.z));
                    return dropAt(remote,room.x,room.y,room.z) ? true : null;
                },ok->{
                    check(ok,"the same chicken and its marked drop arrive in the same pocket block");
                    test.when(()->com.hytaleinfinite.api.signal.SignalInputs.level(world,x-1,y,z)==0,90,
                        ()->release(id,remote,room,done));
                });
            });
        });
    }

    private void release(UUID id,World remote,org.joml.Vector3i room,Runnable done) {
        var key=port().result().getItemStack(SLOT);
        if (!check(!ItemStack.isEmpty(key) && CELL.equals(key.getItemId()) && key.getQuantity()==1
                && Containers.move(port().result(),SLOT,port().bays(),SLOT,1)==1,
                "return the same size-two live cell to the input when the button releases")) { done.run();return; }
        port().changed();
        test.later(6,()->{
            if (!check(press(),"press the same button for recall")) { done.run();return; }
            test.when(()->output() && here(id),480,()->{
                check(output() && here(id) && key.equals(port().result().getItemStack(SLOT)),
                    "recover the original chicken, one lot 877 rock and the same room key "+port().status());
                PeerWorld.await(test,remote,150,()->{
                    if (remote.getEntityStore().getRefFromUUID(id)!=null) return null;
                    var low=new Vector3d(room.x,room.y,room.z);
                    return DroppedItems.within(remote,low,new Vector3d(low).add(1,1,1)).isEmpty() ? true : null;
                },ok->{
                    check(ok,"the live room is empty after recall");
                    done.run();
                });
            });
        });
    }
}
