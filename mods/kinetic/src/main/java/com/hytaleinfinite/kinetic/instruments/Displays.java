package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.Instruments.Station;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;

import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** Neighbouring digits share a source. A gap, turn or change of channel starts a fresh row. */
final class Displays {
    private Displays() {}

    static void draw(World world, Long2ObjectMap<Station> all, Radio frame) {
        for (var at : all.values()) {
            switch (at.id()) {
                case BOARD, TUBE -> {
                    Direction right = Direction.of(at.front().dz, 0, -at.front().dx);
                    if (!sameRow(at, all.get(BlockPos.offset(at.pos(), right)))) {
                        row(world, all, frame, at, right.opposite());
                    }
                }
                case LAMP -> sampleLamp(world, all, frame, at);
            }
        }
        // Latch selections can clear a previously visited lamp. Commit the whole bank together.
        for (var at : all.values()) {
            if (LAMP.equals(at.id())) {
                light(world, at);
            }
        }
    }

    private static boolean sameRow(Station end, Station next) {
        return next != null && next.id().equals(end.id()) && next.device().channel == end.device().channel
            && next.front() == end.front();
    }

    private static void row(World world, Long2ObjectMap<Station> all, Radio frame, Station end, Direction left) {
        boolean board = BOARD.equals(end.id());
        var message = frame.nearest(end.pos(), end.device().channel);
        var row = new ArrayList<Station>();
        int rear = 0;
        for (Station at = end; sameRow(end, at); at = all.get(BlockPos.offset(at.pos(), left))) {
            row.add(at);
            if (!board && message == null) {
                rear = Math.max(rear, at.input(world));
            }
        }
        Reading reading = message == null ? (board ? null : Reading.signal(rear)) : message.reading();
        int width = board ? 2 : 1;
        long number = reading == null ? 0 : reading.value();
        int remaining = reading == null ? 0 : reading.unit().equals("time") ? 4 : Long.toString(number).length();
        for (var at : row) {
            Instrument s = at.device();
            s.reading = reading;
            s.digits = row.size() * width;
            s.source = message == null ? null : message.position();
            boolean driven = !board || at.rpm(world) >= 30;
            at.show(world, driven && remaining > 0 ? digits(number, board) : Blocks.DEFAULT_STATE);
            remaining -= width;
            number /= board ? 100 : 10;
        }
    }

    static String digits(long number, boolean board) {
        return "Value" + (board ? Reading.two(number % 100) : Long.toString(number % 10));
    }

    private static void sampleLamp(World world, Long2ObjectMap<Station> all, Radio frame, Station at) {
        var s = at.device();
        var message = frame.nearest(at.pos(), s.channel);
        s.source = message == null ? null : message.position();
        s.reading = message == null ? Reading.signal(at.input(world)) : message.reading();
        boolean high = s.value() >= Instrument.LIMITS[s.limit];
        if (high == s.high) {
            return;
        }
        s.high = high;
        if (s.colour == Instrument.Colour.Latch) {
            if (high) {
                select(world, all, at);
            }
            at.save(world);
        }
    }

    /** A new rising edge selects just this lamp in its connected bank, within sixteen blocks. */
    private static void select(World world, Long2ObjectMap<Station> all, Station at) {
        var queue = new LongArrayFIFOQueue();
        var seen = new LongOpenHashSet();
        queue.enqueue(at.pos());
        seen.add(at.pos());
        while (!queue.isEmpty()) {
            long here = queue.dequeueLong();
            var lamp = all.get(here);
            boolean on = here == at.pos();
            if (lamp.device().latched != on) {
                lamp.device().latched = on;
                lamp.save(world);
            }
            for (Direction side : Direction.ALL) {
                long pos = BlockPos.offset(here, side);
                if (!seen.add(pos)) {
                    continue;
                }
                var other = all.get(pos);
                if (other != null && LAMP.equals(other.id()) && other.device().colour == Instrument.Colour.Latch
                    && Math.abs(BlockPos.x(pos) - BlockPos.x(at.pos())) + Math.abs(BlockPos.y(pos) - BlockPos.y(at.pos()))
                     + Math.abs(BlockPos.z(pos) - BlockPos.z(at.pos())) <= 16) {
                    queue.enqueue(pos);
                }
            }
        }
    }

    private static void light(World world, Station at) {
        var s = at.device();
        boolean on = s.colour == Instrument.Colour.Latch ? s.latched : s.high;
        s.output = on ? 15 : 0;
        String state = switch (s.colour) {
            case Auto -> s.value() < 6 ? "Red" : s.value() < 11 ? "Amber" : "Green";
            case Latch -> "Blue";
            default -> s.colour.name();
        };
        at.show(world, on ? state : Blocks.DEFAULT_STATE);
    }
}
