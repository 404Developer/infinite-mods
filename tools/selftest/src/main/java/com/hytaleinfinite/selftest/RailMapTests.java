package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.packets.worldmap.MapMarker;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.MarkersCollector;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

final class RailMapTests implements MarkersCollector {
    private final List<MapMarker> marks = new ArrayList<>();
    private final double max;
    private final int x, z;

    private RailMapTests(int x, int z, double max) {
        this.x = x;
        this.z = z;
        this.max = max;
    }

    @Override public void add(MapMarker marker) { marks.add(marker); }
    @Override public void addIgnoreViewDistance(MapMarker marker) { throw new AssertionError("bypassed marker range"); }
    @SuppressWarnings("deprecation") // Required by the server's MarkersCollector interface.
    @Override public Predicate<PlayerRef> getPlayerMapFilter() { return p -> true; }
    @Override public boolean isInViewDistance(double mx, double mz) {
        return mx >= x + 4 && mx <= x + max && Math.abs(mz - z - .5) < .6;
    }

    private static List<MapMarker> collect(World world, PretendPlayer viewer, int x, int z, double max) {
        var found = new RailMapTests(x, z, max);
        var provider = world.getWorldMapManager().getMarkerProviders().get("Kinetic_Railways");
        var actor = viewer.ref().getReference();
        if (provider != null) provider.update(world, actor.getStore().getComponent(actor, Player.getComponentType()), found);
        return found.marks;
    }

    static String station(SelfTest test, World world, PretendPlayer viewer, int x, int z) {
        var marks = collect(world, viewer, x, z, 14);
        test.expect(marks.stream().filter(m -> m.id.startsWith("kinetic.stop.") && m.markerImage.equals("UserA.png")
            && ("Mill".equals(m.name.rawText) || "Hill".equals(m.name.rawText))).count() == 2,
            "world map provider labels both loaded stops in range");
        test.expect(collect(world, viewer, x, z, 10).stream().noneMatch(m -> "Hill".equals(m.name.rawText)),
            "markers respect map view distance");
        test.expect(marks.stream().noneMatch(m -> m.id.startsWith("kinetic.track.")), "track dots stay hidden during ordinary travel");
        var cab = marks.stream().filter(m -> m.id.startsWith("kinetic.train.")).findFirst().orElse(null);
        test.expect(cab != null && Math.abs(cab.transform.position.x - x - 5.5) < .1,
            "map shows the train waiting at the first stop");
        return cab == null ? "" : cab.id;
    }

    static void moving(SelfTest test, World world, PretendPlayer viewer, int x, int z, String id) {
        var marks = collect(world, viewer, x, z, 14);
        test.expect(marks.stream().anyMatch(m -> m.id.equals(id) && m.transform.position.x > x + 6
            && m.transform.position.x < x + 13 && m.name.rawText.endsWith("b/s")),
            "the moving train marker keeps its identity, name and speed");
    }

    static void signal(SelfTest test, World world, PretendPlayer viewer, int x, int z, boolean held) {
        var marks = collect(world, viewer, x, z, 14);
        test.expect(marks.stream().noneMatch(m -> m.id.startsWith("kinetic.stop.") || m.id.startsWith("kinetic.train.")),
            "world map retires removed stops and wagons");
        test.expect(held == marks.stream().anyMatch(m -> "Rail Signal".equals(m.name.rawText)),
            "holding a signal controls the private route layer · " + held);
    }
}
