package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import org.bson.BsonDocument;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthSection;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import java.time.temporal.ChronoUnit;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.instruments.Instruments.CLOCK;

/** Isolated world only. No other instruments should measure the artificial time changes. */
record ClockTests(SelfTest test, World world, int x, int y, int z) {
    private float sample(int dx) {
        var block = Blocks.type(world, x + dx, y, z);
        if (Blocks.isClear(block)) return 0;
        if (block == null || !"Soil_Dirt".equals(block.getId())) return Float.NaN;
        var section = Blocks.sectionRef(world, x + dx, y, z);
        if (section == null) return Float.NaN;
        var health = world.getChunkStore().getStore().getComponent(section, BlockHealthSection.getComponentType());
        return health == null ? 1 : health.getHealth((x + dx) & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
    }

    int schedule(int start) {
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        boolean damage = !"tuning".equals(System.getProperty("infinite.test"));
        test.expect(new KineticSettings().clockBlockDamage()
            && !KineticSettings.CODEC.decode(new BsonDocument(), new ExtraInfo()).clockBlockDamage()
            && KineticSettings.CODEC.decode(BsonDocument.parse("{\"ClockBlockDamage\":true}"), new ExtraInfo()).clockBlockDamage()
            && !KineticSettings.CODEC.decode(BsonDocument.parse("{\"ClockBlockDamage\":false}"), new ExtraInfo()).clockBlockDamage(),
            "new installations allow clock damage while legacy files and explicit choices retain their rule");
        test.expect(damage == KineticSettings.current().clockBlockDamage(), "read the configured surprise clock rule");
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
            var items = Item.getAssetMap();
            var lines = Inspector.inspect(world, x, y, z);
            test.expect(Format.name(items.getAsset(CLOCK), "en-US").equals(Format.name(items.getAsset("Kinetic_Surprise_Clock"), "en-US"))
                && lines.stream().anyMatch(line -> line.contains("Fire Essence"))
                && lines.stream().anyMatch(line -> line.contains(damage ? "players and blocks" : "Blocks protected")),
                "both recipes produce a Clock and inspection states the exact Fire Essence hazard · " + lines);
            test.place(x + 1, y, z, "Soil_Dirt", UP);
            test.place(x + 5, y, z, "Soil_Dirt", UP);
            test.expect(sample(1) == 1 && sample(5) == 1, "both clock samples start at full health");
            test.place(x, y, z - 1, "Kinetic_Creative_Motor", SOUTH);
        });
        test.step(settle + 28, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, x, y, z)), "a powered surprise consumes itself");
            float near = sample(1), far = sample(5);
            test.expect(far == 1 && (damage ? near >= 0 && near < 1 : near == 1),
                (damage ? "block damage affects only the nearby sample" : "block protection leaves both samples at full health")
                    + " · adjacent " + near + ", distant " + far);
            if (!damage) test.expect(!Blocks.isClear(Blocks.type(world, x, y, z - 1)), "block protection spares the clock drive");
            test.place(x + 1, y, z, "air", UP);
            test.place(x + 5, y, z, "air", UP);
            test.place(x, y, z - 1, "air", UP);
            time.setGameTime0(original);
        });
        test.step(settle + 31, () -> new VeilBellTests(test, world, x, y, z).run());
        return settle + 33;
    }
}
