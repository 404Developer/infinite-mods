package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.Crushers;
import com.hytaleinfinite.kinetic.machine.Saw;
import com.hytaleinfinite.kinetic.machine.Saws;
import com.hytaleinfinite.kinetic.machine.SawCuts;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.ToolboxLinks;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.List;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Run in a disposable world with non-default Kinetic.json, independent of all standard machine tests. */
record ProcessingSettingsTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";

    int schedule() {
        new GuideSceneTests(test).configured();
        test.step(0, () -> {
            for (int i = 0; i <= 18; i++) for (int j = -1; j <= 15; j++) for (int h = -1; h <= 3; h++)
                Blocks.place(world, x + i, y + h, z + j, "air", UP);
        });
        test.step(8, () -> {
            test.place(x, y, z - 1, MOTOR, SOUTH);
            test.place(x, y, z, "Kinetic_Fan", SOUTH);
            test.place(x + 12, y, z + 13, Instruments.LINK, UP);
            test.place(x + 16, y, z + 13, Instruments.BOARD, UP);
            test.place(x + 7, y, z + 13, Instruments.BOARD, UP);
            test.expect(Instruments.configure(world, x + 12, y, z + 13, 1, Instrument.Port.BELOW,
                Instrument.Mode.TEXT, 0, "FAR", ""), "configure the reduced display range");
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
        test.step(9, this::bulkBuild);
        test.step(22, this::bulkStart);
        test.step(66, this::bulkCheck);
        return 68;
    }

    private static final String IRON = "Ingredient_Bar_Iron", PLATE = "Kinetic_Plate_Iron";

    private void bulkBuild() {
        test.place(x + 10, y, z + 2, MOTOR, EAST);
        test.place(x + 11, y, z + 2, "Kinetic_Mechanical_Saw", UP);
        test.place(x + 11, y, z + 1, "Kinetic_Depot", UP);
        for (int i : new int[]{9, 12, 15}) {
            test.place(x + i, y, z + 7, i == 15 ? "Rock_Stone" : "Kinetic_Depot", UP);
            test.place(x + i, y + 2, z + 7, "Kinetic_Press", UP);
            test.place(x + i + 1, y + 2, z + 7, MOTOR, WEST);
        }
    }

    private void bulkStart() {
        var at = new Vector3i(x + 11, y, z + 2);
        var stock = new ItemStack("Rock_Stone", 11);
        var saw = ItemLookup.find(world, at.x, at.y, at.z, UP);
        test.expect(Saws.filter(world, at, new ItemStack("Rock_Stone_Half"))
            && saw.insert(stock, true) == 11 && Saws.at(world, at.x, at.y, at.z).contents().isEmpty()
            && saw.insert(stock, false) == 11, "simulate then admit eleven whole cuts in one trip");
        var saved = Saw.CODEC.decode(Saw.CODEC.encode(Saws.at(world, at.x, at.y, at.z), new ExtraInfo()), new ExtraInfo());
        test.expect(new ItemStack("Rock_Stone_Half", 22).equals(saved.planned()),
            "the saved work order still plans twenty-two halves");
        KineticSource.set(world, x + 10, y, z + 2, 128);
        var plate = new ItemStack(PLATE);
        int max = plate.getItem().getMaxStack();
        for (int i : new int[]{9, 12, 15}) {
            KineticSource.set(world, x + i + 1, y + 2, z + 7, 128);
            if (i == 15) {
                DroppedItems.drop(world, x + i + .5, y + 1.2, z + 7.5, new ItemStack(IRON, 13));
                continue;
            }
            var top = Depots.at(world, x + i, y, z + 7);
            var port = ItemLookup.find(world, x + i, y, z + 7, UP);
            if (i == 12) {
                var products = List.of(plate.withQuantity(max), plate.withQuantity(max), plate.withQuantity(max), plate.withQuantity(max - 3));
                test.expect(port.insert(new ItemStack(IRON), false) == 1 && top.make(1, products, false),
                    "leave only three product spaces on a depot");
            }
            test.expect(port.insert(new ItemStack(IRON, 11), false) == 11, "load eleven bars on depot " + i);
        }
    }

    private void bulkCheck() {
        var product = Depots.at(world, x + 11, y, z + 1).held();
        test.expect(new ItemStack("Rock_Stone_Half", 22).equals(product), "one saw pass delivers the entire stack · " + product);
        var normal = Depots.at(world, x + 9, y, z + 7);
        test.expect(normal.contents().equals(List.of(new ItemStack(PLATE, 11))),
            "press all eleven on an empty depot in one stroke · " + normal.contents());
        var full = Depots.at(world, x + 12, y, z + 7);
        test.expect(new ItemStack(IRON, 8).equals(full.held()) && full.contents().stream()
            .filter(s -> PLATE.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum()
                == Depot.MADE_SLOTS * new ItemStack(PLATE).getItem().getMaxStack(),
            "spend only three bars and hold the other eight at a full discharge · " + full.contents());
        var store = world.getEntityStore().getStore();
        int count = DroppedItems.within(world, new Vector3d(x + 14, y, z + 6), new Vector3d(x + 17, y + 2, z + 9))
            .stream().map(ref -> store.getComponent(ref, ItemComponent.getComponentType()).getItemStack())
            .filter(s -> PLATE.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
        test.expect(count == 13, "one floor stroke handles all thirteen bars · " + count);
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
        test.expect(cfg.gripReach() == 7 && cfg.pairedGripReach() == 9 && ToolboxLinks.inRange(196)
            && !ToolboxLinks.inRange(196.01) && !ToolboxLinks.inRange(Double.NaN),
            "toolbox refill range includes its outer edge and both grips have their own reach");
        var reach = KineticSettings.CODEC.decode(BsonDocument.parse("""
            {"DisplayRange":99999, "ToolboxRange":-1, "GripReach":9999, "PairedGripReach":6}
            """), new ExtraInfo());
        test.expect(reach.displayRange() == 256 && reach.toolboxRange() == 6 && reach.gripReach() == 12
            && reach.pairedGripReach() == 12, "reach limits keep two grips at least as long as one");
        test.expect("FAR".equals(Instrument.at(world, x + 16, y, z + 13).text())
            && Instrument.at(world, x + 7, y, z + 13).text().isEmpty(),
            "broadcast reaches the display four blocks away and skips the display five blocks away");
        var helmet = Headgear.charged(new ItemStack("Kinetic_Diving_Helmet"), Integer.MAX_VALUE);
        var tank = Headgear.charged(new ItemStack(Backtank.COPPER), Integer.MAX_VALUE);
        var runed = Headgear.charged(new ItemStack(Backtank.ADAMANTITE)
            .withMetadata("KineticCapacity", com.hypixel.hytale.codec.Codec.INTEGER, 3), Integer.MAX_VALUE);
        test.expect(Headgear.air(helmet) == 360 && Headgear.air(tank) == 1200 && Headgear.air(runed) == 1920,
            "helmet reserve, ordinary tank and upgraded tank have separate configured limits");
        test.expect(Backtank.rate(100) == 10 && Backtank.rate(-100) == 10 && Backtank.rate(0) == 0,
            "compressor tuning scales both rotation directions");
        var afterGrip = Backtank.spendFor(tank, WorkshopKit.GRIP);
        var afterShot = Backtank.spendFor(afterGrip, "Kinetic_Potato_Cannon");
        test.expect(Backtank.tenths(afterGrip) == 11997 && Backtank.tenths(afterShot) == 11980
            && Backtank.spendFor(Headgear.charged(tank, 1), "Kinetic_Potato_Cannon") == null,
            "tool prices preserve tenths across alternating actions and reject a partial shot");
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
            player.stand(x + 4.5, y + 1, z + .5);
            player.forgetPushes();
        });
        test.later(33, () -> {
            var pushes = player.pushes();
            double pace = 64.0 / 20 * Pushing.share(entity);
            test.expect(!pushes.isEmpty() && Math.abs(pushes.getLast().x - pace) < .01 && Math.abs(pushes.getLast().z) < .01,
                "standing on a turning wheel carries the player towards the gap at RPM / 20 · " + pushes);
            KineticSource.set(world, x + 4, y, z - 1, 64);
        });
        test.later(40, player::forgetPushes);
        test.later(48, () -> {
            test.expect(!player.pushes().isEmpty() && player.pushes().getLast().x < 0,
                "a single reversed wheel carries in the opposite direction");
            KineticSource.set(world, x + 4, y, z - 1, 0);
        });
        test.later(55, player::forgetPushes);
        test.later(62, () -> {
            test.expect(player.pushes().isEmpty(), "a stationary wheel imparts no horizontal push");
            print(player, then);
        });
    }

    private void print(PretendPlayer player, Runnable then) {
        var at = new Vector3i(x + 4, y + 5, z + 4);
        player.stand(x + 4.5, y + 3, z + 2.5);
        var first = new Vector3i(at).add(0, 2, 0);
        var second = new Vector3i(first).add(1, 0, 0);
        Blocks.place(world, at.x, at.y, at.z, "Kinetic_Blueprint_Printer", UP);
        Blocks.place(world, at.x - 1, at.y, at.z, "Kinetic_Creative_Supply_Crate", UP);
        Blocks.place(world, first.x, first.y, first.z, "Rock_Stone", UP);
        Blocks.place(world, second.x, second.y, second.z, "Rock_Basalt", UP);
        test.later(7, () -> {
            var station = BlueprintStation.at(world, at.x, at.y, at.z);
            var drawing = BlueprintStation.survey(world, first, second);
            if (!test.expect(station != null && drawing != null && KineticSettings.current().creativeCrateAlwaysActive(),
                    "an operator-enabled empty crate sits beside a two-material drawing")) {
                then.run();
                return;
            }
            station.inventory().setItemStackForSlot((short) 0, drawing);
            for (var key : List.of("Preview", "Print")) station.click(world, at.x, at.y, at.z, player.ref(), key);
            test.later(6, () -> {
                test.expect(station.progress() == 1 && "Rock_Stone".equals(Blocks.type(world, at.x + 1, at.y, at.z).getId()),
                    "an enabled adjacent crate supplies the first block at the start of a print");
                Blocks.place(world, at.x - 1, at.y, at.z, "air", UP);
            });
            test.later(18, () -> {
                test.expect(station.running() && station.progress() == 1 && !station.status().startsWith("Need"),
                    "wait for the configured twenty-tick interval before asking for another block");
            });
            test.later(24, () -> {
                test.expect(station.running() && station.progress() == 1 && station.status().startsWith("Need"),
                    "taking the crate away pauses a missing supply immediately · " + station.status());
                Blocks.place(world, at.x - 1, at.y, at.z, "Kinetic_Creative_Supply_Crate", UP);
            });
            test.later(46, () -> {
                test.expect(station.progress() == 2 && station.contents().size() == 1
                        && "Rock_Basalt".equals(Blocks.type(world, at.x + 2, at.y, at.z).getId()),
                    "returning the crate supplies the second material without a sample");
                var ref = player.ref().getReference();
                Player.setGameMode(ref, GameMode.Creative, ref.getStore());
                var stock = station.contents();
                test.expect(station.configure(world, at, new int[]{0, 0, 1, 1, 0}), "move the drawing up for a second copy");
                for (var key : List.of("Preview", "Print")) station.click(world, at.x, at.y, at.z, player.ref(), key);
                test.later(1, () -> {
                    test.expect(station.running() && station.progress() == 1 && stock.equals(station.contents()),
                        "a one-cell Creative budget spreads a two-block layout over two ticks");
                });
                test.later(3, () -> {
                    test.expect(!station.running() && station.progress() == 2 && stock.equals(station.contents())
                        && "Rock_Basalt".equals(Blocks.type(world, at.x + 2, at.y + 1, at.z).getId()),
                        "the second Creative block needs no supply and leaves the drawing alone");
                    new SurveySettingsTests(test, world, x, y, z).run(player, then);
                });
            });
        });
    }
}
