package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.kinetic.machine.Crushers;
import com.hytaleinfinite.kinetic.machine.SawCuts;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import org.bson.BsonDocument;

import static com.hytaleinfinite.api.world.Direction.*;

/** Run in a disposable world with non-default Kinetic.json, independent of all standard machine tests. */
record ProcessingSettingsTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";

    int schedule() {
        test.step(0, () -> {
            for (int i = 0; i <= 18; i++) for (int j = -1; j <= 15; j++) for (int h = -1; h <= 3; h++)
                Blocks.place(world, x + i, y + h, z + j, "air", UP);
        });
        test.step(8, () -> {
            test.place(x, y, z - 1, MOTOR, SOUTH);
            test.place(x, y, z, "Kinetic_Fan", SOUTH);
            for (int i : new int[]{4, 6}) {
                test.place(x + i, y, z - 1, MOTOR, SOUTH);
                test.place(x + i, y, z, "Kinetic_Crushing_Wheel", SOUTH);
            }
        });
        test.step(16, () -> {
            KineticSource.set(world, x, y, z - 1, 256);
            KineticSource.set(world, x + 4, y, z - 1, -64);
            KineticSource.set(world, x + 6, y, z - 1, 64);
        });
        test.step(43, this::inspect);
        return 45;
    }

    private void inspect() {
        var cfg = KineticSettings.current();
        test.expect(cfg.fanRange() == 12 && cfg.fanProcessingTicks() == 45 && Crushers.harm() == 0,
            "the test server read its own processing settings");
        var limits = KineticSettings.CODEC.decode(BsonDocument.parse("""
            {"FanRange":1, "FanProcessingTicks":0, "CrushingDamage":1200}
            """), new ExtraInfo());
        test.expect(limits.fanRange() == 3 && limits.fanProcessingTicks() == 1 && limits.crushingDamage() == 1000,
            "range, duration and damage settings have finite limits");
        var lines = Inspector.inspect(world, x, y, z);
        test.expect(lines.stream().anyMatch(l -> l.contains("12 blocks out")), "the live fan uses the 12 block ceiling · " + lines);
        var sticks = new ItemStack("Ingredient_Stick", 16);
        for (var kind : Airing.values()) {
            test.expect(kind.ticks(sticks) == 46 && kind.ticks(sticks.withQuantity(17)) == 91,
                kind + " uses the configured time for each group of sixteen");
        }
        var recipes = Mixes.of(new Mixer());
        test.expect(recipes.stream().noneMatch(m -> m.brewing()
            || m.made().stream().anyMatch(s -> "Bench_Builders".equals(s.getItemId())))
            && recipes.stream().anyMatch(m -> m.recipe().getId().equals("Kinetic_Mixing_Bar_Bronze")),
            "turn off only the automatic crafts and bulk brewing while keeping dedicated mixes");
        test.expect(Mixes.compacting().size() == MachineRecipes.of(Mixes.COMPACTING).size()
            && SawCuts.matching(null, "Furniture_Crude_Door").isEmpty()
            && !SawCuts.matching(null, "Wood_Hardwood_Beam").isEmpty(),
            "turn off generic packing and structural cuts while keeping authored recipes");
    }

    void use(PretendPlayer player, Runnable then) {
        var entity = player.ref().getReference();
        var store = entity.getStore();
        Player.setGameMode(entity, GameMode.Adventure, store);
        var stats = store.getComponent(entity, EntityStatMap.getComponentType());
        int health = DefaultEntityStatTypes.getHealth();
        stats.maximizeStatValue(health);
        player.stand(x + 5.5, y + .2, z + .6);
        player.forgetMoves();
        test.later(24, () -> {
            test.expect(stats.get(health).get() == 100 && player.moves().stream().anyMatch(move -> move.y < -.1),
                "zero damage leaves an Adventure player intact while the wheels still pull");
            then.run();
        });
    }
}
