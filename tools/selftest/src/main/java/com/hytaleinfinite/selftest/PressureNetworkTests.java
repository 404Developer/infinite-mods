package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.fluid.GlassSleeve;
import com.hytaleinfinite.kinetic.fluid.HosePlacement;
import com.hytaleinfinite.kinetic.fluid.HosePulley;
import com.hytaleinfinite.kinetic.fluid.HosePulleys;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** A pressure relay with a split after it, and a two-storey cistern under a stationary winch. */
final class PressureNetworkTests {
    private static final String TANK = "Kinetic_Fluid_Tank", MOTOR = "Kinetic_Creative_Motor";
    private static final String WATER = "Water_Source", STONE = "Rock_Stone";
    private static final Direction[] OUTLETS = {SOUTH, EAST, NORTH, WEST};
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private int before;
    private FluidPort oldPort;

    PressureNetworkTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(14, this::prime);
        test.step(18, this::unwinding);
        test.step(38, this::forward);
        test.step(44, () -> {
            test.expect(hose().depth() == 4, "a temporary stop holds the nozzle at the rim");
            drive(9, 6, 16, 0);
            drive(17, 5, 17, 0);
            drive(18, 5, 17, 0);
        });
        test.step(48, () -> put(9, 1, 17, "air", UP));
        test.step(50, this::sharedPool);
        test.step(52, this::fill);
        test.step(58, () -> {
            held("opposed pumps cannot pass pressure");
            checkWinches(0);
            reverse(20);
            filter();
            drive(16, 5, 19, -64);
        });
        test.step(70, () -> {
            held("the lava filter stops water between the two pumps");
            test.expect("Lava3".equals(state(10)), "a stopped filter still joins both glasses");
            filter();
            socket();
            drive(9, 6, 16, 256);
        });
        test.step(76, this::recover);
        test.step(82, () -> {
            held("a closed joint isolates both sides of the relay");
            test.expect("Pipe1".equals(state(12)) && "Pipe2".equals(state(13)),
                "closing the east socket retracts only the two facing ends");
            contacts(12, 2, 4, WEST);
            contacts(13, 2, 4, EAST);
            socket();
            drive(9, 6, 16, 0);
        });
        test.step(90, this::drain);
        test.step(102, () -> {
            test.expect(Instrument.at(world, x + 12, y + 2, z + 5).output() == 15,
                "the observer sees a real water transfer on a plain pipe");
            test.expect(feed() < before, "the reopened relay resumes automatically");
            before = feed();
            put(8, 2, 4, "air", UP);
            separate();
        });
        test.step(114, () -> {
            test.expect(Instrument.at(world, x + 12, y + 2, z + 5).output() == 0,
                "a disconnected pipe gives no activity at the smart observer");
            held("a broken sight glass interrupts the entire chain");
            put(8, 2, 4, FluidPipe.GLASS, EAST);
            isolate();
        });
        test.step(134, () -> {
            test.expect(feed() < before && flowing(EAST), "the repaired glass carries the original flow");
            InstrumentUse.adjust(world, x + 12, y + 2, z + 5, false,
                new com.hypixel.hytale.server.core.inventory.ItemStack("Infinite_Canister_Lava"), false);
            before = feed();
            reverse(4);
            reverse(20);
        });
        test.step(148, () -> {
            test.expect(feed() > before && flowing(WEST), "paired wrench changes send the same water back through the glass");
            test.expect(Instrument.at(world, x + 12, y + 2, z + 5).output() == 0,
                "a lava sample ignores water even when the pipe flows in reverse");
            visibleLine("Any", WEST);
            conserve();
            oldPort = port();
            put(9, 6, 17, "air", UP);
        });
        test.step(154, () -> test.expect(port() == null && oldPort.insert("Water", 1_000, false) == 0
            && oldPort.extract("Water", 1_000, false) == 0, "a detached hose handle cannot change either pool"));
        test.step(160, this::clear);
        return 168;
    }

    private void clear() {
        for (int i = 1; i <= 24; i++) {
            for (int j = 3; j <= 6; j++) {
                for (int h = 2; h <= 3; h++) Blocks.place(world, x + i, y + h, z + j, "air", UP);
            }
        }
        clearBasin(8, 12, 16, 19);
        clearBasin(16, 18, 17, 21);
        for (int n = 0; n < OUTLETS.length; n++) {
            int i = 3 + 5 * n;
            Direction face = OUTLETS[n];
            for (int h = 0; h <= 3; h++) Blocks.place(world, x + i, y + h, z + 10, "air", UP);
            Blocks.place(world, x + i - face.dx, y + 3, z + 10 - face.dz, "air", UP);
            Blocks.place(world, x + i + face.dx, y + 3, z + 10 + face.dz, "air", UP);
        }
    }

    private void clearBasin(int left, int right, int back, int front) {
        for (int i = left; i <= right; i++) {
            for (int j = back; j <= front; j++) {
                for (int h = 6; h >= 0; h--) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    if (Fluids.fluid(world, x + i, y + h, z + j) != null) liquid(i, h, j, null);
                }
            }
        }
    }

    private void put(int i, int h, int j, String id, Direction face) {
        test.place(x + i, y + h, z + j, id, face);
    }

    private void build() {
        put(1, 2, 4, TANK, UP);
        put(1, 3, 4, TANK, UP);
        for (int i = 2; i < 24; i++) {
            if (i == 4 || i == 20) {
                put(i, 2, 4, MechanicalPump.BLOCK, EAST);
                put(i, 2, 3, "Kinetic_Cogwheel", EAST);
                put(i - 1, 2, 3, MOTOR, EAST);
            } else {
                String pipe = switch (i) {
                    case 8, 9, 11, 15, 23 -> FluidPipe.GLASS;
                    case 10 -> FluidPipe.FILTERED;
                    case 14 -> FluidPipe.ENCASED;
                    default -> FluidPipe.BLOCK;
                };
                put(i, 2, 4, pipe, EAST);
            }
        }
        put(12, 2, 5, Instruments.OBSERVER, UP);
        put(24, 2, 4, "Circuitry_Fluid_Tank", UP);
        put(22, 2, 5, FluidPipe.GLASS, SOUTH);
        put(22, 2, 6, TANK, UP);
        // Four upright drums above a two-block drop. The last one has its coupling to the west.
        for (int n = 0; n < OUTLETS.length; n++) {
            int i = 3 + 5 * n;
            Direction face = OUTLETS[n];
            put(i, 0, 10, STONE, UP);
            put(i - face.dx, 3, 10 - face.dz, MOTOR, face);
            put(i + face.dx, 3, 10 + face.dz, FluidPipe.BLOCK, EAST);
            var turn = HosePlacement.align(world, new Vector3i(x + i, y + 3, z + 10));
            test.expect(turn != null && Blocks.place(world, x + i, y + 3, z + 10, HosePulley.BLOCK, turn),
                "align the drum with a " + face + " coupling");
        }
        for (int i = 8; i <= 12; i++) {
            for (int j = 16; j <= 19; j++) {
                put(i, 0, j, STONE, UP);
                if (i == 8 || i == 12 || j == 16 || j == 19) {
                    put(i, 1, j, STONE, UP);
                    put(i, 2, j, STONE, UP);
                }
            }
        }
        put(9, 1, 17, STONE, UP);
        put(9, 6, 16, MOTOR, SOUTH);
        put(9, 6, 17, HosePulley.BLOCK, UP);

        // Both hoses touch the same liquid. The receiver stops one cell above the sender.
        put(17, 0, 18, STONE, UP);
        put(18, 1, 18, STONE, UP);
        for (int i = 17; i <= 18; i++) {
            put(i, 5, 17, MOTOR, SOUTH);
            put(i, 5, 18, HosePulley.BLOCK, UP);
            put(i, 5, 19, FluidPipe.GLASS, SOUTH);
            put(i, 5, 21, FluidPipe.BLOCK, UP);
        }
        put(18, 5, 20, FluidPipe.GLASS, SOUTH);
        put(17, 5, 20, MechanicalPump.BLOCK, SOUTH);
        put(16, 5, 20, "Kinetic_Cogwheel", SOUTH);
        put(16, 5, 19, MOTOR, SOUTH);
    }

    private void drive(int i, int h, int j, int rpm) {
        test.expect(KineticSource.set(world, x + i, y + h, z + j, rpm), "pressure test drive at " + rpm + " RPM");
    }

    private void prime() {
        driveWinches(128);
        drive(3, 2, 3, -128);
        drive(19, 2, 3, -64);
        drive(9, 6, 16, 256);
        drive(17, 5, 17, 256);
        drive(18, 5, 17, 256);
        drive(16, 5, 19, 0);
        filter();
        var input = FluidLookup.find(world, x + 1, y + 3, z + 4, null);
        test.expect(input != null && input.insert("Water", 6_400, false) == 6_400, "prime the upper half of a shared tank");
        test.expect(!hose().basin() && HosePulleys.toggleBasin(world, x + 9, y + 6, z + 17) && hose().basin(),
            "a fresh winch starts in Nozzle mode and the wrench selects Basin mode");
    }

    private void filter() {
        test.expect(MechanicalPumps.cycleFilter(world, x + 10, y + 2, z + 4), "cycle the filter on the relay line");
    }

    private void socket() {
        test.expect(MechanicalPumps.toggle(world, x + 12, y + 2, z + 4, EAST), "wrench an intermediate socket");
    }

    private void reverse(int i) {
        test.expect(MechanicalPumps.reverse(world, x + i, y + 2, z + 4), "reverse pressure drive " + i);
    }

    private int stored(int i, int j) { return FluidLookup.find(world, x + i, y + 2, z + j, null).amount(); }
    private int feed() { return stored(1, 4); }

    private void conserve() {
        test.expect(feed() + stored(24, 4) + stored(22, 6) == 6_400, "relay and both tank families conserve every mB");
    }

    private boolean flowing(Direction direction) {
        return GlassSleeve.direction(world, x + 8, y + 2, z + 4) == direction
            && GlassSleeve.direction(world, x + 15, y + 2, z + 4) == direction;
    }

    private String state(int i) {
        return Blocks.state(world, x + i, y + 2, z + 4);
    }

    /** Inspect the engine's rotated boxes independently of the network's connectivity calculation. */
    private void contacts(int i, int h, int j, Direction... ends) {
        var type = Blocks.type(world, x + i, y + h, z + j);
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        var shape = boxes.get(Blocks.rotation(world, x + i, y + h, z + j).index());
        Box[] parts = shape.hasDetailBoxes() ? shape.getDetailBoxes() : new Box[] {shape.getBoundingBox()};
        int expected = 0, actual = 0;
        for (Direction end : ends) expected |= 1 << end.ordinal();
        for (Box part : parts) {
            for (Direction face : Direction.ALL) {
                int axis = face.axis();
                if (face.sign() < 0 ? part.min.get(axis) < .0001 : part.max.get(axis) > .9999) {
                    actual |= 1 << face.ordinal();
                }
            }
        }
        test.expect(actual == expected, "pipe at " + i + "/" + h + "/" + j + " reaches faces " + expected + ", saw " + actual);
    }

    private void visibleLine(String filter, Direction travel) {
        for (int i = 9; i <= 13; i++) contacts(i, 2, 4, WEST, EAST);
        test.expect(GlassSleeve.direction(world, x + 9, y + 2, z + 4) == travel
            && GlassSleeve.direction(world, x + 11, y + 2, z + 4) == travel,
            "the two glasses touching the filter carry water " + travel);
        test.expect((filter + "3").equals(state(10)) && "Pipe3".equals(state(12)) && "Pipe3".equals(state(13)),
            "east-facing filter and ordinary pipes use their local vertical ends");
        test.expect("Pipe3".equals(state(14)) && Blocks.type(world, x + 14, y + 2, z + 4)
            .getCustomModelTexture()[0].getTexture().endsWith("/Case3.png"), "case markings face the same two neighbors");
        contacts(22, 2, 4, WEST, EAST, SOUTH);
        contacts(22, 2, 5, NORTH, SOUTH);
    }

    private void driveWinches(int rpm) {
        for (int n = 0; n < OUTLETS.length; n++) {
            Direction face = OUTLETS[n];
            drive(3 + 5 * n - face.dx, 3, 10 - face.dz, rpm);
        }
    }

    private void unwinding() {
        for (int n = 0; n < OUTLETS.length; n++) {
            int i = 3 + 5 * n;
            var hose = HosePulley.at(world, x + i, y + 3, z + 10);
            float frame = BlockFrames.of(world).frame(x + i, y + 3, z + 10);
            test.expect(frame > 0 && frame < 16 && frame == Math.round(hose.depth() * 8),
                "the moving " + OUTLETS[n] + " drum and intake share a pose");
        }
    }

    private void checkWinches(int depth) {
        for (int n = 0; n < OUTLETS.length; n++) {
            int i = 3 + 5 * n;
            Direction face = OUTLETS[n];
            var hose = HosePulley.at(world, x + i, y + 3, z + 10);
            test.expect(hose.depth() == depth && BlockFrames.of(world).frame(x + i, y + 3, z + 10) == depth * 8,
                "the " + face + " intake holds at " + depth + " blocks below its drum");
            test.expect(FluidLookup.find(world, x + i, y + 3, z + 10, face) != null
                && FluidLookup.find(world, x + i, y + 3, z + 10, face.opposite()) == null,
                "the " + face + " coupling stays opposite its drive");
            contacts(i + face.dx, 3, 10 + face.dz, face.opposite(), face);
        }
    }

    private void forward() {
        visibleLine("Water", EAST);
        checkWinches(2);
        driveWinches(-128);
        var first = MechanicalPump.at(world, x + 4, y + 2, z + 4);
        var second = MechanicalPump.at(world, x + 20, y + 2, z + 4);
        test.expect(first.relaying() && second.relaying() && first.throughput() == 32 && second.throughput() == 32,
            "a 16-block relay is limited by the slower cog and charged once per pump");
        test.expect(stored(24, 4) > 0 && stored(24, 4) == stored(22, 6) && flowing(EAST),
            "both outlets share relay pressure and the glass points east");
        test.expect(Inspector.inspect(world, x + 4, y + 2, z + 4).stream().anyMatch(s -> s.contains("Relaying pressure")),
            "the Probe identifies a relay");
        conserve();
        before = feed();
        reverse(20);
    }

    private void held(String reason) {
        test.expect(feed() == before && GlassSleeve.at(world, x + 15, y + 2, z + 4) == null, reason);
        conserve();
    }

    private HosePulley hose() { return HosePulley.at(world, x + 9, y + 6, z + 17); }
    private FluidPort port() { return FluidLookup.find(world, x + 9, y + 6, z + 17, SOUTH); }

    private void liquid(int i, int h, int j, String id) {
        test.expect(Fluids.set(world, x + i, y + h, z + j, id, id == null ? 0 : 1), "prepare cistern cell " + i + "/" + h + "/" + j);
    }

    private int sources(int h) {
        int count = 0;
        for (int i = 9; i <= 11; i++) {
            for (int j = 17; j <= 18; j++) {
                var fluid = Fluids.fluid(world, x + i, y + h, z + j);
                if (fluid != null && WATER.equals(fluid.getId())) count++;
            }
        }
        return count;
    }

    private void fill() {
        var port = port();
        test.expect(port.insert("Water", 1_000, true) == 1_000 && sources(1) + sources(2) == 0,
            "a basin preview touches neither layer");
        test.expect(port.insert("Water", 999, false) == 999 && port.insert("Lava", 1, false) == 0,
            "a partial bucket waits for matching liquid");
        var copy = HosePulley.CODEC.decode(HosePulley.CODEC.encode(hose(), new ExtraInfo()), new ExtraInfo());
        test.expect(copy.basin() && copy.depth() == 4 && copy.buffered() == 999 && copy.clone().basin(),
            "basin mode, reach and paid contents survive codec and clone");
        liquid(11, 1, 18, "Lava_Source");
        test.expect(port.insert("Water", 1, false) == 0 && hose().buffered() == 999 && sources(1) == 0,
            "a foreign source invalidates the old survey before a pour");
        liquid(11, 1, 18, null);
        test.expect(port.insert("Water", 1, false) == 1 && sources(1) == 1 && sources(2) == 0,
            "the last mB fills the lowest reachable layer");
        for (int i = 1; i < 12; i++) {
            test.expect(port.insert("Water", 1_000, false) == 1_000 && sources(1) == Math.min(6, i + 1)
                && sources(2) == Math.max(0, i - 5), "connected fill pays for block " + (i + 1) + " bottom first");
        }
        test.expect(port.insert("Water", 1_000, false) == 0 && hose().buffered() == 0,
            "a full basin rejects overfill above the nozzle");
    }

    private void drain() {
        var port = port();
        test.expect(hose().depth() == 5 && port.extract("Water", 125, true) == 125 && sources(2) == 6,
            "a lowered nozzle previews finite water without consuming it");
        test.expect(port.extract("Water", 125, false) == 125 && sources(2) == 5 && sources(1) == 6
            && hose().buffered() == 875, "a fractional draw removes one upper source and retains the balance");
        test.expect(port.extract("Water", 875, false) == 875, "recover the exact remaining fraction");
        int total = 0;
        for (int i = 0; i < 5; i++) total += port.extract("Water", 1_000, false);
        test.expect(total == 5_000 && sources(1) == 6 && sources(2) == 0, "drain top down while keeping the nozzle wet");
    }

    private void separate() {
        for (int j = 17; j <= 18; j++) {
            liquid(10, 1, j, null);
            put(10, 1, j, STONE, UP);
        }
        test.expect(port().extract("Water", 1_000, false) == 0 && sources(1) == 4,
            "a cut across the planned drain path invalidates it immediately");
    }

    private void sharedPool() {
        put(18, 1, 18, "air", UP);
        liquid(17, 1, 18, "Lava_Source");
        liquid(18, 1, 18, "Lava_Source");
        var receiver = FluidLookup.find(world, x + 18, y + 5, z + 18, SOUTH);
        test.expect(receiver.insert("Lava", 999, false) == 999,
            "prepare a pour that depends on the sender's next liquid source");
    }

    private void recover() {
        drive(16, 5, 19, 0);
        var sender = HosePulley.at(world, x + 17, y + 5, z + 18);
        var receiver = HosePulley.at(world, x + 18, y + 5, z + 18);
        test.expect(sender.buffered() == 999 && receiver.buffered() == 1_000
            && Fluids.fluid(world, x + 18, y + 1, z + 18) == null
            && Fluids.fluid(world, x + 18, y + 2, z + 18) == null,
            "losing the support during a transfer keeps the paid bucket instead of spilling it");
        test.expect(receiver.extract("Lava", 1_000, false) == 1_000 && receiver.buffered() == 0,
            "the held bucket can be recovered from the receiving hose");
    }

    private void isolate() {
        var port = port();
        test.expect(port.extract("Water", 1_000, false) == 1_000 && port.extract("Water", 1_000, false) == 1_000
            && port.extract("Water", 1, false) == 0 && sources(1) == 2, "only the two nozzle-side sources can be taken");
    }
}
