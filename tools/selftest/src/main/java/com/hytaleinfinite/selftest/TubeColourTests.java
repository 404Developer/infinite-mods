package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.signals.Tube;
import com.hytaleinfinite.signals.Tubes;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Sixteen touching lanes. Each parcel is a tube of its own color, so a crossed delivery is visible. */
record TubeColourTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BASE = "Signals_Item_Tube";
    private static final String[] COLORS = {
        "White", "Orange", "Magenta", "Light_Blue", "Yellow", "Lime", "Pink", "Gray",
        "Light_Gray", "Cyan", "Purple", "Blue", "Brown", "Green", "Red", "Black"
    };

    int schedule() {
        test.step(0, this::clear);
        test.step(8, this::build);
        test.step(20, this::mismatched);
        test.step(32, () -> send(false));
        test.step(38, this::inFlight);
        test.step(84, () -> {
            delivered(1);
            for (int lane = 0; lane < COLORS.length; lane++) {
                put(3, lane, BASE);
                put(4, lane, id(lane + 1));
            }
        });
        test.step(96, () -> send(true));
        test.step(148, () -> delivered(2));
        test.step(151, this::clear);
        test.step(155, () -> DroppedItems.collect(world, new Vector3d(x + 1, y, z + 1),
            new Vector3d(x + 7, y + 3, z + 19), ContainerPort.of(new SimpleItemContainer((short) 48))));
        return 160;
    }

    private static String id(int lane) { return BASE + "_" + COLORS[lane % COLORS.length]; }
    private Tube tube(int i, int lane) { return Tube.at(world, x + i, y + 1, z + 2 + lane); }
    private String state(int i, int lane) { return Blocks.state(world, x + i, y + 1, z + 2 + lane); }

    private void put(int i, int lane, String id) {
        test.place(x + i, y + 1, z + 2 + lane, id, i == 5 ? EAST : UP);
    }

    private void clear() {
        for (int i = 1; i <= 6; i++) {
            for (int k = 1; k <= 18; k++) {
                for (int h = 0; h <= 2; h++) {
                    Blocks.place(world, x + i, y + h, z + k, "air", UP);
                }
            }
        }
    }

    private void build() {
        for (int lane = 0; lane < COLORS.length; lane++) {
            put(2, lane, id(lane));
            put(3, lane, id(lane));
            put(4, lane, id(lane + 1));
            put(5, lane, "Signals_Dropper");
        }
    }

    private void mismatched() {
        for (int lane = 0; lane < COLORS.length; lane++) {
            var port = ItemLookup.find(world, x + 2, y + 1, z + 2 + lane, WEST);
            var parcel = new ItemStack(id(lane), 1);
            test.expect("Link32".equals(state(2, lane)) && "Link16".equals(state(3, lane))
                    && "Link32".equals(state(4, lane)) && port != null
                    && port.insert(parcel, true) == 0 && port.insert(parcel, false) == 0 && tube(2, lane).contents().isEmpty(),
                id(lane) + " stays separate from its neighbors and refuses cargo without a destination");
            put(4, lane, id(lane));
        }
    }

    private void send(boolean bridge) {
        for (int lane = 0; lane < COLORS.length; lane++) {
            // Only the neutral middle row can link north and south across lanes.
            int links = 48;
            if (bridge && lane > 0) {
                links |= 4;
            }
            if (bridge && lane + 1 < COLORS.length) {
                links |= 8;
            }
            var port = ItemLookup.find(world, x + 2, y + 1, z + 2 + lane, WEST);
            var parcel = new ItemStack(id(lane), 1);
            test.expect("Link32".equals(state(2, lane)) && ("Link" + links).equals(state(3, lane))
                    && "Link48".equals(state(4, lane)) && port != null
                    && port.insert(parcel, true) == 1 && tube(2, lane).contents().isEmpty()
                    && port.insert(parcel, false) == 1 && port.insert(parcel, false) == 0,
                id(lane) + " starts exactly one delivery through " + (bridge ? "a neutral bridge" : "matching tubes"));
        }
    }

    private void inFlight() {
        for (int lane = 0; lane < COLORS.length; lane++) {
            int k = z + 2 + lane;
            String name = COLORS[lane].replace('_', ' ');
            Tube tube = tube(2, lane);
            if (!test.expect(tube != null, name + " has a transport component")) {
                continue;
            }
            Tube saved = Tube.CODEC.decode(Tube.CODEC.encode(tube, new ExtraInfo()), new ExtraInfo());
            var reading = SignalReadings.read(world, x + 2, y + 1, k, SignalReadings.Kind.ITEMS);
            test.expect(saved != null && name.equals(saved.colorName()) && name.equals(tube.clone().colorName())
                    && saved.progress() > 0 && saved.progress() == tube.progress() && saved.contents().size() == 1
                    && id(lane).equals(saved.contents().getFirst().getItemId()), name + " saves its color, cargo and progress");
            test.expect(Tubes.showing(world, x + 2, y + 1, k, id(lane)) && reading != null && reading.level() == 15
                    && Inspector.inspect(world, x + 2, y + 1, k).stream().anyMatch(line -> line.startsWith(name + " tube")),
                name + " displays its parcel and reports it to the Probe and comparator");
        }
    }

    private void delivered(int expected) {
        for (int lane = 0; lane < COLORS.length; lane++) {
            Tube sink = tube(5, lane);
            String parcel = id(lane);
            test.expect(sink != null && sink.contents().stream().allMatch(stack -> parcel.equals(stack.getItemId()))
                    && sink.contents().stream().mapToInt(ItemStack::getQuantity).sum() == expected
                    && tube(2, lane).contents().isEmpty() && tube(3, lane).contents().isEmpty() && tube(4, lane).contents().isEmpty(),
                parcel + " delivers " + expected + " to its own receiver without loss or crossover");
        }
    }
}
