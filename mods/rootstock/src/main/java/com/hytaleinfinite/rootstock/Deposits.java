package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.component.AddReason;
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
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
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
import com.hypixel.hytale.server.core.util.FillerBlockUtil;

import java.util.SplittableRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Replace small connected patches of plain rock while a new terrain section is still being prepared. */
public final class Deposits {
    private Deposits() {}

    private static final int SIZE = ChunkUtil.SIZE;
    private static final String[] HOSTS = {"Stone","Slate","Shale","Calcite","Lime","Sandstone"};
    private static final String[] VOLCANIC = {"Basalt","Volcanic"};
    // Preserve the distance from the floor of each dimension. One Hytale column contains
    // four 16 by 16 cells. A neighbour may contribute the end of a vein across a section seam.
    private enum Band {
        PROSPERITY(12,8,4,88),
        INFERIUM(16,8,32,128),
        SOULSTONE(4,64,0,128);
        final int count,size,low,high;
        Band(int count,int size,int low,int high) {
            this.count=count; this.size=size; this.low=low; this.high=high;
        }
        boolean enabled(Settings settings) {
            return switch(this) {
                case PROSPERITY -> settings.generateProsperityOre;
                case INFERIUM -> settings.generateInferiumOre;
                case SOULSTONE -> settings.generateSoulstone;
            };
        }
    }
    private static ComponentType<ChunkStore, Pending> pending;

    public static int experience(String id,java.util.random.RandomGenerator rng) {
        return switch(id) {
            case "Rootstock_Prosperity_Ore","Rootstock_Deepslate_Prosperity_Ore",
                 "Rootstock_Inferium_Ore","Rootstock_Deepslate_Inferium_Ore" -> rng.nextInt(2,6);
            case "Rootstock_Soulium_Ore" -> rng.nextInt(3,8);
            default -> 0;
        };
    }
    public static int multiplier(int level,java.util.random.RandomGenerator rng) {
        return level<=0?1:Math.max(1,rng.nextInt(Math.min(level,8)+2));
    }

    public static void setup(JavaPlugin plugin) {
        pending = plugin.getChunkStoreRegistry().registerComponent(Pending.class, Pending::new);
        plugin.getEventRegistry().registerGlobal(com.hypixel.hytale.event.EventPriority.EARLY,
            ChunkSectionPreLoadProcessEvent.class, Deposits::fresh);
        plugin.getChunkStoreRegistry().registerSystem(new FirstLoad());
    }

    public static void fresh(ChunkSectionPreLoadProcessEvent event) {
        if (!event.isNewlyGenerated()) return;
        var config = event.getWorld().getWorldConfig();
        var provider = config.getWorldGenProvider();
        if (provider == null || provider instanceof FlatWorldGenProvider || provider instanceof VoidWorldGenProvider
                || provider instanceof DummyWorldGenProvider || provider instanceof CubicTestWorldGenProvider) return;
        var holder = event.getHolder();
        var blocks = holder.getComponent(BlockSection.getComponentType());
        if (blocks == null || blocks.isSolidAir()) return;
        var section = holder.getComponent(ChunkSection.getComponentType());
        if (section != null) {
            populate(config.getSeed(), section, blocks, holder.getComponent(FluidSection.getComponentType()),
                holder.getComponent(BlockComponentSection.getComponentType()));
        } else if (holder.getComponent(pending) == null) {
            // Some providers assign coordinates only when inserting a section into the store.
            holder.addComponent(pending, new Pending());
        }
    }

    private static void populate(long seed, ChunkSection section, BlockSection blocks,
                                 @Nullable FluidSection fluids, @Nullable BlockComponentSection components) {
        if (generate(seed, section.getX(), section.getY(), section.getZ(), blocks, fluids, components) > 0) {
            section.markNeedsSaving();
        }
    }

    /** Section coordinates, inclusive world heights. Independent of the order in which neighbours generate. */
    public static int generate(long seed, int sx, int sy, int sz, BlockSection blocks,
                               @Nullable FluidSection fluids, @Nullable BlockComponentSection components) {
        int bottom=sy*SIZE;
        if(bottom<0 || bottom>128) return 0;
        var assets=BlockType.getAssetMap();
        var settings=Settings.live;
        int placed=0;
        for(var band:Band.values()) {
            if(!band.enabled(settings) || bottom>band.high || bottom+SIZE<=band.low) continue;
            boolean soul=band==Band.SOULSTONE;
            var hosts=new java.util.HashSet<Integer>();
            for(var rock:soul?VOLCANIC:HOSTS) {
                int host=assets.getIndexOrDefault("Rock_"+rock,-1);
                if(host>BlockType.EMPTY_ID) hosts.add(host);
            }
            String ore=band==Band.PROSPERITY?"Prosperity_Ore":"Inferium_Ore";
            int main=assets.getIndexOrDefault("Rootstock_"+(soul?"Soulstone":ore),-1);
            int variant=assets.getIndexOrDefault("Rootstock_"+(soul?"Soulium_Ore":"Deepslate_"+ore),-1);
            if(main<=BlockType.EMPTY_ID || variant<=BlockType.EMPTY_ID) continue;
            int radius=soul?5:2;
            for(int cx=-1;cx<=SIZE/16;cx++) for(int cz=-1;cz<=SIZE/16;cz++) {
                long cell=seed ^ (sx*(SIZE/16)+cx)*0x69e23987L ^ (sz*(SIZE/16)+cz)*0x5678a48dL
                               ^ (band.ordinal()+1)*0x75bfaa77L;
                var origin=new SplittableRandom(cell);
                for(int i=0;i<band.count;i++) {
                    int ox=cx*16+origin.nextInt(16),oz=cz*16+origin.nextInt(16);
                    int oy=origin.nextInt(band.low,band.high+1)-bottom;
                    long veinSeed=origin.nextLong();
                    if(ox < -radius || oy < -radius || oz < -radius ||
                       ox>=SIZE+radius || oy>=SIZE+radius || oz>=SIZE+radius) continue;
                    var rng=new SplittableRandom(veinSeed);
                    // Grow a contiguous, branching seam around its origin. Consume the same
                    // random draws even outside this section or when the host is obstructed.
                    int[] vx=new int[band.size],vy=new int[band.size],vz=new int[band.size];
                    vx[0]=ox; vy[0]=oy; vz[0]=oz;
                    for(int step=0;step<band.size;step++) {
                        if(step>0) {
                            int from=rng.nextInt(step);
                            var d=com.hytaleinfinite.api.world.Direction.ALL[rng.nextInt(6)];
                            vx[step]=Math.clamp(vx[from]+d.dx,ox-radius,ox+radius);
                            vy[step]=Math.clamp(vy[from]+d.dy,oy-radius,oy+radius);
                            vz[step]=Math.clamp(vz[from]+d.dz,oz-radius,oz+radius);
                        }
                        int x=vx[step],y=vy[step],z=vz[step];
                        boolean special=soul?rng.nextDouble()<settings.souliumOreChance:bottom+y<64;
                        if(x<0 || y<0 || z<0 || x>=SIZE || y>=SIZE || z>=SIZE ||
                           bottom+y<band.low || bottom+y>band.high) continue;
                        int index=ChunkUtil.indexBlock(x,y,z);
                        if(hosts.contains(blocks.get(index)) && blocks.getRotationIndex(index)==RotationTuple.NONE_INDEX
                                && blocks.getFiller(index)==FillerBlockUtil.NO_FILLER
                                && (fluids==null || fluids.getFluidId(index)==Fluid.EMPTY_ID)
                                && (components==null || !components.hasBlockComponents(index))
                                && blocks.set(index,special?variant:main,RotationTuple.NONE_INDEX,FillerBlockUtil.NO_FILLER)) placed++;
                    }
                }
            }
        }
        return placed;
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
            populate(store.getExternalData().getWorld().getWorldConfig().getSeed(),
                buffer.getComponent(ref, ChunkSection.getComponentType()), buffer.getComponent(ref, BlockSection.getComponentType()),
                buffer.getComponent(ref, FluidSection.getComponentType()), buffer.getComponent(ref, BlockComponentSection.getComponentType()));
            buffer.removeComponent(ref, pending);
        }

        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {}
    }
}
