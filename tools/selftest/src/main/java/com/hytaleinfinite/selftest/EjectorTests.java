package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Drive the spring controls through a connected builder and test the resulting route. */
record EjectorTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String DEPOT = "Kinetic_Depot";

    private ItemStack stamped(int n) {
        return new ItemStack("Ingredient_Bar_Iron", n).withMetadata("Stamp", Codec.INTEGER, 61);
    }

    private HandlingUnit saved(HandlingUnit unit) {
        var encoded = HandlingUnit.CODEC.encode(unit, new ExtraInfo());
        test.expect(encoded.equals(HandlingUnit.CODEC.encode(unit.clone(), new ExtraInfo())), "copy the complete spring");
        return HandlingUnit.CODEC.decode(encoded, new ExtraInfo());
    }

    void use(PretendPlayer visitor, Runnable then) {
        for (int i = 0; i < 6; i++) {
            var old = new BsonDocument("Batch", new BsonInt32(i));
            var pad = HandlingUnit.CODEC.decode(old, new ExtraInfo());
            test.expect(saved(pad).launchSize() == (i == 0 ? 1 : 2 << i), "keep legacy load preset " + i);
        }
        var ref = visitor.ref().getReference();
        visitor.stand(x + .5, y, z - 1.5);
        test.place(x, y - 1, z, "Rock_Stone", UP);
        test.place(x, y, z, Handling.EJECTOR, UP);
        test.place(x, y, z + 3, DEPOT, UP);
        var pad = HandlingUnit.at(world, x, y, z);
        var in = ItemLookup.find(world, x, y, z, UP);
        test.expect(BlockScreen.open(Handling.EJECTOR, ref, ref.getStore(), world, new Vector3i(x, y, z)),
            "open the empty spring controls");
        test.later(8, () -> {
            test.expect(visitor.hasPage() && visitor.text("Load").equals("*") && visitor.text("Reach").equals("3"),
                "the empty spring starts at any load and three blocks");
            visitor.click("LoadMoreTen");
            visitor.click("LoadLess");
            visitor.click("ReachMore");
            visitor.click("RiseLessTen");
        });
        test.later(16, () -> {
            var saved = saved(pad);
            test.expect(saved.launchSize() == 9 && saved.rise() == -10 && saved.distance() == 4
                && visitor.text("Load").equals("9") && in.insert(stamped(12), true) == 9, "save an odd measured load");
            for (int i = 0; i < 10; i++) visitor.click("LoadMoreTen");
            visitor.click("ReachLess");
            visitor.click("Level");
        });
        test.later(26, () -> {
            test.expect(saved(pad).launchSize() == 99 && pad.rise() == 0 && pad.distance() == 3,
                "cap the load and return to level flight");
            visitor.click("Any");
        });
        test.later(34, () -> {
            test.expect(visitor.text("Load").equals("*") && saved(pad).launchSize() == 0 && in.insert(stamped(7), false) == 7,
                "any amount accepts the complete odd remainder");
            visitor.click("LoadMore");
            test.place(x - 1, y, z, MOTOR, EAST);
        });
        test.later(42, () -> test.expect(!visitor.hasPage() && pad.launchSize() == 0,
            "a load closes the controls and invalidates stale edits"));
        test.later(44, () -> test.when(() -> pad.delivered() == 7, 120, () -> {
            var landing = ItemLookup.find(world, x, y, z + 3, UP);
            test.expect(pad.contents().isEmpty() && stamped(7).equals(landing.extract(99, s -> true, false)),
                "send the short load once without waiting for a full stack");
            then.run();
        }));
    }
}
