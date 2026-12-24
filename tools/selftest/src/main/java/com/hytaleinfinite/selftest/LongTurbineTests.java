package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.SteamTurbine;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import java.util.Arrays;

import static com.hytaleinfinite.api.world.Direction.*;

/** A single mid-shaft inlet drives twenty rotors in each direction across a chunk boundary. */
record LongTurbineTests(SelfTest test, World world, int x, int y, int z) {
    private static final int COUNT = 41;
    private static final int MID = COUNT / 2;

    int schedule() {
        int ready = 6 * world.getTps() + 22;
        test.step(0, this::clear);
        test.step(5, this::place);
        test.step(12, this::frame);
        test.step(ready, this::supply);
        test.step(ready + 1, this::pressure);
        test.step(ready + 2, this::budgets);
        test.step(ready + 2, () -> rotor(MID).setSingleTank(true));
        test.step(ready + 3, this::surplus);
        test.step(ready + 7, () -> test.expect(rotor(COUNT - 1).steam().insert("Steam", 5600, false) == 5600
            && rotor(0).steam().insert("Steam", 4000, true) == 2400, "one inlet now caps all 41 rotors at one tank"));
        test.step(ready + 8, this::singleTank);
        test.step(ready + 10, () -> test.expect(rotor(0).steam().capacity() == COUNT * 8000,
            "unsetting the midpoint override restores pooled chambers without replacing any rotor"));
        test.step(ready + 14, () -> test.place(x + MID, y + 1, z - 1, "air", UP));
        test.step(ready + 18, this::split);
        test.step(ready + 23, this::clear);
        return ready + 24;
    }

    private void clear() {
        for (int dx = 0; dx < COUNT; dx++) for (int dy = 1; dy >= 0; dy--) for (int dz = -1; dz <= 0; dz++) {
            Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
        }
    }

    private SteamTurbine rotor(int n) { return SteamTurbines.at(world, x + n, y, z); }
    private EnergyStorage tap(int n) { return EnergyLookup.find(world, x + n, y + 1, z - 1, UP); }

    private long reserve() {
        long sum = 0;
        for (int i = 0; i < COUNT; i++) sum += rotor(i).getAmount();
        return sum;
    }

    private void place() {
        var rotation = Arrays.stream(RotationTuple.VALUES).filter(r -> Blocks.rotate(r, 0, 1, 0).y == 1
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST).findFirst().orElseThrow();
        for (int dx = 0; dx < COUNT; dx++) {
            test.expect(Blocks.place(world, x + dx, y, z, SteamTurbines.TURBINE, rotation), "place long-shaft turbine " + dx);
        }
    }

    private void frame() {
        for (int dx = 0; dx < COUNT; dx++) {
            var missing = Assemblies.of(world).missing(x + dx, y, z);
            test.expect(missing.size() == 3, "each rotor has its own three frames " + dx);
            for (var part : missing) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        }
    }

    private void supply() {
        var steam = FluidLookup.find(world, x + MID, y, z, UP);
        test.expect(steam != null && steam.capacity() == COUNT * 8000 && steam.insert("Steam", COUNT * 5600, true) == COUNT * 5600
            && steam.amount() == 0 && steam.insert("Steam", COUNT * 5600, false) == COUNT * 5600,
            "one midpoint pipe fills the combined 328,000 mB shaft to 70 percent");
    }

    private void pressure() {
        int steam = 0, water = 0, powered = 0;
        for (int dx = 0; dx < COUNT; dx++) {
            var rotor = rotor(dx);
            if (rotor == null) continue;
            if (rotor.chainSize() == COUNT && rotor.getAmount() > 0 && rotor.working()) powered++;
            steam += rotor.steamPerTick();
            water += rotor.waterPerTick();
        }
        test.expect(powered == COUNT && steam == COUNT * 28 && water == COUNT * 25,
            "all 41 rotors including both ends turn with the same pressure · " + powered + " working, " + steam + " mB");
        var condensate = FluidLookup.find(world, x + MID, y, z, DOWN);
        test.expect(rotor(0).steam().amount() == COUNT * 5600 - steam && condensate != null
            && condensate.extract("Water", Integer.MAX_VALUE, false) == water && rotor(COUNT - 1).water().amount() == 0,
            "drain exactly one tick of condensate at the midpoint without duplicating water");
        long gross = COUNT * 807L;
        var tap = tap(MID);
        test.expect(reserve() == gross && tap.extract(Long.MAX_VALUE, true) == gross && reserve() == gross
            && tap.extract(Long.MAX_VALUE, false) == gross && reserve() == 0 && tap(0).extract(1, false) == 0,
            "a single midpoint power output collects exactly one stroke from all 41 rotors across chunk boundaries");
    }

    private void budgets() {
        for (int i = 0; i < COUNT; i++) rotor(i).setEnergy(0);
        rotor(MID).setEnergy(120_000);
        var a = tap(0);
        var b = tap(COUNT - 1);
        test.expect(a.extract(60_000, true) == 50_000 && a.extract(60_000, false) == 50_000
            && b.extract(1, false) == 0 && reserve() == 70_000,
            "separate cables cannot double the same reserve's 50,000 E/t draw limit");
        rotor(MID + 1).setEnergy(80_000);
        test.expect(a.extract(1, false) == 0 && b.extract(60_000, false) == 50_000 && reserve() == 100_000
            && rotor(MID).getAmount() == 70_000 && rotor(MID + 1).getAmount() == 30_000,
            "two outlets can collect their own quotas from separate reserves without double spending");
    }

    private void surplus() {
        var inlet = rotor(0).steam();
        var drain = rotor(COUNT - 1).steamReturn();
        int held = inlet.amount();
        test.expect(held > 210_000 && inlet.capacity() == held && inlet.insert("Steam", 1, false) == 0
            && drain.extract("Steam", Integer.MAX_VALUE, false) == held && inlet.amount() == 0
            && inlet.capacity() == 8000, "switching to one tank preserves surplus and blocks refills until drained");
        rotor(MID).water().extract("Water", Integer.MAX_VALUE, false);
        for (int i = 0; i < COUNT; i++) rotor(i).setEnergy(0);
    }

    private void singleTank() {
        int powered = 0;
        for (int i = 0; i < COUNT; i++) {
            var t = rotor(i);
            if (t.sharedChamber() && t.working() && t.steamPerTick() == 28 && t.getAmount() >= 807) powered++;
        }
        var mid = rotor(MID);
        // A previous pooled stroke can have left a fraction of a mB and E on the midpoint.
        test.expect(powered == COUNT && mid.steam().amount() == 5600 - COUNT * 28
            && mid.water().amount() >= 1033 && mid.water().amount() <= 1034
            && reserve() >= 33_119 && reserve() <= 33_120,
            "5600 mB alone drives all 41 one-tank rotors at 70 percent, with one return and power ledger");
        mid.setSingleTank(false);
    }

    private void split() {
        test.expect(rotor(0).chainSize() == MID && rotor(COUNT - 1).chainSize() == MID
            && rotor(MID).chainSize() == 1 && !rotor(MID).working(),
            "losing the middle frame separates two banks of twenty and stops the damaged rotor");
        int cut = 30, available = 0;
        for (int n = cut + 1; n < COUNT; n++) available += rotor(n).clone().water().amount();
        var farEnd = rotor(COUNT - 1).water();
        var outlet = tap(COUNT - 1);
        var removed = tap(cut);
        for (int n = MID + 1; n < COUNT; n++) rotor(n).setEnergy(1_000);
        test.place(x + cut, y, z, "air", UP);
        test.expect(removed.extract(1, false) == 0 && outlet.extract(Long.MAX_VALUE, true) == 10_000
            && outlet.extract(Long.MAX_VALUE, false) == 10_000 && outlet.extract(1, false) == 0
            && rotor(cut - 1).getAmount() == 1_000,
            "neither a removed power tap nor a stale live tap can draw across a missing controller");
        test.expect(farEnd.amount() == available && farEnd.capacity() == (COUNT - cut - 1) * 8000,
            "a cached water gauge immediately reports only the ten remaining connected tanks");
        test.expect(available > 0 && farEnd.extract("Water", Integer.MAX_VALUE, true) == available
            && farEnd.extract("Water", Integer.MAX_VALUE, false) == available,
            "a cached end port cannot drain condensate across a broken shaft before the next scan");
    }
}
