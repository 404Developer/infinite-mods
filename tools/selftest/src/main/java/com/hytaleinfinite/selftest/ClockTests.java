package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import java.time.temporal.ChronoUnit;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.instruments.Instruments.CLOCK;

/** Isolated world only. No other instruments should measure the artificial time changes. */
record ClockTests(SelfTest test, World world, int x, int y, int z) {
    int schedule(int start) {
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        var original = time.getGameTime();
        var midnight = original.truncatedTo(ChronoUnit.DAYS);
        test.step(start, () -> {
            for (String sound : new String[]{"Clock_Tick", "Clock_Tock", "Chime_High", "Chime_Low"}) {
                test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_" + sound, -1) >= 0,
                    "loaded clock sound " + sound);
            }
            test.place(x, y, z - 1, "Kinetic_Creative_Motor", SOUTH);
            test.place(x, y, z, CLOCK, UP);
            time.setGameTime0(midnight.plusSeconds(11 * 3600 + 59 * 60));
        });
        test.step(start + 7, () -> time.setGameTime0(midnight.plusSeconds(12 * 3600)));
        test.step(start + 11, () -> test.expect("Sunfinch".equals(Blocks.state(world, x, y, z))
            && Instrument.at(world, x, y, z).output() == 15, "a noon song keeps the alarm live"));
        int settle = start + 15 + 2 * world.getTps();
        test.step(settle, () -> {
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z)), "retract the sunfinch after one call");
            time.setGameTime0(midnight.plusSeconds(18 * 3600 + 30 * 60));
        });
        test.step(settle + 4, () -> time.setGameTime0(midnight.plusSeconds(18 * 3600 + 32 * 60)));
        test.step(settle + 8, () -> {
            test.expect("Moonowl".equals(Blocks.state(world, x, y, z)), "a short skip across 18:31 still chimes");
            test.place(x, y, z - 1, "air", UP);
        });
        test.step(settle + 14, () -> {
            test.expect("Hour6".equals(Blocks.state(world, x, y, z)) && Instrument.at(world, x, y, z).value() == -1,
                "unplugging retracts the owl and keeps the last hand");
            test.place(x, y, z, "air", UP);
            test.place(x, y, z, "Kinetic_Surprise_Clock", UP);
            time.setGameTime0(midnight.plusSeconds(12 * 3600));
        });
        test.step(settle + 19, () -> {
            test.expect(Instrument.at(world, x, y, z) != null, "an unwound surprise clock stays intact at noon");
            test.place(x, y, z - 1, "Kinetic_Creative_Motor", SOUTH);
        });
        test.step(settle + 28, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, x, y, z))
                && !Blocks.isClear(Blocks.type(world, x, y, z - 1)), "a powered surprise consumes itself but spares the drive by default");
            test.place(x, y, z - 1, "air", UP);
            time.setGameTime0(original);
        });
        test.step(settle + 31, () -> new VeilBellTests(test, world, x, y, z).run());
        return settle + 33;
    }
}
