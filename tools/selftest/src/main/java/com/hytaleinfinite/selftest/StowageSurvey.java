package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.WildsLoot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Observe native loot during ordinary terrain generation. Never place or restock a container. */
public final class StowageSurvey extends JavaPlugin {
    // The trial covers the ten sections in the normal 0.8.3 Overworld, from y=0 through y=319.
    private static final int WIDTH = 32, BATCH = 4, SECTIONS = 10;
    private static final Path FILE = Path.of("stowage-survey.tsv");
    private final boolean resume = System.getProperty("infinite.test","").equals("stowageSurveyResume");
    private record Column(int cx, int cz) {
        static Column at(long p) {
            return new Column(ChunkUtil.chunkCoordinate(x(p)),ChunkUtil.chunkCoordinate(z(p)));
        }
    }
    private final Map<Long,String> tables = new HashMap<>();
    private final Map<Column,Set<Long>> locations = new HashMap<>();
    private final Map<Long,String> stock = new LinkedHashMap<>();
    private final Set<UUID> packs = new HashSet<>();
    private final List<Column> columns = new ArrayList<>();
    private final List<CompletableFuture<Ref<ChunkStore>>> pending = new ArrayList<>();
    private volatile World world;
    private CompletableFuture<Transform> spawn;
    private boolean done;
    private int index, wait, tick, checks, eligible, populated, rolled, offers, occupied, revisited;

    public StowageSurvey(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        getEventRegistry().registerGlobal(EventPriority.LAST,StartWorldEvent.class,e -> {
            if ("default".equals(e.getWorld().getName())) world = e.getWorld();
        });
        if (!resume) getChunkStoreRegistry().registerSystem(new Observe());
    }

    @Override protected void start() { WorldTicks.register(this::step); }
    private void test(boolean pass, String message) {
        if (!pass) throw new AssertionError("Terrain survey at " + index + " / " + message);
        checks++;
    }

    private void log(String s) { getLogger().atInfo().log("[SelfTest] %s",s); }
    private void finish(boolean passed) {
        done = true;
        log(passed ? "DONE: all " + checks + " checks passed" : "DONE: checks failed after " + checks);
        HytaleServer.get().shutdownServer();
    }

    // Read the table before vanilla consumes it. Count a previously observed position only once.
    private final class Observe extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(ItemContainerBlock.getComponentType(),BlockModule.BlockStateInfo.getComponentType());
        }
        @Override public Set<Dependency<ChunkStore>> getDependencies() { return RootDependency.firstSet(); }
        @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason why, Store<ChunkStore> store,
                                            CommandBuffer<ChunkStore> buffer) {
            if (!"default".equals(store.getExternalData().getWorld().getName())) return;
            var pos = BlockEntities.position(ref,buffer);
            if (pos==null) return;
            long p = pack(pos.x,pos.y,pos.z);
            var list = buffer.getComponent(ref,ItemContainerBlock.getComponentType()).getDroplist();
            tables.putIfAbsent(p,list==null ? "" : list);
            locations.computeIfAbsent(Column.at(p),k -> new LinkedHashSet<>()).add(p);
        }
        @Override public void onEntityRemove(Ref<ChunkStore> ref, RemoveReason why, Store<ChunkStore> store,
                                             CommandBuffer<ChunkStore> buffer) {}
    }

    private void begin() throws IOException {
        var config = world.getWorldConfig();
        test(config.isBlockSpawnersResolved(),"World must resolve native spawners");
        log("Survey seed " + config.getSeed() + " under " + config.getWorldGenProvider().getClass().getSimpleName());
        if (resume) {
            var lines = Files.readAllLines(FILE);
            test(lines.getFirst().equals(Long.toString(config.getSeed())), "Reopen the original save");
            for (int i=1; i<lines.size(); i++) {
                var fields = lines.get(i).split("\t",2);
                long p = Long.parseLong(fields[0]);
                test(stock.put(p,fields[1])==null,"Unique record");
                locations.computeIfAbsent(Column.at(p),k -> new LinkedHashSet<>()).add(p);
            }
            columns.addAll(locations.keySet());
            test(!columns.isEmpty(),"No saved terrain to reopen");
        } else {
            var origin = spawn.join();
            test(origin!=null && origin.getPosition().isFinite(),"Missing native spawn point");
            var first = origin.getPosition();
            int x0 = ChunkUtil.chunkCoordinate(first.x())-WIDTH/2;
            int z0 = ChunkUtil.chunkCoordinate(first.z())-WIDTH/2;
            // Choose the entire square before observing a single outcome. Never hunt for winning rolls.
            for (int z=0; z<WIDTH; z++) for (int x=0; x<WIDTH; x++) columns.add(new Column(x0+x,z0+z));
            log("Sampling " + columns.size() + " complete columns from " + x0 + ", " + z0);
        }
    }

    private void request(Column column) {
        var grid = world.getChunkStore();
        int flags = GetChunkFlags.SET_TICKING;
        if (resume) flags |= GetChunkFlags.NO_GENERATE;
        for (int y=0; y<SECTIONS*ChunkUtil.SIZE; y+=ChunkUtil.SIZE) {
            pending.add(grid.getChunkSectionReferenceAtBlockAsync(column.cx*ChunkUtil.SIZE,y,column.cz*ChunkUtil.SIZE,flags));
        }
    }

    private void inspect(long p) {
        var chest = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x(p),y(p),z(p));
        test(chest!=null,"Missing observed container at " + p);
        var items = chest.getItemContainer();
        var record = new StringBuilder();
        int found=0, others=0, empty=0;
        if (items!=null) for (short i=0; i<items.getCapacity(); i++) {
            var item = items.getItemStack(i);
            if (ItemStack.isEmpty(item)) { empty++; continue; }
            record.append(i).append('=').append(item.getItemId()).append('*').append(item.getQuantity()).append('/');
            if (!Pack.FIELD.equals(item.getItemId())) { others++; continue; }
            var bag = Pack.read(item);
            test(bag!=null && item.getQuantity()==1 && packs.add(bag.id()),"Each find has one identity");
            test(new ItemStack("Ingredient_Fibre",3).equals(bag.items().getItemStack((short)0))
                && !bag.fitted("Stowage_Bedroll"),"World finds are plain supply packs");
            record.append(bag.id()).append('/');
            found++;
        }
        if (others>0) occupied++;
        if (resume) {
            test(record.toString().equals(stock.get(p)),"Changed natural loot or reissued pack at " + p);
            revisited++;
            return;
        }
        var table = tables.get(p);
        boolean origin = table.startsWith("Zone") || table.startsWith("Portals_");
        if (origin) eligible++;
        boolean finished = chest.getDroplist()==null || chest.getDroplist().isBlank();
        boolean room = finished && others>0 && empty+found>0;
        if (origin && room) populated++;
        boolean won = WildsLoot.stash(world.getWorldConfig().getSeed(),x(p),y(p),z(p),table);
        if (won) rolled++;
        if (won && room) offers++;
        test(found==(won && room ? 1 : 0),"Unexpected result for " + table + " at " + p + " / " + record);
        stock.put(p,record.toString());
    }

    private void report() throws IOException {
        log("Checked " + stock.size() + " native containers, " + occupied + " with stock, " + packs.size() + " distinct Field Packs");
        if (!resume) {
            log(eligible + " eligible tables, " + populated + " with loot and room, " + rolled + " winning positions, "
                + offers + " offers with room");
            test(eligible>0 && populated>0,"The terrain must include an eligible populated stash");
            test(packs.size()==offers,"Every eligible outcome reconciled");
            var lines = new ArrayList<String>();
            lines.add(Long.toString(world.getWorldConfig().getSeed()));
            stock.forEach((pos,row) -> lines.add(pos+"\t"+row));
            Files.write(FILE,lines,StandardOpenOption.CREATE_NEW);
        } else test(revisited==stock.size(),"Every saved position was revisited");
        finish(true);
    }

    private void step(World w) {
        if (done || world!=w || !HytaleServer.get().isBooted()) return;
        try {
            if (++tick>25_000) throw new AssertionError("Terrain stalled at column " + index);
            if (columns.isEmpty()) {
                if (!resume) {
                    if (spawn==null) spawn=w.getWorldConfig().getSpawnProvider().getSpawnPointAsync(w,new UUID(0,854));
                    if (!spawn.isDone()) return;
                }
                begin();
            }
            int end = Math.min(index+BATCH,columns.size());
            if (pending.isEmpty()) {
                for (var column : columns.subList(index,end)) request(column);
                return;
            }
            for (var section : pending) if (!section.isDone()) return;
            if (++wait<3) return;
            int cursor=0;
            for (var column : columns.subList(index,end)) {
                boolean loaded = false;
                for (int y=0; y<SECTIONS*ChunkUtil.SIZE; y+=ChunkUtil.SIZE) {
                    var ref = pending.get(cursor++).join();
                    if (ref!=null && ref.isValid()) loaded = true;
                }
                test(loaded,"No loaded terrain in " + column);
                for (long pos : locations.getOrDefault(column,Set.of())) inspect(pos);
            }
            pending.clear();
            wait=0;
            index=end;
            if (!resume && index%128==0) log("Columns " + index + " / observed " + stock.size() + " / eligible " + eligible);
            if (index==columns.size()) report();
        } catch (Throwable failed) {
            getLogger().atSevere().withCause(failed).log("[SelfTest] Terrain survey failed");
            finish(false);
        }
    }
}
