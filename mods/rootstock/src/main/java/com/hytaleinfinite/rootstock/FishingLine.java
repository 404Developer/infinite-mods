package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.BeamInstance;
import com.hypixel.hytale.protocol.BeamsUpdate;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import org.joml.Vector3f;

/** A bobber owns one line. The angler sees a first-person rod, whereas other
 * viewers see the world model on the character's right hand. */
final class FishingLine extends EntityTickingSystem<EntityStore> {
    static final class Link implements Component<EntityStore> {
        static ComponentType<EntityStore,Link> type;
        final Ref<EntityStore> angler;
        final int beam;
        Vector3f lastOffset;

        Link() { this(null,-1); }
        Link(Ref<EntityStore> angler,int beam) {
            this.angler=angler;
            this.beam=beam;
        }
        @Override public Link clone() { return new Link(angler,beam); }
    }

    @Override public Query<EntityStore> getQuery() {
        return Query.and(Link.type,EntityTrackerSystems.Visible.getComponentType());
    }

    @Override public SystemGroup<EntityStore> getGroup() {
        return EntityTrackerSystems.QUEUE_UPDATE_GROUP;
    }

    // The local rod is drawn in first-person space. Anchor its sight line to
    // the player root, outside the walking skeleton. Translation and body yaw
    // then follow the client every frame, even between network updates.
    private static Vector3f guideOffset(Transform look,TransformComponent body) {
        double pitch=look.getRotation().pitch();
        double yaw=look.getRotation().yaw()-body.getRotation().yaw();
        double eye=look.getPosition().y-body.getPosition().y;
        double depth=1.60, right=.19*depth, up=.382*depth;
        double forward=depth*Math.cos(pitch)-up*Math.sin(pitch);
        double height=eye+depth*Math.sin(pitch)+up*Math.cos(pitch);
        // Player model coordinates are left, up, forward, in blocks.
        return new Vector3f((float)(forward*Math.sin(yaw)-right*Math.cos(yaw)),
                            (float)height,(float)(forward*Math.cos(yaw)+right*Math.sin(yaw)));
    }

    private static BeamsUpdate line(int id,int actorId,String node,Vector3f offset) {
        // The entire ribbon is opaque. Set the two physical widths here so
        // the distant float stays legible without thickening the near guide.
        var beam=new BeamInstance(id,.010f,null,new Vector3f(0,7.4f/32,0),
                                  .004f,actorId,node,offset,null);
        return new BeamsUpdate(new BeamInstance[]{beam});
    }

    @Override public void tick(float dt,int index,ArchetypeChunk<EntityStore> chunk,
                               Store<EntityStore> store,CommandBuffer<EntityStore> commands) {
        var link=chunk.getComponent(index,Link.type);
        var actor=link.angler;
        if(actor==null || !actor.isValid() || actor.getStore()!=store) return;
        var cork=chunk.getReferenceTo(index);
        var visible=chunk.getComponent(index,EntityTrackerSystems.Visible.getComponentType());
        var net=store.getComponent(actor,NetworkId.getComponentType());
        if(net==null) return;
        var owner=visible.visibleTo.get(actor);
        var body=store.getComponent(actor,TransformComponent.getComponentType());
        if(owner!=null && body!=null) {
            var offset=guideOffset(TargetUtil.getLook(actor,store),body);
            // Only a change of aim relative to the body or eye height needs a
            // new offset. Ignore subpixel drift and re-bind on visibility gain.
            if(offset.isFinite() && (link.lastOffset==null || visible.newlyVisibleTo.containsKey(actor)
                    || offset.distanceSquared(link.lastOffset)>1e-6f)) {
                owner.queueUpdate(cork,line(link.beam,net.getId(),"Origin",offset));
                link.lastOffset=offset;
            }
        }
        // For observers the native animated hand socket tracks motion locally.
        for(var entry:visible.newlyVisibleTo.entrySet()) {
            if(entry.getKey().equals(actor)) continue;
            entry.getValue().queueUpdate(cork,line(link.beam,net.getId(),"R-Attachment",
                                                   new Vector3f(0,105.6f/64,15.9225f/64)));
        }
    }
}
