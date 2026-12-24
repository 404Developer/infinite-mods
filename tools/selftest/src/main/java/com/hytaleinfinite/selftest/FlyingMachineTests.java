package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/**
 * Two halves that take turns. The piston in the rear half pushes the front one ahead, then the sticky piston
 * in the front half pulls the rear one after it. Each half has an observer that fires when it has been moved.
 */
final class FlyingMachineTests {
    private static final int HOPS = 5;
    private static final String STONE = "Rock_Stone";

    /** A cell of the machine at rest, along the flight, upward and sideways, with the way it faces. */
    private record Piece(int along, int up, int side, String id, int facing) {}

    private static final int AHEAD = 0, BACK = 1, ABOVE = 2, BELOW = 3;
    private static final List<Piece> MACHINE = List.of(
        new Piece(0, 0, 0, "Signals_Piston", AHEAD), new Piece(0, 0, 1, "Signals_Bonding_Block", ABOVE),
        new Piece(0, 1, 1, "Signals_Bonding_Block", ABOVE), new Piece(0, 1, 0, "Signals_Observer", ABOVE),
        new Piece(1, 0, 0, "Signals_Resin_Block", ABOVE), new Piece(1, -1, 0, "Signals_Resin_Block", ABOVE),
        new Piece(1, 0, 1, "Signals_Sticky_Piston", BACK), new Piece(1, -1, 1, "Signals_Observer", BELOW));

    private final class Flight {
        final int x, y, z;
        final Direction ahead, up, side;

        Flight(int x, int y, int z, Direction ahead) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.ahead = ahead;
            up = ahead.dy == 0 ? UP : EAST;
            side = ahead.dy != 0 ? SOUTH : ahead.dx != 0 ? SOUTH : EAST;
        }

        int x(int a, int h, int l) { return x + a * ahead.dx + h * up.dx + l * side.dx; }
        int y(int a, int h, int l) { return y + a * ahead.dy + h * up.dy + l * side.dy; }
        int z(int a, int h, int l) { return z + a * ahead.dz + h * up.dz + l * side.dz; }

        void put(int a, int h, int l, String id, Direction facing) { test.place(x(a, h, l), y(a, h, l), z(a, h, l), id, facing); }

        Direction facing(int n) {
            return switch (n) { case AHEAD -> ahead; case BACK -> ahead.opposite(); case ABOVE -> up; default -> up.opposite(); };
        }

        String at(int a, int h, int l) {
            var type = Blocks.withoutState(Blocks.type(world, x(a, h, l), y(a, h, l), z(a, h, l)));
            return type == null ? "?" : type.getId();
        }

        /** How far the whole machine has come, or -1 while its two halves are apart. */
        int hops() {
            for (int n = 0; n <= HOPS + 1; n++) {
                int shift = n;
                if (MACHINE.stream().allMatch(p -> p.id.equals(at(p.along + shift, p.up, p.side)))) return n;
            }
            return -1;
        }

        String picture() {
            var found = new ArrayList<String>();
            for (int a = 0; a <= HOPS + 1; a++) for (int h = -1; h <= 1; h++) for (int l = 0; l <= 1; l++) {
                String id = at(a, h, l);
                if (id.startsWith("Signals_")) found.add(id.substring(8) + " " + a + " " + h + " " + l);
            }
            return ahead + " " + found;
        }
    }

    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    FlyingMachineTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        // The two vertical ones cross into the next chunk section on their way.
        var flights = List.of(new Flight(x + 3, y, z + 4, EAST), new Flight(x + 28, y, z + 4, WEST),
            new Flight(x + 4, y, z + 12, SOUTH), new Flight(x + 28, y, z + 28, NORTH),
            new Flight(x + 13, y + 10, z + 14, UP), new Flight(x + 19, y + 20, z + 14, DOWN));
        test.step(4, () -> {
            for (var flight : flights) {
                for (var p : MACHINE) flight.put(p.along, p.up, p.side, p.id, flight.facing(p.facing));
                flight.put(HOPS + 2, 0, 0, "Rock_Bedrock", UP); // It would push a stone along.
            }
        });
        test.step(30, () -> {
            for (var flight : flights) {
                test.expect(flight.hops() == 0, "a flying machine waits to be started · " + flight.picture());
                flight.put(0, 2, 0, STONE, UP); // The rear observer sees this arrive.
            }
        });
        var log = new ArrayList<List<Integer>>();
        for (var ignored : flights) log.add(new ArrayList<>());
        for (int tick = 31; tick < 150; tick++) {
            test.step(tick, () -> {
                for (int i = 0; i < flights.size(); i++) log.get(i).add(flights.get(i).hops());
            });
        }
        test.step(150, () -> {
            for (int i = 0; i < flights.size(); i++) {
                var flight = flights.get(i);
                test.expect(flight.hops() == HOPS, "a flying machine crosses " + HOPS + " blocks and stops whole at a wall · " + flight.picture());
                test.expect(log.get(i).equals(log.getFirst()), "a flying machine keeps the same time heading " + flight.ahead);
            }
        });
        return 151;
    }
}
