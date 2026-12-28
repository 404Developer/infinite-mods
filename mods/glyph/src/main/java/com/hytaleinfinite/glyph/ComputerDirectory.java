package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.*;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Snapshots cross world boundaries. Only a computer's world thread may act on it. */
final class ComputerDirectory {
    private ComputerDirectory() {}
    private static final AtomicInteger NEXT=new AtomicInteger();
    record Identity(int number,UUID instance) {
        Identity() { this(NEXT.getAndIncrement(),UUID.randomUUID()); }
    }

    record Entry(World world,long pos,int number,UUID instance,int serial,String label,String family,String kind,boolean on) {
        String shortName() {
            String name=label.replaceAll("\\p{Cntrl}"," ");
            return number+"   "+(serial<0?"unassigned":"#"+serial)+(name.isEmpty()?"":"  "+name);
        }
        String describe() {
            return shortName()+"   "+kind.replace('_',' ')+"   "+(on?"on":"off")+"   "+world.getName()
                +"   "+x(pos)+" "+y(pos)+" "+z(pos);
        }
    }

    static Entry describe(World w,GlyphNode n) {
        if (n.identity==null) n.identity=new Identity();
        return new Entry(w,n.pos,n.identity.number,n.identity.instance,n.id(),n.drive==null?"":n.drive.label,
            n.runic()?"command":n.gilded()?"advanced":"normal",n.kind,n.active);
    }

    private static void each(World w,Consumer<GlyphNode> visitor) {
        for (long position:GlyphPlugin.positions(w)) {
            var n=GlyphNode.at(w,position);
            if (n!=null && n.computer()) visitor.accept(n);
            if (n!=null && n.stand()) {
                var pocket=n.mountedPocket(w);
                if (pocket!=null) visitor.accept(pocket);
            }
        }
        var pockets=new LinkedHashSet<Machine>();
        Handheld.peers(w,pockets);
        for (var machine:pockets) visitor.accept(machine.node);
    }

    static GlyphNode resolve(Entry expected) {
        var found=GlyphNode.at(expected.world,expected.pos);
        if (matches(expected,found)) return found;
        // A Rover or Pocket can change position between collection and use.
        if (!expected.kind.endsWith("Rover") && !expected.kind.contains("Pocket")) return null;
        GlyphNode[] relocated={null};
        each(expected.world,n->{ if (matches(expected,n)) relocated[0]=n; });
        return relocated[0];
    }
    private static boolean matches(Entry expected,GlyphNode node) {
        return node!=null && node.identity!=null && node.identity.instance.equals(expected.instance);
    }

    static <T> CompletableFuture<T> in(World world,Supplier<T> action) {
        var reply=new CompletableFuture<T>();
        if (world.isAlive()) {
            world.execute(()->{
                if (reply.isDone()) return;
                try { reply.complete(action.get()); }
                catch (RuntimeException failure) { reply.completeExceptionally(failure); }
            });
        } else reply.completeExceptionally(new IllegalArgumentException("World has stopped"));
        return reply.orTimeout(10,TimeUnit.SECONDS);
    }

    static CompletableFuture<List<Entry>> select(PlayerRef player,List<ComputerSelector.Filter> selectors) {
        if (player==null && selectors.stream().anyMatch(ComputerSelector.Filter::local))
            throw new IllegalArgumentException("Distance requires a player");
        var jobs=new ArrayList<CompletableFuture<List<Entry>>>();
        for (var world:Universe.get().getWorlds().values()) {
            if (!world.isAlive()) continue;
            jobs.add(in(world,()->{
                var results=new ArrayList<Entry>();
                boolean nearby=player!=null && world.getPlayerRefs().contains(player) && player.getTransform()!=null;
                var origin=nearby?player.getTransform().getPosition():null;
                each(world,n->{
                    var item=describe(world,n);
                    double distance=origin==null?-1:origin.distance(x(n.pos)+.5,y(n.pos)+.5,z(n.pos)+.5);
                    if (selectors.isEmpty() || selectors.stream().anyMatch(s->s.matches(item,distance))) results.add(item);
                });
                return results;
            }));
        }
        return CompletableFuture.allOf(jobs.toArray(CompletableFuture[]::new)).thenApply(unused->
            jobs.stream().flatMap(job->job.join().stream()).sorted(Comparator.comparingInt(Entry::number)).toList());
    }
}
