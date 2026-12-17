package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mixing.Burner;
import com.hytaleinfinite.kinetic.mixing.Burners;
import java.util.ArrayList;
import static com.hytaleinfinite.api.world.Direction.UP;

record FireboxTests(SelfTest test, World world, int x, int y, int z) {
    void use(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var player = store.getComponent(ref, Player.getComponentType());
        var mode = player.getGameMode();
        var cake = new ItemStack("Kinetic_Ember_Cake");
        var essence = new ItemStack("Ingredient_Fire_Essence");
        test.place(x, y, z, "Kinetic_Burner", UP);
        try {
            Player.setGameMode(ref, GameMode.Adventure, store);
            var burner = Burners.at(world, x, y, z);
            test.expect(burner != null && !Burners.creativeHeat(world, x, y, z, player, cake)
                && Burners.use(world, x, y, z, cake) == 1 && !burner.fixed(), "ordinary cake is still timed");
            if (burner == null) return;
            var fuel = burner.left();
            Player.setGameMode(ref, GameMode.Creative, store);
            test.expect(!Burners.creativeHeat(world, x, y, z, player, essence), "fire essence never pins heat");
            for (var heat : new Burner.Heat[]{Burner.Heat.FADING, Burner.Heat.LIT, Burner.Heat.HOT, Burner.Heat.COLD}) {
                test.expect(Burners.creativeHeat(world, x, y, z, player, cake) && burner.fixed()
                    && Burners.heat(world, x, y, z) == heat, "Creative cake holds " + heat);
                var lines = new ArrayList<String>();
                Burners.inspect(world, x, y, z, lines);
                var saved = Burner.CODEC.decode(Burner.CODEC.encode(burner, new ExtraInfo()), new ExtraInfo()).clone();
                saved.burn(3000);
                test.expect(saved.fixed() && saved.heat() == heat && saved.left() == fuel && !saved.canInsert()
                    && saved.insert(essence, false) == 0 && !saved.feed(cake, false)
                    && lines.getFirst().contains("Creative"), "locked heat survives reload and refuses fuel at " + heat);
            }
            test.expect(Burners.creativeHeat(world, x, y, z, player, cake) && !burner.fixed()
                && burner.heat() == Burner.Heat.HOT && burner.left() == fuel, "fifth use restores timed fuel");
            burner.burn(1);
            test.expect(burner.left() == fuel - 1, "timed heat resumes burning");
        } finally {
            Blocks.place(world, x, y, z, "air", UP);
            Player.setGameMode(ref, mode, store);
        }
    }
}
