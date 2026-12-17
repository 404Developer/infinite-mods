package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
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
        test.step(135, this::enable);
        test.step(142, this::unpin);
        test.step(150, this::unblock);
        test.step(163, this::inFlight);
        test.step(171, () -> heldAt = wheel(4, 8).distance());
        test.step(179, this::resume);
        test.step(265, this::received);
        test.step(278, this::turnBack);
        test.step(301, this::returned);
        test.step(352, this::backPressure);
        test.step(366, this::makeRoom);
        test.step(455, this::finish);
        test.step(463, this::breakCheck);
        test.step(474, this::clear);
        test.step(480, this::sweep);
        return 481;
    }

    private void clear() {
        for (int[] r : new int[][]{{4, 16, 8, 8}, {10, 10, 3, 14}, {7, 7, 5, 11}, {4, 20, 22, 22}, {18, 25, 15, 17}}) {
            for (int i = r[0]; i <= r[1]; i++) {
                for (int j = r[2]; j <= r[3]; j++) {
                    for (int h = 0; h <= 4; h++) Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 27, y + 8, z + 27),
            ContainerPort.of(new SimpleItemContainer((short) 64)));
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
        return Parcel.seal(List.of(batch(n)), 1);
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
        put(10, 3, 8, JUNCTION);
        put(10, 1, 14, "Kinetic_Postbox");
        put(4, 1, 22, "Kinetic_Depot");
        put(4, 4, 8, MOTOR);
        put(4, 4, 22, MOTOR);
        put(10, 4, 8, POWER);
        put(7, 3, 5, WHEEL);
        put(7, 3, 11, WHEEL);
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
        spools = holding(new ItemStack(SPOOL, 8));
        join(4, 8, 10, 8);
        join(10, 8, 10, 3);
        join(10, 8, 16, 8);
        join(10, 8, 10, 14);
        join(4, 22, 20, 22);
        join(19, 16, 24, 16);
        join(4, 8, 10, 8);
        join(7, 5, 7, 11);
        join(4, 8, 10, 3);
        test.expect(spools.getItemStack(SLOT).getQuantity() == 2 && wheel(10, 8).connections() == 4
            && wheel(4, 8).connections() == 1 && wheel(7, 5).connections() == 0,
            "four sockets and six paid runs reject duplicate, crossing and diagonal attempts without charging");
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
        mail = Parcel.seal(List.of(batch(3), new ItemStack("Ingredient_Stick", 2)), "Dock Two");
        test.expect("Dock *".equals(saved(tray(10, 14)).destination()), "the named receiver survives a save");
        var input = trayPort(4, 8);
        test.expect(port(4, 2, 8, UP) == null && port(4, 3, 8, EAST) == null && !input.canExtract()
            && input.insert(batch(1), false) == 0 && input.insert(new ItemStack(Parcel.SMALL, 1), false) == 0
            && input.insert(mail, true) == 1 && tray(4, 8).cargo() == null && input.insert(mail, false) == 1
            && input.insert(mail, false) == 0, "only a genuine sealed parcel occupies the single input tray");
        wrench(4, 2, 22, true);
        wrench(4, 2, 22, false);
        wrench(20, 2, 22, true);
        test.expect(trayPort(4, 22).insert(mail, false) == 0 && port(4, 1, 22, UP).insert(batch(7), false) == 7,
            "a loose-item sender rejects wrapped mail and can draw real stock from a depot");
    }

    private void enable() {
        test.expect("Paused".equals(state(4, 8)) && mail.equals(tray(4, 8).cargo()) && wheel(4, 8).cargo() == null,
            "a signal at a remote junction stops the whole line before pickup");
        put(10, 4, 8, "air");
    }

    private void unpin() {
        test.expect("Running0".equals(state(10, 8)) && mail.equals(tray(4, 8).cargo()) && wheel(10, 8).rpm() == 128,
            "the north pin shows on the turning hub and holds southbound shipments at the sender");
        for (int i = 0; i < 3; i++) wrench(10, 3, 8, false);
        put(6, 2, 8, STONE);
    }

    private void unblock() {
        test.expect(wheel(10, 8).branch() == null && "Jammed".equals(state(4, 8)) && mail.equals(tray(4, 8).cargo()),
            "an obstruction below the chain prevents dispatch without consuming the shipment");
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
        test.expect(SignalReadings.read(world, x + 4, y + 3, z + 8, SignalReadings.Kind.ITEMS).level() == 15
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

    private void turnBack() {
        var c = wheel(20, 22);
        test.expect("RunningBack".equals(state(20, 22)) && c.exit() == WEST && c.distance() > 0
            && ChainDisplays.shown(world, x + 20, y + 3, z + 22).stream().anyMatch(s -> ChainDisplays.LOAD.equals(s.getItemId())),
            "reversing the shaft sends a visible loose crate west");
        speed(4, 22, 128);
    }

    private void returned() {
        var c = wheel(20, 22);
        test.expect(c.exit() == null && c.distance() == 0 && batch(6).equals(c.cargo()) && wheel(4, 22).cargo() == null,
            "mid-span reversal brings the same six items home without handing off a copy");
        speed(4, 22, -128);
    }

    private void backPressure() {
        test.expect(parcel(4).equals(tray(16, 8).cargo()) && tray(10, 14).transfers() == 1,
            "a different address takes the east exit");
        test.expect(trayPort(4, 8).insert(parcel(5), false) == 1, "a second shipment queues behind the full receiver");
    }

    private void makeRoom() {
        test.expect(parcel(5).equals(tray(4, 8).cargo()) && wheel(4, 8).cargo() == null
            && parcel(4).equals(trayPort(16, 8).extract(1, s -> true, false)),
            "a full destination leaves the next sealed package recoverable at the origin");
    }

    private void finish() {
        test.expect(parcel(5).equals(tray(16, 8).cargo()) && tray(4, 8).cargo() == null && tray(16, 8).transfers() == 2,
            "making room restarts delivery once");
        test.expect(batch(6).equals(port(4, 1, 22, UP).extract(64, s -> true, false)) && tray(20, 22).cargo() == null,
            "reverse delivery returns all six ordinary items to the depot");
        var stale = trayPort(20, 22);
        put(20, 2, 22, "air");
        test.expect(!stale.canInsert() && stale.insert(batch(1), false) == 0, "cached ports close when their tray goes away");
        put(20, 4, 22, MOTOR);
        speed(20, 22, 64);
        var hand = holding(parcel(9));
        ChainUse.load(world, pos(19, 3, 16), hand, SLOT);
        put(19, 3, 16, "air");
        unlink(world, pos(16, 3, 8), WEST);
    }

    private void breakCheck() {
        test.expect("Jammed".equals(state(20, 22)) && wheel(4, 22).rpm() == 0, "opposed drives stop the linked wheels");
        var recovered = ContainerPort.of(new SimpleItemContainer((short) 8));
        DroppedItems.collect(world, new Vector3d(x + 17, y, z + 14), new Vector3d(x + 26, y + 7, z + 18), recovered);
        test.expect(wheel(24, 16).connections() == 0 && parcel(9).equals(recovered.extract(2, Parcel::box, false))
            && recovered.extract(2, Parcel::box, false) == null
            && new ItemStack(SPOOL, 1).equals(recovered.extract(4, s -> SPOOL.equals(s.getItemId()), false))
            && ChainDisplays.shown(world, x + 19, y + 3, z + 16).isEmpty(),
            "breaking the owner drops one sealed load and one spool and removes the other half and its visuals");
        test.expect(wheel(10, 8).connections() == 3 && wheel(16, 8).connections() == 0,
            "releasing from the far end detaches both sockets");
    }
}
