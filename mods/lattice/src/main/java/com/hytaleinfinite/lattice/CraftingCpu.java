package com.hytaleinfinite.lattice;

import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Each face-connected cuboid has one job ledger, one channel and its own pool
 * of storage and coprocessors. Rebuilding preserves the member holding a job. */
record CraftingCpu(Device owner, List<Device> parts, int memory, int accelerators, String error) {
    static void index(Iterable<Device> all,Map<Device,List<Device>> edges) {
        var seen=new HashSet<Device>();
        for (Device root:all) {
            if (!root.cpuPart() || !seen.add(root)) continue;
            var parts=new ArrayList<Device>();
            var queue=new ArrayDeque<Device>();
            queue.add(root);
            while (!queue.isEmpty()) {
                var d=queue.remove();
                parts.add(d);
                for (Device near:edges.get(d)) if (near.cpuPart() && seen.add(near)) queue.add(near);
            }
            var cpu=assemble(parts);
            for (Device d:parts) d.processor=cpu;
        }
    }

    private static CraftingCpu assemble(List<Device> parts) {
        int minX=Integer.MAX_VALUE,minY=minX,minZ=minX;
        int maxX=Integer.MIN_VALUE,maxY=maxX,maxZ=maxX;
        int accelerators=0, jobs=0;
        long memory=0;
        Device owner=null;
        parts.sort(Comparator.comparingLong(d->d.pos));
        for (Device d:parts) {
            int x=BlockPos.x(d.pos),y=BlockPos.y(d.pos),z=BlockPos.z(d.pos);
            minX=Math.min(minX,x); minY=Math.min(minY,y); minZ=Math.min(minZ,z);
            maxX=Math.max(maxX,x); maxY=Math.max(maxY,y); maxZ=Math.max(maxZ,z);
            if (d.kind.equals("Crafting_Accelerator")) accelerators++;
            if (!d.storageUnit()) continue;
            memory+=1024L*Integer.parseInt(d.kind.substring("Crafting_Storage_".length(),d.kind.length()-1));
            if (owner==null || d.occupied()) owner=d;
            if (d.occupied()) jobs++;
        }
        long volume=(long)(maxX-minX+1)*(maxY-minY+1)*(maxZ-minZ+1);
        String error=volume!=parts.size() ? "Fill the CPU into a solid box"
            : owner==null ? "Add crafting storage" : jobs>1 ? "Separate active CPUs" : "";
        return new CraftingCpu(owner,List.copyOf(parts),(int)Math.min(Integer.MAX_VALUE,memory),accelerators,error);
    }

    boolean formed() { return error.isEmpty(); }

    boolean accepts(boolean automatic) {
        return formed() && (owner.mode==0 || owner.mode==(automatic ? 2 : 1));
    }

    void policy(int policy) {
        if (!formed()) return;
        for (var d:parts) {
            d.mode=Math.clamp(policy,0,2);
            d.changed();
        }
    }

    // Parts are already sorted by position. The name follows the hardware,
    // even when a different storage block becomes owner after a rebuild.
    String label() {
        var name=new StringBuilder();
        for (var part:parts) {
            if (part.address.isBlank()) continue;
            if (name.length()+part.address.length()+1>66) break;
            if (!name.isEmpty()) name.append(' ');
            name.append(part.address);
        }
        return name.isEmpty() ? "" : name+"   /   ";
    }

    String summary() {
        return !formed() ? error : label()+memory/1024+"K   /   "+(accelerators+1)+" threads   /   "+
            (!owner.occupied() ? "Idle" : owner.pending==0 ? "Returning stock" : owner.pending+" batches left");
    }
}
