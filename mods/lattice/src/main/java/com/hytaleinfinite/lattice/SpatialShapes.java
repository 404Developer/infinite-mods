package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;

import static com.hytaleinfinite.lattice.SpatialContents.*;

/** Native multi-space blocks move as complete sets. Offsets refer only to
 * the other cells inside this volume and are checked against the asset on
 * capture and again on load. No engine placement may edit a neighbour. */
final class SpatialShapes {
    private SpatialShapes() {}

    static boolean wide(BlockType block) {
        var boxes=BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return boxes!=null && boxes.protrudesUnitBox();
    }

    private static int offset(SpatialField f,int index,int dx,int dy,int dz) {
        int x=index%f.width()+dx,y=index/f.width()/f.depth()+dy,z=index/f.width()%f.depth()+dz;
        if (x<0 || x>=f.width() || y<0 || y>=f.height() || z<0 || z>=f.depth()) return -1;
        return (y*f.depth()+z)*f.width()+x;
    }

    static void check(SpatialContents data,SpatialField field,BitSet wide,boolean loading) throws IOException {
        if (wide.isEmpty() && data.fillers.isEmpty()) return;
        var unclaimed=new BitSet();
        for (int pos:data.fillers.keySet()) unclaimed.set(pos);
        var map=BlockType.getAssetMap();
        for (int i=wide.nextSetBit(0);i>=0;i=wide.nextSetBit(i+1)) {
            if (data.fillers.containsKey(i) || data.fixed.get(i)) continue;
            final int root=i;
            long state=data.states[root];
            var block=map.getAsset(type(state));
            var bounds=BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
            var members=new ArrayList<Integer>();
            members.add(root);
            FillerBlockUtil.forEachFillerBlock(bounds.get(rotation(state)),(dx,dy,dz)->{
                if (dx==0 && dy==0 && dz==0) return;
                int part=offset(field,root,dx,dy,dz);
                if (part<0 || !wide.get(part) || (int)data.states[part]!=(int)state
                        || data.filler(part)!=FillerBlockUtil.pack(dx,dy,dz) || data.fixed.get(part)) {
                    data.fixed.set(root);
                } else members.add(part);
            });
            if (data.fixed.get(root)) continue;
            var group=members.stream().mapToInt(Integer::intValue).toArray();
            for (int pos:group) {
                data.members.put(pos,group);
                unclaimed.clear(pos);
            }
        }
        data.fixed.or(unclaimed);
        if (loading && !data.fixed.isEmpty()) throw new IOException("Incomplete multi-block structure");
    }

    // The two sides may contain different, overlapping shapes. Follow
    // every affected member once so that a pinned cell never cuts a shape.
    static void pin(SpatialContents here,SpatialContents there) {
        here.fixed.or(there.fixed);
        if (here.fixed.isEmpty() || here.members.isEmpty() && there.members.isEmpty()) return;
        var pending=new ArrayDeque<Integer>();
        for (int i=here.fixed.nextSetBit(0);i>=0;i=here.fixed.nextSetBit(i+1)) pending.add(i);
        var visited=new java.util.HashSet<int[]>();
        while (!pending.isEmpty()) {
            int pos=pending.removeFirst();
            for (var side:new SpatialContents[]{here,there}) {
                int[] group=side.members.get(pos);
                if (group==null || !visited.add(group)) continue;
                for (int part:group) if (!here.fixed.get(part)) {
                    here.fixed.set(part);
                    pending.add(part);
                }
            }
        }
    }
}
