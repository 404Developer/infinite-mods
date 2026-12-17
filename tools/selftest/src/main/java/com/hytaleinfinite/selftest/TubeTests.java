package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.Tube;
import com.hytaleinfinite.signals.TubeInteraction;
import com.hytaleinfinite.signals.Tubes;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Real chest lanes, including an uphill route, two interrupted deliveries and a single-pulse final stage. */
final class TubeTests {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String TUBE = "Signals_Item_Tube";
    private static final String FILTER = "Signals_Filter_Tube";
    private static final String LOAD = "Signals_Loading_Tube";
    private static final String SPLIT = "Signals_Distributor";
    private static final String HOPPER = "Signals_Hopper";
    private static final String DROP = "Signals_Dropper";
    private static final String POWER = "Signals_Constant";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private long started;
    private ItemPort cached;
    private Ref<EntityStore> loose;

    TubeTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(16, this::build);
        test.step(26, this::feed);
        test.step(34, this::inFlight);
        test.step(45, this::interrupt);
        test.step(58, this::jammed);
        test.step(74, this::recover);
        test.step(117, this::delivered);
        test.step(120, () -> put(7, 19, POWER));
        test.step(125, () -> {
            test.expect(tube(6, 19).powered(), "close the idle hopper with a signal");
            DroppedItems.drop(world, x + 6.5, y + 1.15, z + 19.5, new ItemStack(IRON, 1));
        });
        test.step(129, () -> {
            test.expect(contents(tube(6, 19)) == 0 && sweep(6, 19) == 1,
                "a signal lock keeps a fresh loose stack outside the hopper");
            put(7, 19, "air");
        });
        test.step(136, this::fastDrop);
        test.step(169, () -> {
            int delivered = count(6, -1, 19, IRON), held = contents(tube(6, 19));
            test.expect(delivered == 1 && held == 0 && !loose.isValid(),
                "a stack crossing the entire mouth in one physics step is delivered exactly once"
                    + (delivered == 1 && held == 0 && !loose.isValid() ? "" : " · delivered " + delivered
                        + ", held " + held + ", loose " + loose.isValid()));
        });
        test.step(171, this::finish);
        test.step(215, () -> test.expect(count(6, 0, 1, STICK) == 2 && Blocks.DEFAULT_STATE.equals(state(4, 1)),
            "clearing the filter admits remaining stock"));
        test.step(220, this::clear);
        test.step(224, this::sweepArea);
        return 225;
    }

    private void clear() {
        for (int i = 0; i < 28; i++) {
            for (int k = 0; k < 27; k++) {
                for (int h = -2; h <= 2; h++) {
                    Blocks.place(world, x + i, y + h, z + k, "air", UP);
                }
            }
        }
    }

    private void put(int i, int k, String id) { put(i, k, id, UP); }
    private void put(int i, int k, String id, Direction face) { test.place(x + i, y, z + k, id, face); }
    private void at(int i, int h, int k, String id) { test.place(x + i, y + h, z + k, id, UP); }
    private Tube tube(int i, int k) { return Tube.at(world, x + i, y, z + k); }
    private String state(int i, int k) { return Blocks.state(world, x + i, y, z + k); }
    private ItemPort port(int i, int k, Direction face) { return ItemLookup.find(world, x + i, y, z + k, face); }

    private void stock(int i, int k, String id, int amount) {
        ItemPort port = port(i, k, WEST);
        test.expect(port != null && port.insert(new ItemStack(id, amount), false) == amount,
            "supply " + amount + " items at " + i + ", " + k);
    }

    private int count(int i, int h, int k, String id) {
        var chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y + h, z + k);
        return Containers.stacks(chest.getItemContainer()).stream().filter(s -> id.equals(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private int contents(Tube tube) {
        return tube.contents().stream().mapToInt(ItemStack::getQuantity).sum();
    }

    private Tube saved(Tube tube) {
        return Tube.CODEC.decode(Tube.CODEC.encode(tube, new ExtraInfo()), new ExtraInfo());
    }

    private String wrench(int i, int k, Direction face) {
        return TubeInteraction.adjust(world, x + i, y, z + k, new BlockHit(face, .45 * face.dx, .45 * face.dy, .45 * face.dz));
    }

    private int sweep(int i, int k) {
        return DroppedItems.collect(world, new Vector3d(x + i - .5, y - 2, z + k - .5),
            new Vector3d(x + i + 1.5, y + 2, z + k + 1.5), ContainerPort.of(new SimpleItemContainer((short) 16)));
    }

    private void sweepArea() {
        DroppedItems.collect(world, new Vector3d(x, y - 3, z), new Vector3d(x + 28, y + 4, z + 27),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
    }

    private void build() {
        sweepArea();
        put(1, 1, CHEST);
        put(2, 1, LOAD, EAST);
        put(3, 1, TUBE);
        put(4, 1, FILTER, EAST);
        put(5, 1, TUBE + "_Blue");
        put(6, 1, CHEST);

        // Six orientations with the same one-block latency.
        for (Direction d : ALL) {
            int i = 2 + 4 * d.ordinal();
            put(i, 4, FILTER, d);
            at(i + d.dx, d.dy, 4 + d.dz, CHEST);
        }

        put(1, 8, CHEST);
        put(2, 8, LOAD, EAST);
        put(3, 8, SPLIT);
        put(3, 7, CHEST);
        put(3, 9, TUBE + "_Green");
        put(3, 10, CHEST);
        put(4, 8, "Kinetic_Depot");

        // The closer depot fills after departure. The longer branch must take the same parcel.
        put(12, 8, TUBE);
        put(13, 8, TUBE);
        put(14, 8, "Kinetic_Depot");
        put(13, 9, TUBE);
        put(13, 10, CHEST);

        put(1, 12, CHEST);
        put(2, 12, LOAD, EAST);
        put(3, 12, TUBE + "_Red");
        put(4, 12, TUBE + "_Blue");
        put(5, 12, CHEST);
        put(1, 15, TUBE);
        put(2, 15, TUBE);
        put(3, 15, CHEST);
        put(9, 15, CHEST);
        for (int i = 10; i <= 11; i++) {
            put(i, 15, TUBE);
            put(i, 16, TUBE);
        }

        // An upright hopper and one with an open mouth.
        for (int i : new int[]{2, 6}) {
            at(i, -2, 19, "Rock_Stone");
            at(i, -1, 19, CHEST);
            put(i, 19, HOPPER);
        }
        at(2, 1, 19, CHEST);
        put(3, 19, POWER);
        put(10, 19, DROP, EAST);
        put(11, 19, CHEST);
        put(15, 19, DROP, EAST);
        at(16, -1, 19, "Rock_Stone");
        put(20, 19, DROP, EAST);
        put(21, 19, "Rock_Stone");
        put(24, 19, DROP, EAST);
        put(24, 20, CHEST);
        at(24, -1, 12, "Rock_Stone");
        put(24, 12, TUBE);
        put(25, 12, CHEST);

        put(1, 24, CHEST);
        put(2, 24, LOAD, EAST);
        put(3, 24, TUBE + "_Yellow");
        put(4, 24, FILTER, EAST);
        put(5, 24, SPLIT);
        put(6, 24, HOPPER, WEST);
        put(7, 24, DROP, EAST);
        put(8, 24, CHEST);
        put(2, 25, POWER);
        for (int i : new int[]{18, 19}) {
            put(i, 24, HOPPER, WEST);
            put(44 - i, 24, HOPPER, EAST);
        }
        put(20, 24, CHEST);
        put(24, 24, CHEST);
    }

    private void feed() {
        ItemStack stick = new ItemStack(STICK, 1);
        ItemStack iron = new ItemStack(IRON, 3);
        test.expect(TubeInteraction.filter(world, x + 4, y, z + 1, iron)
            && saved(tube(4, 1)).sample().getQuantity() == 1 && iron.getQuantity() == 3 && contents(tube(4, 1)) == 0,
            "a saved filter remembers the item type and keeps no real examples");
        stock(1, 1, STICK, 2);
        stock(1, 1, IRON, 2);
        started = SignalNetwork.of(world).stepCount();
        for (Direction d : ALL) {
            int i = 2 + 4 * d.ordinal();
            ItemPort inlet = port(i, 4, d.opposite());
            test.expect(inlet != null && port(i, 4, d) == null && inlet.insert(iron, true) == 1
                && contents(tube(i, 4)) == 0 && inlet.insert(iron, false) == 1 && inlet.insert(stick, false) == 0,
                "one-way simulated and committed insertion toward " + d);
        }
        stock(4, 8, IRON, 1);
        stock(1, 8, STICK, 6);
        stock(12, 8, STICK, 1);
        stock(1, 12, IRON, 1);
        stock(1, 15, IRON, 1);
        test.expect(port(10, 15, WEST).insert(stick, false) == 0, "a closed ring cannot return cargo to its source");
        test.expect(port(2, 19, UP).insert(stick, false) == 0 && port(2, 19, EAST) == null
            && !port(2, 19, DOWN).canExtract(), "a powered hopper closes both ports and never accepts side input");
        ItemLookup.find(world, x + 2, y + 1, z + 19, DOWN).insert(iron, false);
        sweep(6, 19);
        loose = DroppedItems.spawn(world, new Vector3d(x + 6.5, y + 1.15, z + 19.5), new Vector3d(), stick.withQuantity(2));
        for (int i : new int[]{10, 15, 20, 24}) {
            stock(i, 19, STICK, i == 10 ? 3 : 1);
        }
        test.expect("signals.tube.aim".equals(wrench(24, 19, SOUTH)) && contents(tube(24, 19)) == 1
            && port(24, 19, WEST) == null && port(24, 19, NORTH) != null, "aim a stocked dropper without resetting it");
        sweep(16, 19);
        for (int i : new int[]{10, 15, 20, 24}) {
            put(i, 18, POWER);
        }
        sweep(24, 12);
        cached = port(24, 12, WEST);
        test.expect(cached.insert(iron, false) == 1, "start a delivery through a removable tube");
        stock(1, 24, STICK, 1);
        test.expect(port(18, 24, WEST).insert(stick, false) == 1 && port(26, 24, EAST).insert(stick, false) == 1,
            "feed two hopper chains running in opposite directions");
    }

    private void inFlight() {
        long age = SignalNetwork.of(world).stepCount() - started;
        boolean exact = age > 0 && age < 10;
        var progress = new StringBuilder();
        for (Direction d : ALL) {
            int i = 2 + 4 * d.ordinal();
            int ticks = tube(i, 4).progress();
            boolean visible = Tubes.showing(world, x + i, y, z + 4, IRON);
            progress.append(' ').append(d).append('=').append(ticks).append(visible ? "" : " hidden");
            exact &= ticks == age && visible;
        }
        test.expect(exact && sweep(2, 4) == 0, "all six bores show real progress at the same speed without pickup copies"
            + (exact ? "" : " · expected " + age + " steps at " + world.getTps() + " TPS, got" + progress));
        Tube sample = saved(tube(2, 4));
        test.expect(sample.progress() == age && contents(sample) == 1 && contents(tube(2, 4).clone()) == 1,
            "save and copy a parcel between the intake and outlet"
                + (sample.progress() == age ? "" : " · expected " + age + " steps, saved " + sample.progress()));
        var read = SignalReadings.read(world, x + 2, y, z + 4, SignalReadings.Kind.ITEMS);
        test.expect(read != null && read.level() == 15, "a comparator sees a loaded tube");
        test.expect("Link48".equals(state(3, 1)) && "On".equals(state(4, 1))
            && "Link16".equals(state(3, 12)) && "Link32".equals(state(4, 12)),
            "white joins the loader and filter, while touching red and blue tubes stay apart");
        test.expect("On".equals(state(2, 19)) && tube(2, 19).powered() && count(2, 1, 19, IRON) == 3,
            "a signal locks the hopper before it can pull");
        test.expect(count(1, 0, 24, STICK) == 1 && contents(tube(2, 24)) == 0, "power pauses the loading tube");
        test.expect(sweep(16, 19) == 1 && contents(tube(15, 19)) == 0, "a dropper over open space creates one loose item");
        stock(14, 8, IRON, 1);
        put(24, 12, "air");
    }

    private void interrupt() {
        for (Direction d : ALL) {
            int i = 2 + 4 * d.ordinal();
            test.expect(count(i + d.dx, d.dy, 4 + d.dz, IRON) == 1 && contents(tube(i, 4)) == 0,
                "complete a delivery toward " + d);
        }
        test.expect(contents(tube(19, 24)) == 1 && contents(tube(25, 24)) == 1
            && count(20, 0, 24, STICK) == 0 && count(24, 0, 24, STICK) == 0,
            "both hopper chains wait a full interval at each stage regardless of position order");
        test.expect(cached.insert(new ItemStack(IRON, 1), false) == 0 && sweep(24, 12) == 1
            && count(25, 0, 12, IRON) == 0, "breaking a tube releases just its real parcel and closes the old port");
        test.expect("signals.tube.closed".equals(wrench(2, 15, EAST)) && !saved(tube(2, 15)).open(EAST),
            "close the destination during transit and save the wrench setting");
        test.expect(count(1, 0, 12, IRON) == 1 && count(5, 0, 12, IRON) == 0, "a color gap leaves stock in its source");
        put(4, 12, TUBE);
        test.expect("signals.tube.closed".equals(wrench(3, 12, EAST)) && !tube(4, 12).open(WEST),
            "a wrench closes both halves of a joint");
        Tube dropper = saved(tube(10, 19));
        test.expect(dropper.powered() && contents(dropper) == 2 && count(11, 0, 19, STICK) == 1,
            "a held input gives one item and saves both the latch and remaining stock");
        test.expect(count(24, 0, 20, STICK) == 1 && contents(tube(20, 19)) == 1,
            "the turned outlet works while the obstructed outlet retains its item");
        put(3, 19, "air");
        put(10, 18, "air");
        put(20, 18, "air");
        put(21, 19, CHEST);
        put(2, 25, "air");
    }

    private void jammed() {
        test.expect(contents(tube(2, 15)) == 1 && count(3, 0, 15, IRON) == 0
            && Inspector.inspect(world, x + 2, y, z + 15).stream().anyMatch(s -> s.contains("No open route")),
            "the Probe identifies the jam and the tube holds the parcel safely");
        test.expect(count(1, 0, 12, IRON) == 1 && "signals.tube.open".equals(wrench(4, 12, WEST))
            && tube(3, 12).open(EAST), "restore a joint from the other half without replacing a tube");
        test.expect(count(20, 0, 24, STICK) == 1 && count(24, 0, 24, STICK) == 1,
            "both hopper chains deliver after two intervals");
        test.expect(count(21, 0, 19, STICK) == 0, "unblocking a dropper does not create a pulse");
        put(10, 18, POWER);
        put(20, 18, POWER);
    }

    private void recover() {
        test.expect("signals.tube.open".equals(wrench(2, 15, EAST)), "reopen the jammed exit");
        test.expect(count(11, 0, 19, STICK) == 2 && count(21, 0, 19, STICK) == 1,
            "a fresh edge dispenses exactly one and retries the blocked outlet");
    }

    private void delivered() {
        test.expect(count(1, 0, 1, STICK) == 2 && count(6, 0, 1, IRON) == 2 && count(6, 0, 1, STICK) == 0,
            "load past the rejected first slot and keep both unmatched sticks in the input chest");
        test.expect(TubeInteraction.filter(world, x + 4, y, z + 1, null), "an empty hand clears the sample");
        test.expect(count(3, 0, 15, IRON) == 1 && contents(tube(2, 15)) == 0 && count(5, 0, 12, IRON) == 1,
            "both interrupted paths recover without loss or duplication");
        test.expect(count(13, 0, 10, STICK) == 1 && contents(tube(13, 8)) == 0,
            "reroute to a longer branch when the nearest inventory fills after departure");
        int iron = count(2, -1, 19, IRON);
        test.expect(iron == 3, "an unlocked hopper drains its chest"
            + (iron == 3 ? "" : " · delivered " + iron + ", held " + contents(tube(2, 19)) + ", source " + count(2, 1, 19, IRON)));
        int sticks = count(6, -1, 19, STICK);
        var pose = loose == null || !loose.isValid() ? null : loose.getStore().getComponent(loose, TransformComponent.getComponentType());
        test.expect(sticks == 2 && pose == null, "an open hopper collects the loose stack once"
            + (sticks == 2 && pose == null ? "" : " · delivered " + sticks + ", held " + contents(tube(6, 19))
                + ", loose " + (pose == null ? "gone" : new Vector3d(pose.getPosition()).sub(x + 6.5, y, z + 19.5))));
    }

    private void fastDrop() {
        var item = DroppedItems.spawn(world, new Vector3d(x + 6.5, y + 1.15, z + 19.5), new Vector3d(), new ItemStack(IRON, 1));
        if (!test.expect(item != null && item.isValid() && !tube(6, 19).powered(), "drop at an open hopper")) return;
        loose = item;
        var pose = item.getStore().getComponent(item, TransformComponent.getComponentType());
        if (pose != null) pose.setPosition(new Vector3d(x + 6.5, y + .32, z + 19.5));
    }

    private void finish() {
        test.expect(count(3, 0, 7, STICK) == 3 && count(3, 0, 10, STICK) == 3 && count(1, 0, 8, STICK) == 0,
            "a distributor alternates unequal branches and skips an incompatible depot");
        test.expect(contents(tube(7, 24)) == 1 && count(8, 0, 24, STICK) == 0,
            "loader, yellow tube, filter, distributor and horizontal hopper feed a waiting dropper");
        put(7, 25, POWER);
        test.step(190, () -> test.expect(count(8, 0, 24, STICK) == 1 && contents(tube(7, 24)) == 0,
            "one pulse completes the six-device line"));
    }
}
