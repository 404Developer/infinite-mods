package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.Instruments.Station;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailPost;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** Neighbouring digits share a source. A gap, turn or change of channel starts a fresh row. */
final class Displays {
    private Displays() {}

    static void draw(World world, Long2ObjectMap<Station> all, Radio frame) {
        var boards = new Long2ObjectLinkedOpenHashMap<List<Station>>();
        for (var at : all.values()) {
            switch (at.id()) {
                case BOARD, TUBE -> {
                    Direction right = Direction.of(at.front().dz, 0, -at.front().dx);
                    if (!sameRow(at, all.get(BlockPos.offset(at.pos(), right)))) {
                        var row = new ArrayList<Station>();
                        for (var next = at; sameRow(at, next); next = all.get(BlockPos.offset(next.pos(), right.opposite()))) {
                            row.add(next);
                        }
                        if (BOARD.equals(at.id())) {
                            boards.put(at.pos(), row);
                        } else {
                            frame.gather(at.pos(), row);
                            show(world, row, frame.tube(at.pos(), at.device().channel), 1, 1, at);
                        }
                    }
                }
                case LAMP -> sampleLamp(world, all, frame, at);
            }
        }
        // A rectangle has one radio anchor at the top right. An unequal ledge, a gap or a
        // different channel starts a new sign. Work is linear even for a tall stack.
        for (var row : boards.values()) {
            if (adjacent(boards, row, Direction.UP) == null) {
                sign(world, boards, frame, row);
            }
        }
        // Latch selections can clear a previously visited lamp. Commit the whole bank together.
        var lights = new LongArrayFIFOQueue();
        for (var at : all.values()) {
            if (!LAMP.equals(at.id())) continue;
            var lamp = at.device();
            light(world, at);
            lamp.lampLevel = lamp.output;
            if (lamp.output > 0) lights.enqueue(at.pos());
            int mask = 0;
            for (Direction side : Direction.ALL) {
                var next = all.get(BlockPos.offset(at.pos(), side));
                if (next != null && LAMP.equals(next.id())) mask |= 1 << side.ordinal();
            }
            lamp.lampMask = mask;
        }
        // Each lit lamp starts at 15. A breadth-first pass visits every reachable lamp once,
        // so even long banks need no scans of world blocks during comparator sampling.
        while (!lights.isEmpty()) {
            long pos = lights.dequeueLong();
            var lamp = all.get(pos).device();
            int next = lamp.lampLevel - 1;
            if (next <= 0) continue;
            for (Direction side : Direction.ALL) {
                if ((lamp.lampMask & (1 << side.ordinal())) == 0) continue;
                long neighbour = BlockPos.offset(pos, side);
                var other = all.get(neighbour).device();
                if (other.lampLevel != 0) continue;
                other.lampLevel = next;
                lights.enqueue(neighbour);
            }
        }
    }

    private static boolean sameRow(Station end, Station next) {
        return next != null && next.id().equals(end.id()) && next.device().channel == end.device().channel
            && next.front() == end.front();
    }

    @Nullable
    private static List<Station> adjacent(Long2ObjectMap<List<Station>> boards, List<Station> row, Direction side) {
        var end = row.getFirst();
        var next = boards.get(BlockPos.offset(end.pos(), side));
        return next != null && row.size() == next.size() && sameRow(end, next.getFirst()) ? next : null;
    }

    private static void sign(World world, Long2ObjectMap<List<Station>> boards, Radio frame, List<Station> top) {
        var anchor = top.getFirst();
        int channel = anchor.device().channel;
        int height = 0;
        for (var row = top; row != null; row = adjacent(boards, row, Direction.DOWN)) {
            frame.gather(anchor.pos(), row);
            height += row.getFirst().device().twoLines ? 2 : 1;
        }
        var general = frame.nearest(anchor.pos(), channel, 0);
        int line = 1;
        Radio.Message continuation = null;
        int last = 0;
        for (var row = top; row != null; row = adjacent(boards, row, Direction.DOWN)) {
            boolean compact = row.getFirst().device().twoLines;
            Radio.Message upper = null;
            for (int part = 0; part < (compact ? 2 : 1); part++, line++) {
                var message = line <= DisplayText.LINES ? frame.nearest(anchor.pos(), channel, line) : null;
                if (message != null) {
                    // A link addressing this line takes priority over text flowing down from above.
                    continuation = message;
                    last = line;
                    for (int i = 0; i < message.text().length(); i++) {
                        if (message.text().charAt(i) == '|') last++;
                    }
                }
                var active = line <= last ? continuation : general;
                if (!compact) show(world, row, active, line, height, anchor);
                else if (part == 0) upper = active;
                else compact(world, row, upper, active, line - 1, height, anchor);
            }
        }
    }

    private static String line(@Nullable Radio.Message input, int row, String written) {
        if (!written.isEmpty()) return written;
        if (input == null) return "";
        int offset = row - Math.max(1, input.line()) + 1;
        if (input.text().isEmpty() && !input.letteringOnly()) {
            return offset == 1 && input.reading() != null ? Long.toString(input.reading().value()) : "";
        }
        return DisplayText.line(input.text(), offset);
    }

    private static void compact(World world, List<Station> row, @Nullable Radio.Message upper, @Nullable Radio.Message lower,
                                int line, int height, Station anchor) {
        var end = row.getFirst().device();
        String top = line(upper, line, end.caption);
        String bottom = line(lower, line + 1, end.lowerCaption);
        String both = top + "|" + bottom;
        int width = row.size() * 4;
        int column = width;
        long step = world.getTick() / Math.max(1, world.getTps() / 2);
        var letters = Radio.spectrum(world).boards;
        for (var at : row) {
            column -= 4;
            var s = at.device();
            s.reading = end.caption.isEmpty() && upper != null ? upper.reading() : null;
            s.text = both;
            s.row = line;
            s.height = height;
            s.digits = width;
            s.source = upper == null || !end.caption.isEmpty() ? null : upper.position();
            float rpm = at.rpm(world);
            if (rpm < 30 || top.isEmpty() && bottom.isEmpty()) {
                flap(world, anchor, s, Blocks.DEFAULT_STATE, rpm);
                at.show(world, Blocks.DEFAULT_STATE);
                continue;
            }
            var glyphs = new String[8];
            for (int i = 0; i < 4; i++) {
                glyphs[i] = DisplayText.cell(top, column + i, width, step);
                glyphs[4 + i] = DisplayText.cell(bottom, column + i, width, step);
            }
            int left = roll(world, anchor, s, String.join("/", glyphs), rpm);
            if (left > 0) {
                for (int i = 0; i < glyphs.length; i++) {
                    if (!Blocks.DEFAULT_STATE.equals(glyphs[i])) glyphs[i] = before(glyphs[i], left);
                }
            }
            // Beyond the small type's viewing radius, leave a legible large scrolling row.
            at.show(world, letters.compact(world, at, glyphs) ? Blocks.DEFAULT_STATE
                : DisplayText.cell(top.isEmpty() ? bottom : top, column / 4, row.size(), step));
        }
    }

    /** A signal next to an untuned tube supplies its colour without requiring the red output switch. */
    @Nullable
    private static String aspect(World world, long pos) {
        for (var face : Direction.ALL) {
            long p = BlockPos.offset(pos, face);
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            Rail rail = Rail.at(world, x, y, z);
            if (rail == null) rail = RailPost.linked(world, p);
            if (rail == null || rail.kind() != Rail.SIGNAL) continue;
            return switch (Blocks.state(world, x, y, z)) {
                case "Clear" -> "Green";
                case "Approach" -> "Amber";
                default -> "Red";
            };
        }
        return null;
    }

    private static void show(World world, List<Station> row, @Nullable Radio.Message message, int line, int height,
                             Station anchor) {
        boolean board = BOARD.equals(row.getFirst().id());
        String written = row.getFirst().device().caption;
        if (!written.isEmpty()) message = null;
        int level = 0;
        String aspect = null;
        if (!board && message == null && written.isEmpty()) {
            for (Station at : row) {
                long p = at.pos();
                aspect = aspect(world, p);
                if (aspect != null) break;
                level = Math.max(level, SignalInputs.level(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)));
            }
        }
        Reading reading = message == null ? (board ? null : Reading.signal(level)) : message.reading();
        if (!board && message != null && message.letteringOnly()) reading = new Reading(0, "text");
        boolean letters = message != null && (message.letteringOnly() || !message.text().isEmpty());
        String text = letters ? DisplayText.line(message.text(), board ? line - Math.max(1, message.line()) + 1 : 1) : "";
        if (!written.isEmpty()) {
            reading = new Reading(0, "written");
            text = written;
            letters = true;
        } else if (aspect != null) {
            text = aspect.toUpperCase(java.util.Locale.ROOT);
            reading = new Reading(aspect.equals("Red") ? 0 : aspect.equals("Amber") ? 1 : 2, "aspect");
        }
        long step = world.getTick() / Math.max(1, world.getTps() / 2);
        int column = row.size();
        // Keep the large digit when the row is wide enough. Switch to pairs for longer values.
        int width = board || letters || reading != null && reading.digits() > row.size() ? 2 : 1;
        long number = reading == null ? 0 : reading.value();
        int remaining = reading == null ? 0 : reading.digits();
        int capacity = row.size() * width;
        if (!letters && remaining > capacity) {
            // Pan from most to least significant digit, with one dark frame between readings.
            int last = remaining - capacity;
            int frameIndex = (int) (step % (last + 2));
            if (frameIndex > last) {
                remaining = 0;
            } else {
                for (int skip = last - frameIndex; skip > 0; skip--) number /= 10;
                remaining = capacity;
            }
        }
        for (var at : row) {
            Instrument s = at.device();
            s.reading = reading;
            s.text = text;
            s.row = line;
            s.height = height;
            s.digits = row.size() * width;
            s.source = message == null ? null : message.position();
            float rpm = board ? at.rpm(world) : 0;
            String state;
            if (aspect != null) state = "Value" + aspect;
            else if (letters && !board) {
                Radio.spectrum(world).letters.show(world, at, text, --column, capacity, step);
                state = Blocks.DEFAULT_STATE;
            } else if (letters) state = DisplayText.cell(text, --column, row.size(), step);
            else if (remaining <= 0) state = Blocks.DEFAULT_STATE;
            else if (board && remaining == 1) state = "Glyph" + number % 10;
            else state = digits(number, width == 2 && remaining > 1);
            if (!board && !s.ink.isEmpty() && !letters && aspect == null && remaining > 0) {
                Radio.spectrum(world).letters.show(world, at, state.substring(5), 0, width, 0);
                state = Blocks.DEFAULT_STATE;
            }
            if (board) {
                state = flap(world, anchor, s, state, rpm);
                if ((s.glowing || !s.ink.isEmpty()) && Radio.spectrum(world).boards.show(world, at, state)) {
                    state = Blocks.DEFAULT_STATE;
                }
            }
            at.show(world, state);
            remaining -= width;
            number /= width == 2 ? 100 : 10;
        }
    }

    /** Change a slow split flap in a few visible steps. Fast drives settle in the same tick. */
    private static String flap(World world, Station anchor, Instrument s, String state, float rpm) {
        if (rpm < 30 || Blocks.DEFAULT_STATE.equals(state)) {
            s.flap = "";
            s.flippingUntil = 0;
            return Blocks.DEFAULT_STATE;
        }
        int left = roll(world, anchor, s, state, rpm);
        return left > 0 ? before(state, left) : state;
    }

    private static int roll(World world, Station anchor, Instrument s, String state, float rpm) {
        long now = world.getTick();
        if (!state.equals(s.flap)) {
            s.flap = state;
            // Keep the first deadline on rapidly changing readings, so an active counter can settle.
            if (now > s.flippingUntil) {
                int frames = rpm >= 128 ? 0 : Math.clamp(Math.round(4f * world.getTps() / rpm), 1, 6);
                s.flippingUntil = now + frames;
            }
            var sign = anchor.device();
            if (now >= sign.clackAfter) {
                long p = anchor.pos();
                InstrumentUse.sound(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), "SFX_Kinetic_Flap");
                sign.clackAfter = now + Math.max(1, world.getTps() / 4);
            }
        }
        if (rpm >= 128 || now >= s.flippingUntil) {
            s.flippingUntil = 0;
            return 0;
        }
        return (int) (s.flippingUntil - now);
    }

    private static String before(String state, int left) {
        if (state.startsWith("Value")) return digits(100 + Integer.parseInt(state.substring(5)) - left, true);
        char target = state.charAt(5);
        if (state.length() == 6 && target >= 'A' && target <= 'Z') {
            return "Glyph" + (char) ('A' + Math.floorMod(target - 'A' - left, 26));
        }
        return "Glyph" + Math.floorMod(target - '0' - left, 10);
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
        if (s.selectLamp) {
            s.selectLamp = false;
            s.high = high;
            select(world, all, at);
            at.save(world);
            return;
        }
        if (high == s.high) return;
        s.high = high;
        boolean latching = s.colour == Instrument.Colour.Latch || s.colour == Instrument.Colour.Auto && message == null;
        if (!latching) s.latched = high;
        else if (high) select(world, all, at);
        at.save(world);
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
                if (other != null && LAMP.equals(other.id())
                    && Math.abs(BlockPos.x(pos) - BlockPos.x(at.pos())) + Math.abs(BlockPos.y(pos) - BlockPos.y(at.pos()))
                     + Math.abs(BlockPos.z(pos) - BlockPos.z(at.pos())) <= 16) {
                    queue.enqueue(pos);
                }
            }
        }
    }

    private static void light(World world, Station at) {
        var s = at.device();
        boolean on = s.latched;
        s.output = on ? 15 : 0;
        String state = switch (s.colour) {
            case Auto -> s.value() < 6 ? "Red" : s.value() < 11 ? "Amber" : "Green";
            case Latch -> "Blue";
            default -> s.colour.name();
        };
        at.show(world, on ? state : Blocks.DEFAULT_STATE);
    }
}
