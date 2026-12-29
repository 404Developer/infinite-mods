package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import org.joml.Intersectiond;
import org.joml.Vector2d;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Ray computed from the live server pose. Both an unloaded cell and a wall end a shot. */
record ToolRay(Vector3i block, Direction face, Ref<EntityStore> body, Vector3d end, Sight sight) {
    /** Follow the original sight line after a successful break. This keeps
     * the original reach even when a shot goes through several blocks. */
    record Sight(Ref<EntityStore> user,Vector3d origin,Vector3d ray,double reach,Direction face,boolean projectile) {}
    static ToolRay aim(World world, Ref<EntityStore> user, double reach) {
        // Attachment and wrench events are measured by BlockHit, including
        // while crouching. TargetUtil uses a different combat eye height.
        var eye=com.hytaleinfinite.api.interaction.BlockHit.eye(user.getStore(),user);
        var head=user.getStore().getComponent(user,com.hypixel.hytale.server.core.modules.entity.component.HeadRotation.getComponentType());
        if (eye==null || head==null) return null;
        return trace(world,new Sight(user,eye,new Vector3d(head.getDirection()).normalize(),reach,null,false));
    }
    /** A thin cover can slip off the crosshair between the interaction and
     * pickup. Check the same face from the current eye, still respecting
     * reach, solid obstructions, other players and unloaded chunks. */
    static boolean reachable(World world,Ref<EntityStore> user,Vector3i cell,Direction cover) {
        var hit=aim(world,user,8);
        if (hit==null) return false;
        if (cell.equals(hit.block())) return true;
        if (cover==null) return false;
        var eye=hit.sight.origin;
        double depth=SurfaceDisplays.COVER_CENTER;
        var toward=new Vector3d(cell).add(.5,.5,.5)
            .add(cover.dx*depth,cover.dy*depth,cover.dz*depth).sub(eye);
        if (toward.lengthSquared()>64 || toward.lengthSquared()<1e-8) return false;
        if (toward.normalize().dot(hit.sight.ray)<.94) return false;
        var retry=trace(world,new Sight(user,eye,toward,8,null,false));
        return retry!=null && cell.equals(retry.block());
    }

    static ToolRay aim(World world, Ref<EntityStore> user, double reach,boolean projectile) {
        var view=TargetUtil.getLook(user,user.getStore());
        var start=new Vector3d(view.getPosition());
        var ray=new Vector3d(view.getDirection()).normalize();
        return trace(world,new Sight(user,start,ray,reach,null,projectile));
    }

    static ToolRay outlet(World world,long dest,Direction front,double reach) {
        var ray=new Vector3d(front.dx,front.dy,front.dz);
        var start=new Vector3d(BlockPos.x(dest)+.5,BlockPos.y(dest)+.5,BlockPos.z(dest)+.5).fma(-.4999,ray);
        return trace(world,new Sight(null,start,ray,reach,front.opposite(),reach>1));
    }

    ToolRay retrace(World world) { return trace(world,sight); }

    // A clear shot can leave the top of the world. A short ray that stops
    // on missing terrain is inconclusive and must not drain an automatic gun.
    boolean clearShot(World world) {
        if (!sight.projectile || body!=null || block!=null) return false;
        if (end.distanceSquared(sight.origin)>=32*32-1e-6) return true;
        var bounds=world.getChunkStore().getBounds();
        int ceiling=bounds==null ? ChunkUtil.HEIGHT : bounds.getYSize()*ChunkUtil.SIZE;
        return end.y>=ceiling-1e-6 && sight.ray.y>0;
    }

    private static Ref<EntityStore> mount(Sight sight) {
        if (!sight.projectile || sight.user==null || MountPlugin.getInstance()==null) return null;
        var type=MountedComponent.getComponentType();
        var rider=type==null ? null : sight.user.getStore().getComponent(sight.user,type);
        return rider==null || rider.isBlockMount() ? null : rider.getMountedToEntity();
    }

    // Only test the piece of the ray in this voxel. Large models can span
    // several cells and a nearer entity or wall can hide a more distant box.
    private static double contact(World world,Vector3i cell,Sight sight,double enter,double exit) {
        long origin=Blocks.origin(world,cell.x,cell.y,cell.z);
        int x=BlockPos.x(origin),y=BlockPos.y(origin),z=BlockPos.z(origin);
        var type=Blocks.type(world,x,y,z);
        if (type==null || type.isUnknown()) return enter;
        var shape=BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (shape==null) return enter;
        var turned=shape.get(Blocks.rotation(world,x,y,z).index());
        var boxes=turned.hasDetailBoxes() ? turned.getDetailBoxes() : new Box[]{turned.getBoundingBox()};
        var from=new Vector3d(sight.origin).sub(x,y,z);
        double best=Double.POSITIVE_INFINITY;
        for (var box:boxes) {
            double near=enter,far=exit;
            for (int i=0;i<3 && far>=near;i++) {
                double offset=from.get(i),speed=sight.ray.get(i);
                double a=box.min.get(i)-offset,b=box.max.get(i)-offset;
                if (Math.abs(speed)<1e-12) {
                    if (a>0 || b<0) far=-1;
                } else {
                    near=Math.max(near,(speed>0 ? a : b)/speed);
                    far=Math.min(far,(speed>0 ? b : a)/speed);
                }
            }
            if (far>=near) best=Math.min(best,near);
        }
        return best;
    }

    private static ToolRay trace(World world,Sight sight) {
        var start=sight.origin;
        var ray=sight.ray;
        var face=sight.face;
        double reach=sight.reach;
        if (!start.isFinite() || !ray.isFinite()) return null;
        var cell=new Vector3i((int)Math.floor(start.x),(int)Math.floor(start.y),(int)Math.floor(start.z));
        var step=new Vector3i();
        var next=new Vector3d();
        for (int axis=0;axis<3;axis++) {
            double v=ray.get(axis);
            step.setComponent(axis,v<0 ? -1 : 1);
            next.setComponent(axis,v==0 ? Double.POSITIVE_INFINITY :
                    (cell.get(axis)+(v>0 ? 1 : 0)-start.get(axis))/v);
        }
        Vector3i block=null;
        double distance=0;
        while (distance<reach) {
            var type=Blocks.type(world,cell.x,cell.y,cell.z);
            if (type==null) break;
            boolean collision=sight.projectile
                ? type!=BlockType.EMPTY && (type.getMaterial()==com.hypixel.hytale.protocol.BlockMaterial.Solid || type.isUnknown())
                : type!=BlockType.EMPTY || Fluids.fluid(world,cell.x,cell.y,cell.z)!=null;
            int axis=next.x<=next.y ? next.x<=next.z ? 0 : 2 : next.y<=next.z ? 1 : 2;
            if (collision) {
                boolean shaped=type!=BlockType.EMPTY && !type.isUnknown() && (sight.projectile || sight.user!=null);
                double touch=shaped
                    ? contact(world,cell,sight,distance,Math.min(next.get(axis),reach)) : distance;
                if (touch<=reach) {
                    block=cell;
                    if (shaped && !sight.projectile)
                        face=com.hytaleinfinite.api.interaction.BlockHit.of(world,cell,start,ray).face();
                    distance=touch;
                    break;
                }
            }
            distance=next.get(axis);
            int sign=step.get(axis);
            cell.setComponent(axis,cell.get(axis)+sign);
            face=Direction.of(new Vector3i().setComponent(axis,-sign));
            next.setComponent(axis,distance+Math.abs(1/ray.get(axis)));
        }
        distance=Math.min(distance,reach);
        var end=new Vector3d(start).fma(distance,ray);
        // Include the projectile radius in both the candidate query and
        // the intersection. Contact tools still need to touch the real box.
        double radius=sight.projectile ? .3 : 0;
        double query=radius+.1;
        var min=new Vector3d(start).min(end).sub(query,query,query);
        var max=new Vector3d(start).max(end).add(query,query,query);
        var mount=mount(sight);
        Ref<EntityStore> victim=null;
        var store=world.getEntityStore().getStore();
        for (var actor:Creatures.touching(world,min,max)) {
            if (actor.equals(sight.user) || actor.equals(mount) || !actor.isValid()
                    || store.getComponent(actor,DeathComponent.getComponentType())!=null) continue;
            var size=store.getComponent(actor,BoundingBox.getComponentType());
            var pose=store.getComponent(actor,TransformComponent.getComponentType());
            if (size==null || pose==null) continue;
            var low=new Vector3d(pose.getPosition()).add(size.getBoundingBox().min);
            var high=new Vector3d(pose.getPosition()).add(size.getBoundingBox().max);
            var hit=new Vector2d();
            low.sub(radius,radius,radius);
            high.add(radius,radius,radius);
            if (!Intersectiond.intersectRayAab(start,ray,low,high,hit) || hit.x>=distance || hit.y<0) continue;
            distance=Math.max(0,hit.x);
            victim=actor;
            block=null;
            end.set(start).fma(distance,ray);
            // Check claims and draw impacts on the actual body. A grazing
            // contact may fall across a claim boundary from the centre line.
            if (radius>0) {
                double inset=radius+1e-6;
                end.max(low.add(inset,inset,inset)).min(high.sub(inset,inset,inset));
            }
        }
        return new ToolRay(block,face,victim,end,sight);
    }
}
