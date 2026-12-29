package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Short-lived outlines for transfer previews and anchor coverage. The real
 * exchange always checks the field again, independently of the preview. */
final class FieldPreview {
    private static final int MAX_MARKS=64;
    private static final int SECONDS=12;
    private static final Vector3f CYAN=new Vector3f(.12f,.93f,1);
    private static final Vector3f AMBER=new Vector3f(1,.56f,.09f);
    private record Mark(Direction side,int depth,SurfacePatch area) {}

    private static void draw(PlayerRef player,Vector3f center,Vector3f size,Vector3f color) {
        draw(player,center,size,color,SECONDS);
    }

    private static void draw(PlayerRef player,Vector3f center,Vector3f size,Vector3f color,int seconds) {
        var matrix=new Matrix4f().translation(center).scale(size).get(new float[16]);
        player.getPacketHandler().writeNoCache(new DisplayDebug(DebugShape.Cube,matrix,color,seconds,
            (byte)DebugUtils.FLAG_NO_SOLID,null,1f,null));
    }

    /** Nearby players see only pinned sections of anchors they may use.
     * Reissue short-lived wireframes instead of adding permanent world entities. */
    static void anchors(World world,List<Device> anchors,Set<Long> pinned) {
        final int size=ChunkUtil.SIZE;
        var span=new Vector3f(size,size,size);
        for (var player:world.getPlayerRefs()) {
            var ref=player.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=world.getEntityStore().getStore()) continue;
            var pose=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
            if (pose==null) continue;
            var eye=pose.getPosition();
            var shown=new HashSet<Long>();
            for (var d:anchors) {
                if (shown.size()==MAX_MARKS) break;
                int x=BlockPos.x(d.pos),y=BlockPos.y(d.pos),z=BlockPos.z(d.pos);
                if (eye.distanceSquared(x+.5,y+.5,z+.5)>96*96) continue;
                if (MachinePermissions.registered()) {
                    var block=Blocks.type(world,x,y,z);
                    if (block==null || MachinePermissions.check(new MachinePermissions.Contact(world,player.getUuid(),
                            x,y,z,Direction.DOWN,MachinePermissions.Kind.USE,"Lattice_Spatial_Anchor",block,ItemStack.EMPTY,""))
                            ==MachinePermissions.Decision.DENY) continue;
                }
                for (long p:d.hold.sections()) {
                    if (!pinned.contains(p)) continue;
                    var center=new Vector3f(BlockPos.x(p)+size/2f,BlockPos.y(p)+size/2f,BlockPos.z(p)+size/2f);
                    if (eye.distanceSquared(center.x,center.y,center.z)>128*128 || !shown.add(p)) continue;
                    draw(player,center,span,d.online() ? CYAN : AMBER,2);
                    if (shown.size()==MAX_MARKS) break;
                }
            }
        }
    }

    private static void draw(PlayerRef player,Mark mark) {
        var corners=mark.area.corners(mark.side,mark.depth);
        var a=corners.get(0);
        var b=corners.get(2);
        var center=new Vector3f((a.x()+b.x())*.5f,(a.y()+b.y())*.5f,(a.z()+b.z())*.5f);
        var span=new Vector3f(Math.abs(a.x()-b.x()),Math.abs(a.y()-b.y()),Math.abs(a.z()-b.z()));
        draw(player,center,span.add(.03f,.03f,.03f),AMBER);
    }

    static String show(Device port,PlayerRef player) {
        if (!port.online()) return "Port offline";
        var f=SpatialField.find(port);
        if (f==null) return "Check pylon lines and channels";
        if (f.edge()>128) return "Field too large";
        var center=new Vector3f(f.x()+f.width()*.5f,f.y()+f.height()*.5f,f.z()+f.depth()*.5f);
        draw(player,center,new Vector3f(f.width(),f.height(),f.depth()).add(.02f,.02f,.02f),CYAN);
        var marks=new ArrayList<Mark>();
        for (var side:Direction.ALL) {
            int depth=SurfacePatch.depth(side,side.dx>0 ? f.x()+f.width() : f.x()-1,
                side.dy>0 ? f.y()+f.height() : f.y()-1,side.dz>0 ? f.z()+f.depth() : f.z()-1);
            var tiles=new ArrayList<SurfacePatch>();
            for (var d:port.grid.nodes) {
                if (!d.pylon()) continue;
                int x=BlockPos.x(d.pos),y=BlockPos.y(d.pos),z=BlockPos.z(d.pos);
                if (SurfacePatch.depth(side,x,y,z)==depth) tiles.add(SurfacePatch.tile(side,x,y,z));
            }
            // Merge along both axes before drawing. Long pylons need just one mark per side.
            List<SurfacePatch> horizontal=SurfacePatch.strips(tiles).stream().map(SurfacePatch::transpose).toList();
            for (var patch:SurfacePatch.strips(horizontal)) {
                if (marks.size()==MAX_MARKS) return "Cyan field only   /   12 s";
                marks.add(new Mark(side,depth,patch.transpose()));
            }
        }
        for (var mark:marks) draw(player,mark);
        return "Cyan field, amber pylons  /  12 s";
    }
}
