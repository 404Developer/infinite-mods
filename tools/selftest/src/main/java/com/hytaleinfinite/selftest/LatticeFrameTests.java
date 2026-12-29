package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.BlockFrame;
import com.hytaleinfinite.lattice.Frequency;
import com.hytaleinfinite.lattice.OptionCycle;
import com.hytaleinfinite.lattice.PanelColor;
import com.hytaleinfinite.lattice.SurfacePatch;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeFrameTests(SelfTest test) {
    private void check(boolean ok,String name) { test.expect(ok,"Lattice orientation • "+name); }
    private void boundaries() {
        var left=new SurfacePatch(5,10,20,50);
        var right=new SurfacePatch(25,10,20,50);
        var seam=new SurfacePatch(24,10,21,50);
        var column=new SurfacePatch(0,0,10,10);
        check(SurfacePatch.strips(List.of(left)).equals(List.of(left))
            && SurfacePatch.strips(List.of(left,new SurfacePatch(5,10,20,50))).equals(List.of(left))
            && SurfacePatch.strips(List.of(left,right)).equals(List.of(left,right))
            && SurfacePatch.strips(List.of(column,new SurfacePatch(0,10,10,10))).equals(List.of(new SurfacePatch(0,0,10,20)))
            && SurfacePatch.strips(List.of(seam,left)).equals(List.of(new SurfacePatch(5,10,19,50),
                new SurfacePatch(24,10,1,50),right)),"point-for-point coverage on adjoining and one-pixel seams");
        var layer=new java.util.ArrayList<SurfacePatch>();
        layer.add(new SurfacePatch(-10,-10,20,20));
        for (int u:new int[]{-15,5}) for (int v:new int[]{-15,5}) layer.add(new SurfacePatch(u,v,10,10));
        var expected=new HashSet<SurfacePatch>();
        expected.add(new SurfacePatch(-5,-10,10,20));
        for (int u:new int[]{-10,5}) expected.add(new SurfacePatch(u,-15,5,30));
        for (int u:new int[]{-15,10}) for (int v:new int[]{-15,5}) expected.add(new SurfacePatch(u,v,5,10));
        var actual=SurfacePatch.strips(layer);
        check(actual.size()==7 && new HashSet<>(actual).equals(expected),"all seven strips in the four corner overlaps");
    }

    private void surfaces() {
        boundaries();
        var a=new SurfacePatch(-3,-4,3,5);
        var b=new SurfacePatch(0,-4,3,5);
        var c=new SurfacePatch(-3,1,3,4);
        var both=new SurfacePatch(-3,-4,3,9);
        check(SurfacePatch.strips(List.of()).isEmpty() && SurfacePatch.strips(List.of(a)).equals(List.of(a))
            && SurfacePatch.strips(List.of(b,b)).equals(List.of(b)),"empty, individual and repeated tiles");
        check(SurfacePatch.strips(List.of(b,a)).equals(List.of(a,b)) && SurfacePatch.strips(List.of(c,a)).equals(List.of(both)),
            "keep primary boundaries and merge vertical runs");
        var d=new SurfacePatch(-1,-4,5,5);
        check(SurfacePatch.strips(List.of(d,a)).equals(List.of(new SurfacePatch(-3,-4,2,5),new SurfacePatch(-1,-4,1,5),
            new SurfacePatch(0,-4,4,5))),"overlapping columns draw only once");
        var square=new SurfacePatch(-4,-4,8,8);
        var pieces=List.of(square,new SurfacePatch(-6,-6,4,4),new SurfacePatch(-6,2,4,4),
            new SurfacePatch(2,-6,4,4),new SurfacePatch(2,2,4,4));
        var strips=SurfacePatch.strips(pieces);
        check(strips.size()==7 && strips.stream().mapToInt(r->r.width()*r.height()).sum()==112,
            "four corner overlaps preserve the cuts and gaps");
        var random=new java.util.Random(743);
        boolean valid=true;
        for (int round=0;round<120;round++) {
            int[] wanted=new int[24*24],actual=new int[wanted.length];
            var rectangles=new java.util.ArrayList<SurfacePatch>();
            for (int i=0;i<16;i++) rectangles.add(new SurfacePatch(random.nextInt(16),random.nextInt(16),
                1+random.nextInt(8),1+random.nextInt(8)));
            for (var rect:rectangles) for (int x=0;x<rect.width();x++) for (int y=0;y<rect.height();y++)
                wanted[(rect.u()+x)*24+rect.v()+y]=1;
            for (var rect:SurfacePatch.strips(rectangles)) for (int x=0;x<rect.width();x++) for (int y=0;y<rect.height();y++)
                actual[(rect.u()+x)*24+rect.v()+y]++;
            valid&=java.util.Arrays.equals(wanted,actual);
        }
        check(valid,"120 overlapping mosaics drew every covered point exactly once");
        for (Direction side:ALL) {
            var corners=a.corners(side,-7);
            var first=corners.get(0);
            var end=corners.get(1);
            var up=corners.get(3);
            var normal=new org.joml.Vector3f(end.x()-first.x(),end.y()-first.y(),end.z()-first.z())
                .cross(up.x()-first.x(),up.y()-first.y(),up.z()-first.z());
            boolean winding=normal.x==15*side.dx && normal.y==15*side.dy && normal.z==15*side.dz;
            boolean uv=true;
            for (int i=0;i<4;i++) {
                var point=corners.get(i);
                uv&=point.u()==(i==0 || i==3 ? 0 : 3) && point.v()==(i<2 ? 5 : 0)
                    && point.x()*side.dx+point.y()*side.dy+point.z()*side.dz==-7;
            }
            check(winding && uv,"outward face vertices, signed depth and local UV "+side);
        }
    }

    private void boxFaces() {
        // Encode the eight corners as bit masks X=4, Y=2, Z=1, positive
        // at the high bound. Examine the winding independently of the UVs.
        int[][] expected={
            {1,0,4,5},{2,3,7,6},{6,4,0,2},{3,1,5,7},{2,0,1,3},{7,5,4,6}};
        for (var side:ALL) {
            var face=SurfacePatch.blockFace(side,0,0,0,16,16,16);
            boolean winding=face.size()==4;
            for (int i=0;i<4;i++) {
                var p=face.get(i);
                int mask=expected[side.ordinal()][i];
                winding&=p.x()==(mask&4)*4 && p.y()==(mask&2)*8 && p.z()==(mask&1)*16;
            }
            check(winding,"canonical four-corner order on "+side);
            var carved=SurfacePatch.blockFace(side,1,2,3,5,7,11);
            boolean projected=carved.size()==4;
            for (int i=0;i<4;i++) {
                int mask=expected[side.ordinal()][i];
                var p=carved.get(i);
                projected&=p.x()==((mask&4)==0 ? 1 : 5) && p.y()==((mask&2)==0 ? 2 : 7)
                    && p.z()==((mask&1)==0 ? 3 : 11);
                int u=switch (side) {
                    case NORTH -> 16-p.x();
                    case EAST -> 16-p.z();
                    case WEST -> p.z();
                    default -> p.x();
                };
                int v=side==UP ? p.z() : side==DOWN ? 16-p.z() : 16-p.y();
                projected &= p.u()==u && p.v()==v;
            }
            check(projected,"asymmetric inset retains full-block texture coordinates on "+side);
        }
    }

    void run() {
        surfaces();
        boxFaces();
        var seen=new HashSet<BlockFrame>();
        Direction[][] tops={
            {NORTH,WEST,SOUTH,EAST},{NORTH,EAST,SOUTH,WEST},
            {UP,WEST,DOWN,EAST},{UP,WEST,DOWN,EAST},
            {UP,SOUTH,DOWN,NORTH},{UP,NORTH,DOWN,SOUTH}};
        for (var front:ALL) {
            boolean ok=true;
            for (int spin=0;spin<4;spin++) {
                var face=BlockFrame.facing(front,spin);
                ok&=seen.add(face) && face.front()==front && face.top()==tops[front.ordinal()][spin]
                    && face.rotation()!=null && face.equals(BlockFrame.of(face.rotation()))
                    && face.world(UP)==face.top() && face.world(SOUTH)==face.front();
            }
            check(ok,"four native spins on "+front);
        }
        check(BlockFrame.facing(SOUTH,1).top()==WEST && BlockFrame.facing(SOUTH,0).clockwise(SOUTH).top()==EAST,
            "south spin indices and physical wrench turns use independent conventions");
        int faces=0,masks=0,cycles=0;
        for (var frame:BlockFrame.all()) {
            for (var axis:ALL) {
                if (frame.local(frame.world(axis))==axis) faces++;
                var turned=frame;
                for (int i=0;i<4;i++) turned=turned.clockwise(axis);
                if (turned.equals(frame)) cycles++;
            }
            for (int mask=0;mask<64;mask++)
                if (Direction.turnMask(frame.mask(mask),frame::local)==mask) masks++;
        }
        check(faces==144 && masks==1536 && cycles==144,"inverse faces, all 1536 masks and quarter-turn cycles");
        var spin=BlockFrame.facing(NORTH,1);
        var around=List.of(NORTH,EAST,SOUTH,WEST);
        for (int i=0;i<4;i++) {
            check(spin.front()==around.get(i) && spin.top()==around.get((i+3)%4),"rolled horizontal turn "+i);
            spin=spin.clockwise(UP);
        }
        boolean same=true;
        for (var nativeTurn:RotationTuple.VALUES) {
            var frame=BlockFrame.of(nativeTurn);
            for (var side:ALL) same&=frame.world(side)==side.toWorld(nativeTurn);
        }
        check(same && seen.size()==24 && seen.containsAll(BlockFrame.all()),"all native rotation tuples represented");

        enum Only { ONE }
        enum Mode { IN, OUT, BOTH }
        enum Selection { FIRST, SECOND, THIRD, FOURTH, FIFTH }
        boolean ordinary=OptionCycle.next(Only.ONE)==Only.ONE && OptionCycle.previous(Only.ONE)==Only.ONE;
        var modes=Mode.values();
        for (int i=0;i<modes.length;i++) ordinary&=OptionCycle.next(modes[i])==modes[(i+1)%3]
            && OptionCycle.previous(modes[i])==modes[(i+2)%3];
        check(ordinary,"next and previous for one and three choices");
        var choices=Selection.values();
        int tried=0;
        for (int mask=0;mask<32;mask++) {
            var allowed=EnumSet.noneOf(Selection.class);
            for (var choice:choices) if ((mask&(1<<choice.ordinal()))!=0) allowed.add(choice);
            for (var choice:choices) for (boolean reverse:new boolean[]{true,false}) {
                try {
                    var actual=OptionCycle.step(choice,reverse,allowed);
                    if (allowed.isEmpty()) continue;
                    var order=reverse ? allowed.stream().toList().reversed() : allowed.stream().toList();
                    var expected=order.stream().filter(k->reverse ? k.ordinal()<choice.ordinal()
                        : k.ordinal()>choice.ordinal()).findFirst().orElse(order.getFirst());
                    if (actual==expected) tried++;
                } catch (IllegalArgumentException empty) {
                    if (allowed.isEmpty()) tried++;
                }
            }
        }
        check(tried==320,"cycle both ways from every enabled or disabled option across all 32 masks");
        var enabled=EnumSet.of(DOWN,NORTH,WEST);
        check(OptionCycle.step(DOWN,false,enabled)==NORTH && OptionCycle.step(WEST,false,enabled)==DOWN
            && OptionCycle.step(DOWN,true,enabled)==WEST && OptionCycle.step(WEST,true,enabled)==NORTH,
            "skip disabled faces in both directions");
        var one=EnumSet.of(SOUTH);
        check(OptionCycle.step(SOUTH,false,one)==SOUTH && OptionCycle.step(EAST,true,one)==SOUTH
            && OptionCycle.step(NORTH,false,one)==SOUTH && OptionCycle.next(EAST)==DOWN
            && OptionCycle.previous(DOWN)==EAST,"single option, old invalid choice and wrap");
        boolean rejected=false;
        try { OptionCycle.step(NORTH,false,EnumSet.noneOf(Direction.class)); }
        catch (IllegalArgumentException expected) { rejected=true; }
        check(rejected,"empty option set refused");
        int octets=0;
        for (int alpha=0;alpha<256;alpha++) {
            int argb=alpha<<24 | (255-alpha)<<16 | alpha<<8 | 91;
            var color=new PanelColor(argb);
            if (color.alpha()==alpha && color.red()==255-alpha && color.green()==alpha && color.blue()==91
                && PanelColor.parse(color.toString()).argb()==argb && PanelColor.parse(color.rgb()).argb()==(argb|0xff000000))
                octets++;
        }
        check(octets==256 && Frequency.tone(0xf012,0).digit()=='F'
            && PanelColor.parse("#00aAfF").toString().equals("#ff00aaff"),"palette alpha and RGB round trip");
        String[] tokens={"#ffffff","#ffffffff","#000000","#00000000","#112233","#11223344","#010203","#01020304"};
        boolean palette=true;
        for (String token:tokens) {
            String canonical=token.length()==7 ? "#ff"+token.substring(1) : token;
            int bits=Integer.parseUnsignedInt(canonical.substring(1),16);
            var ink=PanelColor.parse(token);
            int channels=ink.alpha()<<24 | ink.red()<<16 | ink.green()<<8 | ink.blue();
            palette&=channels==bits && ink.argb()==bits && new PanelColor(bits).toString().equals(canonical);
        }
        check(palette,"transparent, opaque and leading-zero colours keep all ARGB channels");
        int invalid=0;
        for (var value:List.of("#","#f","#x00000","#1234567","123456","#12345X00","#000000001")) {
            try { PanelColor.parse(value); } catch (IllegalArgumentException expected) { invalid++; }
        }
        check(invalid==7,"invalid palette entries refused");
    }
}
