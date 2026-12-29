package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.worldgen.chunk.ChunkGenerator;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.events.ChunkSectionPreLoadProcessEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.CubicTestWorldGenProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.DummyWorldGenProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.FlatWorldGenProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Vector3i;
import java.util.SplittableRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Seeded meteor vaults entirely inside new terrain. The compass shares their coordinate function. */
public final class Meteorites {
    private Meteorites() {}

    // Select loot when a meteor is generated. A later configuration change
    // never alters an existing site, including one surveyed but not yet mined.
    @Nullable static String newCore() {
        String name="Lattice_Meteor_Core";
        if (LatticeSettings.meteorPresses()) return name;
        var base=BlockType.getAssetMap().getAsset(name);
        var variant=base==null ? null : base.getBlockForState("Barren");
        return variant==null ? null : variant.getId();
    }

    static boolean core(BlockType block) {
        var type=Blocks.withoutState(block);
        return type!=null && type.getId().equals("Lattice_Meteor_Core");
    }

    static String crystal(int dx,int dz) {
        int grade=LatticeSettings.flawless() || dx==-2 ? 0 : dx>0 ? 1 : dz<0 ? 2 : 3;
        return PrismGrowth.SOURCES.get(grade);
    }

    static final int REGION = 5;
    private static ResourceType<ChunkStore,Survey> survey;
    /** Retain surveyed sites per save, so a compass never needs to load terrain
     * to remember that an excavated find is gone. Live terrain wins on resurvey. */
    static final class Survey implements Resource<ChunkStore> {
        final Set<Long> cleared=new HashSet<>(),found=new HashSet<>();
        final Map<Long,Scan> recent=new HashMap<>();
        // Only the compass on the world thread uses this cache. Generation
        // can run concurrently and always samples the terrain directly.
        private final LinkedHashMap<Long,Integer> elevations=new LinkedHashMap<>(64,.75f,true);
        private long elevationSeed;
        private Object generator;
        void prepare(World world,long seed) {
            var current=world.getChunkStore().getGenerator();
            if (current!=generator || seed!=elevationSeed) {
                generator=current;
                elevationSeed=seed;
                elevations.clear();
                recent.clear();
            }
        }
        void locate(World world,Vector3i p) {
            long key=((long)p.x<<32)|(p.z&0xFFFFFFFFL);
            Integer y=elevations.get(key);
            if (y!=null) {
                p.y=y;
                return;
            }
            elevation(world,elevationSeed,p);
            if (elevations.size()>=1024) elevations.pollFirstEntry();
            elevations.put(key,p.y);
        }
        long searches;
        final Map<Long,Set<Long>> regions=new HashMap<>();
        static final BuilderCodec<Survey> CODEC=BuilderCodec.builder(Survey.class,Survey::new)
            .append(new KeyedCodec<>("Cleared",Codec.LONG_ARRAY),(s,v)->{
                for (long p:v) s.cleared.add(p);
            },s->s.cleared.stream().mapToLong(Long::longValue).toArray()).add()
            .append(new KeyedCodec<>("Found",Codec.LONG_ARRAY),(s,v)->{
                for (long p:v) s.observe(p,true);
            },s->s.found.stream().mapToLong(Long::longValue).toArray()).add().build();
        @Override public Survey clone() {
            var copy=new Survey();
            copy.cleared.addAll(cleared);
            for (long pos:found) copy.observe(pos,true);
            return copy;
        }
        void observe(long pos,boolean core) {
            if (core) {
                if (!found.add(pos)) return;
                regions.computeIfAbsent(regionOf(pos),key->new HashSet<>()).add(pos);
                cleared.remove(pos);
            } else {
                if (!cleared.add(pos)) return;
                if (found.remove(pos)) {
                    long region=regionOf(pos);
                    var entries=regions.get(region);
                    entries.remove(pos);
                    if (entries.isEmpty()) regions.remove(region);
                }
            }
            recent.clear();
        }
    }

    private static long regionOf(long pos) {
        return BlockPos.pack(Math.floorDiv(BlockPos.x(pos),REGION*SIZE),0,Math.floorDiv(BlockPos.z(pos),REGION*SIZE));
    }

    static Survey chart(World world) {
        return world.getChunkStore().getStore().getResource(survey);
    }

    static boolean natural(World world) {
        var provider=world.getWorldConfig().getWorldGenProvider();
        return provider!=null && !(provider instanceof FlatWorldGenProvider || provider instanceof VoidWorldGenProvider
            || provider instanceof DummyWorldGenProvider || provider instanceof CubicTestWorldGenProvider);
    }

    static void resurvey(World world,Vector3i p) {
        var type=Blocks.type(world,p.x,p.y,p.z);
        if (type!=null) world.getChunkStore().getStore().getResource(survey)
            .observe(BlockPos.pack(p.x,p.y,p.z),core(type));
    }
    private static final int SIZE = ChunkUtil.SIZE;
    private static ComponentType<ChunkStore, Pending> pending;

    public static void setup(JavaPlugin plugin) {
        survey=plugin.getChunkStoreRegistry().registerResource(Survey.class,"LatticeMeteorSurvey",Survey.CODEC);
        pending = plugin.getChunkStoreRegistry().registerComponent(Pending.class, Pending::new);
        plugin.getEventRegistry().registerGlobal(com.hypixel.hytale.event.EventPriority.EARLY,
            ChunkSectionPreLoadProcessEvent.class, Meteorites::fresh);
        plugin.getChunkStoreRegistry().registerSystem(new FirstLoad());
        var beacon=plugin.getChunkStoreRegistry().registerComponent(Beacon.class,"LatticeMeteorBeacon",
            BuilderCodec.builder(Beacon.class,Beacon::new).build());
        plugin.getChunkStoreRegistry().registerSystem(new PlacedCores(beacon));
    }

    /** A core placed by a builder, an interaction or another machine may
     * be anywhere. Only explicitly placed cores need a block component.
     * Natural deposits are still located by the generator's regional index. */
    public static final class Beacon implements Component<ChunkStore> {
        @Override public Beacon clone() { return new Beacon(); }
    }

    private static final class PlacedCores extends RefSystem<ChunkStore> {
        private final Query<ChunkStore> query;
        PlacedCores(ComponentType<ChunkStore,Beacon> beacon) {
            query=Query.and(beacon,BlockModule.BlockStateInfo.getComponentType());
        }
        @Override public Query<ChunkStore> getQuery() { return query; }

        private void mark(Ref<ChunkStore> ref,Store<ChunkStore> store,CommandBuffer<ChunkStore> buffer,boolean found) {
            var pos=BlockEntities.position(ref,buffer);
            if (pos!=null) store.getResource(survey).observe(BlockPos.pack(pos.x,pos.y,pos.z),found);
        }

        @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref,@Nonnull AddReason reason,
                @Nonnull Store<ChunkStore> store,@Nonnull CommandBuffer<ChunkStore> buffer) {
            mark(ref,store,buffer,true);
        }
        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref,@Nonnull RemoveReason reason,
                @Nonnull Store<ChunkStore> store,@Nonnull CommandBuffer<ChunkStore> buffer) {
            if (reason!=RemoveReason.UNLOAD) mark(ref,store,buffer,false);
        }
    }

    public static void fresh(ChunkSectionPreLoadProcessEvent event) {
        if (!event.isNewlyGenerated()) return;
        if (!natural(event.getWorld())) return;
        var holder = event.getHolder();
        var blocks = holder.getComponent(BlockSection.getComponentType());
        if (blocks == null || blocks.isSolidAir() && holder.getComponent(FluidSection.getComponentType())==null) return;
        var section = holder.getComponent(ChunkSection.getComponentType());
        if (section != null) {
            populate(event.getWorld(), section, blocks, holder.getComponent(FluidSection.getComponentType()),
                holder.getComponent(BlockComponentSection.getComponentType()));
        } else if (holder.getComponent(pending) == null) {
            // Some providers assign coordinates only when inserting a section into the store.
            holder.addComponent(pending, new Pending());
        }
    }

    private static void populate(World world, ChunkSection section, BlockSection blocks,
                                 @Nullable FluidSection fluids, @Nullable BlockComponentSection components) {
        if (MeteorImpact.generate(world,world.getWorldConfig().getSeed(),section.getX(),section.getY(),
                section.getZ(),blocks,fluids,components)>0) {
            section.markNeedsSaving();
        }
    }

    /** Resolve X/Z by region and the chamber height from the same terrain
     * sampler used by the generator. A compass must never request a chunk. */
    public static Vector3i candidate(World world,int rx,int rz) {
        long seed=world.getWorldConfig().getSeed();
        return elevation(world,seed,candidate(seed,rx,rz));
    }

    static Vector3i elevation(World world,long seed,Vector3i point) {
        var generator=world.getChunkStore().getGenerator();
        if (generator instanceof ChunkGenerator terrain) {
            int ground=terrain.callBound(()->terrain.getHeight((int)seed,point.x,point.z));
            if (ground>=SIZE && ground<8*SIZE) {
                int floor=Math.floorDiv(ground,SIZE)*SIZE;
                point.y=floor+Math.clamp(ground-floor-5,3,SIZE-5);
            }
        }
        return point;
    }

    /** Fixed address for generators without a terrain sampler and for
     * isolated section tests. Its X and Z stay identical across versions. */
    public static Vector3i candidate(long seed,int rx,int rz) {
        var roll=new SplittableRandom(seed ^ 0x49CC2CE5DA013527L ^ 0x896DB7F98901B429L*rx ^ 0xD7C3D27D4EB4F703L*rz);
        return new Vector3i((rx*REGION+roll.nextInt(REGION))*SIZE+roll.nextInt(6,SIZE-6),
            SIZE*2+roll.nextInt(6,SIZE-6),(rz*REGION+roll.nextInt(REGION))*SIZE+roll.nextInt(6,SIZE-6));
    }

    public record Signal(int x,int y,int z,boolean confirmed) {
        public double distance(double fromX,double fromZ) { return Math.hypot(x-fromX,z-fromZ); }
    }

    private record Scan(long tick,@Nullable Signal result) {}

    /** The hand-held display may be sampled on every tick. Reuse recent readings
     * in this world only. No empty or loaded section is requested by a scan. */
    @Nullable public static Signal nearest(World world,int x,int z) {
        return scan(world,x,z,false);
    }

    /** Full compass searches in this world since load. Cached misses
     * and hits cost no searches. Read on the world thread. */
    public static long searchCount(World world) {
        return world.getChunkStore().getStore().getResource(survey).searches;
    }

    @Nullable private static Signal scan(World world,int x,int z,boolean refresh) {
        var chart=world.getChunkStore().getStore().getResource(survey);
        long seed=world.getWorldConfig().getSeed();
        chart.prepare(world,seed);
        long tick=world.getTick(), key=((long)x<<32)|(z&0xFFFFFFFFL);
        var recent=chart.recent.get(key);
        if (!refresh && recent!=null && tick>=recent.tick && tick-recent.tick<Math.max(1,world.getTps()/2)) {
            var point=recent.result;
            if (point==null) return null;
            var live=Blocks.type(world,point.x,point.y,point.z);
            if (live==null || point.confirmed && core(live)) return point;
        }
        chart.searches++;
        int rx=Math.floorDiv(x,REGION*SIZE),rz=Math.floorDiv(z,REGION*SIZE);
        Signal best=null;
        double distance=Double.MAX_VALUE;
        boolean natural=natural(world);
        var possible=new ArrayList<Vector3i>(49);
        for (int a=-3;a<=3;a++) for (int b=-3;b<=3;b++) {
            var p=candidate(seed,rx+a,rz+b);
            BlockType block=null;
            if (world.getChunkStore().hasLoadedSections(ChunkUtil.indexChunkFromBlock(p.x,p.z))) {
                chart.locate(world,p);
                block=Blocks.type(world,p.x,p.y,p.z);
                if (block!=null) chart.observe(BlockPos.pack(p.x,p.y,p.z),core(block));
            }
            // Live observations update the same index as placed and saved cores.
            // Both take precedence over any unverified signal, even a closer one.
            var entries=chart.regions.get(BlockPos.pack(rx+a,0,rz+b));
            if (entries!=null) for (long known:List.copyOf(entries)) {
                int px=BlockPos.x(known),py=BlockPos.y(known),pz=BlockPos.z(known);
                var live=Blocks.type(world,px,py,pz);
                if (live!=null && !core(live)) {
                    chart.observe(known,false);
                    continue;
                }
                double range=Math.hypot((double)px-x,(double)pz-z);
                if (range<distance) {
                    best=new Signal(px,py,pz,true);
                    distance=range;
                }
            }
            if (natural && block==null && best==null) possible.add(p);
        }
        // Search indexed cores to the full compass radius. An unloaded area
        // never needs to be generated or scanned to report a known position.
        final int radius=2784;
        final int reach=Math.ceilDiv(radius,REGION*SIZE);
        if (best==null || distance>=3*REGION*SIZE) {
            for (int a=-reach;a<=reach;a++) for (int b=-reach;b<=reach;b++) {
                if (Math.abs(a)<=3 && Math.abs(b)<=3) continue;
                var entries=chart.regions.get(BlockPos.pack(rx+a,0,rz+b));
                if (entries==null) continue;
                for (long pos:List.copyOf(entries)) {
                    int px=BlockPos.x(pos),py=BlockPos.y(pos),pz=BlockPos.z(pos);
                    double range=Math.hypot((double)px-x,(double)pz-z);
                    if (range>radius || range>=distance) continue;
                    var live=Blocks.type(world,px,py,pz);
                    if (live!=null && !core(live)) { chart.observe(pos,false); continue; }
                    best=new Signal(px,py,pz,true);
                    distance=range;
                }
            }
        }
        // Range uses X/Z only. On a cold search we normally need the height
        // of just the nearest unvisited site, instead of all 49 columns.
        if (best==null) {
            possible.sort(Comparator.comparingDouble(p->Math.hypot((double)p.x-x,(double)p.z-z)));
            for (var p:possible) {
                chart.locate(world,p);
                if (chart.cleared.contains(BlockPos.pack(p.x,p.y,p.z))) continue;
                best=new Signal(p.x,p.y,p.z,false);
                break;
            }
        }
        if (chart.recent.size()>=256) chart.recent.clear();
        chart.recent.put(key,new Scan(tick,best));
        return best;
    }

    public static String compass(World world,int x,int z) {
        var best=scan(world,x,z,true);
        if (best==null) return "No meteorite signals nearby.";
        return (best.confirmed ? "Meteor Core" : "Possible impact") + "   /   X " + best.x + "   Y " + best.y
                + "   Z " + best.z + "   /   " + Math.round(best.distance(x,z)) + " blocks away";
    }

    public static int generate(long seed,int sx,int sy,int sz,BlockSection blocks,
                               @Nullable FluidSection fluids,@Nullable BlockComponentSection components) {
        return MeteorImpact.generate(null,seed,sx,sy,sz,blocks,fluids,components);
    }

    /** Ephemeral tag. Never serialize a request to edit terrain on a later load. */
    private static final class Pending implements Component<ChunkStore> {
        @Override public Pending clone() { return new Pending(); }
    }

    private static final class FirstLoad extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(pending, ChunkSection.getComponentType(), BlockSection.getComponentType());
        }

        @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            if (buffer.getComponent(ref, pending) == null) return;
            populate(store.getExternalData().getWorld(),
                buffer.getComponent(ref, ChunkSection.getComponentType()), buffer.getComponent(ref, BlockSection.getComponentType()),
                buffer.getComponent(ref, FluidSection.getComponentType()), buffer.getComponent(ref, BlockComponentSection.getComponentType()));
            buffer.removeComponent(ref, pending);
        }

        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {}
    }
}
