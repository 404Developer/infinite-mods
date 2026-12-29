package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Share one pin for each section in an anchored column. A saved request can wake existing terrain,
 * but only a functioning grid can retain a pin beyond the startup grace period. */
public final class NetworkAnchors implements Resource<ChunkStore> {
    private static ResourceType<ChunkStore,NetworkAnchors> type;
    private static final BuilderCodec<NetworkAnchors> CODEC=BuilderCodec.builder(NetworkAnchors.class,NetworkAnchors::new)
        .append(new KeyedCodec<>("Sections",Codec.LONG_ARRAY),(a,v)->{
            for (long key:v) a.wake.add(origin(key));
        },NetworkAnchors::snapshot).add().build();
    private final Set<Long> wake=new LinkedHashSet<>(), wanted=new LinkedHashSet<>();
    private final HashMap<Long,Pin> pinned=new HashMap<>();
    private final HashMap<Long,Long> retry=new HashMap<>();
    private long expiry=-1;
    private final AnchorTicks ticks=new AnchorTicks();
    static AnchorTicks ticks(com.hypixel.hytale.component.Store<ChunkStore> store) { return store.getResource(type).ticks; }

    static void setup(JavaPlugin plugin) {
        type=plugin.getChunkStoreRegistry().registerResource(NetworkAnchors.class,"LatticeAnchors",CODEC);
        if (!LatticeSettings.anchorTicks()) {
            plugin.getChunkStoreRegistry().registerSystem(new AnchorTicks.Begin());
            plugin.getChunkStoreRegistry().registerSystem(new AnchorTicks.End());
        }
    }

    private long[] snapshot() {
        var all=new LinkedHashSet<>(wake);
        all.addAll(wanted);
        return all.stream().mapToLong(Long::longValue).toArray();
    }

    @Override public NetworkAnchors clone() {
        var copy=new NetworkAnchors();
        copy.wake.addAll(wake);
        copy.wake.addAll(wanted);
        return copy;
    }

    static long origin(long p) {
        int mask=~ChunkUtil.SIZE_MASK;
        return pack(x(p)&mask,y(p)&mask,z(p)&mask);
    }

    /** World-thread query for add-ons dispatching their own natural block
     * updates. Does not include ordinary world or trigger-volume rules. */
    public static boolean randomTicksPaused(World world,int x,int y,int z) {
        return ticks(world.getChunkStore().getStore()).paused(x,y,z);
    }

    static Set<Long> columns(Grid grid) {
        if (grid.anchors.isEmpty()) return Set.of();
        var columns=new HashSet<Long>();
        for (var d:grid.anchors) if (d.hold!=null) for (long pos:d.hold.sections)
            columns.add(ChunkUtil.indexChunkFromBlock(x(pos),z(pos)));
        return Set.copyOf(columns);
    }

    static String totals(Grid grid) {
        var reports=new java.util.ArrayList<NetworkMeter.Parts>();
        if (!grid.plan.bridges().isEmpty()) Interworld.power(grid,reports);
        var worlds=new HashMap<String,Set<Long>>();
        var local=columns(grid);
        if (!local.isEmpty()) worlds.put(grid.world.getName(),new HashSet<>(local));
        for (var report:reports) if (!report.columns().isEmpty())
            worlds.computeIfAbsent(report.world(),unused->new HashSet<>()).addAll(report.columns());
        long total=worlds.values().stream().mapToLong(Set::size).sum();
        int n=worlds.size();
        return total+(total==1 ? " chunk" : " chunks")+" across "+n+(n==1 ? " world" : " worlds");
    }

    public static int held(World world) {
        return world.getChunkStore().getStore().getResource(type).pinned.size();
    }

    static NetworkAnchors begin(World world) {
        var a=world.getChunkStore().getStore().getResource(type);
        a.wanted.clear();
        a.visible.clear();
        if (a.expiry<0) a.expiry=world.getTick()+world.getTps()*20L;
        return a;
    }

    /** Bill by distinct column, including all terrain above and below the grid. */
    record Area(long columns,long step,Set<Long> sections) {}
    @SuppressWarnings("deprecation")
    static Area area(World world,java.util.List<Device> nodes) {
        var bounds=world.getChunkStore().getBounds();
        int height=bounds==null ? ChunkUtil.HEIGHT/ChunkUtil.SIZE : bounds.getYSize();
        var chunks=new HashSet<Long>();
        var sections=new LinkedHashSet<Long>();
        for (var d:nodes) {
            if (d.kind.equals("Network_Junction")) continue;
            if (!chunks.add(ChunkUtil.indexChunkFromBlock(x(d.pos),z(d.pos)))) continue;
            long p=origin(d.pos);
            for (int level=0;level<height;level++) sections.add(pack(x(p),level*ChunkUtil.SIZE,z(p)));
        }
        long n=chunks.size();
        return new Area(n,4*(80+n*(n+1)/2),java.util.Collections.unmodifiableSet(sections));
    }

    /** A live anchor may ride through a short outage, but a cold or replacement
     * anchor never creates a ticket on credit. Never serialize this grace period. */
    record Hold(long until,Set<Long> sections) {}
    private final java.util.List<Device> visible=new java.util.ArrayList<>();
    private long nextDraw;

    void claim(Grid grid) {
        var area=grid.anchorArea;
        if (area==null) return;
        var world=grid.world;
        long now=world.getTick(), cost=Power.operatingCost(area.step);
        for (var d:grid.anchors) {
            if (d.online()) {
                d.hold=new Hold(now+10L*world.getTps(),area.sections);
                d.status=area.columns+(area.columns==1 ? " chunk" : " chunks")+"   /   "+cost+" E per step";
            } else if (d.hold!=null && now<d.hold.until) {
                if (d.hold.sections!=area.sections) {
                    var remaining=new LinkedHashSet<>(d.hold.sections);
                    remaining.retainAll(area.sections);
                    d.hold=new Hold(d.hold.until,remaining);
                }
                d.status="Holding "+Math.ceilDiv(d.hold.until-now,world.getTps())+" s   /   "+cost+" E per step";
            } else {
                d.hold=null;
                d.status=d.channel ? "Anchor needs "+cost+" E per step" : "Waiting for channel";
                continue;
            }
            wanted.addAll(d.hold.sections);
            if (d.mode==1 && now>=nextDraw) visible.add(d);
        }
    }

    void finish(World world) {
        var chunks=world.getChunkStore();
        var store=chunks.getStore();
        if (world.getTick()>=expiry) wake.clear();
        int started=0;
        for (var it=wake.iterator();it.hasNext() && started<4;) {
            long p=it.next();
            if (Blocks.sectionRef(world,x(p),y(p),z(p))==null) {
                chunks.getChunkSectionReferenceAtBlockAsync(x(p),y(p),z(p),GetChunkFlags.NO_GENERATE|GetChunkFlags.SET_TICKING);
                started++;
            }
            it.remove();
        }
        for (var it=pinned.entrySet().iterator();it.hasNext();) {
            var entry=it.next();
            if (wanted.contains(entry.getKey())) continue;
            entry.getValue().release();
            it.remove();
        }
        retry.keySet().retainAll(wanted);
        for (long p:wanted) {
            var ref=Blocks.sectionRef(world,x(p),y(p),z(p));
            if (ref==null) {
                if (started<4 && world.getTick()>=retry.getOrDefault(p,0L)) {
                    chunks.getChunkSectionReferenceAtBlockAsync(x(p),y(p),z(p),GetChunkFlags.NO_GENERATE|GetChunkFlags.SET_TICKING);
                    retry.put(p,world.getTick()+world.getTps()*5L);
                    started++;
                }
                continue;
            }
            retry.remove(p);
            var section=store.getComponent(ref,ChunkSection.getComponentType());
            if (section==null) continue;
            var pin=pinned.get(p);
            if (pin==null || pin.section!=section) {
                var column=chunks.getChunkComponent(ChunkUtil.indexChunkFromBlock(x(p),z(p)),WorldChunk.getComponentType());
                if (column==null) continue;
                if (pin!=null) pin.release();
                section.addKeepLoaded();
                column.addKeepLoaded();
                pinned.put(p,new Pin(section,column));
            }
            section.resetActiveTimer();
            var sleeping=ChunkStore.REGISTRY.getNonTickingComponentType();
            if (store.getComponent(ref,sleeping)!=null) store.tryRemoveComponent(ref,sleeping);
        }
        if (!LatticeSettings.anchorTicks()) ticks.refresh(world,pinned.keySet());
        if (!visible.isEmpty()) {
            nextDraw=world.getTick()+world.getTps();
            FieldPreview.anchors(world,visible,pinned.keySet());
        }
    }

    private record Pin(ChunkSection section,WorldChunk column) {
        void release() { section.removeKeepLoaded(); column.removeKeepLoaded(); }
    }
}
