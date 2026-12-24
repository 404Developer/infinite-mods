package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainDisplays;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.conveyor.ChainUse;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.conveyor.ChainConveyors.*;

/** A four-way parcel sorter above a postbox, a reversible stock line and a break/replacement bay. */
final class ChainConveyorTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String POWER = "Signals_Constant";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String STONE = "Rock_Stone";
    private static final short SLOT = 0;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private SimpleItemContainer spools;
    private double heldAt;
    private boolean prepared;
    private ItemStack mail;

    ChainConveyorTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(114, this::clear);
        test.step(120, this::build);
        test.step(126, this::connect);
        test.step(127, this::fillHooks);
        test.step(210, this::movingHooks);
        test.step(340, this::queuedHooks);
        test.step(365, this::breakQueue);
        test.step(373, this::recoverQueue);
        test.step(135, this::enable);
        test.step(144, this::betweenWheels);
        for (int i = 145; i < 196; i++) test.step(i, () -> {
            if (tray(18, 3).preparing() && tray(18, 3).received().isEmpty()
                    && Blocks.state(world, x + 18, y + 2, z + 3).equals("GogglesApproach")) prepared = true;
        });
        test.step(196, this::collectMidway);
        test.step(260, this::releaseStop);
        test.step(273, this::disconnectedStop);
        test.step(146, this::climb);
        test.step(207, this::hilltop);
        test.step(218, this::exchange);
        test.step(245, this::orbit);
        test.step(249, this::mailroom);
        test.step(142, this::unpin);
        test.step(150, this::unblock);
        test.step(163, this::inFlight);
        test.step(171, () -> heldAt = wheel(4, 8).distance());
        test.step(179, this::resume);
        test.step(265, this::received);
        test.step(278, this::turnBack);
        test.step(284, this::returned);
        test.step(303, this::routedAgain);
        test.step(352, this::backPressure);
        test.step(366, this::makeRoom);
        test.step(455, this::finish);
        test.step(463, this::breakCheck);
        test.step(474, this::clear);
        test.step(480, this::sweep);
        return 481;
    }

    private void clear() {
        for (int[] r : new int[][]{{4, 16, 8, 8}, {10, 10, 3, 14}, {7, 7, 5, 11}, {18, 27, 3, 12}, {2, 26, 1, 7}, {4, 20, 22, 22}, {18, 25, 15, 17}, {7, 15, 14, 20}, {2, 27, 25, 27}}) {
            for (int i = r[0]; i <= r[1]; i++) {
                for (int j = r[2]; j <= r[3]; j++) {
                    for (int h = 0; h <= 10; h++) Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 27, y + 8, z + 27),
            ContainerPort.of(new SimpleItemContainer((short) 160)));
    }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, MOTOR.equals(id) ? DOWN : UP);
    }

    private long pos(int i, int h, int j) { return BlockPos.pack(x + i, y + h, z + j); }
    private ChainNode wheel(int i, int j) { return ChainNode.at(world, x + i, y + 3, z + j); }
    private ChainNode tray(int i, int j) { return ChainNode.at(world, x + i, y + 2, z + j); }
    private String state(int i, int j) { return Blocks.state(world, x + i, y + 3, z + j); }
    private ItemPort port(int i, int h, int j, Direction side) { return ItemLookup.find(world, x + i, y + h, z + j, side); }
    private ItemPort trayPort(int i, int j) { return port(i, 2, j, EAST); }
    private void wrench(int i, int h, int j, boolean crouch) { ChainUse.adjust(world, pos(i, h, j), crouch); }
    private void speed(int i, int j, int rpm) { KineticSource.set(world, x + i, y + 4, z + j, -rpm); }

    private static ItemStack batch(int n) {
        return new ItemStack(IRON, n).withMetadata("CargoLot", Codec.INTEGER, 92);
    }

    private static ItemStack parcel(int n) {
        return Parcel.seal(List.of(batch(n)), "1", new ItemStack(Parcel.SMALL));
    }

    private static SimpleItemContainer holding(ItemStack stack) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot(SLOT, stack);
        return hand;
    }

    private void build() {
        sweep();
        for (int[] p : new int[][]{{4, 8}, {10, 3}, {16, 8}, {10, 14}, {4, 22}, {20, 22}}) {
            put(p[0], 2, p[1], STATION);
            put(p[0], 3, p[1], WHEEL);
        }
        put(3, 3, 1, WHEEL);
        put(3, 4, 1, MOTOR);
        put(23, 3, 1, WHEEL);
        put(6, 2, 2, STATION);
        put(18, 2, 3, STATION);
        put(16, 3, 6, STATION);
        put(12, 3, 7, STATION);
        put(10, 3, 8, JUNCTION);
        put(10, 2, 8, "Kinetic_Shaft");
        for (int[] p : new int[][]{{11, 17}, {7, 17}, {15, 17}, {11, 14}, {11, 20}}) put(p[0], 3, p[1], WHEEL);
        test.place(x + 7, y + 2, z + 17, MOTOR, UP);
        put(15, 2, 17, "Kinetic_Shaft");
        put(11, 2, 17, STATION);
        put(11, 2, 20, STATION);
        put(10, 1, 14, "Kinetic_Postbox");
        put(4, 1, 22, "Kinetic_Depot");
        put(4, 4, 8, MOTOR);
        put(4, 4, 22, MOTOR);
        put(10, 4, 8, POWER);
        put(7, 3, 5, WHEEL);
        put(7, 4, 5, MOTOR);
        put(7, 2, 5, STATION);
        put(7, 2, 11, STATION);
        put(19, 2, 4, STATION);
        put(7, 3, 11, WHEEL);
        put(19, 3, 4, WHEEL);
        put(19, 4, 4, MOTOR);
        put(25, 9, 12, WHEEL);
        put(25, 8, 12, STATION);
        put(22, 8, 8, WHEEL);
        put(19, 6, 6, WHEEL);
        put(19, 3, 6, WHEEL);
        put(27, 3, 3, WHEEL);
        put(21, 5, 7, STONE);
        put(2, 3, 26, WHEEL);
        put(2, 4, 26, MOTOR);
        put(26, 3, 26, WHEEL);
        put(26, 2, 26, STATION);
        for (int i = 25; i <= 27; i++) for (int j = 25; j <= 27; j++) put(i, 1, j, STONE);
        put(19, 3, 16, WHEEL);
        put(24, 3, 16, WHEEL);
        for (int i = 18; i <= 25; i++) {
            for (int j = 15; j <= 17; j++) put(i, 1, j, STONE);
        }
    }

    private void join(int i, int j, int toI, int toJ) {
        link(world, pos(i, 3, j), pos(toI, 3, toJ), spools, SLOT);
    }

    private void connect() {
        var spool = Item.getAssetMap().getAsset(SPOOL);
        var root = RootInteraction.getAssetMap().getAsset(spool.getInteractions().get(InteractionType.Secondary));
        test.expect(spool.getMaxStack() == 16 && root != null && root.toPacket().requireNewClick
            && root.getInteractionIds().length == 1 && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof ChainUse,
            "a chain spool selects once per secondary click");
        spools = holding(new ItemStack(SPOOL, 16));
        join(4, 8, 10, 8);
        join(10, 8, 10, 3);
        join(10, 8, 16, 8);
        join(10, 8, 10, 14);
        join(4, 8, 10, 8);
        join(7, 5, 7, 11);
        test.expect(spools.getItemStack(SLOT).getQuantity() == 2 && wheel(10, 8).connections() == 4
            && wheel(4, 8).connections() == 1 && wheel(7, 5).connections() == 1,
            "a crossing stays independent and a duplicate costs nothing, including on a full hub");
        join(4, 22, 20, 22);
        test.expect(spools.getItemStack(SLOT).getQuantity() == 2 && wheel(4, 22).connections() == 0,
            "an underpaid long span cannot take part of the stack or leave a half-link");
        join(19, 16, 24, 16);
        test.expect(ItemStack.isEmpty(spools.getItemStack(SLOT)) && wheel(19, 16).spoolsOwned() == 2,
            "a five-block run costs two spools exactly");
        spools = holding(new ItemStack(SPOOL, 7));
        join(4, 22, 20, 22);
        spools = holding(new ItemStack(SPOOL, 10));
        join(2, 26, 26, 26);
        hill();
        midway();
        speed(2, 26, 128);
        spools = holding(new ItemStack(SPOOL, 8));
        join(7, 17, 11, 17);
        join(11, 17, 15, 17);
        join(11, 17, 11, 14);
        join(11, 17, 11, 20);
        KineticSource.set(world, x + 7, y + 2, z + 17, 32);
        duplex();
        ChainUse.tune(world, pos(26, 2, 26), Parcel.tune(new ItemStack(Parcel.TAG), "House *"));
        speed(4, 8, 128);
        speed(4, 22, 128);
        wrench(4, 2, 8, false);
        wrench(10, 3, 8, false);
        ChainUse.tune(world, pos(10, 2, 14), Parcel.tune(new ItemStack(Parcel.TAG, 1), 2));
        ChainUse.tune(world, pos(10, 2, 3), Parcel.tune(new ItemStack(Parcel.TAG, 1), 3));
        Freight.at(world, x + 10, y + 1, z + 14).address(2);
        test.expect(wheel(10, 8).branch() == NORTH && tray(10, 14).address() == 2 && tray(10, 3).address() == 3,
            "the junction can pin an exit and hanging receivers take different tag addresses");
        ChainUse.tune(world, pos(10, 2, 14), Parcel.tune(new ItemStack(Parcel.TAG, 1), "Dock *"));
        Freight.at(world, x + 10, y + 1, z + 14).address("Dock Two");
        mail = Parcel.seal(List.of(batch(3), new ItemStack("Ingredient_Stick", 2)), "Dock Two", new ItemStack(Parcel.LARGE));
        test.expect("Dock *".equals(saved(tray(10, 14)).destination()), "the named receiver survives a save");
        var input = trayPort(4, 8);
        test.expect(port(4, 2, 8, UP) == null && port(4, 3, 8, EAST) == null && !input.canExtract()
            && input.insert(batch(1), false) == 0 && input.insert(new ItemStack(Parcel.SMALL, 1), false) == 0
            && input.insert(mail, true) == 1 && tray(4, 8).cargo() == null && input.insert(mail, false) == 1
            && input.insert(mail, true) == 1 && tray(4, 8).loadCount() == 1,
            "a sender stores only sealed parcels and simulates further insertions without spending them");
        wrench(4, 2, 22, true);
        wrench(4, 2, 22, false);
        wrench(20, 2, 22, true);
        test.expect(trayPort(4, 22).insert(mail, false) == 0 && port(4, 1, 22, UP).insert(batch(7), false) == 7,
            "a loose-item sender rejects wrapped mail and can draw real stock from a depot");
    }

    private static ItemStack addressed(String address) {
        return Parcel.seal(List.of(batch(1)), address, new ItemStack(Parcel.SMALL));
    }

    private void duplex() {
        for (int j : new int[]{17, 20}) {
            wrench(11, 2, j, false);
            wrench(11, 2, j, false);
            ChainUse.tune(world, pos(11, 2, j), Parcel.tune(new ItemStack(Parcel.TAG), j == 17 ? "North" : "South"));
        }
        var port = trayPort(11, 17);
        var south = trayPort(11, 20);
        boolean filled = true;
        for (int i = 1; i <= 17; i++) filled &= port.insert(numbered(i), false) == 1;
        test.expect(filled && port.canInsert() && port.canExtract() && port.insert(addressed("North"), false) == 0
                && port.insert(addressed("South"), false) == 1 && port.insert(numbered(18), false) == 0
                && port.extract(1, Parcel::box, true) == null && south.insert(addressed("North"), false) == 1,
            "Both accepts eighteen outgoing parcels, rejects local mail and never exposes outgoing mail for collection");
        var before = saved(tray(11, 17));
        test.expect(before.pending().size() == 18 && before.sending() && before.receiving()
                && before.pending().getLast().equals(addressed("South")), "mail direction and order persist");
        var legacy = ChainNode.CODEC.encode(tray(11, 20), new ExtraInfo()).asDocument();
        legacy.remove("Outbox");
        legacy.remove("Both");
        legacy.put("Sending", new org.bson.BsonBoolean(true));
        legacy.put("Cargo", ItemStack.CODEC.encode(numbered(1), new ExtraInfo()));
        var restored = ChainNode.CODEC.decode(legacy, new ExtraInfo());
        test.expect(restored.pending().equals(List.of(numbered(1))) && restored.received().isEmpty(),
            "a sender's former single tray restores to the outgoing queue");
    }

    private void mailroom() {
        var north = saved(tray(11, 17));
        var meter = SignalReadings.read(world, x + 11, y + 2, z + 17, SignalReadings.Kind.ITEMS);
        test.expect(north.pending().size() == 17 && north.received().equals(List.of(addressed("North")))
                && meter.amount() == 18 && meter.capacity() == 18 && meter.level() == 15
                && addressed("South").equals(trayPort(11, 20).extract(1, Parcel::box, false)),
            "two stations exchange mail while seventeen unmatched addresses wait without blocking useful work");
        var port = trayPort(11, 17);
        test.expect(addressed("North").equals(port.extract(1, Parcel::box, true))
                && addressed("North").equals(port.extract(1, Parcel::box, false))
                && port.extract(1, Parcel::box, false) == null && tray(11, 17).pending().size() == 17
                && SignalReadings.read(world, x + 11, y + 2, z + 17, SignalReadings.Kind.ITEMS).level() == 14,
            "only received parcels are available, and the shared item reading falls when one leaves");
    }

    private void midway() {
        spools = holding(new ItemStack(SPOOL, 8));
        join(3, 1, 23, 1);
        speed(3, 1, 128);
        long left = pos(3, 3, 1), right = pos(23, 3, 1);
        anchor(world, left, pos(6, 2, 2));
        anchor(world, right, pos(18, 2, 3));
        anchor(world, right, pos(16, 3, 6));
        anchor(world, left, pos(12, 3, 7));
        test.expect(saved(tray(6, 2)).onSpan() && saved(tray(18, 3)).onSpan()
                && saved(wheel(16, 6)).onSpan() && !wheel(12, 7).anchored(),
            "either endpoint can attach a station up to five blocks from a chain, never six");
        for (int[] p : new int[][]{{6, 2}, {18, 3}}) {
            wrench(p[0], 2, p[1], false);
            wrench(p[0], 2, p[1], false);
            ChainUse.tune(world, pos(p[0], 2, p[1]), Parcel.tune(new ItemStack(Parcel.TAG), p[0] == 6 ? "West" : "East"));
        }
        var goggles = new ItemStack("Kinetic_Engineer_Goggles");
        test.expect(decorate(world, pos(18, 2, 3), goggles) && saved(tray(18, 3)).goggles()
            && !decorate(world, left, goggles), "fit a pair of lenses to a station only and retain the finish");
        test.expect(trayPort(6, 2).insert(addressed("East"), false) == 1
                && trayPort(18, 3).insert(addressed("West"), false) == 1, "two stations feed opposite strands midway");
    }

    private void betweenWheels() {
        var a = wheel(3, 1);
        var b = wheel(23, 1);
        test.expect(addressed("East").equals(a.cargo()) && addressed("West").equals(b.cargo())
                && a.exit() == EAST && b.exit() == WEST && a.distance() > 3 && b.distance() > 5
                && Math.abs(a.distance() - b.distance() + 2) < .001,
            "mid-run dispatch starts at the station's projection, including from the negative socket");
        test.expect(!ChainDisplays.shown(world, x + 6, y + 2, z + 2).isEmpty()
                && ChainDisplays.shown(world, x + 16, y + 3, z + 6).size() == 1,
            "a marker at the drop point distinguishes a remote station even at rest");
    }

    private void collectMidway() {
        test.expect(prepared, "the catch tray rises before its routed hook arrives and before any cargo transfer");
        test.expect(decorate(world, pos(18, 2, 3), new ItemStack("Kinetic_Engineer_Goggles")) && !tray(18, 3).goggles(),
            "remove the decorative goggles without disturbing delivery");
        test.expect(addressed("East").equals(trayPort(18, 3).extract(1, Parcel::box, false))
            && addressed("West").equals(trayPort(6, 2).extract(1, Parcel::box, false))
            && wheel(3, 1).loadCount() == 0 && wheel(23, 1).loadCount() == 0,
            "mid-span hooks reach their addressed stations in both directions before reaching the far wheel");
        ChainUse.load(world, pos(3, 3, 1), holding(parcel(6)), SLOT);
    }

    private void releaseStop() {
        test.expect(parcel(6).equals(port(16, 3, 6, EAST).extract(1, Parcel::box, false)),
            "a five-block reach also catches parcels loaded on the end wheel");
        unlink(world, pos(3, 3, 1), EAST);
        spools = holding(new ItemStack(SPOOL, 8));
        join(3, 1, 23, 1);
    }

    private void disconnectedStop() {
        test.expect(wheel(16, 6).status().contains("selected chain")
                && ChainDisplays.shown(world, x + 16, y + 3, z + 6).isEmpty()
                && wheel(3, 1).connections() == 1,
            "a new span at the same coordinates never steals a detached station's address");
    }

    private void hill() {
        spools = holding(new ItemStack(SPOOL, 8));
        long from = pos(19, 3, 4);
        link(world, from, pos(19, 6, 6), spools, SLOT);
        link(world, from, pos(19, 3, 6), spools, SLOT);
        join(27, 3, 2, 26);
        test.expect(spools.getItemStack(SLOT).getQuantity() == 8 && wheel(19, 4).connections() == 0,
            "a climb above 45 degrees, a two-block run and a run over 32 blocks are free to cancel");
        link(world, from, pos(25, 9, 12), spools, SLOT);
        link(world, from, pos(22, 8, 8), spools, SLOT);
        var frozen = saved(wheel(19, 4));
        test.expect(ItemStack.isEmpty(spools.getItemStack(SLOT)) && frozen.connections() == 2
                && frozen.spoolsOwned() == 8,
            "non-cardinal and 45 degree runs share a bearing and keep their two prices after a save");
        var legacy = ChainNode.CODEC.encode(wheel(19, 4), new ExtraInfo()).asDocument();
        for (String name : List.of("North", "East", "South", "West")) legacy.remove(name);
        legacy.put("East", new org.bson.BsonInt64(913L << 6 | 31));
        var old = ChainNode.CODEC.decode(legacy, new ExtraInfo());
        test.expect(saved(old).spoolsOwned() == 1 && old.connections() == 1,
            "a legacy 31-block span still refunds only the one spool actually used");
        ChainUse.tune(world, pos(19, 2, 4), Parcel.tune(new ItemStack(Parcel.TAG), "*"));
        speed(19, 4, 128);
        ChainUse.load(world, pos(25, 9, 12), holding(numbered(4)), SLOT);
        ChainUse.tune(world, pos(7, 2, 11), Parcel.tune(new ItemStack(Parcel.TAG), "House *"));
        speed(7, 5, 128);
        for (int i = 1; i <= 20; i++) {
            ChainUse.load(world, pos(7, 3, 5), holding(numbered(i)), SLOT);
            ChainUse.load(world, pos(7, 3, 11), holding(parcel(i)), SLOT);
        }
        ChainUse.load(world, from, holding(parcel(8)), SLOT);
    }

    /** The tray projects six pixels along model +X. A dropped item reverses its two horizontal axes. */
    private boolean trayPointsOut(Vector3d point, double dx, double dz) {
        if (point == null) return false;
        var found = new java.util.ArrayList<Vector3d>();
        var transforms = TransformComponent.getComponentType();
        var items = ItemComponent.getComponentType();
        world.getEntityStore().getStore().forEachChunk(Query.and(transforms, items), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var pose = chunk.getComponent(i, transforms);
                if (pose.getPosition().distanceSquared(point) > 1e-6) continue;
                var item = chunk.getComponent(i, items).getItemStack();
                if (ItemStack.isEmpty(item)) continue;
                String id = item.getItemId();
                if (ChainDisplays.HOOK.equals(id) || ChainDisplays.LARGE.equals(id) || ChainDisplays.LOAD.equals(id))
                    found.add(pose.getRotation().transform(new Vector3d(-1, 0, 0)));
            }
        });
        return found.size() == 1 && found.getFirst().dot(new Vector3d(dx, 0, dz).normalize()) > .9999;
    }

    private void climb() {
        var point = ChainDisplays.hook(world, x + 19, y + 3, z + 4);
        var current = wheel(19, 4);
        var down = ChainDisplays.hook(world, x + 25, y + 9, z + 12);
        test.expect(down != null && point != null && Math.abs(point.x + down.x - (x * 2 + 45)) < .001
                && Math.abs(point.z + down.z - (z * 2 + 17)) < .001 && tray(19, 4).cargo() == null,
            "a nearer catch-all leaves addressed mail for the uphill stop and two opposite strands run together");
        test.expect(trayPointsOut(point, -8, 6) && trayPointsOut(down, 8, -6),
            "both trays hang outside the two strands of a sloping conveyor");
        double u = current.distance() / Math.sqrt(136);
        test.expect(point != null && u > 0 && u < 1 && Math.abs(point.y - (y + 3.63 + 6 * u)) < .001
            && Math.abs(point.x - (x + 19.5 + 6 * u - .25)) < .001
            && Math.abs(point.z - (z + 4.5 + 8 * u + .1875)) < .001
            && shaft(22, 8, 8).speed() == 128 && shaft(25, 9, 12).speed() == 128,
            "a suspended load follows the uphill diagonal with a constant strand offset and two remote drives");
    }

    private void hilltop() {
        test.expect(parcel(8).equals(port(25, 8, 12, EAST).extract(1, Parcel::box, false))
            && wheel(19, 4).transfers() == 1 && wheel(19, 4).loadCount() == 0,
            "one intact parcel reaches the raised station through a wall without colliding with the other line");
        test.expect(numbered(4).equals(trayPort(19, 4).extract(1, Parcel::box, false))
                && shaft(25, 9, 12).speed() == 128,
            "the unmatched return parcel reaches the catch-all on the same powered line");
        unlink(world, pos(25, 9, 12), NORTH);
        ChainUse.load(world, pos(25, 9, 12), holding(numbered(5)), SLOT);
        test.expect(wheel(19, 4).spoolsOwned() == 3 && wheel(19, 4).connections() == 1,
            "unlinking from the high end leaves its neighbour's other socket paid");
    }

    private Vector3d waiting;

    private void exchange() {
        var north = wheel(7, 5);
        var south = wheel(7, 11);
        var all = new java.util.ArrayList<ItemStack>();
        for (var hook : north.loads()) all.add(hook.cargo());
        for (var hook : south.loads()) all.add(hook.cargo());
        all.addAll(tray(7, 5).received());
        all.addAll(tray(7, 11).received());
        boolean exact = all.size() == 40;
        for (int i = 1; i <= 20; i++) exact &= all.remove(numbered(i)) && all.remove(parcel(i));
        test.expect(exact && all.isEmpty() && north.loadCount() < 20 && south.loadCount() < 20
                && parcel(1).equals(tray(7, 5).cargo()) && numbered(1).equals(tray(7, 11).cargo()),
            "two completely full wheels exchange their first hooks and conserve all forty different loads");
        // The newly isolated upper wheel has no drive. Connect its own motor before checking the orbit.
        put(25, 10, 12, MOTOR);
        KineticSource.set(world, x + 25, y + 10, z + 12, -64);
        waiting = ChainDisplays.hook(world, x + 25, y + 9, z + 12);
    }

    private void orbit() {
        var point = ChainDisplays.hook(world, x + 25, y + 9, z + 12);
        test.expect(point != null && waiting != null && point.distance(waiting) > .02
                && numbered(5).equals(ChainNode.at(world, x + 25, y + 9, z + 12).cargo()),
            "an unmatched hand-loaded hook circles on its powered wheel without consuming the parcel");
        test.expect(point != null && trayPointsOut(point, point.x - x - 25.5, point.z - z - 12.5),
            "a waiting tray faces away from the spindle all around the wheel");
    }

    private KineticNetworks.Node shaft(int i, int h, int j) {
        return KineticNetworks.of(world).node(x + i, y + h, z + j);
    }

    private void enable() {
        var drive = shaft(7, 2, 17);
        var remote = shaft(15, 2, 17);
        test.expect(wheel(11, 17).connections() == 4 && ItemStack.isEmpty(spools.getItemStack(SLOT))
                && drive.network() == remote.network() && remote.speed() == 32 && drive.network().stress() == 160,
            "a bottom motor drives a remote lower shaft and pays for five ordinary wheels on four branches");
        test.expect(!shaft(10, 2, 8).isTurning() && shaft(4, 4, 8).network().stress() == 128,
            "a pause disconnects even the remote takeoff and removes its stress");
        unlink(world, pos(15, 3, 17), WEST);
        test.expect("Paused".equals(state(4, 8)) && mail.equals(tray(4, 8).cargo()) && wheel(4, 8).cargo() == null,
            "a signal at a remote junction stops the whole line before pickup");
        put(10, 4, 8, "air");
    }

    private void unpin() {
        test.expect(!shaft(15, 2, 17).isTurning() && shaft(7, 2, 17).network().stress() == 128,
            "unlinking separates the two networks without leaving a ghost load");
        test.expect(shaft(10, 2, 8).speed() == 128 && shaft(4, 4, 8).network().stress() == 640,
            "the far junction transmits through its bottom axle when the line resumes");
        test.expect("Running0".equals(state(10, 8)) && mail.equals(tray(4, 8).cargo()) && wheel(10, 8).rpm() == 128,
            "the north pin shows on the turning hub and holds southbound shipments at the sender");
        test.expect(wheel(4, 8).rpm() == 128 && "Running".equals(state(4, 8))
            && wheel(4, 8).status().contains("No open route"),
            "the sender reports the blocked route but its powered chain still turns · " + wheel(4, 8).status());
        for (int i = 0; i < 4; i++) wrench(10, 3, 8, false);
        put(6, 2, 8, STONE);
    }

    private void unblock() {
        test.expect(wheel(10, 8).branch() == null && wheel(4, 8).rpm() == 128 && mail.equals(wheel(4, 8).cargo()),
            "building below the chain does not interrupt a running shipment");
        put(6, 2, 8, "air");
    }

    private ChainNode saved(ChainNode original) {
        var encoded = ChainNode.CODEC.encode(original, new ExtraInfo());
        var copy = ChainNode.CODEC.decode(encoded, new ExtraInfo());
        test.expect(encoded.equals(ChainNode.CODEC.encode(original.clone(), new ExtraInfo()))
            && encoded.equals(ChainNode.CODEC.encode(copy, new ExtraInfo())),
            "copying and reloading a chain block preserves its links, settings, load and travel");
        return copy;
    }

    private void inFlight() {
        var c = saved(wheel(4, 8));
        var point = ChainDisplays.hook(world, x + 4, y + 3, z + 8);
        var shown = ChainDisplays.shown(world, x + 4, y + 3, z + 8);
        test.expect(c.exit() == EAST && c.distance() > 0 && c.distance() < 6 && mail.equals(c.cargo())
            && tray(4, 8).cargo() == null && point != null && point.x > x + 4.5 && point.x < x + 10.5
            && Math.abs(point.z - (z + 8.8125)) < .001, "one sealed load rides the outer strand between wheels");
        test.expect(shown.size() == 9 && shown.stream().filter(s -> ChainDisplays.SPAN.equals(s.getItemId())).count() == 6
            && shown.stream().filter(s -> ChainDisplays.LINK.equals(s.getItemId())).count() == 2
            && shown.stream().anyMatch(s -> ChainDisplays.LARGE.equals(s.getItemId())),
            "six visible sections, two moving links and a large hanging box depict the run");
        test.expect(trayPointsOut(point, 0, 1), "the large parcel clears a shaft under the wheel");
        test.expect(SignalReadings.read(world, x + 4, y + 3, z + 8, SignalReadings.Kind.ITEMS).level() == 1
            && Inspector.inspect(world, x + 4, y + 3, z + 8).stream().anyMatch(s -> s.contains("Address Dock Two")),
            "the Probe and item reading describe the actual travelling load");
        put(10, 4, 8, POWER);
    }

    private void resume() {
        test.expect(heldAt > 0 && heldAt == wheel(4, 8).distance() && mail.equals(wheel(4, 8).cargo()),
            "an emergency stop holds the hook at its exact position");
        put(10, 4, 8, "air");
    }

    private void received() {
        var box = Freight.at(world, x + 10, y + 1, z + 14);
        test.expect(box.contents().equals(List.of(mail)) && tray(10, 14).transfers() == 1
            && tray(16, 8).cargo() == null && tray(10, 3).cargo() == null && wheel(10, 8).cargo() == null,
            "automatic routing puts the unchanged two-stack parcel into the postbox below a wildcard receiver");
        var hand = holding(parcel(4));
        ChainUse.load(world, pos(4, 3, 8), hand, SLOT);
        test.expect(ItemStack.isEmpty(hand.getItemStack(SLOT)) && parcel(4).equals(wheel(4, 8).cargo()),
            "loading a sealed parcel by hand spends exactly that item");
        var sink = trayPort(20, 22);
        test.expect(!sink.canInsert() && batch(7).equals(sink.extract(64, s -> true, true))
            && batch(3).equals(sink.extract(3, s -> true, false)) && batch(4).equals(saved(tray(20, 22)).cargo())
            && batch(4).equals(sink.extract(64, s -> true, false)), "partial unloading preserves every ordinary item and its metadata");
        wrench(20, 2, 22, false);
        wrench(4, 2, 22, false);
        speed(4, 22, -128);
        test.expect(trayPort(20, 22).insert(batch(6), false) == 6, "the former receiving tray can now send");
    }

    private double outbound;

    private void turnBack() {
        var c = wheel(20, 22);
        test.expect("RunningBack".equals(state(20, 22)) && c.exit() == WEST && c.distance() > 0
            && ChainDisplays.shown(world, x + 20, y + 3, z + 22).stream().anyMatch(s -> ChainDisplays.LOAD.equals(s.getItemId())),
            "reversing the shaft sends a visible loose crate west");
        outbound = c.distance();
        speed(4, 22, 128);
    }

    private void returned() {
        var c = wheel(20, 22);
        test.expect(c.distance() < outbound && batch(6).equals(c.cargo()) && wheel(4, 22).cargo() == null,
            "mid-span reversal brings the same six items back along the original strand");
    }

    private void routedAgain() {
        var c = wheel(20, 22);
        test.expect(c.distance() > 0 && c.exit() == WEST && c.rpm() == 128 && batch(6).equals(c.cargo()),
            "the returning hook finds the other strand and resumes without another reversal");
    }

    private void backPressure() {
        test.expect(parcel(4).equals(tray(16, 8).cargo()) && tray(10, 14).transfers() == 1,
            "a different address takes the east exit");
        test.expect(trayPort(4, 8).insert(parcel(5), false) == 1, "a second shipment can share the receiver with its first parcel");
    }

    private void makeRoom() {
        test.expect(tray(4, 8).cargo() == null && parcel(5).equals(wheel(4, 8).cargo())
            && parcel(4).equals(trayPort(16, 8).extract(1, s -> true, false)),
            "an occupied destination with spare capacity accepts another shipment");
    }

    private void finish() {
        test.expect(parcel(5).equals(tray(16, 8).cargo()) && tray(4, 8).cargo() == null && tray(16, 8).transfers() == 2,
            "the next delivery arrives once");
        test.expect(batch(6).equals(port(4, 1, 22, UP).extract(64, s -> true, false)) && tray(20, 22).cargo() == null,
            "reverse delivery returns all six ordinary items to the depot");
        var stale = trayPort(20, 22);
        put(20, 2, 22, "air");
        test.expect(!stale.canInsert() && stale.insert(batch(1), false) == 0, "cached ports close when their tray goes away");
        put(20, 4, 22, MOTOR);
        speed(20, 22, -64);
        var hand = holding(parcel(9));
        ChainUse.load(world, pos(19, 3, 16), hand, SLOT);
        put(19, 3, 16, "air");
        unlink(world, pos(16, 3, 8), WEST);
    }

    private static ItemStack numbered(int n) { return Parcel.seal(List.of(batch(n)), "House " + n, new ItemStack(Parcel.SMALL)); }

    private void fillHooks() {
        var wheel = wheel(2, 26);
        put(2, 3, 27, Instruments.OBSERVER);
        for (int i = 1; i <= 21; i++) {
            var hand = holding(numbered(i));
            ChainUse.load(world, pos(2, 3, 26), hand, SLOT);
            test.expect(i <= 20 ? ItemStack.isEmpty(hand.getItemStack(SLOT)) && wheel.loadCount() == i
                    : numbered(i).equals(hand.getItemStack(SLOT)) && wheel.loadCount() == 20,
                "a wheel spends exactly the first twenty sealed parcels · " + i);
        }
        var signal = SignalReadings.read(world, x + 2, y + 3, z + 26, SignalReadings.Kind.ITEMS);
        test.expect(signal.amount() == 20 && signal.capacity() == 20 && signal.level() == 15,
            "item signal measures used hooks against wheel capacity");
    }

    private void movingHooks() {
        var watched = Instrument.at(world, x + 2, y + 3, z + 27);
        test.expect(watched != null && watched.value() == 20 && watched.output() == 15,
            "the smart observer sees all twenty occupied hooks on the moving chain");
        var original = wheel(2, 26);
        var frozen = saved(original);
        var loads = frozen.loads();
        boolean ordered = loads.size() == 20;
        double before = 25;
        for (int i = 0; i < loads.size(); i++) {
            var load = loads.get(i);
            ordered &= load.exit() == EAST && load.distance() > 0 && before - load.distance() >= .84
                && load.cargo().equals(numbered(i + 1)) && load.destination().equals("House " + (i + 1));
            before = load.distance();
        }
        long hooks = ChainDisplays.shown(world, x + 2, y + 3, z + 26).stream()
            .filter(s -> ChainDisplays.HOOK.equals(s.getItemId())).count();
        test.expect(ordered && hooks == 20 && original.loads().equals(loads),
            "twenty spaced hooks keep their own label, distance and visible load · " + hooks);
        var old = ChainNode.CODEC.encode(original, new ExtraInfo()).asDocument();
        var extra = old.getArray("Hooks");
        extra.add(extra.get(0));
        var draining = ChainNode.CODEC.decode(old, new ExtraInfo());
        test.expect(draining.capacity() == 20 && draining.loadCount() == 21 && saved(draining).loadCount() == 21,
            "lowering the hook limit retains each outstanding delivery until the wheel can drain");
        var settings = com.hytaleinfinite.kinetic.KineticSettings.CODEC.decode(org.bson.BsonDocument.parse("""
            {"ChainCapacity":35,"DeliveryRange":50,"GaugeRestockSeconds":7,"GaugeExpirySeconds":30}
            """), new ExtraInfo());
        test.expect(settings.chainCapacity() == 35 && settings.deliveryRange() == 50 && settings.gaugeRestockSeconds() == 7
            && settings.gaugeExpirySeconds() == 30, "configure hook capacity, port distance and gauge timings independently");
        var limits = com.hytaleinfinite.kinetic.KineticSettings.CODEC.decode(org.bson.BsonDocument.parse("""
            {"ChainCapacity":200,"GaugeRestockSeconds":0}
            """), new ExtraInfo());
        test.expect(limits.chainCapacity() == 64 && limits.gaugeRestockSeconds() == 1,
            "the chain save limit and minimum restock interval bound extreme settings");
        old.remove("Hooks");
        old.put("Cargo", ItemStack.CODEC.encode(numbered(3), new ExtraInfo()));
        old.put("Exit", new org.bson.BsonInt32(1));
        old.put("Travel", new org.bson.BsonDouble(7.125));
        var imported = ChainNode.CODEC.decode(old, new ExtraInfo());
        test.expect(imported.loadCount() == 1 && numbered(3).equals(imported.cargo()) && imported.exit() == EAST
                && imported.distance() == 7.125 && imported.destination().equals("House 3")
                && saved(imported).loads().equals(imported.loads()),
            "the former single-load save imports into one travelling hook without replay");
    }

    private void queuedHooks() {
        var start = wheel(2, 26);
        var end = wheel(26, 26);
        var filled = saved(tray(26, 26));
        test.expect(start.loadCount() == 0 && start.transfers() == 20 && end.loadCount() == 2
                && filled.received().size() == 18 && filled.transfers() == 18
                && numbered(1).equals(trayPort(26, 26).extract(1, Parcel::box, false)),
            "eighteen parcels fit in the receiver and only the last two queue on the wheel");
    }

    private void breakQueue() {
        test.expect(numbered(2).equals(trayPort(26, 26).extract(1, Parcel::box, false)) && wheel(26, 26).loadCount() == 1
                && tray(26, 26).received().getLast().equals(numbered(19)),
            "the next queued load arrives once in order");
        put(26, 3, 26, "air");
        put(26, 2, 26, "air");
    }

    private void recoverQueue() {
        var inventory = ContainerPort.of(new SimpleItemContainer((short) 24));
        DroppedItems.collect(world, new Vector3d(x + 24, y, z + 24), new Vector3d(x + 29, y + 9, z + 29), inventory);
        boolean recovered = true;
        for (int i = 3; i <= 20; i++) {
            var wanted = numbered(i);
            recovered &= wanted.equals(inventory.extract(1, wanted::equals, false));
        }
        test.expect(recovered && inventory.extract(2, Parcel::box, false) == null
                && ChainDisplays.shown(world, x + 26, y + 3, z + 26).isEmpty(),
            "a broken queue returns each of its eighteen remaining parcels once and clears its visuals");
    }

    private void breakCheck() {
        test.expect(shaft(20, 4, 22).network() == shaft(4, 4, 22).network()
                && shaft(20, 4, 22).network().status() == KineticNetworks.Status.JAMMED,
            "opposing motors jam the actual shaft network");
        test.expect("Jammed".equals(state(20, 22)) && wheel(4, 22).rpm() == 0, "opposed drives stop the linked wheels");
        var recovered = ContainerPort.of(new SimpleItemContainer((short) 8));
        DroppedItems.collect(world, new Vector3d(x + 17, y, z + 14), new Vector3d(x + 26, y + 7, z + 18), recovered);
        test.expect(wheel(24, 16).connections() == 0 && parcel(9).equals(recovered.extract(2, Parcel::box, false))
            && recovered.extract(2, Parcel::box, false) == null
            && new ItemStack(SPOOL, 2).equals(recovered.extract(4, s -> SPOOL.equals(s.getItemId()), false))
            && ChainDisplays.shown(world, x + 19, y + 3, z + 16).isEmpty(),
            "breaking the owner drops one sealed load and two spools and removes the other half and its visuals");
        test.expect(wheel(10, 8).connections() == 3 && wheel(16, 8).connections() == 0,
            "releasing from the far end detaches both sockets");
    }
}
