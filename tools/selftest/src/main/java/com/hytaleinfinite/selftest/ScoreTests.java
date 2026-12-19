package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.WorkshopScores;

import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.kinetic.instruments.Instrument.Mode.*;

record ScoreTests(SelfTest test, World world, int x, int y, int z) {
    private void link(int dx, Instrument.Mode mode) {
        test.place(x + dx, y, z + 1, Instruments.LINK, UP);
        test.expect(Instruments.configure(world, x + dx, y, z + 1, 14, Instrument.Port.REAR, mode, 0, "", ""),
            "select " + mode + " on the fourth page of the Display Link");
    }

    private Instrument reading(int dx) { return Instrument.at(world, x + dx, y, z + 1); }

    void run(PretendPlayer visitor, Runnable then) {
        var scores = WorkshopScores.of(world);
        long before = scores.deaths();
        var player = visitor.ref().getUuid();
        long individual = scores.deaths(player);
        String name = visitor.ref().getUsername().replace('_', ' ').toUpperCase(java.util.Locale.ROOT);
        var command = CommandManager.get().getCommandRegistration().get("kineticscore");
        test.expect(command != null && "kinetic.score.edit".equals(command.getPermission()), "only score editors may change the standings");
        test.expect(scores.set("Main", "Copper", 20) && scores.set("MAIN", "Brass", 20)
            && scores.set("main", "Iron", 12) && !scores.set("main", "bad|row", 90), "build standings and reject injected line breaks");
        test.place(x, y, z, Instruments.SIGN, UP);
        link(0, SCORES);
        link(-4, DEATHS);
        for (int i = 4; i <= 8; i++) for (int j = -1; j <= 2; j++)
            test.place(x + i, y - 1, z + j, "Rock_Stone", UP);
        test.place(x + 6, y, z, "Bench_Arcane", UP);
        test.place(x + 8, y, z, "Furniture_Bookshelf_Single", UP);
        link(6, ARCANE);
        test.later(5, () -> {
            test.expect("BRASS 20|COPPER 20|IRON 12".equals(reading(0).text()) && reading(0).value() == 20,
                "standings sort descending, break ties by name and expose the high score · " + reading(0).text());
            test.expect(reading(-4).value() == before, "the world death counter begins at its saved total");
            test.expect(reading(6).value() == 1, "one reachable shelf contributes one arcane power · " + reading(6).value());
            scores.set("Main", "Iron", 35);
            scores.remove("Main", "Brass");
            test.expect(Instruments.configure(world, x + 6, y, z + 1, 14, Instrument.Port.REAR, RUNE_LEVEL, 0, "", ""),
                "select rune level separately from the shelf count");
            var ref = visitor.ref().getReference();
            DeathComponent.tryAddComponent(ref.getStore(), ref, new Damage(Damage.NULL_SOURCE, DamageCause.FALL, 200));
        });
        test.later(9, () -> {
            test.expect(reading(6).value() == 2 && com.hytaleinfinite.kinetic.instruments.ArcanePower.level(16) == 30,
                "a clear shelf supplies two rune levels up to level thirty");
            test.place(x + 7, y, z, "Rock_Stone", UP);
            test.place(x + 7, y + 1, z, "Rock_Stone", UP);
        });
        test.later(15, () -> {
            test.expect("IRON 35|COPPER 20".equals(reading(0).text()) && reading(0).value() == 35, "broadcast amended standings");
            test.expect(reading(6).value() == 0, "occluded shelves no longer count · " + reading(6).value());
            var saved = WorkshopScores.CODEC.decode(WorkshopScores.CODEC.encode(scores, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.points("main", "iron") == 35 && saved.points("Main", "Brass") == 0
                && saved.deaths() == before + 1 && reading(-4).value() == before + 1,
                "one player death reaches the link and persists alongside the named scores · " + saved.deaths());
            test.expect(saved.deaths(player) == individual + 1 && saved.clone().deaths(player) == individual + 1
                && reading(-4).text().contains(name + " " + (individual + 1)),
                "named standings survive save and clone alongside the total · " + reading(-4).text());
            then.run();
        });
    }
}
