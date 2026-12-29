package com.hytaleinfinite.lattice;

import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/** Half-open rectangular footprints on a block face. U goes right, V goes down
 * when looking at the surface. The outward normal fixes the signed depth. */
public record SurfacePatch(int u,int v,int width,int height) {
    public SurfacePatch {
        if (width<1 || height<1) throw new IllegalArgumentException("Empty surface");
        Math.addExact(u,width);
        Math.addExact(v,height);
    }

    public record Vertex(int x,int y,int z,int u,int v) {}

    private static Direction right(Direction side) {
        return side==Direction.DOWN ? Direction.EAST : BlockFrame.facing(side,0).world(Direction.EAST);
    }
    private static Direction down(Direction side) {
        return side==Direction.DOWN ? Direction.NORTH : BlockFrame.facing(side,0).top().opposite();
    }

    private static int low(Direction axis,int x,int y,int z) {
        int direction=axis.dx+axis.dy+axis.dz;
        return axis.dx*x+axis.dy*y+axis.dz*z+(direction<0 ? -1 : 0);
    }

    static SurfacePatch tile(Direction side,int x,int y,int z) {
        return new SurfacePatch(low(right(side),x,y,z),low(down(side),x,y,z),1,1);
    }

    static int depth(Direction side,int x,int y,int z) { return low(side,x,y,z)+1; }

    private Vertex vertex(Direction side,int depth,int du,int dv) {
        var a=right(side);
        var b=down(side);
        int s=u+du,t=v+dv;
        return new Vertex(s*a.dx+t*b.dx+depth*side.dx,s*a.dy+t*b.dy+depth*side.dy,
            s*a.dz+t*b.dz+depth*side.dz,du,dv);
    }

    /** Lower left, lower right, upper right, upper left. Positive winding outside. */
    public List<Vertex> corners(Direction side,int depth) {
        return List.of(vertex(side,depth,0,height),vertex(side,depth,width,height),
            vertex(side,depth,width,0),vertex(side,depth,0,0));
    }

    private static int minimum(Direction axis,int x0,int y0,int z0,int x1,int y1,int z1) {
        return switch (axis) {
            case EAST -> x0;
            case WEST -> -x1;
            case UP -> y0;
            case DOWN -> -y1;
            case SOUTH -> z0;
            case NORTH -> -z1;
        };
    }

    /** One outward face of a box in sixteenths of a block. Keep full-block
     * texture coordinates when a cable, trim or panel occupies a subregion.
     * Vertex order starts at the upper left as seen from outside. */
    public static List<Vertex> blockFace(Direction side,int x0,int y0,int z0,int x1,int y1,int z1) {
        if (x0<0 || y0<0 || z0<0 || x0>=x1 || y0>=y1 || z0>=z1 || x1>16 || y1>16 || z1>16)
            throw new IllegalArgumentException("Expected a non-empty box inside one block");
        var across=right(side);
        var vertical=down(side);
        int u0=minimum(across,x0,y0,z0,x1,y1,z1),u1=-minimum(across.opposite(),x0,y0,z0,x1,y1,z1);
        int v0=minimum(vertical,x0,y0,z0,x1,y1,z1),v1=-minimum(vertical.opposite(),x0,y0,z0,x1,y1,z1);
        int depth=-minimum(side.opposite(),x0,y0,z0,x1,y1,z1);
        var corners=new SurfacePatch(u0,v0,u1-u0,v1-v0).corners(side,depth);
        int left=u0-minimum(across,0,0,0,16,16,16);
        int top=v0-minimum(vertical,0,0,0,16,16,16);
        var quad=new ArrayList<Vertex>(4);
        for (int i=0;i<4;i++) {
            var p=corners.get((i+3)%4);
            quad.add(new Vertex(p.x,p.y,p.z,left+p.u,top+p.v));
        }
        return List.copyOf(quad);
    }

    SurfacePatch transpose() { return new SurfacePatch(v,u,height,width); }

    /** Preserve U boundaries for texture seams. Within each strip, union
     * continuous coverage exactly so no patch covers a hole or draws twice. */
    public static List<SurfacePatch> strips(List<SurfacePatch> patches) {
        if (patches.isEmpty()) return List.of();
        var cuts=new TreeSet<Integer>();
        for (var patch:patches) {
            cuts.add(patch.u);
            cuts.add(patch.u+patch.width);
        }
        var sorted=new ArrayList<>(patches);
        sorted.sort(Comparator.comparingInt(SurfacePatch::v));
        var result=new ArrayList<SurfacePatch>();
        int left=cuts.first();
        for (int right:cuts.tailSet(left,false)) {
            int start=0,end=0;
            for (var p:sorted) {
                if (p.u>=right || p.u+p.width<=left) continue;
                if (start==end || p.v>end) {
                    if (start!=end) result.add(new SurfacePatch(left,start,right-left,Math.subtractExact(end,start)));
                    start=p.v;
                    end=p.v+p.height;
                } else end=Math.max(end,p.v+p.height);
            }
            if (start!=end) result.add(new SurfacePatch(left,start,right-left,Math.subtractExact(end,start)));
            left=right;
        }
        return List.copyOf(result);
    }
}
