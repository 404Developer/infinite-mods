package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import org.bson.BsonDocument;

/** Separate world run because these checks change the server rules while the world is live. */
record DriveRuleTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";

    static DriveRules settings(SelfTest test) {
        var settings = KineticSettings.CODEC.decode(BsonDocument.parse("""
            {"MaxRotationSpeed": 40, "ModerateSpeed": 12, "FastSpeed": 30, "NetworkSizeLimit": 3,
             "MinimumSails": 6, "SailsPerRpm": 2, "CrankStaminaCost": 0.0, "WindmillMaxRpm": 19, "MaxBeltLength": 32,
             "StressImpacts": {"Kinetic_Shaft": 5.0, "Invalid": -2.0},
             "SourceCapacities": {"Kinetic_Creative_Motor": 3.0}}
            """), new ExtraInfo());
        var rules = settings.driveRules();
        test.expect(rules.equals(KineticSettings.CODEC.decode(KineticSettings.CODEC.encode(settings,
            new ExtraInfo()), new ExtraInfo()).driveRules()), "drive settings survive a config round trip");
        test.expect(rules.maxRpm() == 40 && rules.moderateRpm() == 12 && rules.fastRpm() == 30
            && rules.stressEnabled() && !rules.overLimit(3) && rules.overLimit(4)
            && rules.impacts().size() == 1 && rules.impacts().getOrDefault(SHAFT, 0.0) == 5
            && rules.capacities().getOrDefault(MOTOR, 0.0) == 3, "decode individual drive overrides and limits");
        test.expect(settings.minimumSails() == 6 && settings.sailsPerRpm() == 2 && settings.windmillMaxRpm() == 19
            && settings.maxBeltLength() == 32, "decode windmill and belt limits");
        test.expect(rules.tier(0) == DriveRules.Tier.NONE && rules.tier(-1) == DriveRules.Tier.SLOW
            && rules.tier(11.99f) == DriveRules.Tier.SLOW && rules.tier(-12) == DriveRules.Tier.MODERATE
            && rules.tier(29.99f) == DriveRules.Tier.MODERATE && rules.tier(-30) == DriveRules.Tier.FAST,
            "configured speed tiers include their lower bounds in either direction");
        test.expect(settings.crankStaminaCost() == 0, "servers can disable hand crank effort");
        return rules;
    }

    private void gauge(String state, String tier) {
        test.expect(state.equals(Blocks.state(world, x + 1, y, z + 3))
            && Inspector.inspect(world, x + 1, y, z + 3).stream()
                .anyMatch(line -> line.startsWith("Speed: ") && line.endsWith(" · " + tier)),
            "dial and probe agree on " + state);
    }

    int schedule() {
        DriveRules original = DriveRules.current();
        DriveRules custom = settings(test);
        var networks = KineticNetworks.of(world);
        test.step(10, () -> {
            DriveRules.install(custom);
            test.place(x, y, z + 3, MOTOR, Direction.EAST);
            test.place(x + 1, y, z + 3, "Kinetic_Speed_Gauge", Direction.EAST);
            KineticSource.set(world, x, y, z + 3, 1);
            test.place(x, y, z, MOTOR, Direction.EAST);
            test.place(x + 1, y, z, SHAFT, Direction.EAST);
            test.place(x + 2, y, z, SHAFT, Direction.EAST);
            test.expect(KineticSource.set(world, x, y, z, 90) && KineticSource.get(world, x, y, z) == 40,
                "motor respects the configured speed ceiling");
        });
        test.step(16, () -> {
            gauge("BandSlow", "Slow");
            KineticSource.set(world, x, y, z + 3, -12);
            var node = networks.node(x, y, z);
            test.expect(node != null && node.network().status() == KineticNetworks.Status.OVERSTRESSED
                && node.network().stress() == 400 && node.network().capacity() == 120,
                "two shafts draw 400 SU against the reduced motor capacity of 120 SU");
            DriveRules.install(new DriveRules(40, 12, 30, false, 3, custom.impacts(), custom.capacities()));
            networks.controlChanged(x, y, z);
        });
        test.step(22, () -> {
            gauge("ReverseBandModerate", "Moderate");
            KineticSource.set(world, x, y, z + 3, 30);
            var node = networks.node(x + 2, y, z);
            test.expect(node != null && node.speed() == 40 && node.network().stress() == 0
                && node.network().capacity() == 120, "stress disabled leaves drives turning at the capped speed");
            test.place(x + 3, y, z, SHAFT, Direction.EAST);
        });
        test.step(28, () -> {
            gauge("BandFast", "Fast");
            KineticSource.set(world, x, y, z + 3, 0);
            var node = networks.node(x + 1, y, z);
            test.expect(node != null && node.network().status() == KineticNetworks.Status.TOO_LARGE
                && node.speed() == 0, "fourth block stops a drive limited to three");
            DriveRules.install(original);
            networks.markDirtyAround(x, y, z);
        });
        test.step(36, () -> {
            test.expect(!Blocks.state(world, x + 1, y, z + 3).contains("Band"), "stopped dial clears the speed colour");
            test.expectSpeed(x + 3, y, z, 40, "ordinary settings reconnect the limited drive");
            for (int row = 0; row < 18; row++) {
                for (int col = 0; col < 18; col++) {
                    for (int height = 1; height <= 13; height++) {
                        test.place(x + col, y + height + 5, z + row, "Kinetic_Cogwheel", Direction.UP);
                    }
                }
            }
            test.place(x, y + 5, z, MOTOR, Direction.UP);
            KineticSource.set(world, x, y + 5, z, 16);
        });
        test.step(46, () -> {
            var node = networks.node(x + 17, y + 18, z + 17);
            test.expect(node != null && node.network().size() == 4213 && node.speed() == 16,
                "a single default drive powers 4,212 intermeshed cogwheels");
        });
        return 46;
    }
}
