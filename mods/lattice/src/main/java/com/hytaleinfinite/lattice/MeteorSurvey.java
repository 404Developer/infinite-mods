package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.ChunkColumn;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.IChunkLoader;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

import static com.hytaleinfinite.lattice.LatticeCommand.tell;
import static com.hypixel.hytale.math.util.ChunkUtil.*;

/** Operator diagnostics. The compass indexes actual vaults, including player
 * builds. Generation statistics cover only the world's natural candidates. */
final class MeteorSurvey extends AbstractAsyncCommand {
    private static final Set<World> busy=ConcurrentHashMap.newKeySet();
    private final boolean compass,refresh;

    MeteorSurvey(boolean compass,boolean refresh) {
        super(compass ? refresh ? "rebuild" : "compass" : refresh ? "force" : "testmeteorites",
            compass ? refresh ? "Rebuild the compass index from saved and loaded terrain within 256 chunks."
                : "Inspect Meteor Core signals by height in your chunk."
                : refresh ? "Generate and inspect up to ten nearby unvisited candidate sites."
                : "Report meteorite locations and spacing within 100 chunks.");
        this.compass=compass;
        this.refresh=refresh;
        requirePermission(LatticeCommand.ADMIN);
        if (!refresh) addSubCommand(new MeteorSurvey(compass,true));
    }

    @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        var player=ctx.sender() instanceof PlayerRef p ? p : null;
        var world=player==null || player.getWorldUuid()==null ? null : Universe.get().getWorld(player.getWorldUuid());
        if (world==null) {
            tell(ctx,"Use this in game.");
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.completedFuture(world).thenComposeAsync(w->{
            var ref=player.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=w.getEntityStore().getStore()
                    || !player.hasPermission(LatticeCommand.ADMIN)) return CompletableFuture.completedFuture(null);
            var pos=ref.getStore().getComponent(ref,TransformComponent.getComponentType()).getPosition();
            var report=new Report(ctx,w,(int)Math.floor(pos.x),(int)Math.floor(pos.z));
            if (!refresh) {
                if (compass) report.column();
                else report.statistics();
                return CompletableFuture.completedFuture(null);
            }
            if (!busy.add(w)) {
                tell(ctx,"A survey is already running in this world.");
                return CompletableFuture.completedFuture(null);
            }
            return CompletableFuture.completedFuture(report)
                .thenCompose(r->compass ? r.rebuild() : r.visit())
                .whenComplete((n,error)->busy.remove(w));
        },world).exceptionally(error->{
            System.getLogger(MeteorSurvey.class.getName()).log(System.Logger.Level.WARNING,"Survey failed",error);
            tell(ctx,"Survey incomplete. See the server log.");
            return null;
        });
    }

    private record Report(CommandContext ctx,World world,int x,int z) {
        private static final int RADIUS=100;
        int cx() { return Math.floorDiv(x,SIZE); }
        int cz() { return Math.floorDiv(z,SIZE); }

        void column() {
            var known=new int[HEIGHT_SECTIONS];
            for (long pos:Meteorites.chart(world).found)
                if (BlockPos.y(pos)>=0 && BlockPos.y(pos)<HEIGHT && Math.floorDiv(BlockPos.x(pos),SIZE)==cx() && Math.floorDiv(BlockPos.z(pos),SIZE)==cz())
                    known[BlockPos.y(pos)/SIZE]++;
            tell(ctx,"Compass column "+cx()+", "+cz()+"   /   "+Meteorites.compass(world,x,z));
            var ids=coreIds();
            for (int i=0;i<known.length;i++) {
                var block=Blocks.section(world,x,i*SIZE,z);
                String actual=block==null ? "unloaded" : (block.count(ids[0])+block.count(ids[1]))+" live";
                tell(ctx,"Y "+(i*SIZE)+"–"+((i+1)*SIZE-1)+"   /   "+known[i]+" indexed   /   "+actual);
            }
        }

        private List<Meteorites.Signal> candidates() {
            var sites=new ArrayList<Meteorites.Signal>();
            if (!Meteorites.natural(world)) return sites;
            var chart=Meteorites.chart(world);
            int step=Meteorites.REGION;
            for (int i=Math.floorDiv(cx()-RADIUS,step);i<=Math.floorDiv(cx()+RADIUS,step);i++)
                for (int j=Math.floorDiv(cz()-RADIUS,step);j<=Math.floorDiv(cz()+RADIUS,step);j++) {
                    var p=Meteorites.candidate(world,i,j);
                    if (Math.abs(Math.floorDiv(p.x,SIZE)-cx())>RADIUS || Math.abs(Math.floorDiv(p.z,SIZE)-cz())>RADIUS) continue;
                    long pos=BlockPos.pack(p.x,p.y,p.z);
                    var block=Blocks.type(world,p.x,p.y,p.z);
                    if (block!=null) chart.observe(pos,Meteorites.core(block));
                    if (!chart.cleared.contains(pos))
                        sites.add(new Meteorites.Signal(p.x,p.y,p.z,chart.found.contains(pos)));
                }
            sites.sort(Comparator.comparingDouble(p->p.distance(x,z)));
            return sites;
        }

        CompletableFuture<Void> visit() {
            var load=candidates().stream().filter(p->!p.confirmed()).limit(10).map(p->
                world.getChunkStore().getChunkSectionReferenceAtBlockAsync(p.x(),p.y(),p.z())).toList();
            tell(ctx,"Checking "+load.size()+" new candidate sections.");
            return CompletableFuture.allOf(load.toArray(CompletableFuture[]::new)).thenRunAsync(this::statistics,world);
        }

        void statistics() {
            var sites=candidates();
            var verified=sites.stream().filter(Meteorites.Signal::confirmed).toList();
            tell(ctx,"Checked "+(2*RADIUS+1)*(2*RADIUS+1)+" columns   /   "+verified.size()
                +" confirmed   /   "+(sites.size()-verified.size())+" unverified");
            if (verified.size()>1) {
                double min=Double.MAX_VALUE,max=0,sum=0,squares=0;
                for (var a:verified) {
                    double nearest=Double.MAX_VALUE;
                    for (var b:verified) if (a!=b) {
                        double dx=a.x()-b.x(),dy=a.y()-b.y(),dz=a.z()-b.z();
                        nearest=Math.min(nearest,dx*dx+dy*dy+dz*dz);
                    }
                    double distance=Math.sqrt(nearest);
                    min=Math.min(min,distance);
                    max=Math.max(max,distance);
                    sum+=distance;
                    squares+=nearest;
                }
                double mean=sum/verified.size();
                tell(ctx,String.format(Locale.ROOT,"Nearest neighbour in blocks   /   min %.2f   max %.2f   mean %.2f   SD %.2f",
                    min,max,mean,Math.sqrt(Math.max(0,squares/verified.size()-mean*mean))));
            }
            sites.sort(Comparator.comparing(Meteorites.Signal::confirmed).reversed());
            for (var p:sites.stream().limit(10).toList())
                tell(ctx,(p.confirmed() ? "Core" : "Candidate")+"   /   X "+p.x()+"   Y "+p.y()+"   Z "+p.z()
                    +"   /   "+Math.round(p.distance(x,z))+" blocks away");
        }

        private static int[] coreIds() {
            var map=BlockType.getAssetMap();
            String base="Lattice_Meteor_Core";
            return new int[]{map.getIndexOrDefault(base,-1),map.getIndexOrDefault(map.getAsset(base)
                .getBlockForState("Barren").getId(),-1)};
        }

        /** Read saved columns through the loader without mounting, generating or ticking them.
         * In a loaded section, prefer the current block palette to any older save. */
        CompletableFuture<Void> rebuild() {
            var loader=world.getChunkStore().getLoader();
            return CompletableFuture.supplyAsync(()->{
                var saved=new HashMap<Long,Integer>();
                try {
                    if (loader instanceof IChunkLoader.Cubic cubic) {
                        cubic.forEachSection((sx,sy,sz)->{
                            long key=indexChunk(sx,sz);
                            if (sy>=0 && sy<HEIGHT_SECTIONS && inside(key)) saved.merge(key,1<<sy,(a,b)->a|b);
                        });
                    } else if (loader!=null) for (long index:loader.getIndexes())
                        if (inside(index)) saved.put(index,-1);
                } catch (IOException ex) { throw new CompletionException(ex); }
                return saved;
            }).thenComposeAsync(saved->{
                var keys=new ArrayList<>(saved.keySet());
                for (long key:world.getChunkStore().getChunkIndexes())
                    if (inside(key) && !saved.containsKey(key)) keys.add(key);
                var index=new Rebuild(world,coreIds());
                tell(ctx,"Rebuilding "+keys.size()+" existing columns.");
                var task=CompletableFuture.<Void>completedFuture(null);
                for (int i=0;i<keys.size();i+=16) {
                    var page=keys.subList(i,Math.min(i+16,keys.size()));
                    task=task.thenComposeAsync(ignored->{
                        var reads=new HashMap<Long,CompletableFuture<Holder<ChunkStore>>>();
                        for (long key:page) {
                            int sx=xOfChunkIndex(key),sz=zOfChunkIndex(key),mask=saved.getOrDefault(key,0);
                            if (mask<0) reads.put(BlockPos.pack(sx,-1,sz),loader.loadHolder(sx,sz));
                            else if (loader instanceof IChunkLoader.Cubic cubic)
                                for (int sy=0;sy<HEIGHT_SECTIONS;sy++) if ((mask & (1<<sy))!=0)
                                    reads.put(BlockPos.pack(sx,sy,sz),cubic.loadSectionHolder(sx,sy,sz));
                        }
                        return CompletableFuture.allOf(reads.values().toArray(CompletableFuture[]::new))
                            .thenRunAsync(()->{
                                for (long key:page) index.update(key,reads);
                            },world);
                    },world);
                }
                return task.thenRun(()->{
                    Meteorites.chart(world).recent.clear();
                    tell(ctx,"Compass rebuilt   /   "+index.sections+" sections   /   "+index.hits+" cores");
                });
            },world);
        }

        private boolean inside(long index) {
            return Math.abs((long)xOfChunkIndex(index)-cx())<=256 && Math.abs((long)zOfChunkIndex(index)-cz())<=256;
        }
    }

    private static final class Rebuild {
        final World world;
        final int[] ids;
        final HashMap<Long,List<Long>> known=new HashMap<>();
        int sections,hits;

        Rebuild(World world,int[] ids) {
            this.world=world;
            this.ids=ids;
            for (long pos:Meteorites.chart(world).found)
                known.computeIfAbsent(indexChunkFromBlock(BlockPos.x(pos),BlockPos.z(pos)),k->new ArrayList<>()).add(pos);
        }

        void update(long key,Map<Long,CompletableFuture<Holder<ChunkStore>>> reads) {
            int sx=xOfChunkIndex(key),sz=zOfChunkIndex(key);
            int x=sx*SIZE,z=sz*SIZE;
            var whole=reads.get(BlockPos.pack(sx,-1,sz));
            var disk=whole==null ? null : whole.join();
            var column=disk==null ? null : disk.getComponent(ChunkColumn.getComponentType());
            var saved=column==null ? null : column.getSectionHolders();
            var chart=Meteorites.chart(world);
            for (int sy=0;sy<HEIGHT_SECTIONS;sy++) {
                int y=sy*SIZE;
                var blocks=Blocks.section(world,x,y,z);
                if (blocks==null) {
                    var read=reads.get(BlockPos.pack(sx,sy,sz));
                    var section=read!=null ? read.join() : saved!=null && sy<saved.length ? saved[sy] : null;
                    if (section!=null) blocks=section.getComponent(BlockSection.getComponentType());
                }
                if (blocks==null) continue;
                sections++;
                for (long pos:known.getOrDefault(key,List.of())) if (BlockPos.y(pos)/SIZE==sy) {
                    int id=blocks.get(BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
                    if (id!=ids[0] && id!=ids[1]) chart.observe(pos,false);
                }
                if (!blocks.contains(ids[0]) && !blocks.contains(ids[1])) continue;
                for (int i=0;i<SIZE_BLOCKS;i++) {
                    int id=blocks.get(i);
                    if (id==ids[0] || id==ids[1]) {
                        chart.observe(BlockPos.pack(x+xFromIndex(i),y+yFromIndex(i),z+zFromIndex(i)),true);
                        hits++;
                    }
                }
            }
        }
    }
}
