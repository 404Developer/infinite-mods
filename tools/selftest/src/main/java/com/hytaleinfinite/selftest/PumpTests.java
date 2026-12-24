package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import java.util.UUID;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.interaction.MachinePermissions.Decision.DENY;
import static com.hytaleinfinite.api.interaction.MachinePermissions.Decision.PASS;
import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Inspect actual terrain and pipe output, including changes between survey and extraction. */
final class PumpTests {
    private static final String PUMP = "Circuitry_Fluid_Pump";
    private static final String OIL = "Circuitry_Oil_Sand";
    private static final String SAND = "Soil_Sand";
    private static final String TAR = "Tar_Void_Source";
    private static final String CURRENT = "Tar_Void";
    // Both native tar sources spread ordinary Tar. Only Tar_Source sustains a Tar current.
    private static final String POOL_SOURCE = "Tar_Source";
    private static final String POOL_FLOW = "Tar";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private boolean denyIntake = true;
    private boolean denyRoute;
    private MachinePermissions.Registration claim;

    PumpTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void schedule() {
        int second = world.getTps();
        test.step(0, this::clear);
        test.step(3, this::place);
        test.step(10, this::charge);
        test.step(10 + second, this::first);
        test.step(10 + 3 * second, this::branches);
        test.step(10 + 5 * second, this::full);
        test.step(10 + 6 * second, this::partial);
        test.step(10 + 7 * second, this::finish);
        if ("industry".equals(System.getProperty("infinite.test"))) {
            // Give both shafts a floor so a dry intake cannot continue into generated water below this yard.
            test.step(1, () -> {
                for (int dx = 1; dx <= 5; dx++) Blocks.place(world, x + dx, y + 2, z + 24, "Rock_Stone", UP);
            });
            new LavaPumpTests(test, world, x + 1, y + 4, z + 24).schedule(45);
            test.step(194, () -> {
                for (int dx = 1; dx <= 5; dx++) Blocks.place(world, x + dx, y + 2, z + 24, "air", UP);
            });
            new IntakeTests(test, world, x + 16, y - 1, z + 24).schedule();
            test.step(6, this::lake);
            test.step(16 + 3 * second, () -> {
                sixFaces(x + 8, OIL, "CrudeOil");
                sixFaces(x + 14, "Lava_Source", "Lava");
                sixFaces(x + 20, TAR, CURRENT);
            });
        }
    }

    private void clear() {
        for (int row : new int[]{0, 1, 4, 7, 10, 13, 16, 19, 22}) {
            for (int dx = 0; dx <= (row == 4 ? 16 : 4); dx++) for (int dy = -1; dy <= 1; dy++) {
                Blocks.place(world, x + dx, y + dy, z + row, "air", UP);
                Fluids.set(world, x + dx, y + dy, z + row, null, 0);
            }
        }
    }

    private FluidPump pump(int row) { return FluidPump.at(world, x, y + 1, z + row); }
    private FluidPort out(int row) { return FluidLookup.find(world, x, y + 1, z + row, UP); }
    private boolean block(int dx, int dy, int dz, String id) {
        var actual = Blocks.type(world, x + dx, y + dy, z + dz);
        return actual != null && id.equals(actual.getId());
    }

    private void place() {
        for (int row : new int[]{0, 4, 7, 10, 13, 16}) {
            test.place(x, y + 1, z + row, PUMP, UP);
            if (row == 13) continue;
            for (int dx = 0; dx <= (row == 4 ? 16 : row == 0 ? 1 : 4); dx++) test.place(x + dx, y, z + row, OIL, UP);
        }
        test.place(x + 1, y + 1, z, OIL, UP);
        test.place(x + 1, y - 1, z, OIL, UP);
        test.place(x + 1, y - 1, z + 1, OIL, UP);
        test.place(x + 2, y, z + 1, OIL, UP); // Touches only at edges.
        test.place(x + 4, y, z, OIL, UP);
        for (int dx = 0; dx < 4; dx++) Fluids.set(world, x + dx, y, z + 13, dx == 2 ? "Tar_Source" : TAR, 1);
        Fluids.set(world, x + 1, y - 1, z + 13, TAR, 1);
        for (int row : new int[]{19, 22}) {
            test.place(x, y + 1, z + row, PUMP, UP);
            test.expect(Fluids.set(world, x, y, z + row, CURRENT, 4)
                    && Fluids.set(world, x + 1, y, z + row, CURRENT, 1),
                "place a finite current directly under the intake at row " + row);
        }
        Fluids.set(world, x + 1, y - 1, z + 19, CURRENT, 2);
        for (int dx = 2; dx <= 3; dx++) Fluids.set(world, x + dx, y - 1, z + 19, TAR, 1);
        // A different liquid and a matching source beyond it cannot supply this flow.
        Fluids.set(world, x + 2, y, z + 22, "Tar_Source", 1);
        Fluids.set(world, x + 3, y, z + 22, TAR, 1);
        claim = MachinePermissions.register(c -> {
            if (c.world() == world && PUMP.equals(c.action()) && c.kind() == MachinePermissions.Kind.USE
                    && c.y() == y && c.x() == x + 1 && c.z() == z + 19 && denyIntake) return DENY;
            if (c.world() != world || !PUMP.equals(c.action()) || c.y() != y
                    || c.kind() != MachinePermissions.Kind.BREAK || !"CrudeOil".equals(c.product())) return PASS;
            if (c.z() == z + 7 && (c.x() == x && denyIntake || c.x() == x + 2)) return DENY;
            return c.z() == z + 16 && c.x() == x + 1 && denyRoute ? DENY : PASS;
        });
    }

    private void charge(int row, int energy) {
        int remaining = energy;
        while (remaining > 0) {
            long taken = pump(row).insert(remaining, false);
            if (taken == 0) break;
            remaining -= (int) taken;
        }
        test.expect(remaining == 0, "charge fluid pump at row " + row);
    }

    private void charge() {
        charge(0, 1023);
        charge(4, 17 * 512);
        charge(7, 5 * 512);
        charge(10, 512);
        charge(13, 4 * 512);
        charge(16, 512);
        charge(19, 1024);
        charge(22, 1024);
    }

    private void first() {
        test.expect(block(1, -1, 1, SAND) && block(0, 0, 0, OIL) && out(0).amount() == 1000
            && "CrudeOil".equals(out(0).fluid()) && pump(0).getAmount() == 511,
            "one paid stroke follows down and across, leaving the intake and 511 E for a later stroke");
        charge(0, 4 * 512 - 511);
        test.expect(out(7).amount() == 0 && pump(7).getAmount() == 5 * 512
            && block(0, 0, 7, OIL) && block(4, 0, 7, OIL), "a denied intake cannot reach out into an oil deposit");
        test.expect(out(19).amount() == 0 && pump(19).getAmount() == 1024
                && Fluids.isSource(Fluids.fluid(world, x + 3, y - 1, z + 19)),
            "a denied current blocks access to the finite sources beyond it");
        test.expect(out(22).amount() == 0 && pump(22).getAmount() == 1024
                && Fluids.level(world, x, y, z + 22) == 4 && Fluids.isSource(Fluids.fluid(world, x + 3, y, z + 22)),
            "flow alone yields no bucket and cannot cross a different liquid to find a source");
        var external = new FluidStore(17_000);
        external.set("Water", 17_000);
        var below = FluidLookup.find(world, x, y + 1, z + 22, DOWN);
        test.expect(below.canInsert() && below.canExtract() && below.insert("Water", 17_000, true) == 16_000
                && below.amount() == 0 && FluidLookup.move(external, below, 17_000) == 16_000
                && external.amount() == 1_000 && out(22).amount() == 16_000
                && out(22).extract("Water", 15_000, false) == 15_000 && FluidLookup.move(below, out(22), 1_000) == 0
                && below.insert(CURRENT, 1_000, false) == 0 && below.amount() == 1_000,
            "all pump faces share a single externally fillable tank without mixing, overfill or self-transfer");
        Fluids.set(world, x + 1, y, z + 22, TAR, 1);
        denyIntake = false;
        test.expect(block(4, 0, 10, SAND) && block(4, 0, 16, SAND), "survey both veins before a route changes");
        test.place(x + 1, y, z + 10, "air", UP);
        denyRoute = true;
        charge(10, 4 * 512);
        charge(16, 4 * 512);
    }

    private void branches() {
        try {
            test.expect(out(19).amount() == 2_000 && pump(19).getAmount() == 0 && CURRENT.equals(out(19).fluid())
                    && Fluids.fluid(world, x + 2, y - 1, z + 19) == null && Fluids.fluid(world, x + 3, y - 1, z + 19) == null
                    && Fluids.level(world, x, y, z + 19) == 4 && Fluids.level(world, x + 1, y - 1, z + 19) == 2,
                "a released claim allows horizontal and vertical flow traversal and charges only two real sources");
            test.expect(pump(22).getAmount() == 1_024 && Fluids.isSource(Fluids.fluid(world, x + 1, y, z + 22))
                    && out(22).extract("Water", 2_000, false) == 1_000,
                "an externally filled reservoir prevents a different source being spent");
            test.expect(block(0, 0, 0, SAND) && block(1, 0, 0, SAND) && block(1, 1, 0, SAND) && block(1, -1, 0, SAND)
                && block(2, 0, 1, OIL) && block(4, 0, 0, OIL) && pump(0).getAmount() == 0
                && out(0).extract("CrudeOil", 6000, false) == 5000, "one stationary pump drains five joined cells and skips diagonal and separate deposits");
            test.expect(out(7).amount() == 2000 && pump(7).getAmount() == 3 * 512 && block(0, 0, 7, SAND)
                && block(1, 0, 7, SAND) && block(2, 0, 7, OIL) && block(4, 0, 7, OIL),
                "a protected middle cell blocks traversal and only permitted sources cost energy");
            for (int row : new int[]{10, 16}) test.expect(out(row).amount() == 2000 && pump(row).getAmount() == 3 * 512
                && block(0, 0, row, SAND) && block(2, 0, row, OIL) && block(3, 0, row, OIL),
                "a " + (row == 10 ? "cut" : "new claim") + " invalidates the saved route before the next remote drain");
            test.expect(block(1, 0, 16, OIL), "no oil was taken from the newly protected route");
            test.expect(out(13).amount() == 3000 && "Tar_Void".equals(out(13).fluid()) && pump(13).getAmount() == 512
                && Fluids.fluid(world, x, y, z + 13) == null && Fluids.fluid(world, x + 1, y - 1, z + 13) == null
                && "Tar_Source".equals(Fluids.fluid(world, x + 2, y, z + 13).getId())
                && TAR.equals(Fluids.fluid(world, x + 3, y, z + 13).getId()),
                "drain connected finite world sources by exact liquid ID without crossing another tar variety");
        } finally {
            claim.close();
        }
    }

    private void full() {
        test.expect(out(22).amount() == 1_000 && pump(22).getAmount() == 512 && CURRENT.equals(out(22).fluid())
                && Fluids.fluid(world, x + 1, y, z + 22) == null && out(22).insert(CURRENT, 14_001, false) == 14_001,
            "draining the external fill resumes the connected source and accepts a matching top-up");
        Fluids.set(world, x + 1, y, z + 22, TAR, 1);
        var saved = FluidPump.CODEC.decode(FluidPump.CODEC.encode(pump(4), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.getAmount() == 512 && saved.fluidPort(null).amount() == 16000
            && "CrudeOil".equals(saved.fluidPort(null).fluid()) && block(1, 0, 4, SAND) && block(0, 0, 4, OIL),
            "saving a full oil pump preserves the charge, type and amount, leaving the anchor unspent");
        test.expect(out(4).extract("CrudeOil", 999, false) == 999, "draw just under a bucket");
    }

    private void partial() {
        test.expect(out(22).amount() == 15_001 && pump(22).getAmount() == 512
                && Fluids.isSource(Fluids.fluid(world, x + 1, y, z + 22))
                && out(22).extract(CURRENT, 1, false) == 1,
            "a flowing connection needs room for the full source even after an external top-up");
        test.expect(block(0, 0, 4, OIL) && pump(4).getAmount() == 512 && out(4).amount() == 15001
            && out(4).extract("CrudeOil", 1, false) == 1, "999 mB of space cannot consume a source");
    }

    private void finish() {
        test.expect(out(22).amount() == 16_000 && pump(22).getAmount() == 0
                && Fluids.fluid(world, x + 1, y, z + 22) == null && Fluids.level(world, x, y, z + 22) == 4
                && Fluids.isSource(Fluids.fluid(world, x + 3, y, z + 22)),
            "the newly connected source fills the last bucket without consuming or mixing flowing cells");
        test.expect(block(0, 0, 4, SAND) && pump(4).getAmount() == 0 && out(4).extract("CrudeOil", 17000, false) == 16000,
            "the last source resumes automatically once a whole bucket fits");
        clear();
    }

    private void lake() {
        int ix = x + 6, iy = y + 2, iz = z + 3;
        Blocks.place(world, ix, iy + 1, iz, "air", UP);
        for (int dx = 0; dx < 20; dx++) for (int dz = 0; dz < 20; dz++) {
            Fluids.set(world, ix + dx, iy, iz + dz, TAR, 1);
        }
        test.place(ix, iy + 1, iz, PUMP, UP);
        test.later(5, () -> {
            var pump = FluidPump.at(world, ix, iy + 1, iz);
            pump.insert(512, false);
            test.when(() -> Inspector.inspect(world, ix, iy + 1, iz).stream().anyMatch(t -> t.contains("Finding connected")),
                world.getTps(), () -> test.expect(pump.getAmount() == 512 && pump.fluidPort(null).amount() == 0,
                    "a 400-cell pool takes more than one survey stroke without debiting power early"));
            test.later(2 * world.getTps(), () -> {
                int count = 0;
                for (int dx = 0; dx < 20; dx++) for (int dz = 0; dz < 20; dz++) {
                    if (Fluids.isSource(Fluids.fluid(world, ix + dx, iy, iz + dz))) count++;
                }
                test.expect(count == 399 && pump.fluidPort(null).amount() == 1000 && pump.getAmount() == 0
                    && Fluids.fluid(world, ix + 19, iy, iz + 19) == null, "the next survey stroke reaches past the first page of cells");
                Blocks.place(world, ix, iy + 1, iz, "air", UP);
                for (int dx = 0; dx < 20; dx++) for (int dz = 0; dz < 20; dz++) {
                    Fluids.set(world, ix + dx, iy, iz + dz, null, 0);
                }
            });
        });
    }

    /** Drain a junction with four horizontal branches, one down and an uphill turn at the east end. */
    private void sixFaces(int cx, String source, String liquid) {
        int cy = y + 3, cz = z + 16;
        int[][] cells = {{0, 0, 0}, {0, 0, -1}, {1, 0, 0}, {0, 0, 1}, {-1, 0, 0}, {0, -1, 0}, {1, 1, 0}};
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            Blocks.place(world, cx + dx, cy + dy, cz + dz, "air", UP);
            Fluids.set(world, cx + dx, cy + dy, cz + dz, null, 0);
        }
        for (var cell : cells) {
            int bx = cx + cell[0], by = cy + cell[1], bz = cz + cell[2];
            if (OIL.equals(source)) test.place(bx, by, bz, OIL, UP);
            else test.expect(Fluids.set(world, bx, by, bz, source, 1), "set a connected " + source + " branch");
        }
        test.place(cx, cy + 1, cz, PUMP, UP);
        test.later(5, () -> {
            var pump = FluidPump.at(world, cx, cy + 1, cz);
            for (int i = 0; i < 8; i++) pump.insert(512, false);
            test.expect(pump.getAmount() == 4096, "provide eight strokes for seven " + liquid + " cells");
            test.later(3 * world.getTps(), () -> {
                var tank = pump.fluidPort(UP);
                int drained = 0;
                for (var cell : cells) {
                    int bx = cx + cell[0], by = cy + cell[1], bz = cz + cell[2];
                    if (OIL.equals(source) ? SAND.equals(Blocks.type(world, bx, by, bz).getId())
                        : !Fluids.isSource(Fluids.fluid(world, bx, by, bz))) drained++;
                }
                test.expect(FluidPump.at(world, cx, cy + 1, cz) == pump && drained == cells.length
                        && pump.getAmount() == 512 && liquid.equals(tank.fluid()) && tank.amount() == 7000,
                    "one stationary " + liquid + " pump exhausts all six directions once and saves the eighth charge ("
                        + drained + " cells, " + pump.getAmount() + " E, " + tank.amount() + " mB)");
                Blocks.place(world, cx, cy + 1, cz, "air", UP);
                for (var cell : cells) {
                    int bx = cx + cell[0], by = cy + cell[1], bz = cz + cell[2];
                    Blocks.place(world, bx, by, bz, "air", UP);
                    Fluids.set(world, bx, by, bz, null, 0);
                }
            });
        });
    }

    /** Exercise the real builder identity and both cancellable terrain hooks. */
    void live(PretendPlayer visitor) {
        if (!test.expect(visitor.hasJoined(), "connect a pump builder")) return;
        owned(visitor.ref(), false);
    }

    /** Native flow may refill an emptied cell. Only a still source can pay another bucket. */
    private boolean tarRoute(boolean intact) {
        var near = Fluids.fluid(world, x, y, z + 22);
        var middle = Fluids.fluid(world, x + 1, y, z + 22);
        var far = Fluids.fluid(world, x + 2, y, z + 22);
        return Fluids.isSource(near) && POOL_SOURCE.equals(near.getId()) && !Fluids.isSource(middle)
            && (intact ? middle != null && POOL_FLOW.equals(middle.getId()) && Fluids.isSource(far) && POOL_SOURCE.equals(far.getId())
                       : !Fluids.isSource(far));
    }

    private boolean paidOnce(int row, String liquid) {
        return pump(row).getAmount() == 0 && out(row).amount() == 1_000 && liquid.equals(out(row).fluid());
    }

    private void owned(PlayerRef placer, boolean offline) {
        var id = placer.getUuid();
        String mode = offline ? "offline" : "live";
        for (int row : new int[]{19, 22}) {
            var at = new Vector3i(x, y + 1, z + row);
            // Native placement wakes nearby fluid and falling-block updates. Keep the source row contained.
            for (int dx = 0; dx < 3; dx++) {
                test.place(x + dx, y - 1, z + row, "Rock_Stone", UP);
                if (row == 22) for (int dz : new int[]{-1, 1}) Blocks.place(world, x + dx, y, z + row + dz, "Rock_Stone", UP);
            }
            if (row == 22) {
                for (int dx : new int[]{-1, 3}) Blocks.place(world, x + dx, y, z + row, "Rock_Stone", UP);
                // The pump covers the intake. Cap the other two cells so water cannot cut the tar route from above.
                for (int dx = 1; dx <= 2; dx++) test.place(x + dx, y + 1, z + row, "Rock_Stone", UP);
            }
            if (row == 19) for (int dx = 0; dx < 3; dx++) test.place(x + dx, y, z + row, OIL, UP);
            test.expect(PretendPlayer.place(placer, new ItemStack(PUMP), at, RotationTuple.NONE),
                "place a pump with a recorded " + mode + " identity");
        }
        test.later(6, () -> {
            // Supply the test pool after the installation has triggered its neighbour updates.
            for (int dx = 0; dx < 3; dx++) {
                String liquid = dx == 1 ? POOL_FLOW : POOL_SOURCE;
                test.expect(Fluids.set(world, x + dx, y, z + 22, liquid, dx == 1 ? 7 : 1)
                        && liquid.equals(Fluids.fluid(world, x + dx, y, z + 22).getId()),
                    "prepare the " + mode + " pump route at " + dx);
                Blocks.section(world, x + dx, y, z + 22).setTicking(x + dx, y, z + 22, true);
            }
            var guard = BreakGuard.protect(world, new Vector3i(x + 1, y, z + 19));
            CanisterTests.FORBID.set(new Vector3i(x + 2, y, z + 22));
            charge(19, 512);
            charge(22, 512);
            test.later(world.getTps(), () -> {
                try (guard) {
                    var saved = FluidPump.CODEC.decode(FluidPump.CODEC.encode(pump(19), new ExtraInfo()), new ExtraInfo());
                    var data = FluidPump.CODEC.encode(saved.clone(), new ExtraInfo()).asDocument();
                    test.expect(guard.denied() > 0 && id.equals(guard.actor())
                        && id.toString().equals(data.getString("Builder").getValue())
                        && pump(19).getAmount() == 512 && out(19).amount() == 0
                        && block(0, 0, 19, OIL) && block(1, 0, 19, OIL) && block(2, 0, 19, OIL),
                        "a break veto protects the route with the saved " + mode + " builder identity");
                    test.expect(pump(22).getAmount() == 512 && out(22).amount() == 0 && tarRoute(true)
                            && Inspector.inspect(world, x, y + 1, z + 22).contains("Access to this source is denied"),
                        "a use veto protects both liquid sources with the " + mode + " builder");
                } finally {
                    CanisterTests.FORBID.remove();
                }
                test.when(() -> out(22).amount() > 0, world.getTps() - 1, () ->
                    test.expect(tarRoute(false) && paidOnce(22, POOL_FLOW),
                        "the first paid " + mode + " stroke drains the far source and leaves the intake source"));
                test.later(world.getTps(), () -> {
                    test.expect(block(0, 0, 19, OIL) && block(1, 0, 19, OIL) && block(2, 0, 19, SAND)
                            && paidOnce(19, "CrudeOil"),
                        "lifting break protection spends one " + mode + " stroke on only the far oil sand");
                    test.expect(tarRoute(false) && paidOnce(22, POOL_FLOW),
                        "lifting use protection spends one " + mode + " stroke on only the far tar source");
                    clear();
                    for (int dx = 0; dx < 3; dx++) for (int dz : new int[]{21, 23})
                        Blocks.place(world, x + dx, y, z + dz, "air", UP);
                    Blocks.place(world, x - 1, y, z + 22, "air", UP);
                    if (!offline) test.later(3, () -> {
                        // The builder identity is gone before the first pump tick.
                        UUID absent = new UUID(0x5011, 0x4d);
                        test.expect(MachineActor.consult(world, absent, "Test pump builder", actor -> {
                            owned(actor, true);
                            return true;
                        }), "set up unattended pumps without a network session");
                    });
                });
            });
        });
    }
}
