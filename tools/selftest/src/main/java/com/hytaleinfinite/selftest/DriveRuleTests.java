package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateTranslations;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.power.DriveRatings;
import java.util.HashMap;
import java.util.Map;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Separate world run because these checks change the server rules while the world is live. */
record DriveRuleTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";

    static DriveRules settings(SelfTest test) {
        var settings = KineticSettings.CODEC.decode(BsonDocument.parse("""
            {"MaxRotationSpeed": 40, "ModerateSpeed": 12, "FastSpeed": 30, "NetworkSizeLimit": 3,
             "MinimumSails": 6, "SailsPerRpm": 2, "CrankStaminaCost": 0.0, "WindmillMaxRpm": 19, "MaxBeltLength": 32,
             "MediumStressImpact": 5, "HighStressImpact": 6, "MediumCapacity": 48, "HighCapacity": 256,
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
        var rotor = KineticSettings.CODEC.decode(BsonDocument.parse("""
            {"MinimumSails":0, "SailsPerRpm":9999, "CrankStaminaCost":-1.0, "WindmillMaxRpm":9999,
             "FixedBlocks":["Rock_Stone", "#Type=Wood", " ", "#Absent"], "MaxBeltLength":0, "MovingBlocks":9999, "BearingRadius":9999, "BearingHeight":9999, "GluedBearingReach":9999}
            """), new ExtraInfo());
        var blocked = rotor.movementRules();
        var types = BlockType.getAssetMap();
        test.expect(blocked.fixed(types.getAsset("Rock_Stone")) && blocked.fixed(types.getAsset("Wood_Hardwood_Planks"))
            && !blocked.fixed(types.getAsset("Rock_Stone_Brick")) && !blocked.fixed(BlockType.EMPTY),
            "fixed blocks match an exact ID or an expanded asset tag");
        test.expect(rotor.minimumSails() == 1 && rotor.sailsPerRpm() == 2048 && rotor.crankStaminaCost() == 0
                && rotor.windmillMaxRpm() == 256 && rotor.maxBeltLength() == 2 && rotor.movingBlocks() == 2048
                && rotor.bearingRadius() == 64 && rotor.bearingHeight() == 128 && rotor.gluedBearingReach() == 2047,
            "windmill, motion, stamina and belt limits stay in range on malformed input");
        var limits = KineticSettings.CODEC.decode(BsonDocument.parse("{\"ModerateSpeed\":1024,\"FastSpeed\":2}"), new ExtraInfo());
        test.expect(limits.moderateSpeed() == 1023 && limits.fastSpeed() == 1024
            && limits.driveRules().tier(1023) == DriveRules.Tier.MODERATE, "configured thresholds match their effective maximum");
        ratings(test, KineticSettings.CODEC.decode(KineticSettings.CODEC.encode(settings,
            new ExtraInfo()), new ExtraInfo()));
        return rules;
    }

    private static void ratings(SelfTest test, KineticSettings settings) {
        String prefix = "kinetic.items.Kinetic_", end = ".description";
        var original = new HashMap<String, String>();
        for (var name : new String[]{"Shaft", "Press", "Creative_Motor", "Millstone", "Water_Wheel", "Windmill_Bearing", "Steam_Engine"}) {
            String key = prefix + name + end;
            original.put(key, I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE, key));
        }
        var update = new UpdateTranslations(UpdateType.Init, Map.copyOf(original));
        DriveRatings.apply(update, settings);
        var changed = update.translations;
        test.expect(changed.get(prefix + "Shaft" + end).contains("Moderate load · 5 SU per RPM")
                && changed.get(prefix + "Press" + end).contains("Heavy load · 8 SU per RPM")
                && changed.get(prefix + "Millstone" + end).contains("Light load · 4 SU per RPM"),
            "stock item descriptions use the effective load and both configured cutoffs");
        test.expect(changed.get(prefix + "Creative_Motor" + end).contains("Moderate capacity · 3 SU per RPM · 48 SU at 16 RPM")
                && changed.get(prefix + "Water_Wheel" + end).contains("High capacity · 32 SU per RPM · 256 SU at 8 RPM")
                && changed.get(prefix + "Windmill_Bearing" + end).contains("9,728 SU at 19 RPM")
                && changed.get(prefix + "Steam_Engine" + end).contains("10,240 SU at 40 RPM"),
            "capacity tiers use the example speed, the configured limits and the live output rating");
        test.expect(original.get(prefix + "Shaft" + end).contains("Adds no shaft load.")
                && !changed.equals(original), "the shared translation table stays independent of the outgoing copy");
        var off = KineticSettings.CODEC.decode(BsonDocument.parse("""
            {"StressEnabled":false,"HighStressImpact":2,"MediumStressImpact":9,"MediumCapacity":256,"HighCapacity":50}
            """), new ExtraInfo());
        update = new UpdateTranslations(UpdateType.AddOrUpdate, Map.copyOf(original));
        DriveRatings.apply(update, off);
        test.expect(off.highStressImpact() == 10 && off.highCapacity() == 257
                && update.translations.get(prefix + "Press" + end).endsWith("Adds no shaft load."),
            "disabled stress and reversed cutoffs give consistent tooltip values");
    }

    private void gauge(String state, String tier) {
        test.expect(state.equals(Blocks.state(world, x + 1, y, z + 3))
            && Inspector.inspect(world, x + 1, y, z + 3).stream()
                .anyMatch(line -> line.startsWith("Speed: ") && line.endsWith(" · " + tier)),
            "dial and probe agree on " + state);
    }

    private void align(String id, Direction initial, Direction expected, boolean crouching) {
        var type = BlockType.getAssetMap().getAsset("Kinetic_" + id);
        var turn = RotationTuple.get(Blocks.rotationFacing(initial));
        var placement = KineticPlacement.decide(world, type, new Vector3i(x + 3, y, z), turn,
            new Vector3d(x + 3.5, y + 3, z + .5), new Vector3d(0, -1, 0), crouching);
        var result = placement.rotation() == null ? turn : placement.rotation();
        if (crouching && (id.equals("Flywheel") || id.equals("Large_Water_Wheel"))) {
            test.expect(KineticPlacement.NO_ROOM.equals(placement.refusal()), id + " cannot sweep across the shaft when crouching");
            return;
        }
        test.expect(placement.refusal() == null && placement.target() == null && KineticBlock.of(type).front(result) == expected,
            id + " aligns " + expected + (crouching ? " while crouching" : " at the end of a shaft") + " " + placement);
    }

    private void alignments() {
        var spot = new Vector3i(x + 3, y, z);
        test.expect(KineticPlacement.sockets(world, spot, Direction.EAST) == GearAxles.BACK
            && KineticPlacement.sockets(world, spot, Direction.WEST) == GearAxles.FRONT
            && KineticPlacement.sockets(world, spot, Direction.SOUTH) == GearAxles.CLOSED,
            "fitted cogs leave connected sockets open and cap exposed ends");
        for (String id : new String[]{"Kinetic_Shaft", "Kinetic_Cogwheel", "Kinetic_Large_Cogwheel"}) {
            var base = BlockType.getAssetMap().getAsset(id);
            for (String finish : new String[]{"", "Steel", "Verdigris", "Lacquer", "Gilt", "Porcelain"}) {
                var state = "Fitted" + finish;
                for (String axle : id.endsWith("Shaft") ? new String[]{""} : new String[]{"", "AxleBack", "AxleFront", "AxleBoth"}) {
                    var forward = base.getBlockForState(state + axle);
                    var reverse = base.getBlockForState("Reverse" + state + axle);
                    test.expect(forward != null && reverse != null && GearAxles.fitting(forward).equals(state)
                        && GearAxles.fitting(reverse).equals(state) && GearAxles.of(forward).variant().equals(axle)
                        && GearAxles.of(reverse) == GearAxles.of(forward),
                        id + " keeps " + state + axle + " in both directions");
                }
            }
        }
        for (int h = -1; h <= 1; h++) {
            for (int j = -1; j <= 1; j++) test.place(x + 3, y + h, z + j, "air", Direction.UP);
        }
        for (String part : new String[]{"Shaft", "Encased_Shaft", "Flywheel", "Speed_Gauge", "Stress_Gauge",
                "Cogwheel", "Large_Cogwheel", "Encased_Cogwheel", "Encased_Large_Cogwheel", "Water_Wheel",
                "Large_Water_Wheel", "Gantry_Shaft", "Crushing_Wheel"}) {
            align(part, Direction.UP, Direction.EAST, false);
            align(part, Direction.UP, Direction.UP, true);
        }
        align("Gearbox", Direction.EAST, Direction.UP, false);
        align("Gearbox", Direction.EAST, Direction.EAST, true);
        align("Gantry_Shaft", Direction.WEST, Direction.WEST, false);
        test.place(x + 3, y - 1, z, SHAFT, Direction.UP);
        align("Gearbox", Direction.UP, Direction.SOUTH, false);
        align("Shaft", Direction.SOUTH, Direction.SOUTH, false);
        test.place(x + 3, y - 1, z, "air", Direction.UP);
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
            alignments();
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
