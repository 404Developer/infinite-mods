package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldmap.WorldMapManager;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MapMarkerBuilder;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.lang.ref.WeakReference;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Build immutable snapshots on the world thread. The map thread never reads rails, cargo or player inventories. */
final class RailMap implements WorldMapManager.MarkerProvider {
    private static final int LIMIT = 128;
    private static final String PROVIDER = "Kinetic_Railways";
    private record Pin(String id, String image, String title, double x, double y, double z, int gauge, int other) {
        Pin(String id, String image, String title, double x, double y, double z, int gauge) {
            this(id, image, title, x, y, z, gauge, gauge);
        }

        boolean add(MarkersCollector collector) {
            if (!collector.isInViewDistance(x, z)) return false;
            collector.add(new MapMarkerBuilder(id, image, new Transform(x, y, z))
                .withName(Message.raw(title)).build());
            return true;
        }
    }
    private record Viewer(WeakReference<Player> player, int gauge) {}
    private record Frame(List<Pin> trains, List<Pin> stations, List<Pin> track, List<Viewer> viewers) {}
    private static final Frame EMPTY = new Frame(List.of(), List.of(), List.of(), List.of());

    private volatile Frame frame = EMPTY;
    private final Long2ObjectOpenHashMap<Pin> stops = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Pin> route = new Long2ObjectOpenHashMap<>();
    private final List<Viewer> viewers = new ArrayList<>();
    private boolean installed;
    private boolean stationsChanged;
    private boolean trackChanged;
    private long nextTrain;

    void beginView() { viewers.clear(); }

    void view(Player player, int gauge) {
        if (player != null) viewers.add(new Viewer(new WeakReference<>(player), gauge));
    }

    long[] stations() { return stops.keySet().toLongArray(); }

    void station(long pos, Rail rail) {
        var previous = stops.get(pos);
        if (rail.name().isBlank()) {
            if (stops.remove(pos) != null) stationsChanged = true;
        } else if (previous == null || !previous.title.equals(rail.name())) {
            stops.put(pos, new Pin("kinetic.stop." + pos, "UserA.png", rail.name(),
                x(pos) + .5, y(pos) + .5, z(pos) + .5, rail.gauge()));
            stationsChanged = true;
        }
    }

    void add(long pos, Rail rail) {
        if (rail.kind() == Rail.STOP) {
            station(pos, rail);
            return;
        }
        String title = switch (rail.kind()) {
            case Rail.SWITCH -> "Junction";
            case Rail.CROSSING -> "Crossing";
            case Rail.SIGNAL -> "Rail Signal";
            default -> ((x(pos) + z(pos)) & 7) == 0 ? "Track" : null;
        };
        if (title == null) return;
        route.put(pos, new Pin("kinetic.track." + pos, "Coordinate.png", title, x(pos) + .5,
            y(pos) + .5, z(pos) + .5, rail.bedGauge(), rail.secondGauge()));
        trackChanged = true;
    }

    void remove(long pos) {
        if (stops.remove(pos) != null) stationsChanged = true;
        if (route.remove(pos) != null) trackChanged = true;
    }

    void refresh(World world, LongSet cars) {
        if (world.getTick() % Math.max(1, world.getTps() / 4) != 0) return;
        if (!KineticSettings.current().railMap()) {
            if (frame != EMPTY) {
                frame = EMPTY;
                stationsChanged = trackChanged = true;
            }
            return;
        }
        if (!installed) {
            world.getWorldMapManager().addMarkerProvider(PROVIDER, this);
            installed = true;
        }
        if (world.getPlayerRefs().isEmpty() || cars.isEmpty() && stops.isEmpty() && viewers.isEmpty()) {
            if (frame != EMPTY) {
                frame = EMPTY;
                stationsChanged = trackChanged = true;
            }
            return;
        }
        var live = new ArrayList<Pin>();
        var iterator = cars.iterator();
        while (iterator.hasNext()) {
            long pos = iterator.nextLong();
            var rail = Railways.at(world, pos);
            if (rail == null || rail.index() != 0 || rail.spacer()) continue;
            var wagon = rail.car;
            if (wagon.mapId == 0) wagon.mapId = ++nextTrain;
            var pose = WagonPose.physical(world, pos, wagon);
            String label = RailReports.name(wagon) + (wagon.parked ? " · Parked" : " · " + Math.round(rail.speed()) + " b/s");
            live.add(new Pin("kinetic.train." + wagon.mapId, "UserB.png", label, pose.x(), pose.y(), pose.z(), rail.gauge()));
        }
        var previous = frame;
        var stations = stationsChanged ? List.copyOf(stops.values()) : previous.stations;
        var tracks = trackChanged ? List.copyOf(route.values()) : previous.track;
        frame = new Frame(List.copyOf(live), stations, tracks, List.copyOf(viewers));
        stationsChanged = trackChanged = false;
    }

    @Override public void update(World world, Player player, MarkersCollector collector) {
        var visible = frame;
        int count = 0;
        for (var pin : visible.trains) if (pin.add(collector) && ++count == LIMIT) return;
        for (var pin : visible.stations) if (pin.add(collector) && ++count == LIMIT) return;
        if (visible.viewers.isEmpty()) return;
        int gauge = -1;
        for (var viewer : visible.viewers) if (viewer.player.get() == player) {
            gauge = viewer.gauge;
            break;
        }
        if (gauge < 0) return;
        for (var pin : visible.track) if ((pin.gauge == gauge || pin.other == gauge) && pin.add(collector) && ++count == LIMIT) return;
    }
}
