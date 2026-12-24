package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;

/** The track owns its operating settings. Both ends store the same signed displacement
 * and nonce, so a replacement at either location cannot inherit a stale connection. */
public final class RailPost implements Component<ChunkStore> {
    public static final String STATION = "Kinetic_Station_Post";
    public static final String LIGHT = "Kinetic_Signal_Post";
    public static final String OBSERVER = "Kinetic_Detector_Post";
    static final List<String> ITEMS = List.of(STATION, LIGHT, OBSERVER);
    private static ComponentType<ChunkStore, RailPost> type;
    public static final BuilderCodec<RailPost> CODEC = BuilderCodec.builder(RailPost.class, RailPost::new)
        .documentation("Trackside station, signal or detector.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (p, v) -> p.role = Math.clamp(v, DETECTOR, SIGNAL), p -> p.role)
        .documentation("Equipment on this post.").add()
        .append(new KeyedCodec<>("Connection", Codec.LONG), (p, v) -> p.link = check(v), p -> p.link)
        .documentation("Local link shared with the track.").add().build();

    private int role;
    private long link;

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(RailPost.class, "KineticRailPost", CODEC);
        for (var id : ITEMS) new PostStock(type, id).register(id);
        plugin.getChunkStoreRegistry().registerSystem(new Watch());
        plugin.getEntityStoreRegistry().registerSystem(new Trackside.Placing());
        plugin.getEntityStoreRegistry().registerSystem(new Trackside.Deaths());
        Inspector.register((world, x, y, z, lines) -> {
            long here = pack(x, y, z);
            var post = at(world, here);
            if (post == null) return;
            long target = post.track(here);
            if (linked(world, here) == null) {
                lines.add("Unlinked · Select track with F before placing a post");
                return;
            }
            lines.add("Track · " + BlockPos.toString(target));
            Railways.inspect(world, x(target), y(target), z(target), lines);
            RailDispatch.inspect(world, x(target), y(target), z(target), lines);
        });
        for (var item : ITEMS) {
            SignalReadings.register(item, (world, x, y, z, kind) -> {
                long here = pack(x, y, z);
                var post = at(world, here);
                if (post == null || linked(world, here) == null) return null;
                long track = post.track(here);
                return Railways.read(world, x(track), y(track), z(track), kind);
            }, SignalReadings.Kind.ACTIVITY);
            SignalOutputs.register(item, (world, x, y, z) -> {
                long here = pack(x, y, z);
                var rail = linked(world, here);
                if (rail == null) return new SignalOutputs.Output(0, null);
                if (rail.kind() == SIGNAL) {
                    int aspect = Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z)) ? SignalInputs.MAX : 0;
                    return new SignalOutputs.Output(rail.reportsRed() ? aspect : 0, TrackPath.at(world, here).right(),
                        0, null, aspect);
                }
                long track = at(world, here).track(here);
                if (rail.kind() == STOP) {
                    return new SignalOutputs.Output(rail.occupied() ? SignalInputs.MAX : 0, TrackPath.at(world, here).right(),
                        0, null, Railways.stationLevel(world, track, rail));
                }
                return new SignalOutputs.Output(rail.detects(world, track) ? SignalInputs.MAX : 0, null);
            });
            if (!OBSERVER.equals(item)) SignalInputs.register(item, (world, x, y, z, old, value) -> {
                long here = pack(x, y, z);
                var rail = linked(world, here);
                if (rail != null) Railways.refresh(world, at(world, here).track(here));
            });
        }
    }

    public int role() { return role; }
    static int role(String id) {
        return switch (id) {
            case STATION -> STOP;
            case LIGHT -> SIGNAL;
            case OBSERVER -> DETECTOR;
            default -> -1;
        };
    }

    static int role(long link) { return (int) (link >>> 18) & 7; }
    private static int dx(long link) { return ((int) link & 63) - 16; }
    private static int dy(long link) { return ((int) (link >>> 6) & 63) - 16; }
    private static int dz(long link) { return ((int) (link >>> 12) & 63) - 16; }
    boolean loose() { return link == 0; }
    public long track(long here) { return offset(here, -dx(link), -dy(link), -dz(link)); }
    static long post(long pos, long link) { return offset(pos, dx(link), dy(link), dz(link)); }

    static long check(long raw) {
        int r = role(raw);
        int d = dx(raw) * dx(raw) + dy(raw) * dy(raw) + dz(raw) * dz(raw);
        return r >= DETECTOR && r <= SIGNAL && d > 0 && d <= 256 ? raw : 0;
    }

    static boolean available(@Nullable Rail rail) {
        if (rail == null || rail.wreck() || rail.occupied() || rail.post != 0) return false;
        return switch (rail.shape()) {
            case STRAIGHT, RAMP, CURVE, CROSSING -> true;
            default -> false;
        };
    }

    static boolean close(long from, long to) {
        long a = x(to) - x(from), b = y(to) - y(from), c = z(to) - z(from);
        long d = a * a + b * b + c * c;
        return d > 0 && d <= 256;
    }

    static boolean attach(World world, long track, long here, Rail rail, RailPost post) {
        if (!world.isInThread() || post.link != 0 || !available(rail) || !close(track, here)
            || Railways.at(world, track) != rail || at(world, here) != post
            || TrackPath.reserved(world, track, track) || RailSections.claimed(world, track, null)) return false;
        long key = (ThreadLocalRandom.current().nextLong() << 21) | (long) post.role << 18
            | (long) (z(here) - z(track) + 16) << 12 | (long) (y(here) - y(track) + 16) << 6
            | (x(here) - x(track) + 16);
        post.link = rail.post = key;
        BlockEntities.markChanged(world, x(here), y(here), z(here));
        Railways.reindex(world, track, rail);
        Railways.refresh(world, track);
        return true;
    }

    @Nullable public static RailPost at(World world, long here) {
        if (type == null || !Railways.loaded(world, here)) return null;
        return BlockEntities.get(type, world, x(here), y(here), z(here));
    }

    @Nullable public static Rail linked(World world, long here) {
        var post = at(world, here);
        if (post == null || post.link == 0 || post.role != role(post.link)) return null;
        var rail = Railways.at(world, post.track(here));
        return rail != null && rail.post == post.link ? rail : null;
    }

    public static long target(World world, long here) {
        var post = at(world, here);
        return post != null && linked(world, here) != null ? post.track(here) : here;
    }

    /** A service must see the post's power and side inventories before taking a route or serving a stop. */
    static boolean pending(World world, long track, Rail rail) {
        if (rail.post == 0) return false;
        long here = post(track, rail.post);
        if (linked(world, here) == rail) return false;
        if (!Railways.loaded(world, here)) RailTickets.search(world, here);
        else validateTrack(world, track, rail.post);
        return rail.post != 0;
    }

    /** A missing signal protects its approach while the other chunk reloads. Never latch output into input. */
    static boolean powered(World world, long track, Rail rail) {
        long here = post(track, rail.post);
        if (linked(world, here) != rail) {
            if (!Railways.loaded(world, here) && rail.occupied()) RailTickets.search(world, here);
            return rail.kind() == SIGNAL;
        }
        var output = rail.kind() == STOP || rail.reportsRed() ? TrackPath.at(world, here).right() : null;
        for (var side : Direction.ALL) if (side != output && SignalInputs.level(world, x(here), y(here), z(here), side) > 0) return true;
        return false;
    }

    /** The original platform remains usable. Do not visit the same block twice on overlapping sides. */
    static long[] platforms(World world, long stop) {
        var rail = Railways.at(world, stop);
        if (rail != null && rail.post != 0 && rail.kind() == STOP) {
            long here = post(stop, rail.post);
            if (linked(world, here) == rail) return new long[]{stop, here};
        }
        return new long[]{stop};
    }

    private static void release(World world, long track, long link) {
        var rail = Railways.at(world, track);
        if (rail == null || rail.post != link || link == 0) return;
        rail.post = 0;
        rail.signalMode = rail.doorSide = rail.line = rail.delay = 0;
        rail.mode = rail.redOutput = false;
        if (rail.gateOwner != null) {
            rail.gateOwner = null;
            rail.gateExit = 0;
            RailGates.remove(world, track);
        }
        rail.name = rail.passingName = "";
        rail.automatic = null;
        rail.detector = null;
        Railways.reindex(world, track, rail);
    }

    static void validateTrack(World world, long track, long link) {
        long here = post(track, link);
        var other = at(world, here);
        if (other != null ? other.link != link : Railways.loaded(world, here)
            && Blocks.template(Blocks.type(world, x(here), y(here), z(here)), type) == null) release(world, track, link);
    }

    static void validatePost(World world, long here, long link) {
        var post = at(world, here);
        if (post == null || link == 0 || post.link != link) return;
        long track = post.track(here);
        Rail rail = Railways.at(world, track);
        if (rail == null && (!Railways.loaded(world, track) || !Railways.endOfLine(world, track))) return;
        if (rail != null && rail.post == link) {
            Railways.refresh(world, track);
            return;
        }
        post.link = 0;
        BlockEntities.markChanged(world, x(here), y(here), z(here));
        Blocks.setState(world, x(here), y(here), z(here), Blocks.DEFAULT_STATE);
    }

    private static final class Watch extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() { return type; }

        @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                                             @Nonnull CommandBuffer<ChunkStore> buffer) {
            var value = buffer.getComponent(ref, type);
            if (value == null || value.link == 0) return;
            var at = BlockEntities.position(ref, buffer);
            if (at == null) return;
            var world = store.getExternalData().getWorld();
            long here = pack(at.x, at.y, at.z), link = value.link;
            world.execute(() -> validatePost(world, here, link));
        }

        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                                              @Nonnull CommandBuffer<ChunkStore> buffer) {
            if (reason != RemoveReason.REMOVE) return;
            var value = buffer.getComponent(ref, type);
            if (value == null || value.link == 0) return;
            var at = BlockEntities.position(ref, buffer);
            if (at == null) return;
            var world = store.getExternalData().getWorld();
            long track = value.track(pack(at.x, at.y, at.z)), link = value.link;
            world.execute(() -> release(world, track, link));
        }
    }

    @Override public RailPost clone() {
        var copy = new RailPost();
        copy.role = role;
        copy.link = link;
        return copy;
    }
}
