package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidStore;

/** Exercise the public contract independently of any one mod's water machines. */
final class FluidStoreTests {
    private FluidStoreTests() {}

    static void run(SelfTest test) {
        FluidStore tank = new FluidStore(2_000);
        String id = "Test_Brine";
        test.expect(tank.input().canInsert() && !tank.input().canExtract() && !tank.output().canInsert()
            && tank.output().canExtract(), "one-way ports advertise their direction");
        test.expect(tank.insert("", 10, false) == 0 && tank.input().insert(id, 1_001, true) == 1_001
            && tank.fluid().isEmpty() && tank.amount() == 0,
            "a simulated fill leaves no trace of the incoming fluid");
        tank.insert(id, 1_001, false);
        test.expect(FluidLookup.move(tank.output(), tank.input(), 500) == 0 && tank.amount() == 1_001,
            "a loop back to another face of the same tank does no work");
        test.expect(tank.input().extract(id, 1, false) == 0 && tank.output().insert(id, 1, false) == 0
            && tank.insert("Water", 1, false) == 0 && tank.extract("Water", 1, false) == 0 && tank.amount() == 1_001,
            "one-way ports enforce direction and a full or partly filled tank cannot mix fluids");
        test.expect(tank.output().extract(id, 2_000, true) == 1_001 && tank.amount() == 1_001
            && tank.output().extract("test_brine", 1, false) == 0, "simulated draining and case-sensitive fluid ids");
        FluidStore copy = FluidStore.CODEC.decode(FluidStore.CODEC.encode(tank, new ExtraInfo()), new ExtraInfo());
        test.expect(copy.capacity() == 2_000 && id.equals(copy.fluid()) && copy.amount() == 1_001,
            "the tank saves a custom fluid id, its volume and the capacity");
        test.expect(FluidLookup.move(tank, copy, -1) == 0 && FluidLookup.move(tank, copy, 500) == 500
            && copy.amount() == 1_501 && tank.amount() == 501, "the transfer limit is applied before draining");
        test.expect(FluidLookup.move(tank.output(), copy.input(), Integer.MAX_VALUE) == 499
            && copy.amount() == 2_000 && tank.amount() == 2, "a transfer leaves the last two mB in the source");
        test.expect(FluidLookup.move(tank, copy, 1) == 0 && tank.amount() == 2 && copy.amount() == 2_000,
            "a second transfer to a full tank cannot drain its source");
        test.expect(tank.extract(id, 2, false) == 2 && tank.fluid().isEmpty()
            && copy.extract(id, 1, false) == 1 && tank.insert("Water", 1, false) == 1
            && FluidLookup.move(tank, copy, 1) == 0 && tank.amount() == 1 && copy.amount() == 1_999,
            "a fully drained tank can take a different fluid");
        FluidStore small = new FluidStore(100);
        small.set(copy.fluid(), copy.amount());
        test.expect(small.amount() == 100 && small.insert("", 1, true) == 0 && small.extract(id, -1, false) == 0,
            "restoring a large tank into a smaller one respects the current capacity");
    }
}
