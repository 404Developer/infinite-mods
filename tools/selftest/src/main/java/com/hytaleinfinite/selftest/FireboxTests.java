package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.kinetic.mixing.EmberCage;
import com.hytaleinfinite.kinetic.mixing.Burner;
import com.hytaleinfinite.kinetic.mixing.Burners;
import java.util.ArrayList;
import static com.hytaleinfinite.api.world.Direction.UP;

record FireboxTests(SelfTest test, World world, int x, int y, int z) {
    private void flame(int expected) {
        var signal = SignalReadings.read(world, x, y, z, SignalReadings.Kind.AUTO);
        test.expect(signal != null && signal.level() == expected, "a cage reports flame level " + expected);
    }

    private void cage() {
        var coal = new ItemStack("Ingredient_Charcoal");
        var veil = new ItemStack("Ingredient_Void_Essence");
        test.place(x, y, z, EmberCage.ID, UP);
        test.expect(EmberCage.at(world, x, y, z) && Burners.at(world, x, y, z) == null && Airing.at(world, x, y, z) == null,
            "an unlit cage passes plain air");
        flame(0);
        test.expect(!EmberCage.light(world, x, y, z, null) && !EmberCage.light(world, x, y, z, new ItemStack("Rock_Stone"))
            && EmberCage.light(world, x, y, z, coal) && Airing.at(world, x, y, z) == Airing.SMOKING
            && !EmberCage.light(world, x, y, z, coal), "charcoal starts smoking once");
        flame(1);
        test.expect(EmberCage.light(world, x, y, z, veil) && Airing.at(world, x, y, z) == Airing.HAUNTING
            && Burners.heat(world, x, y, z) == Burner.Heat.COLD && !EmberCage.light(world, x, y, z, veil),
            "Void Essence changes a lit cage to haunting without heating a Basin");
        flame(2);
        test.expect(EmberCage.light(world, x, y, z, ItemStack.EMPTY) && Airing.at(world, x, y, z) == null,
            "empty hand snuffs a lit cage");
        flame(0);
        Blocks.place(world, x, y, z, "air", UP);
        test.expect(!EmberCage.light(world, x, y, z, coal), "a stale use cannot light a removed cage");
    }

    void use(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var player = store.getComponent(ref, Player.getComponentType());
        var mode = player.getGameMode();
        var cake = new ItemStack("Kinetic_Ember_Cake");
        var essence = new ItemStack("Ingredient_Fire_Essence");
        cage();
        test.place(x, y, z, "Kinetic_Burner", UP);
        try {
            Player.setGameMode(ref, GameMode.Adventure, store);
            var burner = Burners.at(world, x, y, z);
            test.expect(burner != null && !Burners.creativeHeat(world, x, y, z, player, cake)
                && Burners.use(world, x, y, z, cake) == 1 && !burner.fixed(), "ordinary cake is still timed");
            if (burner == null) return;
            var fuel = burner.left();
            Burners.faceVisitor(world, x, y, z);
            var look = Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1);
            var eye = BlockHit.eye(store, ref);
            test.expect(look.x * (eye.x - x - .5) + look.z * (eye.z - z - .5) > 2
                && Burners.at(world, x, y, z) == burner && burner.left() == fuel,
                "the finch turns toward the visitor without replacing the burner or spending its charge");
            var goggles = new ItemStack("Kinetic_Engineer_Goggles");
            var timetable = new ItemStack("Kinetic_Rail_Timetable");
            test.expect(Burners.decorate(world, x, y, z, goggles) && "GogglesHot".equals(Blocks.state(world, x, y, z))
                && !Burners.decorate(world, x, y, z, cake), "goggles fit over the fierce flame");
            test.expect(Burners.decorate(world, x, y, z, timetable) && "CapHot".equals(Blocks.state(world, x, y, z)),
                "a timetable replaces the goggles with a conductor cap");
            Player.setGameMode(ref, GameMode.Creative, store);
            test.expect(!Burners.creativeHeat(world, x, y, z, player, essence), "fire essence never pins heat");
            for (var heat : new Burner.Heat[]{Burner.Heat.FADING, Burner.Heat.LIT, Burner.Heat.HOT, Burner.Heat.COLD}) {
                test.expect(Burners.creativeHeat(world, x, y, z, player, cake) && burner.fixed()
                    && Burners.heat(world, x, y, z) == heat && Blocks.state(world, x, y, z).startsWith("Cap"),
                    "Creative cake holds " + heat + " without removing the cap");
                var lines = new ArrayList<String>();
                Burners.inspect(world, x, y, z, lines);
                var saved = Burner.CODEC.decode(Burner.CODEC.encode(burner, new ExtraInfo()), new ExtraInfo()).clone();
                saved.burn(3000);
                test.expect(saved.fixed() && "Cap".equals(saved.headwear()) && saved.heat() == heat && saved.left() == fuel && !saved.canInsert()
                    && saved.insert(essence, false) == 0 && !saved.feed(cake, false)
                    && lines.getFirst().contains("Creative"), "locked heat survives reload and refuses fuel at " + heat);
            }
            test.expect(Burners.creativeHeat(world, x, y, z, player, cake) && !burner.fixed()
                && burner.heat() == Burner.Heat.HOT && burner.left() == fuel, "fifth use restores timed fuel");
            test.expect(Burners.decorate(world, x, y, z, timetable) && "Hot".equals(Blocks.state(world, x, y, z)),
                "a second timetable use removes the cap");
            burner.burn(1);
            test.expect(burner.left() == fuel - 1, "timed heat resumes burning");
        } finally {
            Blocks.place(world, x, y, z, "air", UP);
            Player.setGameMode(ref, mode, store);
        }
    }
}
