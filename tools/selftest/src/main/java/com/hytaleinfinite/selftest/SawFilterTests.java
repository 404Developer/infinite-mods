package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.machine.Saw;
import com.hytaleinfinite.kinetic.machine.SawCuts;
import com.hytaleinfinite.kinetic.machine.Saws;
import java.util.ArrayList;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A blocked stone saw, a cycling plank saw, two masonry passes and a slow table for mismatches. */
record SawFilterTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SAW = "Kinetic_Mechanical_Saw";
    private static final String STONE = "Rock_Stone";
    private static final String SLAB = "Rock_Stone_Half";
    private static final String STAIRS = "Rock_Stone_Stairs";
    private static final String PLANKS = "Wood_Hardwood_Planks";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String MARBLE = "Rock_Marble_Cobble";
    private static final String BRICK = "Rock_Marble_Brick";
    private static final String PILLAR = "Rock_Marble_Brick_Pillar_Middle";

    int schedule() {
        test.step(0, this::clear);
        test.step(220, this::build);
        test.step(229, this::power);
        test.step(234, this::rules);
        test.step(240, this::load);
        test.step(267, this::startStone);
        test.step(307, this::blocked);
        test.step(338, this::released);
        test.step(365, this::reverse);
        test.step(420, this::finished);
        test.step(431, this::cleared);
        String[] cuts = {"Fence", "Planks_Half", "Stairs", "Beam", "Fence"};
        for (int i = 0; i < cuts.length; i++) {
            int t = 242 + 40 * i;
            ItemStack expected = new ItemStack("Wood_Hardwood_" + cuts[i], cuts[i].equals("Stairs") ? 1 : 2);
            test.step(t, () -> cycle(expected));
            test.step(t + 32, () -> test.expect(expected.equals(take(4, 2)),
                "plank saw delivers " + Format.items(expected)));
        }
        test.step(435, this::packageLoad);
        test.step(459, this::packageExit);
        test.step(480, this::invalidPackage);
        test.step(504, () -> test.expect(new ItemStack(Parcel.SMALL, 1).equals(take(1, 4)),
            "unreadable freight reaches the depot sealed"));
        test.step(510, this::structural);
        test.step(552, () -> {
            test.expect(new ItemStack("Furniture_Crude_Door").equals(take(1, 4)), "two boards make one working door");
            test.expect(choose(1, 3, "Rock_Stone_Brick_Beam")
                && port(1, 3).insert(new ItemStack("Rock_Stone_Brick", 5), false) == 1,
                "a structural stone recipe accepts a brick by resource type");
        });
        test.step(594, () -> test.expect(new ItemStack("Rock_Stone_Brick_Beam", 2).equals(take(1, 4)),
            "the masonry blade uses the bench's exact output quantity"));
        var tag = Parcel.tune(new ItemStack(Parcel.TAG), "Yard [1-3]");
        var elsewhere = Parcel.seal(List.of(markedBoard()), "Yard 4");
        test.step(600, () -> {
            test.expect(Saws.filter(world, at(1, 3), tag) && port(1, 3).insert(elsewhere, false) == 1
                && Inspector.inspect(world, x + 1, y, z + 3).stream().anyMatch(s -> s.contains("Other address")),
                "an address stencil lets the wrong package ride past the blade sealed");
            test.expect(Saws.filter(world, at(1, 3), null), "clear the stencil in mid-trip");
        });
        test.step(626, () -> {
            test.expect(elsewhere.equals(take(1, 4)), "the intake decision survives a mid-trip edit");
            test.expect(Saws.filter(world, at(1, 3), tag)
                && port(1, 3).insert(Parcel.seal(List.of(markedBoard()), "Yard 2"), false) == 1,
                "send matching mail down the same saw");
            var saved = Saw.CODEC.decode(Saw.CODEC.encode(saw(1), new ExtraInfo()), new ExtraInfo());
            test.expect(saved.rule() != null && !saved.rule().accepts(elsewhere), "retain the mail stencil in a saved blade");
        });
        test.step(652, () -> test.expect(markedBoard().equals(take(1, 4)), "open only the shipment in the requested range"));
        test.step(660, this::clear);
        return 661;
    }

    private void clear() {
        for (int i = 0; i <= 11; i++) {
            for (int j = 0; j <= 6; j++) {
                for (int h = 2; h >= 0; h--) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void table(int i, int j) {
        test.place(x + i - 1, y, z + j, "Kinetic_Creative_Motor", EAST);
        test.place(x + i, y, z + j, SAW, UP);
    }

    private void build() {
        for (int i : new int[]{1, 4, 7, 10}) {
            table(i, 3);
            test.place(x + i, y, z + (i == 7 ? 1 : 2), "Kinetic_Depot", UP);
        }
        table(7, 2);
        test.place(x + 1, y, z + 4, "Kinetic_Depot", UP);
        test.place(x + 10, y, z + 6, SAW, EAST);
    }

    private void power() {
        KineticSource.set(world, x, y, z + 3, 0);
        KineticSource.set(world, x + 3, y, z + 3, 128);
        KineticSource.set(world, x + 6, y, z + 3, 128);
        KineticSource.set(world, x + 6, y, z + 2, 128);
        KineticSource.set(world, x + 9, y, z + 3, 16);
        var cuts = MachineRecipes.of(SAW).stream().filter(r -> r.getId().startsWith("Kinetic_Cutting_")).toList();
        test.expect(cuts.stream().filter(r -> r.getId().startsWith("Kinetic_Cutting_Wood_")).count() == 44
            && cuts.stream().filter(r -> r.getId().startsWith("Kinetic_Cutting_Rock_")).count() == 198
            && cuts.stream().allMatch(r -> r.getInput().length == 1
                && r.getInput()[0].getQuantity() == 1 && r.getOutputs().length == 1 && r.getTimeSeconds() == 2.5f
                && Item.getAssetMap().getAsset(r.getInput()[0].getItemId()) != null
                && Item.getAssetMap().getAsset(r.getOutputs()[0].getItemId()) != null),
            "44 wood and 198 masonry cuts use real blocks and run for 50 steps");
        test.expect(cuts.stream().filter(r -> r.getOutputs()[0].getQuantity() > 1).allMatch(r ->
            MachineRecipes.find(SAW, r.getOutputs()[0].toItemStack()) == null),
            "no doubled piece feeds another cutting recipe");
    }

    private Vector3i at(int i, int j) {
        return new Vector3i(x + i, y, z + j);
    }

    private Saw saw(int i) {
        return Saws.at(world, x + i, y, z + 3);
    }

    private ItemPort port(int i, int j) {
        return ItemLookup.find(world, x + i, y, z + j, UP);
    }

    private ItemStack take(int i, int j) {
        return port(i, j).extract(64, s -> true, false);
    }

    private boolean choose(int i, int j, String product) {
        return Saws.filter(world, at(i, j), new ItemStack(product, 1));
    }

    private static ItemStack markedBoard() {
        return new ItemStack(PLANKS, 1, new BsonDocument("Lot", new BsonString("Oak")));
    }

    private void rules() {
        var target = at(1, 3);
        ItemStack half = new ItemStack(SLAB), stairs = new ItemStack(STAIRS);
        var products = new HandlingFilter().sample(half).sample(stairs);
        var card = RoutingTools.write(new ItemStack(Handling.FILTER), products);
        test.expect(Saws.filter(world, target, card) && saw(1).rule().samples().equals(List.of(SLAB, STAIRS))
            && !Saws.filter(world, target, new ItemStack(Handling.FILTER)),
            "copy a product list onto the stopped saw and reject a blank card");
        var picked = new java.util.HashSet<String>();
        var stone = new ItemStack(STONE);
        for (int i = 0; i < 4; i++) {
            var hand = new ArrayList<ItemStack>();
            test.expect(port(1, 3).insert(stone, false) == 1 && saw(1).planned() != null,
                "a listed product can be selected from stone");
            if (saw(1).planned() != null) picked.add(saw(1).planned().getItemId());
            Saws.use(world, target, null, hand);
            test.expect(hand.equals(List.of(stone)), "retrieve the uncut stone with no sample payout");
        }
        test.expect(picked.equals(java.util.Set.of(SLAB, STAIRS)), "a list cycles only its matching products");
        var attr = new ItemStack(Handling.ATTRIBUTE);
        var named = HandlingFilter.read(attr).resetProperties().cycle(HandlingFilter.Trait.NAME).sample(half);
        test.expect(Saws.filter(world, target, RoutingTools.write(attr, named))
            && port(1, 3).insert(stone, false) == 1 && half.withQuantity(2).equals(saw(1).planned()),
            "an attribute card selects the product by name");
        var saved = Saw.CODEC.decode(Saw.CODEC.encode(saw(1), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.rule() != null && saved.rule().attribute() && saved.rule().accepts(half)
            && !saved.rule().accepts(stairs) && saved.clone().rule().accepts(half),
            "a saved saw retains its attribute rule");
        test.expect(Saws.filter(world, target, RoutingTools.write(new ItemStack(Handling.FILTER), products.change(false)))
            && half.withQuantity(2).equals(saw(1).planned()), "changing to a deny list leaves the running job alone");
        Saws.use(world, target, null, new ArrayList<>());
        test.expect(port(1, 3).insert(stone, false) == 1 && !products.accepts(saw(1).planned())
            && Saws.filter(world, target, null) && saw(1).rule() == null, "the deny list excludes both results until cleared");
        Saws.use(world, target, null, new ArrayList<>());
    }

    private void load() {
        ItemStack sample = new ItemStack(SLAB, 7);
        test.expect(!choose(10, 6, SLAB), "a tree saw has no recipe filter");
        test.expect(Saws.filter(world, at(1, 3), sample) && sample.getQuantity() == 7 && saw(1).contents().isEmpty(),
            "choosing an output spends no sample and puts nothing on the table");
        test.expect(!choose(1, 3, IRON) && SLAB.equals(saw(1).filter()), "a bad sample leaves the filter alone");
        test.expect(port(1, 2).insert(new ItemStack(IRON, 1), false) == 1, "obstruct the north stone depot");
        test.expect(Saws.use(world, at(1, 3), new ItemStack(STONE, 3), new ArrayList<>()) == 1
            && new ItemStack(SLAB, 2).equals(saw(1).planned()), "one hand-fed stone selects two half slabs");
        test.expect(choose(1, 3, STAIRS), "change the next cut while this one waits for power");
        test.expect(choose(7, 3, BRICK) && choose(7, 2, PILLAR) && port(7, 3).insert(new ItemStack(MARBLE, 1), false) == 1,
            "a cobble saw feeds a pillar saw");
        test.expect(choose(10, 3, STAIRS) && port(10, 3).insert(markedBoard(), false) == 1
            && saw(10).planned() == null, "a cut from the wrong material takes the short pass");
        test.expect(Inspector.inspect(world, x + 10, y, z + 3).stream().anyMatch(s -> s.contains("unchanged")),
            "the Probe explains a mismatch before the blade");
    }

    private void startStone() {
        test.expectSpeed(x + 1, y, z + 3, 0, "the filtered saw waits for its drive");
        var data = Saw.CODEC.encode(saw(1), new ExtraInfo());
        Saw saved = Saw.CODEC.decode(data, new ExtraInfo());
        test.expect(STAIRS.equals(saved.filter()) && new ItemStack(SLAB, 2).equals(saved.planned())
            && Saw.CODEC.encode(saved.clone(), new ExtraInfo()).equals(data),
            "save, load and clone keep both the pending cut and the next filter");
        data.asDocument().put("Job", new BsonString("Kinetic_Milling_Stone"));
        test.expect(Saw.CODEC.decode(data, new ExtraInfo()).planned() == null, "a changed pack cannot substitute a mill recipe");
        for (String key : List.of("Job", "Filter", "Duration", "Selection")) {
            data.asDocument().remove(key);
        }
        Saw old = Saw.CODEC.decode(data, new ExtraInfo());
        test.expect(old.filter().isEmpty() && old.planned() == null && new ItemStack(STONE, 1).equals(old.contents().getFirst()),
            "a stone travelling in an older world stays uncut");
        var displayed = Saws.shown(world, x + 1, y, z + 3);
        test.expect(displayed.size() == 2 && displayed.get(0) != null && STONE.equals(displayed.get(0).getItemId())
            && displayed.get(1) != null && STAIRS.equals(displayed.get(1).getItemId())
            && saw(1).contents().size() == 1 && take(1, 3) == null,
            "the table shows stock and a sample separately, with neither available to extract");
        var lines = Inspector.inspect(world, x + 1, y, z + 3);
        test.expect(lines.stream().anyMatch(s -> s.contains(Format.items(new ItemStack(SLAB, 2))))
            && lines.stream().anyMatch(s -> s.startsWith("Filter set to ")) && lines.stream().anyMatch(s -> s.startsWith("Feed ")),
            "the Probe distinguishes the current cut, desired product and matching stock");
        KineticSource.set(world, x, y, z + 3, 128);
    }

    private void cycle(ItemStack expected) {
        ItemStack boards = new ItemStack(PLANKS, 5);
        var input = port(4, 3);
        test.expect(input.insert(boards, true) == 1 && input.insert(boards, true) == 1
            && saw(4).contents().isEmpty() && input.insert(boards, false) == 1 && input.insert(boards, false) == 0,
            "the cycling saw reserves just one board");
        var data = Saw.CODEC.encode(saw(4), new ExtraInfo());
        Saw saved = Saw.CODEC.decode(data, new ExtraInfo());
        test.expect(expected.equals(saw(4).planned()) && expected.equals(saved.planned())
            && Saw.CODEC.encode(saved, new ExtraInfo()).equals(data), "only a real intake advances to " + Format.items(expected));
    }

    private void blocked() {
        var blocked = port(1, 3);
        test.expect(new ItemStack(SLAB, 2).equals(blocked.extract(8, s -> true, true))
            && blocked.insert(new ItemStack(STONE, 1), false) == 0, "the first cut waits intact at the obstructed exit");
        test.expect(new ItemStack(SLAB, 1).equals(blocked.extract(1, s -> true, false))
            && new ItemStack(IRON, 1).equals(take(1, 2)), "take one slab and unblock the depot");
        test.expect(new ItemStack(PILLAR, 1).equals(take(7, 1)), "two filtered tables make one matching marble pillar");
        DroppedItems.drop(world, x + 7.5, y + .95, z + 3.5, new ItemStack("Rock_Stone_Cobble", 1));
        test.expect(markedBoard().equals(take(10, 2)), "the wrong wood passes through with its original metadata");
        test.expect(port(10, 3).insert(new ItemStack(STONE, 1), false) == 1, "now feed matching stone");
    }

    private void released() {
        test.expect(new ItemStack(SLAB, 1).equals(take(1, 2)) && saw(1).contents().isEmpty(),
            "the last slab leaves exactly once");
        test.expect(port(1, 3).insert(new ItemStack(STONE, 1), false) == 1, "feed the changed filter");
        test.expect(new ItemStack(STAIRS, 1).equals(saw(10).planned()) && take(10, 2) == null,
            "the matching stone takes the longer trip to the blade");
    }

    private void reverse() {
        test.expect(new ItemStack(STAIRS, 1).equals(take(1, 2)), "the edited filter applies on the next intake");
        test.expect(new ItemStack("Rock_Stone_Cobble", 1).equals(take(7, 1)), "a loose mismatched block gets past both tables");
        KineticSource.set(world, x, y, z + 3, -128);
        test.expect(port(1, 3).insert(new ItemStack(STONE, 1), false) == 1, "send the next piece back the other way");
    }

    private void finished() {
        test.expect(new ItemStack(STAIRS, 1).equals(take(1, 4)) && STAIRS.equals(saw(1).filter()),
            "reversing the shaft preserves the filter");
        test.expect(new ItemStack(STAIRS, 1).equals(take(10, 2)), "the slow saw finishes one stair");
        ItemStack board = new ItemStack(PLANKS, 1);
        test.expect(port(1, 3).insert(board, false) == 1 && Saws.filter(world, at(1, 3), null)
            && saw(1).filter().isEmpty() && saw(1).planned() == null && saw(1).contents().equals(List.of(board)),
            "clearing the filter neither steals nor upgrades a passing item");
        List<ItemStack> hand = new ArrayList<>();
        Saws.use(world, at(1, 3), null, hand);
        test.expect(hand.equals(List.of(board)) && port(1, 3).insert(board, false) == 1 && saw(1).planned() != null,
            "an empty hand retrieves the load and the cleared table cycles again");
        test.expect(Inspector.inspect(world, x + 1, y, z + 3).stream().anyMatch(s -> s.startsWith("Other cuts")),
            "the Probe offers alternate products for an unfiltered load");
        Saws.use(world, at(1, 3), null, hand);
    }

    private static List<ItemStack> shipment() {
        return java.util.stream.IntStream.rangeClosed(1, Parcel.SLOTS).mapToObj(n -> markedBoard().withQuantity(n)).toList();
    }

    private void packageLoad() {
        var box = Parcel.seal(shipment(), "Wood shop");
        test.expect(port(1, 4).insert(new ItemStack(IRON, 1), false) == 1 && choose(1, 3, SLAB)
            && port(1, 3).insert(box, true) == 1 && saw(1).contents().isEmpty() && port(1, 3).insert(box, false) == 1
            && Inspector.inspect(world, x + 1, y, z + 3).stream().anyMatch(s -> s.contains("Opening package")),
            "a powered blade accepts a full shipment independently of the cutting filter");
    }

    private void packageExit() {
        var saved = Saw.CODEC.decode(Saw.CODEC.encode(saw(1), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.contents().equals(shipment()), "a blocked blade saves all nine original marked stacks in order");
        var taken = new ArrayList<ItemStack>();
        Saws.use(world, at(1, 3), null, taken);
        test.expect(taken.equals(shipment()) && saw(1).contents().isEmpty()
            && new ItemStack(IRON).equals(take(1, 4)), "retrieve the opened shipment exactly once");
        test.expect(port(1, 3).insert(Parcel.seal(List.of(markedBoard()), 1), false) == 1,
            "accept a small package on the same blade");
    }

    private void invalidPackage() {
        test.expect(markedBoard().equals(take(1, 4)) && port(1, 3).insert(new ItemStack(Parcel.SMALL, 1), false) == 1,
            "the small package opens without recutting its contents");
    }

    private void structural() {
        int added = SawCuts.matching(null, "").size() - MachineRecipes.of(SAW).size();
        test.expect(added > 300, "the saw discovers structural bench recipes from the active packs · " + added);
        var boards = new ItemStack("Wood_Softwood_Planks", 5);
        for (String id : List.of("Furniture_Crude_Sign", "Furniture_Crude_Trapdoor", "Wood_Softwood_Fence_Gate")) {
            test.expect(!SawCuts.matching(boards, id).isEmpty(), "select the building cut for " + id);
        }
        var options = new HandlingFilter().sample(new ItemStack("Wood_Softwood_Stairs"))
            .sample(new ItemStack("Furniture_Crude_Door"));
        var card = RoutingTools.write(new ItemStack(Handling.FILTER), options);
        test.expect(Saws.filter(world, at(1, 3), card), "a single saw card selects both stairs and doors");
        var input = port(1, 3);
        for (int i = 0; i < 3; i++) {
            var one = boards.withQuantity(1);
            test.expect(input.insert(one, true) == 1 && saw(1).contents().isEmpty()
                && input.insert(one, false) == 1 && new ItemStack("Wood_Softwood_Stairs").equals(saw(1).planned()),
                "the next affordable cut uses a single board even when a door would be next");
            Saws.use(world, at(1, 3), null, new ArrayList<>());
        }
        test.expect(input.insert(boards, true) == 2 && input.insert(boards, false) == 2
            && new ItemStack("Furniture_Crude_Door").equals(saw(1).planned()),
            "a larger offer still reaches the skipped door");
        Saws.use(world, at(1, 3), null, new ArrayList<>());
        test.expect(choose(1, 3, "Furniture_Crude_Door")
            && port(1, 3).insert(boards.withQuantity(1), false) == 0 && saw(1).contents().isEmpty(),
            "a two-board door never takes a lone board");
        test.expect(port(1, 3).insert(boards, true) == 2 && saw(1).contents().isEmpty()
            && port(1, 3).insert(boards, false) == 2 && saw(1).contents().equals(List.of(boards.withQuantity(2))),
            "a structural job takes exactly its cost and simulation spends nothing");
        var saved = Saw.CODEC.decode(Saw.CODEC.encode(saw(1), new ExtraInfo()), new ExtraInfo());
        test.expect(new ItemStack("Furniture_Crude_Door").equals(saved.planned()),
            "a structural cut keeps its actual recipe through a reload");
    }

    private void cleared() {
        test.expect(Saws.shown(world, x + 1, y, z + 3).stream().allMatch(item -> item == null)
            && saw(1).contents().isEmpty() && take(1, 3) == null, "clearing the sample leaves no display or loose product");
    }
}
