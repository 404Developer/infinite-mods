package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.LinkedHashMap;
import static com.hytaleinfinite.api.world.BlockPos.*;

/**
 * One charge per dirty wall, independent of viewer count and Hytale's model packets.
 * The server-wide queue stores only the origin and a permit. Each world keeps its
 * own previous image, so Lua and saves always have the newest contents.
 */
final class DisplayUpdates {
    private static final int LIMIT=Math.max(0,Integer.getInteger("infinite.glyph.displayBandwidth",1_000_000));
    private static final Budget SERVER=new Budget(LIMIT);

    record Origin(String world,long pos) {}
    static final class Permit {
        int bytes;
        private volatile long release;
        boolean readyAt(long revision) {
            long value=release;
            return value!=0 && value<=revision;
        }
    }

    static final class Budget {
        private final int limit;
        private final LinkedHashMap<Origin,Permit> waiting=new LinkedHashMap<>();
        private long tick=Long.MIN_VALUE;
        private long revision;
        private int left;

        Budget(int limit) { this.limit=limit; }

        synchronized Permit request(Origin origin,DisplayWall.Grid grid) {
            if (limit==0) return null;
            var permit=waiting.computeIfAbsent(origin,ignored->new Permit());
            permit.bytes=2*grid.width()*grid.height()+16*3;
            return permit;
        }

        synchronized void cancel(Origin origin) {
            var permit=waiting.remove(origin);
            if (permit!=null) permit.release=++revision;
        }

        synchronized void leave(String world) {
            if (waiting.isEmpty()) return;
            waiting.entrySet().removeIf(entry->{
                if (!world.equals(entry.getKey().world)) return false;
                entry.getValue().release=++revision;
                return true;
            });
        }

        synchronized long flush(long now) {
            if (now>tick) {
                tick=now;
                left=limit;
            }
            // A whole wall may exceed the remaining allowance. Always let it finish.
            while (left>0 && !waiting.isEmpty()) {
                var permit=waiting.pollFirstEntry().getValue();
                left-=permit.bytes;
                permit.release=++revision;
            }
            return revision;
        }
    }

    record Screen(String text,String ink,String paper,String palette,int cursor,int cursorInk,
                  int layout,int scale,boolean fine) {
        static Screen of(GlyphNode node) {
            return new Screen(node.screen,node.ink,node.paper,node.palette,node.cursor,node.cursorInk,
                node.panelLayout,node.scale,node.fineGrid);
        }
        DisplayWall.Tile tile() { return DisplayWall.tile(layout,scale,fine); }
        int blinkingCursor(World world) { return DisplayWall.cursor(world,cursor); }
    }
    record Pending(Permit permit,Screen previous) {}

    static Screen visible(GlyphNode node) { return visible(node,Long.MAX_VALUE); }

    // A different world can issue permits during this world's draw pass.
    // Every reader in the pass must see the same cutoff, including across tiles.
    static Screen visible(GlyphNode node,long revision) {
        var old=node.waitingScreen;
        if (old!=null && !old.permit.readyAt(revision)) return old.previous;
        node.waitingScreen=null;
        return Screen.of(node);
    }

    static void removed(World world,GlyphNode node) {
        if (LIMIT>0) SERVER.cancel(new Origin(world.getName(),node.pos));
        node.waitingScreen=null;
    }

    static long flush(World world) {
        if (LIMIT==0) return Long.MAX_VALUE;
        if (world.getPlayerRefs().isEmpty()) SERVER.leave(world.getName());
        return SERVER.flush(Math.floorDiv(System.nanoTime(),50_000_000L));
    }

    private final World world;
    private final DisplayWall wall;
    private final DisplayWall.Grid grid;
    private boolean checked;
    private Permit permit;

    DisplayUpdates(World world,DisplayWall wall,DisplayWall.Grid grid) {
        this.world=world;
        this.wall=wall;
        this.grid=grid;
    }

    void changing(GlyphNode panel) {
        if (!checked) {
            checked=true;
            if (LIMIT>0 && observed()) {
                permit=SERVER.request(new Origin(world.getName(),wall.panels().getFirst().pos),grid);
            }
        }
        if (permit==null) {
            panel.waitingScreen=null;
        } else if (panel.waitingScreen==null || panel.waitingScreen.permit!=permit) {
            panel.waitingScreen=new Pending(permit,visible(panel));
        }
    }

    private static double gap(double v,int a,int b) {
        return v-Math.clamp(v,Math.min(a,b),Math.max(a,b));
    }

    private boolean observed() {
        long p=wall.panels().getFirst().pos, q=wall.panels().getLast().pos;
        for (var viewer:world.getPlayerRefs()) {
            if (!viewer.isValid() || viewer.getTransform()==null) continue;
            var eye=viewer.getTransform().getPosition();
            // Match Glass's distance to the nearest tile. A page may be open on either side.
            double dx=gap(eye.x-.5,x(p),x(q)), dy=gap(eye.y+1,y(p),y(q)), dz=gap(eye.z-.5,z(p),z(q));
            if (dx*dx+dy*dy+dz*dz<=Glass.RADIUS*Glass.RADIUS) return true;
        }
        return false;
    }
}
