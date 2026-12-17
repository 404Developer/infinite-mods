package com.hytaleinfinite.kinetic.conveyor;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import com.hytaleinfinite.kinetic.conveyor.ChainLine.Wheel;
import com.hytaleinfinite.kinetic.freight.Parcel;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A station's handoff point. One instance is shared by both ends of a span for this tick. */
record ChainStop(Site tray, Wheel home, int side, double along) {
    private static final double REACH = 5;

    private static Vector3d delta(Site a, Site b) {
        return new Vector3d(b.x() - a.x(), b.y() - a.y(), b.z() - a.z());
    }

    static String bind(Site wheel, Site tray) {
        if (wheel.node().station() || !tray.node().station()) return "Select a wheel and a station";
        var c = tray.node();
        if (c.loadCount() != 0) return "Empty the tray before moving the connection";
        var v = delta(wheel, tray);
        double best = v.lengthSquared();
        long chosen = wheel.pos(), token = 0;
        for (int i = 0; i < 4; i++) {
            var span = wheel.node().spans[i];
            if (span == null) continue;
            var peer = ChainConveyors.site(wheel.world(), span.other(wheel.pos()));
            if (peer == null || peer.node().paired(wheel.node().links[i]) < 0) continue;
            double along = span.toward(v.x, v.y, v.z);
            if (along <= 0) continue;
            double distance = along >= span.length() ? delta(peer, tray).lengthSquared() : v.lengthSquared() - along * along;
            if (distance >= best) continue;
            best = distance;
            chosen = along >= span.length() ? peer.pos() : wheel.pos();
            token = along >= span.length() ? 0 : wheel.node().links[i];
        }
        if (best > REACH * REACH + 1e-7) return "Place the station within five blocks of this wheel or one of its lines";
        c.mount = chosen;
        c.mountToken = token;
        tray.save();
        tray.sound();
        return token == 0 ? "Station linked to wheel" : "Station linked along chain";
    }

    @Nullable
    static ChainStop find(Site tray, Long2ObjectMap<Wheel> wheels) {
        var c = tray.node();
        if (c.mount == null) {
            Wheel wheel = wheels.get(BlockPos.offset(tray.pos(), Direction.UP));
            return wheel == null ? null : new ChainStop(tray, wheel, -1, 0);
        }
        Wheel home = wheels.get(c.mount.longValue());
        if (home == null) return null;
        var v = delta(home.at, tray);
        if (c.mountToken == 0) return v.lengthSquared() <= REACH * REACH ? new ChainStop(tray, home, -1, 0) : null;
        int side = home.node.paired(-c.mountToken);
        if (side < 0 || home.peers[side] == null) return null;
        var span = home.node.spans[side];
        double along = span.toward(v.x, v.y, v.z);
        if (along <= 0 || along >= span.length() || v.lengthSquared() - along * along > REACH * REACH + 1e-7)
            return null;
        return new ChainStop(tray, home, side, along);
    }

    int sideAt(Wheel wheel) {
        if (wheel == home) return side;
        if (side < 0 || home.peers[side] != wheel) return -1;
        return wheel.node.paired(home.node.links[side]);
    }

    double distanceAt(Wheel wheel) { return wheel == home ? along : home.node.length(side) - along; }

    Vector3d point() {
        var at = home.at;
        return side < 0 ? new Vector3d(at.x() + .5, at.y() + .625, at.z() + .5)
            : home.node.spans[side].point(at, along, 0);
    }

    /** Unmatched, literal, pattern or catch-all. */
    int rank(String address, boolean loose) {
        var t = tray.node();
        if (!t.receiving() || t.loose != loose || tray.paused()) return -1;
        String filter = t.destination();
        if (!Parcel.matches(filter, address)) return -1;
        return filter.indexOf('*') < 0 ? 0 : filter.equals("*") ? 2 : 1;
    }
}
