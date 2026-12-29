package com.hytaleinfinite.lattice;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;

record SpatialField(int x,int y,int z,int width,int height,int depth,int pylons) {
    /** Collinear pylons allocate a single channel. Each segment still has to be
     * physically connected. The port validates geometry again before transfer. */
    static void index(Map<Long,Device> devices) {
        var seen=new HashSet<Long>();
        for (var root:devices.values()) {
            if (!root.pylon() || !seen.add(root.pos)) continue;
            var queue=new ArrayDeque<Device>();
            var group=new ArrayList<Device>();
            queue.add(root);
            int axes=0;
            while (!queue.isEmpty()) {
                var d=queue.remove();
                group.add(d);
                d.pylonSides=0;
                for (Direction face:Direction.ALL) {
                    var next=devices.get(BlockPos.offset(d.pos,face));
                    if (next==null || !next.pylon()) continue;
                    axes|=1<<(face.ordinal()/2);
                    d.pylonSides|=1<<face.ordinal();
                    if (seen.add(next.pos)) queue.add(next);
                }
            }
            boolean straight=group.size()>=2 && Integer.bitCount(axes)==1;
            for (var d:group) {
                d.line=root;
                d.validLine=straight;
                d.status=straight ? "Pylon line   /   "+group.size() : "Needs a straight line of at least two";
            }
        }
    }

    /** Resolve connected ends in model space. A wrench can rotate a post
     * without changing its neighbours, so the world axis alone is not enough. */
    private static String shape(Device tile) {
        if (!tile.validLine) return "Y0";
        long p=tile.pos;
        var turn=Blocks.rotation(tile.grid.world,BlockPos.x(p),BlockPos.y(p),BlockPos.z(p));
        int links=Direction.turnMask(tile.pylonSides,d->d.toLocal(turn));
        int axis=Integer.numberOfTrailingZeros(links)/2;
        return switch(axis) {
            case 0 -> "Y"+links;
            case 1 -> "Z"+(links>>2);
            case 2 -> "X"+(links>>4);
            default -> "Y0";
        };
    }

    static void display(Grid grid) {
        var field=find(grid);
        boolean ready=field!=null && field.edge()<=128;
        String phase=!grid.supplied() ? "Dark" : ready ? "Ready" : "Waiting";
        for (var d:grid.pylons) {
            String state=!grid.supplied() && !d.validLine ? Blocks.DEFAULT_STATE : phase+shape(d);
            Blocks.setState(grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),state);
        }
    }

    static SpatialField find(Device port) { return find(port.grid); }

    private static SpatialField find(Grid grid) {
        int a=Integer.MAX_VALUE,b=a,c=a, u=Integer.MIN_VALUE,v=u,w=u, count=0;
        for (var d:grid.pylons) {
            if (!d.online() || !d.validLine) continue;
            int x=BlockPos.x(d.pos),y=BlockPos.y(d.pos),z=BlockPos.z(d.pos);
            a=Math.min(a,x); b=Math.min(b,y); c=Math.min(c,z);
            u=Math.max(u,x); v=Math.max(v,y); w=Math.max(w,z);
            count++;
        }
        if (count==0 || a+2>u || b+2>v || c+2>w) return null;
        for (var d:grid.pylons) {
            if (!d.online() || !d.validLine) continue;
            int x=BlockPos.x(d.pos),y=BlockPos.y(d.pos),z=BlockPos.z(d.pos);
            if (x!=a && x!=u && y!=b && y!=v && z!=c && z!=w) return null;
        }
        return new SpatialField(a+1,b+1,c+1,u-a-1,v-b-1,w-c-1,count);
    }

    int edge() { return Math.max(width,Math.max(height,depth)); }
    int volume() { return width*height*depth; }
    // The measured span runs between the outer pylon centres. Interior
    // dimensions alone are for cell fit and payload, not the energy bill.
    double efficiency() {
        long a=width+1L,b=height+1L,c=depth+1L;
        long target=Math.max(6,3*(a*b+b*c+a*c)/8);
        return Math.min(1,(double)pylons/target);
    }
    long cost() {
        double base=LatticeSettings.spatialBase()*(width+1d)*(height+1d)*(depth+1d);
        double exponent=1+(LatticeSettings.spatialExponent()-1)*(1-efficiency());
        return Power.operatingCost((long)Math.pow(base,exponent));
    }
    String shape() {
        return width+" × "+height+" × "+depth+"   /   "+(edge()>128 ? "Field too large" : Math.round(100*efficiency())+"%");
    }
    String description() { return edge()>128 ? shape() : shape()+"   /   "+cost()+" E"; }
}
