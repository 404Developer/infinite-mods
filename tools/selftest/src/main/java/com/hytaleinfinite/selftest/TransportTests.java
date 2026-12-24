package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.transport.DirectControl;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import com.hytaleinfinite.circuitry.transport.ItemSplitter;
import com.hytaleinfinite.circuitry.transport.PipeBooster;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise the transport blocks through real chests, a generator and the shared port API. */
final class TransportTests {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String PIPE = "Circuitry_Item_Pipe";
    private static final String FILTER = "Circuitry_Item_Filter";
    private static final String SPLITTER = "Circuitry_Item_Splitter";
    private static final String BOOSTER = "Circuitry_Pipe_Booster";
    private static final String STICK = "Ingredient_Stick";
    private static final String BAR = "Ingredient_Bar_Copper";

    private final SelfTest test;
    private final World world;
    private final ScreenTests screens;
    private final int x, y, z;

    TransportTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.screens = screens;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int start) {
        test.step(0, () -> {
            // The test world persists between runs. Clear the riser as well as the horizontal line.
            Blocks.place(world, x + 11, y + 1, z + 12, "air", UP);
            for (int i = 0; i <= 14; i++) {
                for (int j = 0; j <= 14; j++) {
                    Blocks.place(world, x + i, y, z + j, "air", UP);
                }
            }
        });
        test.step(start, this::build);
        test.step(start + 5, this::load);
        test.step(start + 9, this::firstPull);
        test.step(start + 28, this::change);
        test.step(start + 48, this::reroute);
        // Overflow reclaims the stale share after one second. The pipe collects on its own clock.
        test.step(start + 68, () -> test.expect(splitter().reserved(EAST) == 2 && count(1, 7, STICK) == 13,
            "overflow keeps the blocked half during the grace period"));
        test.step(start + 80, () -> test.expect(splitter().reserved(EAST) == 0
            && count(1, 7, STICK) + splitter().count() == 15, "after one second the spare share is free for collection"));
        test.step(start + 93, this::finish);
        test.step(start + 7, this::startLine);
        test.step(start + 12, this::extendLine);
        test.step(start + 14, this::checkLine);
        // After the line has been idle long enough to back off, add its destination.
        test.step(start + 231, () -> {
            chest(9, 12).addItemStack(new ItemStack(STICK, 8));
            place(13, 12, CHEST);
        });
        test.step(start + 232, () -> shape(12, 0, 12, "Pipe48", "a new chest joins on the next world tick"));
        test.step(start + 234, () -> {
            test.expect(count(13, 12, STICK) == 8, "joining a destination wakes a sleeping input on the next transfer step");
            place(13, 12, "air");
        });
        test.step(start + 235, () -> shape(12, 0, 12, "Pipe16", "the arm retracts as soon as its chest is gone"));
        return start + 236;
    }

    /** Invoke the game's placement rules exactly as for cables, before any mod tick can help. */
    private void lay(int i, int dy, int j) {
        Vector3i pos = new Vector3i(x + i, y + dy, z + j);
        test.place(pos.x, pos.y, pos.z, PIPE, UP);
        ConnectedBlocksUtil.setConnectedBlockAndNotifyNeighbors(
            world.getChunkStore(), BlockType.getAssetMap().getIndex(PIPE), RotationTuple.NONE, new Vector3i(0, 1, 0), pos,
            Blocks.sectionRef(world, pos.x, pos.y, pos.z), Blocks.section(world, pos.x, pos.y, pos.z));
    }

    private void shape(int i, int dy, int j, String expected, String what) {
        String state = Blocks.state(world, x + i, y + dy, z + j);
        test.expect(expected.equals(state), what + " (expected " + expected + ", got " + state + ")");
    }

    private void startLine() {
        place(9, 12, CHEST);
        lay(10, 0, 12);
        shape(10, 0, 12, "Pipe16", "a pipe sees its source chest during placement");
        lay(11, 0, 12);
        shape(10, 0, 12, "Pipe48", "the existing length joins the new piece immediately");
        shape(11, 0, 12, "Pipe16", "the new piece points back down the line immediately");
        test.expect("circuitry.routing.pull".equals(use(10, 12, WEST)), "set extraction on the player-placed line");
        lay(10, 0, 11);
        test.expect("circuitry.routing.closed".equals(wrenchFromAbove(world, x + 10, y, z + 12, NORTH, .4)),
            "a wrench click on the north arm closes the joint beside an active chest");
        place(10, 11, "air");
    }

    private void extendLine() {
        shape(10, 0, 12, "Pull48", "the marked input is ready for a new branch");
        lay(10, 0, 13);
        shape(10, 0, 12, "Pull56", "adding a branch preserves the marked pipe shape immediately");
        lay(11, 0, 11);
        shape(11, 0, 12, "Pipe20", "the corner turns in the placement operation");
        place(12, 13, "Circuitry_Cable");
        lay(12, 0, 12);
        shape(12, 0, 12, "Pipe16", "an item pipe ignores the power cable next to it");
        shape(11, 0, 12, "Pipe52", "a three-way junction appears immediately");
        lay(11, 1, 12);
        shape(11, 0, 12, "Pipe54", "the junction joins a vertical pipe immediately");
        shape(11, 1, 12, "Pipe1", "the vertical pipe points down immediately");
        lay(10, 0, 8);
        shape(10, 0, 8, "Pipe4", "a splitter is recognised at placement");
        lay(13, 0, 9);
        shape(13, 0, 9, "Pipe0", "an isolated pipe uses its centre instead of the held model");
        test.expect("circuitry.routing.none".equals(use(13, 9, WEST)), "a click on an isolated pipe leaves it ready to connect");
        place(11, 4, CHEST);
        test.place(x + 10, y, z + 4, FILTER, EAST);
        lay(9, 0, 4);
        shape(9, 0, 4, "Pipe32", "a pipe sees a filter facing a chest on placement");
        place(8, 4, "Circuitry_Fuel_Generator");
        lay(10, 0, 11);
    }

    private void checkLine() {
        shape(9, 0, 4, "Pipe48", "the filter stays joined when a machine is placed at the other end");
        shape(10, 0, 12, "Pull56", "a new neighbour leaves the closed arm off the extractor");
        shape(10, 0, 11, "Pipe32", "the pipe across the closed joint also keeps that arm off");
        test.expect(ItemPipe.at(world, x + 10, y, z + 12).pulls(WEST)
            && BlockFrames.of(world).frame(x + 10, y, z + 12) == 49.5f, "the amber band stays on the old end");
        test.expect("circuitry.routing.open".equals(wrenchFromAbove(world, x + 10, y, z + 12, NORTH, .1)),
            "a click near the missing north arm reopens it after the neighbour is replaced");
        place(11, 11, "air");
        test.later(1, () -> {
            shape(10, 0, 12, "Pull60", "reopening the north arm keeps extraction at the west chest");
            shape(11, 0, 12, "Pipe50", "a removed branch disappears on the next world tick");
            test.expect("circuitry.routing.closed".equals(use(11, 12, UP)), "click the vertical joint at a junction");
        });
        test.later(3, () -> {
            shape(11, 0, 12, "Pipe48", "only the vertical arm closes");
            shape(11, 1, 12, "Pipe0", "the upper pipe retracts too");
            test.expect("circuitry.routing.open".equals(PipeInteraction.adjust(world, x + 11, y + 1, z + 12,
                new BlockHit(DOWN, 0, -.15, 0))), "the upper pipe can restore a vertical joint");
        });
        test.later(5, () -> shape(11, 0, 12, "Pipe50", "reopening a vertical joint restores the branch"));
    }

    private void place(int i, int j, String id) { test.place(x + i, y, z + j, id, UP); }

    private String use(int i, int j, Direction d) {
        return PipeInteraction.adjust(world, x + i, y, z + j, new BlockHit(d, .45 * d.dx, .45 * d.dy, .45 * d.dz));
    }

    /** Use the actual hitboxes of both extended arms and retracted centres. */
    static String wrenchFromAbove(World world, int x, int y, int z, Direction side, double offset) {
        Vector3d eye = new Vector3d(x + .5 + side.dx * offset, y + 2.5, z + .5 + side.dz * offset);
        BlockHit hit = BlockHit.of(world, new Vector3i(x, y, z), eye, new Vector3d(0, -1, 0));
        return PipeInteraction.adjust(world, x, y, z, hit);
    }

    private ItemContainer chest(int i, int j) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y, z + j).getItemContainer();
    }

    private int count(int i, int j, String key) {
        return Containers.stacks(chest(i, j)).stream().filter(s -> s.getItemId().equals(key)).mapToInt(ItemStack::getQuantity).sum();
    }

    private ItemPort port(int i, int j, Direction side) {
        return ItemLookup.find(world, x + i, y, z + j, side);
    }

    private ItemSplitter splitter() { return ItemSplitter.at(world, x + 3, y, z + 7); }
    private ItemFilter filter() { return ItemFilter.at(world, x + 2, y, z); }
    private PipeBooster booster() { return PipeBooster.at(world, x + 1, y, z + 5); }

    private void build() {
        // Two simple runs, one filtered and one accelerated.
        for (int j : new int[]{0, 4, 14}) {
            place(0, j, CHEST);
            place(1, j, PIPE);
        }
        test.place(x + 2, y, z, FILTER, EAST);
        place(3, 0, CHEST);
        place(2, 4, CHEST);
        test.place(x + 1, y, z + 5, BOOSTER, NORTH);
        place(2, 14, "Circuitry_Fuel_Generator");
        // A split with two pulling pipes, and a second unit for direct access tests.
        place(3, 7, SPLITTER);
        place(2, 7, PIPE);
        place(4, 7, PIPE);
        place(1, 7, CHEST);
        place(5, 7, CHEST);
        place(10, 7, SPLITTER);
        place(14, 7, SPLITTER);
        test.place(x + 14, y, z + 6, FILTER, SOUTH);
        // Loop with two exits at different distances.
        place(0, 10, CHEST);
        for (int i = 1; i <= 5; i++) {
            place(i, 10, PIPE);
        }
        place(1, 11, PIPE);
        place(2, 11, PIPE);
        place(3, 11, CHEST);
        place(6, 10, CHEST);
        test.place(x + 6, y, z + 1, FILTER, EAST);
        test.place(x + 7, y, z + 1, FILTER, EAST);
        place(8, 1, CHEST);
        test.place(x + 10, y, z + 1, FILTER, EAST);
        test.place(x + 11, y, z + 1, FILTER, WEST);
    }

    private static <T> T saved(Codec<T> codec, T value) {
        return codec.decode(codec.encode(value, new ExtraInfo()), new ExtraInfo());
    }

    private void load() {
        for (String id : new String[]{PIPE, "Circuitry_Fluid_Pipe", SPLITTER}) {
            var interactions = BlockType.getAssetMap().getAsset(id).getInteractions();
            String key = interactions == null ? null : interactions.get(InteractionType.Use);
            var root = key == null ? null : RootInteraction.getAssetMap().getAsset(key);
            test.expect(root != null && root.toPacket().requireNewClick && root.getInteractionIds().length == 1
                && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof DirectControl,
                id + " binds a single direct routing action per bare-hand Use");
        }
        screens.filter(new Vector3i(x + 2, y, z), false);
        directionalFilters();
        ItemFilter f = filter();
        ItemStack copper = new ItemStack(BAR, 19);
        test.expect(f.remember(copper) && !f.remember(copper) && f.accepts(copper)
            && !f.accepts(new ItemStack(STICK, 1)), "the filter remembers one example of a stack");
        ItemFilter saved = saved(ItemFilter.CODEC, f);
        test.expect(saved.accepts(copper) && saved.samples().getItemStack((short) 0).getQuantity() == 1,
            "filter rules survive a save");
        test.expect(port(10, 1, WEST) == null, "a pair of filters pointing into each other has no inventory");
        test.expect(port(2, 0, WEST).insert(copper, true) == 19 && f.lastPass() == 0 && count(3, 0, BAR) == 0,
            "testing capacity through the filter neither moves nor animates items");
        chest(0, 0).addItemStack(new ItemStack(STICK, 7));
        chest(0, 0).addItemStack(copper);
        test.expect("circuitry.routing.pull".equals(use(1, 0, WEST)), "the pipe pulls from its west end");
        ItemPipe pipe = ItemPipe.at(world, x + 1, y, z);
        test.expect(saved(ItemPipe.CODEC, pipe).pulls(WEST), "pipe settings survive a save");
        test.expect("circuitry.routing.pull".equals(use(2, 0, WEST)) && pipe.pulls(EAST)
            && "circuitry.routing.closed".equals(use(1, 0, EAST)) && !pipe.open(EAST)
            && "circuitry.routing.deliver".equals(use(2, 0, WEST)) && pipe.pulls(WEST) && !pipe.pulls(EAST)
            && f.lastPass() == 0, "a filter face selects only its attached pipe end without passing an item");

        chest(0, 4).addItemStack(new ItemStack(STICK, 72));
        var energy = EnergyLookup.find(world, x + 1, y, z + 5, SOUTH);
        test.expect(energy != null && energy.insert(5000, true) == 4000 && energy.insert(96, false) == 96,
            "a booster accepts energy and caps each input at 4000 E");
        use(1, 4, WEST);
        test.expect("circuitry.routing.closed".equals(use(1, 14, EAST))
            && "circuitry.routing.deliver".equals(use(1, 14, EAST)), "fuel inputs cycle only between off and delivery");
        ItemPipe fuel = ItemPipe.at(world, x + 1, y, z + 14);
        var mode = BlockSides.energy(world, x + 2, y, z + 14, WEST);
        test.expect(use(2, 14, NORTH) == null && fuel.open(EAST)
            && "circuitry.routing.closed".equals(use(2, 14, WEST)) && !fuel.open(EAST)
            && "circuitry.routing.deliver".equals(use(1, 14, EAST)) && fuel.open(EAST) && !fuel.pulls(EAST)
            && "circuitry.routing.closed".equals(use(1, 14, EAST))
            && "circuitry.routing.deliver".equals(use(2, 14, WEST))
            && BlockSides.energy(world, x + 2, y, z + 14, WEST) == mode,
            "the generator and its pipe edit one fuel input without altering a power face");
        chest(0, 14).addItemStack(new ItemStack("Ingredient_Charcoal", 2));
        use(1, 14, WEST);

        ItemPipe left = ItemPipe.at(world, x + 2, y, z + 7);
        test.expect("circuitry.routing.pull".equals(use(3, 7, WEST)) && splitter().output(WEST)
            && left.pulls(EAST) && !splitter().output(EAST)
            && "circuitry.routing.closed".equals(use(2, 7, EAST)) && !left.open(EAST) && !splitter().output(WEST)
            && "circuitry.routing.deliver".equals(use(3, 7, WEST)) && left.open(EAST) && !left.pulls(EAST),
            "a horizontal splitter face mirrors its pipe through pull, close and reconnect");
        use(2, 7, EAST);
        use(4, 7, WEST);
        test.expect(splitter().output(WEST) && splitter().output(EAST), "pipe controls also configure the adjoining splitter");
        port(3, 7, NORTH).insert(new ItemStack(STICK, 14), false);
        strictAndRound();
        automaticSides();
        chest(0, 10).addItemStack(new ItemStack(STICK, 9));
        use(1, 10, WEST);
    }

    private void directionalFilters() {
        var outer = ItemFilter.at(world, x + 6, y, z + 1);
        var inner = ItemFilter.at(world, x + 7, y, z + 1);
        var through = port(6, 1, WEST);
        var copper = new ItemStack(BAR, 2);
        var sticks = new ItemStack(STICK, 5);
        outer.remember(copper);
        inner.remember(copper);
        chest(8, 1).addItemStack(sticks);
        test.expect(!outer.inputOnly() && !inner.inputOnly() && through.extract(1, s -> true, false) == null,
            "a new chain protects the withdrawal as well as the deposit");
        outer.toggleDirection();
        test.expect(through.extract(1, s -> true, false) == null && through.insert(sticks, false) == 0,
            "Input only on a wrapper cannot bypass the inner filter");
        inner.toggleDirection();
        var simulated = through.extract(5, s -> true, true);
        test.expect(sticks.equals(simulated) && count(8, 1, STICK) == 5 && through.insert(sticks, false) == 0
                && through.extract(2, s -> BAR.equals(s.getItemId()), false) == null
                && sticks.equals(through.extract(5, s -> true, false)) && count(8, 1, STICK) == 0,
            "Input only allows a real withdrawal, respects caller filters and continues to reject deposits");
        var grade = copper.withQuality(copper.getQualityIndex() == 1 ? 2 : 1);
        outer.cycleData();
        test.expect(outer.accepts(grade), "Data alone ignores a quality difference");
        outer.cycleData();
        var copy = saved(ItemFilter.CODEC, outer);
        test.expect(through.insert(grade, true) == 0 && through.insert(copper, false) == 2
                && copy.inputOnly() && copy.matchesQuality() && !copy.accepts(grade)
                && outer.clone().inputOnly() && !outer.clone().accepts(grade),
            "Data + tier distinguishes item quality and survives save and movement with direction");
        outer.cycleData();
        test.expect(!outer.matchesData() && !outer.matchesQuality() && through.insert(grade, true) == 2,
            "the comparison cycles back to matching the item ID");
        exactTools(through, outer, inner);
    }

    private void exactTools(ItemPort through, ItemFilter outer, ItemFilter inner) {
        var pick = new ItemStack("Tool_Pickaxe_Iron").withMaxDurability(80).withDurability(42)
            .withMetadata("Batch", Codec.INTEGER, 37);
        var different = pick.withMetadata("Batch", Codec.INTEGER, 38);
        var worn = pick.withDurability(41);
        var repaired = pick.withMaxDurability(81).withDurability(42);
        var grade = pick.withQuality(pick.getQualityIndex() == 1 ? 2 : 1);
        for (var filter : new ItemFilter[]{outer, inner}) {
            filter.samples().clear();
            filter.toggleDirection();
            filter.remember(pick);
        }
        outer.configure(false, true, false);
        inner.configure(false, false, true);
        test.expect(outer.accepts(worn) && !inner.accepts(worn) && !inner.accepts(repaired)
                && inner.accepts(different) && !outer.accepts(different) && through.insert(grade, true) == 1,
            "filters can compare the saved label and both wear values independently of tier");
        outer.cycleData();
        var saved = saved(ItemFilter.CODEC, inner);
        test.expect(saved.matchesWear() && saved.accepts(pick) && !saved.accepts(worn) && !saved.accepts(repaired),
            "a loaded wear filter keeps exact current and maximum durability");
        chest(8, 1).clear();
        for (var item : new ItemStack[]{different, worn, repaired, grade}) {
            test.expect(through.insert(item, false) == 0, "the chained deposit rejects a mismatched pick");
            chest(8, 1).addItemStack(item);
        }
        test.expect(through.insert(pick, false) == 1 && pick.equals(through.extract(1, i -> true, true))
                && pick.equals(through.extract(1, i -> true, false)) && through.extract(1, i -> true, false) == null
                && count(8, 1, pick.getItemId()) == 4,
            "the chain skips every near match on withdrawal and returns the exact tool once");
        outer.configure(true, true, false);
        test.expect(through.insert(pick, false) == 0 && through.insert(different, true) == 1
                && different.equals(through.extract(1, different::equals, false))
                && grade.equals(through.extract(1, grade::equals, false)) && count(8, 1, pick.getItemId()) == 2,
            "inverting the outer rule leaves wear enforcement in the inner filter");
    }

    private void automaticSides() {
        var split = ItemSplitter.at(world, x + 14, y, z + 7);
        var input = port(14, 7, WEST);
        var south = port(14, 7, SOUTH);
        var east = port(14, 7, EAST);
        var sticks = new ItemStack(STICK, 9);
        test.expect(input.insert(sticks, true) == 9 && input.canExtract() && split.count() == 0
                && input.insert(sticks, false) == 9 && !input.canExtract() && input.extract(1, i -> true, false) == null,
            "a fresh splitter learns a horizontal input only on an actual delivery");
        test.expect(sticks.withQuantity(3).equals(south.extract(3, i -> true, true))
                && south.extract(3, i -> false, false) == null && !split.output(SOUTH) && split.count() == 9
                && sticks.withQuantity(3).equals(south.extract(3, i -> true, false))
                && split.output(SOUTH) && !south.canInsert() && split.reserved(SOUTH) == 6,
            "only a real withdrawal commits an automatic output");
        test.expect(sticks.withQuantity(3).equals(east.extract(9, i -> true, true)) && !split.output(EAST)
                && split.reserved(SOUTH) == 6 && sticks.withQuantity(2).equals(east.extract(2, i -> true, false))
                && split.count() == 4 && split.reserved(EAST) == 1 && split.reserved(SOUTH) == 3,
            "discovering a second output redistributes the stored stack once without losing a share");
        var restored = saved(ItemSplitter.CODEC, split);
        test.expect(restored.port(NORTH).canExtract() && !restored.port(WEST).canExtract() && restored.output(SOUTH)
                && restored.reserved(EAST) == 1 && restored.reserved(SOUTH) == 3,
            "learned and unused sides survive reload with the current reservations");
        var legacy = ItemSplitter.CODEC.encode(split, new ExtraInfo()).asDocument();
        legacy.remove("Inputs");
        var older = ItemSplitter.CODEC.decode(legacy, new ExtraInfo());
        test.expect(!older.port(NORTH).canExtract() && older.port(NORTH).canInsert() && older.output(EAST)
                && older.output(SOUTH) && older.count() == 4,
            "legacy splitters retain every former input without exposing the stored items to new outputs");
        test.expect(sticks.withQuantity(1).equals(east.extract(9, i -> true, false))
                && sticks.withQuantity(3).equals(south.extract(9, i -> true, false)) && split.count() == 0,
            "automatic splitter reservations deliver the last four units exactly once");

        var north = port(14, 6, NORTH);
        var rule = ItemFilter.at(world, x + 14, y, z + 6);
        rule.remember(new ItemStack(BAR));
        test.expect(input.insert(sticks.withQuantity(12), false) == 12 && north.extract(4, i -> true, false) == null
                && !split.output(NORTH) && split.reserved(EAST) == 6 && split.reserved(SOUTH) == 6,
            "a rejecting mounted filter cannot teach a splitter an exit or take another exit's share");
        rule.remember(sticks);
        var lot = sticks.withQuantity(4);
        test.expect(lot.equals(north.extract(9, i -> true, true)) && !split.output(NORTH) && split.count() == 12
                && split.reserved(EAST) == 6 && split.reserved(SOUTH) == 6,
            "a filtered preview reports the proposed split without reserving it");
        test.expect(lot.equals(north.extract(9, i -> true, false)) && split.output(NORTH)
                && lot.equals(east.extract(9, i -> true, false)) && lot.equals(south.extract(9, i -> true, false))
                && north.extract(9, i -> true, false) == null && split.count() == 0,
            "a permitted filtered pull activates the third exit and all twelve items leave once");
    }

    private void strictAndRound() {
        use(10, 7, NORTH);
        use(10, 7, EAST);
        ItemPort a = port(10, 7, NORTH);
        ItemPort b = port(10, 7, EAST);
        ItemPort in = port(10, 7, UP);
        in.insert(new ItemStack(STICK, 5), false);
        ItemSplitter s = ItemSplitter.at(world, x + 10, y, z + 7);
        test.expect(a.extract(9, i -> true, true).getQuantity() == 3 && s.count() == 5 && !a.canInsert(),
            "the first odd item is reserved for the north, probes consume nothing");
        in.insert(new ItemStack(STICK, 1), false);
        ItemSplitter copy = saved(ItemSplitter.CODEC, s);
        test.expect(copy.reserved(NORTH) == 3 && copy.reserved(EAST) == 3 && copy.count() == 6,
            "remainders rotate and saved reservations balance");
        test.expect("circuitry.routing.overflow".equals(use(10, 7, UP)) && "circuitry.routing.round_robin".equals(use(10, 7, UP)),
            "the top cycles the three distribution modes");
        test.expect(b.extract(1, i -> true, false) == null && a.extract(2, i -> true, true) != null
            && a.extract(2, i -> true, false).getQuantity() == 2 && a.extract(2, i -> true, false) == null
            && b.extract(8, i -> true, false).getQuantity() == 4 && s.count() == 0,
            "round robin advances only on a real withdrawal");
    }

    private void firstPull() {
        test.expect(count(3, 0, BAR) == 8 && count(0, 0, STICK) == 7,
            "a normal pull skips a rejected first slot and moves eight");
        test.expect(Blocks.state(world, x + 1, y, z).equals("Pull48")
            && BlockFrames.of(world).frame(x + 1, y, z) == 49.5f, "only the west band lights on a straight pipe");
        screens.filter(new Vector3i(x + 2, y, z), true);
        test.expect(count(2, 4, STICK) == 72 && booster().getAmount() == 32,
            "two accelerated pulls empty 72 items for exactly 64 E");
        test.expect("Working".equals(Blocks.state(world, x + 1, y, z + 5)), "the active booster spins");
    }

    private void change() {
        test.expect(count(0, 0, BAR) == 0 && count(3, 0, BAR) == 19 && count(0, 0, STICK) == 7,
            "the allow list keeps the rejected stack in its chest");
        filter().configure(true, false, false);
        test.expect(port(2, 0, WEST).extract(1, i -> true, true) == null, "the block list protects extraction too");
        test.expect(booster().getAmount() == 32 && saved(PipeBooster.CODEC, booster()).getAmount() == 32
            && "Ready".equals(Blocks.state(world, x + 1, y, z + 5)), "the parked booster retains its charge");
        test.expect("circuitry.routing.closed".equals(use(1, 4, SOUTH)), "clicking the booster arm disconnects it");
        test.later(2, () -> test.expect("Retracting".equals(Blocks.state(world, x + 1, y, z + 5)),
            "the booster withdraws its head when disconnected"));
        test.expect(count(0, 14, "Ingredient_Charcoal") == 0 && Generators.at(world, x + 2, y, z + 14).getAmount() > 0,
            "a pipe fuels a running generator");
        test.expect(count(1, 7, STICK) == 7 && count(5, 7, STICK) == 7 && splitter().count() == 0,
            "even split sends seven items down each pipe");
        test.expect("circuitry.routing.pull".equals(use(4, 7, EAST))
            && "circuitry.routing.closed".equals(use(4, 7, EAST)), "a chest end cycles from delivery to extraction to off");
        port(3, 7, NORTH).insert(new ItemStack(STICK, 8), false);

        test.expect(count(3, 11, STICK) == 9 && count(6, 10, STICK) == 0, "the nearest chest wins even on a loop");
        ItemContainer near = chest(3, 11);
        int max = new ItemStack(STICK, 1).getItem().getMaxStack();
        for (short slot = 0; slot < near.getCapacity(); slot++) {
            near.setItemStackForSlot(slot, new ItemStack(STICK, slot == 0 ? max - 2 : max));
        }
        chest(0, 10).addItemStack(new ItemStack(STICK, 8));
    }

    private void reroute() {
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 1, y, z + 5)), "the detached booster is folded");
        test.expect("circuitry.routing.open".equals(use(1, 4, SOUTH)), "the same click reconnects the booster");
        test.later(2, () -> test.expect("Extending".equals(Blocks.state(world, x + 1, y, z + 5)),
            "the booster locks onto a reconnected pipe"));
        test.expect(count(3, 0, STICK) == 7 && count(3, 0, BAR) == 19, "changing the filter reroutes without replacing blocks");
        test.expect(count(1, 7, STICK) == 11 && count(5, 7, STICK) == 7 && splitter().reserved(EAST) == 4,
            "an obstructed exit keeps its share in strict mode");
        use(3, 7, UP);
        test.expect(count(6, 10, STICK) == 6 && count(0, 10, STICK) == 0,
            "the nearest chest takes two and the other receives the remaining six once");
        test.expect("circuitry.routing.closed".equals(use(2, 10, EAST)), "one click splits the pipe run");
        test.expect("circuitry.routing.pull".equals(use(2, 11, EAST))
            && "circuitry.routing.closed".equals(use(2, 11, EAST)), "close the other route at its chest");
        chest(0, 10).addItemStack(new ItemStack(STICK, 3));
        test.later(13, () -> {
            test.expect(count(0, 10, STICK) == 3, "cutting both paths stops the network");
            test.expect("circuitry.routing.open".equals(wrenchFromAbove(world, x + 3, y, z + 10, WEST, .1)),
                "either side can rejoin the network");
        });
    }

    private void finish() {
        test.expect("circuitry.routing.deliver".equals(wrenchFromAbove(world, x + 4, y, z + 7, EAST, .1)),
            "a disconnected chest end reopens for delivery");
        test.expect(count(6, 10, STICK) == 9 && count(0, 10, STICK) == 0, "the rejoined network resumes");
        test.expect(count(1, 7, STICK) == 15 && count(5, 7, STICK) == 7 && splitter().count() == 0,
            "overflow reassigns exactly the four items that could not leave");
    }
}
