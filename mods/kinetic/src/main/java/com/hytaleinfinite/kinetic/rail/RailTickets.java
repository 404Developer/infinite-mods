package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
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
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.concurrent.CompletableFuture;

import static com.hytaleinfinite.api.world.BlockPos.*;

/**
 * A bounded moving window over existing track. The saved positions are only hints to wake the
 * real wagons on restart. This resource never holds a second copy of a wagon or its contents.
 */
public final class RailTickets implements Resource<ChunkStore> {
    private static final int MAX = 512;
    private static final int FLAGS = GetChunkFlags.NO_GENERATE | GetChunkFlags.SET_TICKING;
    private static ResourceType<ChunkStore, RailTickets> type;
    public static final BuilderCodec<RailTickets> CODEC = BuilderCodec.builder(RailTickets.class, RailTickets::new)
        .append(new KeyedCodec<>("ActiveRailSections", Codec.LONG_ARRAY), RailTickets::read, RailTickets::write)
        .documentation("Sections with moving or waiting trains to resume after a restart.").add().build();

    private final LongLinkedOpenHashSet resume = new LongLinkedOpenHashSet();
    private final LongLinkedOpenHashSet active = new LongLinkedOpenHashSet();
    private final LongLinkedOpenHashSet wanted = new LongLinkedOpenHashSet();
    private final Long2ObjectLinkedOpenHashMap<Lease> leases = new Long2ObjectLinkedOpenHashMap<>();
    private final Long2LongLinkedOpenHashMap searches = new Long2LongLinkedOpenHashMap();
    private long restoreUntil = -1, incomingUntil = -1;

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(RailTickets.class, "KineticTrains", CODEC);
    }

    private void read(long[] data) {
        resume.clear();
        for (long p : data) {
            if (resume.size() >= MAX) break;
            resume.add(section(x(p), y(p), z(p)));
        }
    }

    private long[] write() {
        var sections = new LongLinkedOpenHashSet(active);
        for (long key : resume) {
            if (sections.size() >= MAX) break;
            sections.add(key);
        }
        return sections.toLongArray();
    }

    @Override public RailTickets clone() {
        var copy = new RailTickets();
        copy.read(write());
        return copy;
    }

    /** Number of active service sections, including those still loading after a restart. */
    public int activeSections() {
        return resume.isEmpty() ? active.size() : write().length;
    }

    private static long section(int bx, int by, int bz) {
        int mask = ~ChunkUtil.SIZE_MASK;
        return pack(bx & mask, by & mask, bz & mask);
    }

    /** A timetable or occupied signal can meet a cold section well beyond the braking distance. */
    static void search(World world, long pos) { request(world, pos, false); }

    /** A socket on a section seam can conceal a descending ramp in the section directly below.
     * An ascending ramp can also have its upper cell in a different column from the next rail. */
    static void joint(World world, long source, long next) {
        search(world, next);
        if (y(next) > y(source)) search(world, offset(source, Direction.UP));
        if (y(next) > 0 && (x(source) == x(next) || z(source) == z(next))) {
            long below = offset(next, Direction.DOWN);
            if (!Railways.loaded(world, below)) search(world, below);
        }
    }

    /** A waiting train may still be in another world. Give its receiving section a short lease. */
    static void approach(World world, long pos) { request(world, pos, true); }

    @SuppressWarnings("deprecation")
    private static void request(World world, long pos, boolean inbound) {
        int cap = KineticSettings.current().trainSections();
        if (type == null || cap == 0 || !world.isInThread()) return;
        var store = world.getChunkStore().getStore();
        if (store == null || store.isShutdown() || store.isProcessing()) return;
        var tickets = store.getResource(type);
        long key = section(x(pos), y(pos), z(pos));
        if (tickets.searches.size() < cap || tickets.searches.containsKey(key)) {
            long until = world.getTick() + 10L * world.getTps();
            tickets.searches.put(key, until);
            if (inbound) tickets.incomingUntil = until;
        }
    }

    static void tick(World world, LongSet cars) {
        if (type == null) return;
        var store = world.getChunkStore().getStore();
        var tickets = store.getResource(type);
        tickets.refresh(world, cars, KineticSettings.current().trainSections());
    }

    private void refresh(World world, LongSet cars, int cap) {
        long now = world.getTick();
        if (cars.isEmpty() && now >= incomingUntil) searches.clear();
        if (cars.isEmpty() && leases.isEmpty() && resume.isEmpty() && active.isEmpty() && searches.isEmpty()) return;
        if (restoreUntil < 0) restoreUntil = now + 30L * world.getTps();
        active.clear();
        wanted.clear();
        if (cap > 0) {
            // Real car positions have priority over lookahead. A gap in a long train is a reservation too.
            for (long p : cars) {
                Rail rail = Railways.at(world, p);
                if (rail == null || rail.car == null || rail.car.parked && rail.car.phase == 0) continue;
                long key = section(x(p), y(p), z(p));
                active.add(key);
                if (active.size() == cap) break;
            }
            wanted.addAll(active);
            if (!resume.isEmpty()) {
                if (now >= restoreUntil) resume.clear();
                else {
                    resume.removeAll(active);
                    for (long key : resume) {
                        if (wanted.size() >= cap) break;
                        wanted.add(key);
                    }
                }
            }
            for (long p : cars) {
                if (wanted.size() >= cap) break;
                Rail rail = Railways.at(world, p);
                if (rail == null || rail.car == null || rail.car.parked && rail.car.phase == 0) continue;
                var car = rail.car;
                // A train can straddle a corner or the boundary between two vertical sections.
                near(p, cap);
                near(RailGrade.step(world, p, car.out), cap);
                near(RailGrade.step(world, p, car.in), cap);
                if (rail.post != 0) near(RailPost.post(p, rail.post), cap);
            }
            for (long p : cars) {
                if (wanted.size() >= cap) break;
                Rail rail = Railways.at(world, p);
                if (rail == null || rail.car == null || rail.car.index != 0 || rail.car.parked) continue;
                var w = rail.car;
                if (w.drive.speed() == 0 && !Train.UNLOADED.equals(w.status)) continue;
                lookAhead(world, p, w, cap);
            }
        } else resume.clear();

        if (cap == 0 || active.isEmpty() && now >= incomingUntil) searches.clear();
        else if (!searches.isEmpty()) {
            var scan = searches.long2LongEntrySet().fastIterator();
            while (scan.hasNext()) {
                var entry = scan.next();
                if (entry.getLongValue() <= now) scan.remove();
                else if (wanted.size() < cap) wanted.add(entry.getLongKey());
            }
        }

        var it = leases.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var e = it.next();
            if (!wanted.contains(e.getLongKey())) {
                e.getValue().release();
                it.remove();
            }
        }
        // Loading may involve disk I/O. Never wait on the simulation thread or generate terrain.
        int starts = 0;
        for (long key : wanted) {
            Lease lease = leases.computeIfAbsent(key, ignored -> new Lease());
            if (lease.visit(world, key, now, starts < 2)) starts++;
        }
    }

    /** Follow the train's route beyond its stopping distance. A timetable already knows where
     * the rails are, including bends and vertical seams. Free running follows live sockets
     * up to the first cold section and resumes there once its components arrive. */
    private void lookAhead(World world, long pos, Wagon lead, int cap) {
        double speed = lead.drive.speed();
        double stop = speed * speed / (2 * KineticSettings.current().trainAcceleration());
        int distance = ChunkUtil.SIZE + (int) Math.ceil(stop + 2 * speed);
        var plan = lead.manual || lead.schedule == null ? null : lead.schedule.plan;
        if (plan != null) {
            int start = plan.next(pos, lead.in);
            if (start >= 0 && start < plan.route().length) {
                int end = Math.min(plan.route().length, start + distance);
                for (int i = start; i < end && wanted.size() < cap; i++) near(plan.route()[i], cap);
                // Timetable validation also needs the platform itself to remain available.
                near(plan.destination(), cap);
                return;
            }
        }
        var forward = lead.out;
        for (int i = 0; i < distance && wanted.size() < cap; i++) {
            long next = RailGrade.step(world, pos, forward);
            near(next, cap);
            Rail rail = Railways.at(world, next);
            if (rail == null || !RailGrade.joins(world, pos, forward, next)) break;
            var from = forward.opposite();
            forward = i == 0 && lead.phase > 0 && lead.nextExit != null ? lead.nextExit
                : TrackPath.manual(world, lead, next, rail, from);
            if (forward == null || !TrackPath.at(world, next).allows(rail, from, forward)) break;
            pos = next;
        }
    }

    private void near(long pos, int cap) {
        int bx = x(pos), by = y(pos), bz = z(pos);
        if (wanted.size() < cap) wanted.add(section(bx, by, bz));
        if (wanted.size() < cap) wanted.add(section(bx, by - 1, bz));
        if (wanted.size() < cap) wanted.add(section(bx, by + 3, bz));
    }

    private static final class Lease {
        private WorldChunk column;
        private ChunkSection section;
        private CompletableFuture<Ref<ChunkStore>> request;
        private long retry;

        boolean visit(World world, long key, long now, boolean mayLoad) {
            var chunks = world.getChunkStore();
            var store = chunks.getStore();
            var bounds = chunks.getBounds();
            if (bounds != null && !bounds.canContainSection(ChunkUtil.chunkCoordinate(x(key)),
                    ChunkUtil.chunkCoordinate(y(key)), ChunkUtil.chunkCoordinate(z(key)))) return false;
            var ref = Blocks.sectionRef(world, x(key), y(key), z(key));
            if (ref == null) {
                release();
                if (!mayLoad || now < retry || request != null && !request.isDone()) return false;
                retry = now + 5L * world.getTps();
                request = chunks.getChunkSectionReferenceAtBlockAsync(x(key), y(key), z(key), FLAGS);
                return true;
            }
            var live = store.getComponent(ref, ChunkSection.getComponentType());
            if (live == null) return false;
            if (live != section) {
                release();
                var chunk = chunks.getChunkComponent(ChunkUtil.indexChunkFromBlock(x(key), z(key)), WorldChunk.getComponentType());
                if (chunk == null) return false;
                column = chunk;
                section = live;
                column.addKeepLoaded();
                section.addKeepLoaded();
            }
            request = null;
            section.resetActiveTimer();
            var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
            if (store.getComponent(ref, sleeping) != null) store.tryRemoveComponent(ref, sleeping);
            return false;
        }

        void release() {
            if (section != null) section.removeKeepLoaded();
            if (column != null) column.removeKeepLoaded();
            section = null;
            column = null;
        }
    }
}
