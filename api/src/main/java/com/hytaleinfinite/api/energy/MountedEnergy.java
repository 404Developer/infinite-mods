package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.LongPredicate;

/** A rigid body's electrical connections, entirely in local coordinates. Build once per layout.
 * Only adjacent machines or machines touching the same cable run exchange charge. */
public final class MountedEnergy {
    public record Part(long position, int rotation, CarriedPower power) {
        private SideMode side(Direction face) {
            return power.side(face.toLocal(RotationTuple.get(rotation)));
        }
    }

    private final List<Part> devices = new ArrayList<>();
    private final List<Line> lines = new ArrayList<>();

    public MountedEnergy(List<Part> parts) {
        var at = new Long2ObjectOpenHashMap<Part>();
        for (var part : parts) {
            if (at.put(part.position, part) != null) throw new IllegalArgumentException("Overlapping electrical components");
            if (part.power.device() != null) devices.add(part);
        }
        var seen = new LongOpenHashSet();
        for (var part : parts) {
            if (part.power.cable() != null && seen.add(part.position)) {
                var line = new Line();
                var next = new ArrayDeque<Part>();
                next.add(part);
                while (!next.isEmpty()) {
                    var piece = next.remove();
                    line.add(piece.power.cable());
                    for (var face : Direction.ALL) {
                        var near = at.get(BlockPos.offset(piece.position, face));
                        if (near == null) continue;
                        if (near.power.device() != null) line.connect(near, face.opposite());
                        else if (piece.power.sameCable(near.power) && seen.add(near.position)) next.add(near);
                    }
                }
                if (line.cables.size() <= EnergyNetworks.MAX_CABLES) lines.add(line);
            }
        }
        // A neighbour without a cable is reachable only from this machine, never as a relay.
        for (var part : devices) {
            if (!part.power.device().canExtract()) continue;
            var line = new Line();
            for (var face : Direction.ALL) {
                if (!part.side(face).out()) continue;
                var neighbour = at.get(BlockPos.offset(part.position, face));
                if (neighbour != null && neighbour.power.device() != null) line.receive(neighbour, face.opposite());
            }
            if (!line.loads.isEmpty() || !line.buffers.isEmpty()) {
                line.sources.add(part.power.device());
                lines.add(line);
            }
        }
    }

    public boolean advance(float seconds, LongPredicate signal) {
        boolean changed = false;
        for (var part : devices) {
            var device = part.power.device();
            if (device.canExtract()) changed |= device.advance(seconds, signal.test(part.position));
        }
        for (var line : lines) changed |= line.flow();
        for (var part : devices) {
            var device = part.power.device();
            if (!device.canExtract()) changed |= device.advance(seconds, signal.test(part.position));
        }
        return changed;
    }

    private static final class Line {
        private final List<EnergyCable> cables = new ArrayList<>();
        private final LinkedHashSet<CarriedPower.Device> sources = new LinkedHashSet<>();
        private final List<CarriedPower.Device> loads = new ArrayList<>(), buffers = new ArrayList<>();
        private long amount, capacity, limit = Long.MAX_VALUE;

        void add(EnergyCable cable) {
            cables.add(cable);
            capacity += cable.capacity();
            amount += cable.energy();
            limit = Math.min(limit, cable.maxTransfer());
        }

        void connect(Part part, Direction face) {
            var device = part.power.device();
            if (part.side(face).out() && device.canExtract()) sources.add(device);
            receive(part, face);
        }

        void receive(Part part, Direction face) {
            var device = part.power.device();
            if (!part.side(face).in() || !device.canInsert()) return;
            var into = device.canExtract() ? buffers : loads;
            if (!into.contains(device)) into.add(device);
        }

        /** Supply machines before charging storage. Bidirectional batteries may serve loads, but
         * never pump charge back to themselves, another battery or an idle cable. */
        private long deliver(long offer, boolean store) {
            if (offer <= 0) return 0;
            long given = loads.isEmpty() ? 0 : EnergyLookup.share(loads, offer, false);
            if (store && given < offer && !buffers.isEmpty())
                given += EnergyLookup.share(buffers, offer - given, false);
            return given;
        }

        boolean flow() {
            long before = amount;
            amount -= deliver(Math.min(amount, limit), true);
            boolean changed = before != amount;
            for (var source : sources) {
                long offer = source.extract(limit, true);
                if (offer <= 0) continue;
                long given = deliver(offer, !source.canInsert());
                if (given < offer && !source.canInsert() && amount < capacity) {
                    long held = Math.min(offer - given, capacity - amount);
                    given += held;
                    amount += held;
                }
                if (given <= 0) continue;
                source.extract(given, false);
                changed = true;
            }
            if (amount != before) {
                long left = amount;
                for (var cable : cables) {
                    long stored = Math.min(cable.capacity(), left);
                    cable.hold(stored);
                    left -= stored;
                }
            }
            return changed;
        }
    }
}
