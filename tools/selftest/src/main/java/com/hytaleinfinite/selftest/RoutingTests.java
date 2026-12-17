package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.BeltGate.Mode;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.belt.Tunnels;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.signals.LeverInteraction;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Eight southbound belts, including a pair sharing an axle, using actual chest and belt ports. */
final class RoutingTests {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final int[] LANES = {0, 4, 8, 12, 16, 20, 21, 25};
    private final SelfTest test;
    private final World world;
    private final ScreenTests screens;
    private final int x, y, z;

    RoutingTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.screens = screens;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int start) {
        test.step(0, () -> {
            for (int i = -1; i <= 26; i++) {
                for (int j = -1; j <= 8; j++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        Blocks.place(world, x + i, y + dy, z + j, "air", UP);
                    }
                }
            }
        });
        test.step(start, this::build);
        test.step(start + 3, () -> {
            for (int i : LANES) {
                if (i != 21) {
                    KineticSource.set(world, x + i - 1, y, z, 256);
                }
            }
            test.expect(LeverInteraction.use(world, x + 1, y + 1, z), "switch on the signal beside a funnel");
        });
        test.step(start + 9, this::load);
        test.step(start + 22, this::blocked);
        test.step(start + 48, this::check);
        test.step(start + 76, () -> test.expect(side(11) == 3 && side(13) == 3 && end(12) + riding(12) == 3,
            "the third turn stays on the through belt until it reaches the end chest"));
        test.step(start + 89, this::turns);
        test.step(start + 116, this::last);
        return start + 117;
    }

    private void build() {
        for (Direction d : Direction.values()) {
            test.expect(Direction.of(Blocks.rotate(GatePlacement.towards(d), 0, 0, 1)) == d, "socket can face " + d);
        }
        for (int i : LANES) {
            int bx = x + i;
            test.place(bx, y, z, "Kinetic_Shaft", EAST);
            test.place(bx, y, z + 4, "Kinetic_Shaft", EAST);
            var plan = BeltBuilder.plan(world, new Vector3i(bx, y, z), new Vector3i(bx, y, z + 4));
            if (test.expect(plan.path() != null, "routing belt " + i + " fits")) {
                BeltBuilder.build(world, plan);
            }
            if (i != 21) {
                test.place(bx - 1, y, z, "Kinetic_Creative_Motor", EAST);
            }
            test.place(bx, y, z + 5, CHEST, UP);
        }
        for (int i : new int[]{0, 4}) {
            test.place(x + i, y + 1, z - 1, CHEST, UP);
            funnel(i, 0, NORTH, i == 4);
        }
        test.place(x + 1, y, z, "Rock_Stone", UP);
        test.place(x + 1, y + 1, z, "Signals_Lever", UP);
        test.place(x + 5, y + 1, z + 2, CHEST, UP);
        funnel(4, 2, EAST, true);
        for (int i : new int[]{8, 12, 16, 20, 21}) {
            test.place(x + i, y + 1, z + 2, i == 8 ? "Kinetic_Belt_Tunnel" : "Kinetic_Sorting_Tunnel", UP);
            if (i < 20) {
                test.place(x + i + 1, y, z + 2, CHEST, UP);
                test.place(x + i - 1, y, z + 2, CHEST, UP);
            }
        }
        for (int i : new int[]{9, 17}) test.place(x + i, y + 1, z + 2, Instruments.LINK, UP);
        test.place(x + 25, y + 1, z + 4, "Kinetic_Sorting_Tunnel", UP);
        test.place(x, y, z + 8, "Kinetic_Depot", UP);
        test.place(x + 1, y + 1, z + 8, CHEST, UP);
        funnel(0, 8, EAST, false);
    }

    private void funnel(int i, int j, Direction socket, boolean filters) {
        test.expect(Blocks.place(world, x + i, y + 1, z + j, filters ? "Kinetic_Filtered_Funnel" : "Kinetic_Funnel",
            GatePlacement.towards(socket)), "attach funnel " + i + " to " + socket);
    }

    private ItemContainer chest(int i, int dy, int j) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y + dy, z + j).getItemContainer();
    }

    private int count(int i, int dy, int j, String id) {
        return Containers.stacks(chest(i, dy, j)).stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private int end(int i) { return count(i, 0, 5, STICK); }
    private int side(int i) { return count(i, 0, 2, STICK); }
    private int riding(int i) { return Belts.things(world, x + i, y, z).stream().mapToInt(ItemStack::getQuantity).sum(); }
    private BeltGate gate(int i, int j) { return BeltGate.at(world, x + i, y + 1, z + j); }

    private void load(int i, String id, int n) {
        var input = ItemLookup.find(world, x + i, y, z, UP);
        test.expect(input != null && input.insert(new ItemStack(id, n), false) == n, "belt " + i + " accepts " + n);
    }

    private void load() {
        for (int i : new int[]{9, 17}) {
            test.expect(Instruments.configure(world, x + i, y + 1, z + 2, 15, Instrument.Port.LEFT,
                Instrument.Mode.PASSED, 0, "", ""), "read items through tunnel " + (i - 1));
        }
        test.expect(gate(0, 0).feeding() && gate(0, 0).amount() == 1 && gate(0, 0).powered(),
            "a funnel behind the belt feeds one item at a time and pauses on a signal");
        chest(0, 1, -1).addItemStack(new ItemStack(STICK, 2));
        for (int lane : new int[]{8, 12}) {
            var tunnel = gate(lane, 2);
            test.expect(tunnel.toggleWindow(EAST) && tunnel.windows() == 2 && tunnel.clone().windows() == 2,
                "open one side of tunnel " + lane);
            var copy = BeltGate.CODEC.decode(BeltGate.CODEC.encode(tunnel, new ExtraInfo()), new ExtraInfo());
            test.expect(copy.windows() == 2 && copy.toggleWindow(UP) && copy.windows() == 15
                && !copy.toggleWindow(UP) && copy.windows() == 0, "remember each shutter and lift the whole set " + lane);
        }
        BeltGate feed = gate(4, 0);
        test.expect(Blocks.state(world, x + 4, y + 1, z).startsWith("Pushing"), "a feeder behind the belt has a delivery tray");
        test.expect(feed.feeding() && feed.travel() == SOUTH && !gate(4, 2).feeding(), "feed from behind and collect at the side");
        var card = RoutingTools.write(new ItemStack(Handling.FILTER, 1), new HandlingFilter().sample(new ItemStack(STICK, 12)));
        feed.sample(0, card);
        feed.amount(4);
        feed.toggleExact();
        BeltGate saved = BeltGate.CODEC.decode(BeltGate.CODEC.encode(feed, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.kind() == BeltGate.Kind.FILTERED && saved.amount() == 4 && saved.exact()
            && card.equals(saved.samples().getItemStack((short) 0)), "an exact filter survives a save with one example");
        chest(1, 1, 8).addItemStack(new ItemStack(STICK, 1));
        gate(0, 8).cycleFlow();
        chest(4, 1, -1).addItemStack(new ItemStack(IRON, 4));
        chest(4, 1, -1).addItemStack(new ItemStack(STICK, 3));
        gate(4, 2).sample(0, new ItemStack(STICK, 1));
        screens.routing(new Vector3i(x + 4, y + 1, z), new Vector3i(x + 12, y + 1, z + 2), false);
        gate(16, 2).mode(Mode.FORCED_SPLIT);
        ItemContainer full = chest(17, 0, 2);
        for (short slot = 0; slot < full.getCapacity(); slot++) {
            full.setItemStackForSlot(slot, new ItemStack(IRON, 1));
        }
        Tunnels.setMode(world, x + 20, y + 1, z + 2, Mode.SYNC);
        test.expect(gate(21, 2).mode() == Mode.SYNC, "side by side tunnels share a mode");
        gate(25, 4).sample(0, new ItemStack(IRON, 1));
        for (int i : new int[]{8, 12, 16, 20, 25}) {
            load(i, STICK, 6);
        }
    }

    private void blocked() {
        for (int lane : new int[]{8, 12}) {
            test.expect(Blocks.state(world, x + lane, y + 1, z + 2).startsWith("Open2"),
                "tunnel " + lane + " keeps its selected window while routing");
        }
        test.expect(Instrument.at(world, x + 17, y + 1, z + 2).value() == 0,
            "a waiting split does not advance the counter");
        ItemStack onDepot = ItemLookup.find(world, x, y, z + 8, UP).extract(1, s -> true, true);
        test.expect(!ItemStack.isEmpty(onDepot) && STICK.equals(onDepot.getItemId()) && count(1, 1, 8, STICK) == 0,
            "reversing a funnel puts the item on a depot");
        gate(0, 8).cycleFlow();
        test.expect(count(0, 1, -1, STICK) == 2 && count(4, 1, -1, STICK) == 3,
            "a signal and a short exact batch both leave the source intact");
        LeverInteraction.use(world, x + 1, y + 1, z);
        chest(4, 1, -1).addItemStack(new ItemStack(STICK, 2));
        test.expect(riding(16) == 6 && side(15) == 0 && side(17) == 0, "a blocked equal share holds the whole stack");
        chest(17, 0, 2).clear();
        test.expect(riding(20) == 6 && riding(21) == 0, "a paired belt waits for the second load");
        load(21, STICK, 4);
        test.expect(riding(25) == 6 && end(25) == 0, "even a fast belt stops at a rejected entrance on its last block");
        test.place(x + 25, y + 1, z + 4, "air", UP);
        test.later(2, () -> screens.routing(new Vector3i(x + 4, y + 1, z), new Vector3i(x + 12, y + 1, z + 2), true));
    }

    private void check() {
        for (int i : new int[]{9, 17}) {
            long count = Instrument.at(world, x + i, y + 1, z + 2).value();
            test.expect(count == 6, "the tunnel counts six items once across all three exits · " + i + " · " + count);
        }
        test.expect(count(1, 1, 8, STICK) == 1, "a depot hands its load back when the funnel is reversed");
        test.expect(end(0) + riding(0) == 2 && count(0, 1, -1, STICK) == 0, "both single loads depart when the signal goes off");
        test.expect(count(4, 1, -1, STICK) == 1 && count(4, 1, -1, IRON) == 4 && count(5, 1, 2, STICK) == 4,
            "an exact batch skips other items, moves four, and leaves one");
        load(4, IRON, 3);
        test.expect(end(8) == 4 && side(7) == 1 && side(9) == 1, "a basic tunnel peels one off for each side");
        for (int i : new int[]{12, 16}) {
            test.expect(end(i) == 2 && side(i - 1) == 2 && side(i + 1) == 2, "three equal shares on belt " + i);
        }
        test.expect(end(20) == 6 && end(21) == 4, "both synchronised belts release their original loads");
        test.expect(end(25) == 6 && riding(25) == 0, "removing the last tunnel releases its load once");
        gate(12, 2).mode(Mode.ROUND_ROBIN);
        gate(16, 2).sample(3, new ItemStack(Handling.ATTRIBUTE, 1));
        gate(16, 2).mode(Mode.NEAREST);
        load(16, STICK, 3);
        load(12, STICK, 1);
        test.later(7, () -> load(12, STICK, 1));
        test.later(14, () -> load(12, STICK, 1));
    }

    private void turns() {
        test.expect(end(0) == 2 && count(4, 0, 5, IRON) == 3, "a rejected side sample lets other items pass");
        test.expect(end(12) == 3 && side(11) == 3 && side(13) == 3 && riding(12) == 0,
            "round robin gives each branch one full turn " + side(11) + "/" + side(13) + "/" + end(12) + ", left " + riding(12));
        test.expect(side(15) == 5 && end(16) == 2 && side(17) == 2, "a matching sample wins over closer open exits");
        gate(12, 2).mode(Mode.RANDOM);
        gate(16, 2).mode(Mode.FORCED_ROUND_ROBIN);
        load(12, STICK, 7);
        load(16, STICK, 4);
    }

    private void last() {
        test.expect(end(12) + side(11) + side(13) == 16, "one random exit receives the new batch exactly once");
        test.expect(side(15) == 9, "a strict turn sends the whole batch to the selected side");
    }
}
