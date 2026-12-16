package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.ReactorLinks;
import com.hytaleinfinite.circuitry.energy.ReactorLinks.Kind;
import com.hytaleinfinite.circuitry.reactor.Reactors;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.FluidValves;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.signals.TubeInteraction;
import java.util.HashMap;
import java.util.Map;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.energy.ReactorLinks.Kind.*;

/** A west-facing four-layer tower and a separate reclaimer, both empty for the entire test. */
final class ReactorPortTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Map<Socket, Kind> expected = new HashMap<>();

    private record Socket(int dx, int dy, int dz, Direction face) {
        Socket end() {
            return new Socket(dx + face.dx, dy + face.dy, dz + face.dz, face.opposite());
        }

        BlockHit hit() {
            return new BlockHit(face, .45 * face.dx, .45 * face.dy, .45 * face.dz);
        }
    }

    private static final Socket LOW = new Socket(11, 3, 9, EAST);
    private static final Socket HIGH = new Socket(11, 6, 9, EAST);
    private static final Socket WATER = new Socket(9, 4, 9, NORTH);
    private static final Socket STEAM = new Socket(11, 3, 10, DOWN);
    private static final Socket FEED = new Socket(10, 4, 9, NORTH);
    private static final Socket TUBE = new Socket(9, 3, 10, WEST);
    private static final Socket FILTER = new Socket(11, 3, 11, EAST);
    private static final Socket GLASS = new Socket(11, 5, 10, EAST);
    private static final Socket VALVE = new Socket(9, 5, 9, WEST);
    private static final Socket CAP = new Socket(10, 6, 10, UP);

    ReactorPortTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::place);
        test.step(12, this::fit);
        test.step(22, () -> check(CAP, "fitting"));
        test.step(130, this::connect);
        test.step(165, () -> verify("idle"));
        test.step(170, () -> adjust(true));
        test.step(202, () -> verify("isolated"));
        test.step(206, () -> adjust(false));
        test.step(238, () -> verify("restored"));
        test.step(242, this::replace);
        test.step(274, () -> verify("replaced"));
        test.step(280, this::clear);
        return 281;
    }

    private void clear() {
        for (int dx = 8; dx <= 19; dx++) {
            for (int dz = 8; dz <= 13; dz++) {
                for (int dy = 7; dy >= 2; dy--) {
                    if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void place() {
        for (var rotation : RotationTuple.VALUES) {
            if (Blocks.rotate(rotation, 0, 1, 0).y != 1 || Blocks.rotate(rotation, 0, 0, 1).x != -1) continue;
            for (int dy = 3; dy <= 6; dy++) {
                var id = dy == 3 ? Reactors.REACTOR : Reactors.RING;
                test.expect(Blocks.place(world, x + 9, y + dy, z + 10, id, rotation), "face layer " + dy + " west");
            }
            break;
        }
        test.place(x + 18, y + 4, z + 10, Reactors.RECLAIMER, UP);
    }

    private void fit() {
        for (int dy = 3; dy <= 6; dy++) {
            var missing = Assemblies.of(world).missing(x + 9, y + dy, z + 10);
            test.expect(missing.size() == 8, "fit all eight sockets on rotated layer " + dy);
            for (var spot : missing) {
                long pos = spot.pos();
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), spot.part(), UP);
            }
        }
        // Fit this line before the cap has a usable fluid port.
        attach(CAP, FluidPipe.GLASS, UP, NONE);
    }

    private void attach(Socket socket, String id, Direction axis, Kind kind) {
        var end = socket.end();
        test.place(x + end.dx, y + end.dy, z + end.dz, id, axis);
        expected.put(socket, kind);
    }

    private void connect() {
        expected.put(CAP, FLUID);
        check(CAP, "pre-existing glass line");
        attach(LOW, "Circuitry_Cable", UP, POWER);
        attach(HIGH, "Circuitry_Advanced_Cable", UP, POWER);
        attach(WATER, "Circuitry_Fluid_Pipe", UP, FLUID);
        attach(STEAM, "Circuitry_Fluid_Pipe", UP, FLUID);
        attach(FEED, "Circuitry_Item_Pipe", UP, ITEM);
        attach(TUBE, "Signals_Item_Tube_Red", UP, ITEM);
        attach(FILTER, "Signals_Filter_Tube", UP, NONE);
        attach(GLASS, FluidPipe.GLASS, WEST, FLUID);
        attach(new Socket(11, 5, 9, EAST), FluidPipe.GLASS, UP, NONE);
        attach(new Socket(10, 5, 11, SOUTH), FluidPipe.ENCASED, UP, FLUID);
        attach(new Socket(9, 6, 10, WEST), FluidPipe.FILTERED, UP, FLUID);
        attach(new Socket(11, 6, 11, SOUTH), FluidPipe.BLOCK, UP, FLUID);
        attach(new Socket(11, 4, 11, SOUTH), MechanicalPump.BLOCK, SOUTH, FLUID);
        var valve = VALVE.end();
        test.expect(Blocks.place(world, x + valve.dx, y + valve.dy, z + valve.dz, FluidValves.BLOCK,
            RotationTuple.NONE), "mount a closed valve along the west pipe axis");
        expected.put(VALVE, FLUID);

        // An ordinary machine or tank must not expose a coupling even with a line behind it.
        attach(new Socket(9, 4, 11, SOUTH), "Circuitry_Battery", UP, NONE);
        test.place(x + 9, y + 4, z + 13, "Circuitry_Cable", UP);
        attach(new Socket(10, 6, 9, NORTH), "Circuitry_Fluid_Tank", UP, NONE);
        attach(new Socket(18, 4, 10, WEST), "Circuitry_Ultimate_Cable", UP, POWER);
        attach(new Socket(18, 4, 10, DOWN), "Circuitry_Item_Pipe", UP, ITEM);
        attach(new Socket(18, 4, 10, EAST), "Signals_Loading_Tube", WEST, ITEM);
        attach(new Socket(18, 4, 10, NORTH), "Signals_Distributor", UP, ITEM);
        attach(new Socket(18, 4, 10, UP), "Circuitry_Fluid_Pipe", UP, NONE);
        attach(new Socket(18, 4, 10, SOUTH), FluidPipe.BLOCK, UP, NONE);
    }

    private String pipe(Socket p) {
        return PipeInteraction.adjust(world, x + p.dx, y + p.dy, z + p.dz, p.hit());
    }

    private String tube(Socket p) {
        return TubeInteraction.adjust(world, x + p.dx, y + p.dy, z + p.dz, p.hit());
    }

    private void adjust(boolean close) {
        var power = close ? HIGH : LOW.end();
        var mode = WrenchInteraction.use(world, x + power.dx, y + power.dy, z + power.dz, power.hit());
        test.expect(mode == (close ? SideMode.OFF : SideMode.EXPORT), "change east power from either end");
        expected.put(LOW, close ? NONE : POWER);
        expected.put(HIGH, close ? NONE : POWER);
        if (close) {
            test.expect("circuitry.fluidRouting.pull".equals(pipe(STEAM.end())), "set the underside to extract");
            check(STEAM, "an extractor keeps its connection");
        }
        String closed = "circuitry.routing.closed";
        test.expect((close ? closed : "circuitry.fluidRouting.pull").equals(pipe(STEAM)), "set steam routing");
        test.expect((close ? closed : "circuitry.fluidRouting.deliver").equals(pipe(close ? WATER : WATER.end())),
            "set water routing on the exact north frame");
        test.expect((close ? closed : "circuitry.routing.deliver").equals(pipe(close ? FEED : FEED.end())),
            "set item routing on the next frame");
        expected.put(STEAM, close ? NONE : FLUID);
        expected.put(WATER, close ? NONE : FLUID);
        expected.put(FEED, close ? NONE : ITEM);

        var glass = GLASS.end();
        test.expect(MechanicalPumps.toggle(world, x + glass.dx, y + glass.dy, z + glass.dz, EAST),
            "toggle the far end of the glass line");
        check(GLASS, "the far glass cap is independent");
        test.expect(MechanicalPumps.toggle(world, x + glass.dx, y + glass.dy, z + glass.dz, WEST),
            "toggle the glass end touching the ring");
        expected.put(GLASS, close ? NONE : FLUID);
        var valve = VALVE.end();
        test.expect(FluidValves.turn(world, x + valve.dx, y + valve.dy, z + valve.dz), "turn the valve axis");
        expected.put(VALVE, close ? NONE : FLUID);
        test.expect((close ? "signals.tube.closed" : "signals.tube.open").equals(tube(TUBE.end())),
            "toggle the colored tube at the west controller");
        expected.put(TUBE, close ? NONE : ITEM);
        var filter = FILTER.end();
        test.expect("signals.tube.aim".equals(tube(new Socket(filter.dx, filter.dy, filter.dz, close ? WEST : UP))),
            "aim a filter tube along or across its socket");
        expected.put(FILTER, close ? ITEM : NONE);

        // Detection follows the wrench immediately, even while the old pose is still visible.
        expected.forEach((p, kind) -> test.expect(ReactorLinks.at(world, x + p.dx, y + p.dy, z + p.dz, p.face) == kind,
            "live connection after wrench at " + p + " should be " + kind));
    }

    private void replace() {
        attach(GLASS, "Circuitry_Item_Pipe", UP, ITEM);
        attach(CAP, "air", UP, NONE);
        attach(LOW, "Rock_Stone", UP, NONE);
    }

    private void verify(String phase) {
        var plant = Reactors.at(world, x + 9, y + 3, z + 10);
        test.expect(plant != null && plant.layers() == 4 && plant.getAmount() == 0,
            phase + " tower remains idle with four joined layers");
        for (int dx = 9; dx <= 11; dx++) {
            for (int dz = 9; dz <= 11; dz++) {
                for (int dy = 3; dy <= 6; dy++) {
                    for (var face : Direction.ALL) {
                        if (face.dy == 0 ? (dx - 10) * face.dx + (dz - 10) * face.dz != 1
                                : dy != (face == UP ? 6 : 3)) continue;
                        check(new Socket(dx, dy, dz, face), phase);
                    }
                }
            }
        }
        for (var face : Direction.ALL) check(new Socket(18, 4, 10, face), phase);
        check(new Socket(9, 4, 12, SOUTH), phase + " unrelated battery");
    }

    private void check(Socket p, String phase) {
        int bx = x + p.dx, by = y + p.dy, bz = z + p.dz;
        Kind want = expected.getOrDefault(p, NONE);
        Kind actual = ReactorLinks.at(world, bx, by, bz, p.face);
        boolean shown = Reactors.connector(world, bx, by, bz, p.face);
        test.expect(actual == want && shown == (want != NONE),
            phase + " " + p + " expected " + want + ", found " + actual + ", visible " + shown);
    }
}
