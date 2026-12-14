package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import com.hytaleinfinite.circuitry.transport.ItemSplitter;
import com.hytaleinfinite.circuitry.transport.PipeBooster;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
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
        return start + 94;
    }

    private void place(int i, int j, String id) { test.place(x + i, y, z + j, id, UP); }

    private String use(int i, int j, Direction d) {
        return PipeInteraction.use(world, x + i, y, z + j, new BlockHit(d, .45 * d.dx, .45 * d.dy, .45 * d.dz));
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
        // Loop with two exits at different distances.
        place(0, 10, CHEST);
        for (int i = 1; i <= 5; i++) {
            place(i, 10, PIPE);
        }
        place(1, 11, PIPE);
        place(2, 11, PIPE);
        place(3, 11, CHEST);
        place(6, 10, CHEST);
        test.place(x + 10, y, z + 1, FILTER, EAST);
        test.place(x + 11, y, z + 1, FILTER, WEST);
    }

    private void load() {
        screens.filter(new Vector3i(x + 2, y, z), false);
        ItemFilter f = filter();
        ItemStack copper = new ItemStack(BAR, 19);
        test.expect(f.remember(copper) && !f.remember(copper) && f.accepts(copper)
            && !f.accepts(new ItemStack(STICK, 1)), "the filter remembers one example of a stack");
        ItemFilter saved = ItemFilter.CODEC.decode(ItemFilter.CODEC.encode(f));
        test.expect(saved.accepts(copper) && saved.samples().getItemStack((short) 0).getQuantity() == 1,
            "filter rules survive a save");
        test.expect(port(10, 1, WEST) == null, "a pair of filters pointing into each other has no inventory");
        test.expect(port(2, 0, WEST).insert(copper, true) == 19 && f.lastPass() == 0 && count(3, 0, BAR) == 0,
            "testing capacity through the filter neither moves nor animates items");
        chest(0, 0).addItemStack(new ItemStack(STICK, 7));
        chest(0, 0).addItemStack(copper);
        test.expect("pull".equals(use(1, 0, WEST)), "the pipe pulls from its west end");
        ItemPipe pipe = ItemPipe.at(world, x + 1, y, z);
        test.expect(ItemPipe.CODEC.decode(ItemPipe.CODEC.encode(pipe)).pulls(WEST), "pipe settings survive a save");

        chest(0, 4).addItemStack(new ItemStack(STICK, 72));
        var energy = EnergyLookup.find(world, x + 1, y, z + 5, SOUTH);
        test.expect(energy != null && energy.insert(5000, true) == 4000 && energy.insert(96, false) == 96,
            "a booster accepts energy and caps each input at 4000 E");
        use(1, 4, WEST);
        test.expect("insertOnly".equals(use(1, 14, EAST)), "cannot extract from a fuel input");
        chest(0, 14).addItemStack(new ItemStack("Ingredient_Charcoal", 2));
        use(1, 14, WEST);

        use(2, 7, EAST);
        use(4, 7, WEST);
        test.expect(splitter().output(WEST) && splitter().output(EAST), "pipe controls also configure the adjoining splitter");
        port(3, 7, NORTH).insert(new ItemStack(STICK, 14), false);
        strictAndRound();
        chest(0, 10).addItemStack(new ItemStack(STICK, 9));
        use(1, 10, WEST);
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
        ItemSplitter copy = ItemSplitter.CODEC.decode(ItemSplitter.CODEC.encode(s));
        test.expect(copy.reserved(NORTH) == 3 && copy.reserved(EAST) == 3 && copy.count() == 6,
            "remainders rotate and saved reservations balance");
        test.expect("overflow".equals(use(10, 7, UP)) && "round_robin".equals(use(10, 7, UP)),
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
        test.expect(booster().getAmount() == 32 && PipeBooster.CODEC.decode(PipeBooster.CODEC.encode(booster())).getAmount() == 32
            && "Ready".equals(Blocks.state(world, x + 1, y, z + 5)), "the parked booster retains its charge");
        PipeInteraction.toggleConnection(world, x + 1, y, z + 4, SOUTH);
        test.later(2, () -> test.expect("Retracting".equals(Blocks.state(world, x + 1, y, z + 5)),
            "the booster withdraws its head when disconnected"));
        test.expect(count(0, 14, "Ingredient_Charcoal") == 0 && Generators.at(world, x + 2, y, z + 14).getAmount() > 0,
            "a pipe fuels a running generator");
        test.expect(count(1, 7, STICK) == 7 && count(5, 7, STICK) == 7 && splitter().count() == 0,
            "even split sends seven items down each pipe");
        PipeInteraction.toggleConnection(world, x + 4, y, z + 7, EAST);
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
        PipeInteraction.toggleConnection(world, x + 1, y, z + 4, SOUTH);
        test.later(2, () -> test.expect("Extending".equals(Blocks.state(world, x + 1, y, z + 5)),
            "the booster locks onto a reconnected pipe"));
        test.expect(count(3, 0, STICK) == 7 && count(3, 0, BAR) == 19, "changing the filter reroutes without replacing blocks");
        test.expect(count(1, 7, STICK) == 11 && count(5, 7, STICK) == 7 && splitter().reserved(EAST) == 4,
            "an obstructed exit keeps its share in strict mode");
        use(3, 7, UP);
        test.expect(count(6, 10, STICK) == 6 && count(0, 10, STICK) == 0,
            "the nearest chest takes two and the other receives the remaining six once");
        PipeInteraction.toggleConnection(world, x + 2, y, z + 10, EAST);
        PipeInteraction.toggleConnection(world, x + 2, y, z + 11, EAST);
        chest(0, 10).addItemStack(new ItemStack(STICK, 3));
        test.later(13, () -> {
            test.expect(count(0, 10, STICK) == 3, "cutting both paths stops the network");
            test.expect(PipeInteraction.toggleConnection(world, x + 3, y, z + 10, WEST), "either side can rejoin the network");
        });
    }

    private void finish() {
        test.expect(count(6, 10, STICK) == 9 && count(0, 10, STICK) == 0, "the rejoined network resumes");
        test.expect(count(1, 7, STICK) == 15 && count(5, 7, STICK) == 7 && splitter().count() == 0,
            "overflow reassigns exactly the four items that could not leave");
    }
}
