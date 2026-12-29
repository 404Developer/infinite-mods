package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3d;

/** Docked merchant. The entity is recreated on chunk load. Transactions resolve
 * its exact workstation and test power and player access again on every click. */
public final class Researcher extends SimpleInstantInteraction {
    static final BuilderCodec<Researcher> CODEC=BuilderCodec.builder(Researcher.class,Researcher::new,
        SimpleInstantInteraction.CODEC).build();
    private static final String ID="Lattice_Phase_Researcher";
    private record Worker(Device dock,Ref<EntityStore> ref) {}
    private static final WorldCache<Map<Long,Worker>> ACTIVE=new WorldCache<>();

    static boolean clear(World world,long at) {
        int x=BlockPos.x(at),y=BlockPos.y(at)+1,z=BlockPos.z(at);
        return Blocks.type(world,x,y,z)==BlockType.EMPTY && Fluids.fluid(world,x,y,z)==null;
    }

    static boolean present(Device d) {
        if (d==null || !d.online() || d.research==null || !d.research.invited) return false;
        var map=ACTIVE.get(d.grid.world);
        var worker=map==null ? null : map.get(d.pos);
        return worker!=null && worker.dock==d && worker.ref.isValid();
    }

    static String toggle(Device d) {
        if (!d.kind.equals("Charger")) return "Choose a Charger";
        if (d.research==null) d.research=new Research();
        if (!d.research.invited) {
            if (!d.online()) return "Power the Charger";
            if (!clear(d.grid.world,d.pos)) return "Clear the block above the Charger";
        }
        d.research.invited=!d.research.invited;
        d.changed();
        return d.research.invited ? "Researcher called" : "Researcher dismissed";
    }

    static void update(World world,List<Device> chargers) {
        var workers=ACTIVE.computeIfAbsent(world,w->new HashMap<>());
        var store=world.getEntityStore().getStore();
        var it=workers.values().iterator();
        while (it.hasNext()) {
            var worker=it.next();
            Device d=worker.dock;
            if (d.attached() && present(d) && clear(world,d.pos)) continue;
            if (worker.ref.isValid()) store.removeEntity(worker.ref,RemoveReason.REMOVE);
            it.remove();
        }
        for (var d:chargers) {
            if (d.research==null || !d.research.invited || !d.online() || workers.containsKey(d.pos)
                || !clear(world,d.pos)) continue;
            var asset=ModelAsset.getAssetMap().getAsset(ID);
            if (asset==null || !ID.equals(asset.getId())) continue;
            var pos=new Vector3d(BlockPos.x(d.pos)+.5,BlockPos.y(d.pos)+1.04,BlockPos.z(d.pos)+.5);
            Direction face=Direction.SOUTH.toWorld(Blocks.rotation(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos)));
            var rotation=new Rotation3f(0,(float)Math.atan2(face.dx,face.dz),0);
            var h=EntityStore.REGISTRY.newHolder();
            h.addComponent(UUIDComponent.getComponentType(),UUIDComponent.randomUUID());
            h.addComponent(NetworkId.getComponentType(),new NetworkId(world.getEntityStore().takeNextNetworkId()));
            h.addComponent(TransformComponent.getComponentType(),new TransformComponent(pos,rotation));
            h.addComponent(ModelComponent.getComponentType(),new ModelComponent(Model.createUnitScaleModel(asset)));
            h.addComponent(PropComponent.getComponentType(),PropComponent.get());
            h.addComponent(BoundingBox.getComponentType(),new BoundingBox(new Box(-.35,.06,-.35,.35,.86,.35)));
            var use=new Interactions();
            use.setInteractionId(InteractionType.Use,"Lattice_Research");
            use.setInteractionHint("lattice.interactionHints.research");
            h.addComponent(Interactions.getComponentType(),use);
            h.addComponent(Interactable.getComponentType(),Interactable.INSTANCE);
            h.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(),NonSerialized.get());
            var ref=store.addEntity(h,AddReason.SPAWN);
            if (ref!=null) workers.put(d.pos,new Worker(d,ref));
        }
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }
    @Override protected void firstRun(InteractionType type,InteractionContext context,CooldownHandler cooldown) {
        context.getState().state=InteractionState.Failed;
        var entities=context.getCommandBuffer();
        if (type!=InteractionType.Use || entities==null) return;
        var actor=context.getEntity();
        var target=context.getMetaStore().getIfPresentMetaObject(Interaction.TARGET_ENTITY);
        var world=entities.getExternalData().getWorld();
        var workers=ACTIVE.get(world);
        if (actor==null || target==null || workers==null) return;
        var user=entities.getComponent(actor,PlayerRef.getComponentType());
        if (user==null) return;
        for (var worker:workers.values()) if (worker.ref.equals(target) && present(worker.dock)) {
            world.execute(()->open(user,worker.dock));
            context.getState().state=InteractionState.Finished;
            return;
        }
    }

    static void open(PlayerRef viewer,Device d) {
        var actor=viewer.getReference();
        if (actor==null || !actor.isValid() || !present(d)) return;
        var player=actor.getStore().getComponent(actor,Player.getComponentType());
        var page=new TradePage(viewer,d);
        if (player!=null && page.permitInput()) player.getPageManager().openCustomPage(actor,actor.getStore(),page);
    }
}
