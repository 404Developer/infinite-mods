package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import com.hytaleinfinite.kinetic.vault.ItemVaults;
import com.hytaleinfinite.kinetic.instruments.RemoteControl;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.RailWait;

import static com.hytaleinfinite.kinetic.rail.RailWait.Comparison.*;
import static com.hytaleinfinite.kinetic.rail.RailWait.Kind.IDLE;
import static com.hytaleinfinite.kinetic.rail.RailWait.Kind.RIDERS;
import static com.hytaleinfinite.kinetic.rail.RailWait.Kind.SLOTS;
import static com.hytaleinfinite.kinetic.rail.RailWait.Kind.TIME;
import com.hytaleinfinite.kinetic.rail.RailWorkshopCargo;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Two real carriages pass a misaligned socket, then stop for both item and liquid transfer. */
final class TrainDockTests {
    private static final int START = 5, DOCK = 8, END = 11;
    private static final int WATER = 1375, PREFILL = 7200;
    private static final short SLOT = 0;
    private final SelfTest test;
    private final World world;
    private final int ox, oy, oz;

    TrainDockTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        ox = x;
        oy = y + 2;
        oz = z;
    }

    int schedule() {
        int finish = 180 + 5 * world.getTps();
        for (var trip : List.of(new Trip(9, NORTH, false), new Trip(20, SOUTH, true))) {
            test.step(0, trip::clear);
            test.step(4, trip::build);
            test.step(13, trip::assemble);
            test.step(22, () -> use(trip.rail(START), null, false, RELEASED));
            for (int tick = 23; tick < finish; tick++) test.step(tick, trip::observe);
            test.step(finish, trip::restore);
            test.step(finish + 6, trip::recover);
            test.step(finish + 10, trip::clear);
        }
        new ControllerRailTests(test, world, ox + 2, oy + 14, oz + 5).schedule();
        var ordinary = new Trip(14, NORTH, false);
        test.step(0, ordinary::clearChest);
        test.step(4, ordinary::chestTrack);
        test.step(13, ordinary::packChest);
        test.step(22, () -> use(ordinary.rail(START), null, false, RELEASED));
        for (int tick = 23; tick < finish; tick++) test.step(tick, ordinary::watchContact);
        test.step(finish, ordinary::unpackChest);
        test.step(finish + 10, ordinary::clearChest);
        return finish + 14;
    }

    private void put(long pos, String block, Direction face) {
        test.place(x(pos), y(pos), z(pos), block, face);
    }

    private ItemStack use(long pos, ItemStack held, boolean crouching, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot(SLOT, held);
        var result = RailOrders.use(world, x(pos), y(pos), z(pos), hand, SLOT, crouching);
        test.expect(result == expected, "dock train expected " + expected + " got " + result);
        return hand.getItemStack(SLOT);
    }

    private MobileHold store(long p) {
        return MobileHold.at(world, x(p), y(p), z(p));
    }

    private Rail at(long p) {
        return Rail.at(world, x(p), y(p), z(p));
    }

    private final class Trip {
        private final int lane, gauge, stationOffset;
        private final Direction side;
        private final boolean loading;
        private final ItemStack frame, parcel;
        private final long box, vessel;
        private String fault;
        private int paused, lastTransfer, lastAboard;
        private boolean extending, linked, saved, departed;
        private boolean contactOn, contactOff;

        Trip(int lane, Direction side, boolean loading) {
            this.lane = lane;
            this.side = side;
            this.loading = loading;
            gauge = loading ? Rail.STANDARD : Rail.COMPACT;
            frame = new ItemStack(CartWorks.bogie(gauge), 1).withMetadata("DockLane", Codec.INTEGER, lane);
            parcel = new ItemStack("Ingredient_Bar_Copper", 7).withMetadata("Shipment", Codec.INTEGER, lane);
            // Exercise both legal distances with real item and fluid transfers.
            stationOffset = loading ? 4 : 3;
            box = cell(DOCK, 1, stationOffset + 1);
            vessel = cell(DOCK, 2, stationOffset + 1);
        }

        private long rail(int i) { return pack(ox + i, oy, oz + lane); }
        private long cell(int i, int h, int across) { return offset(rail(i), 0, h, across * side.dz); }

        private void clear() {
            for (int i = START - 2; i <= END + 2; i++) for (int j = -2; j <= 5; j++) {
                for (int h = 4; h >= -1; h--) {
                    long p = cell(i, h, j);
                    if (Blocks.type(world, x(p), y(p), z(p)) != BlockType.EMPTY) {
                        Blocks.place(world, x(p), y(p), z(p), "air", UP);
                    }
                    if (Fluids.fluid(world, x(p), y(p), z(p)) != null) Fluids.set(world, x(p), y(p), z(p), null, 0);
                }
            }
        }

        private void build() {
            var east = Arrays.stream(RotationTuple.VALUES)
                .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                    && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST).findFirst().orElseThrow();
            String track = Railways.track(gauge).get(Rail.STRAIGHT);
            String platform = Railways.track(gauge).get(Rail.STOP);
            for (int i = START - 1; i <= END; i++) {
                put(offset(rail(i), DOWN), "Rock_Stone", UP);
                test.expect(Blocks.place(world, ox + i, oy, oz + lane, loading && (i == DOCK || i == END) ? platform : track, east), "dock track " + lane + "/" + i);
            }
            put(cell(START + 1, 1, 3), ITEMS, side);
            put(cell(DOCK, 1, stationOffset), ITEMS, side.opposite());
            put(cell(DOCK, 2, stationOffset), FLUID, side.opposite());
            put(box, CHEST, UP);
            put(vessel, TANK, UP);
        }

        private short lastSlot;
        private final ItemStack grain = new ItemStack("Plant_Crop_Wheat_Item", 3).withMetadata("Mill", Codec.INTEGER, 37);
        private final ItemStack metal = new ItemStack("Ingredient_Bar_Iron", 9).withMetadata("Bin", Codec.INTEGER, 45);
        private final ItemStack finished = new ItemStack("Ingredient_Stick", 5).withMetadata("Batch", Codec.INTEGER, 36);

        private static MobileHold carried(RailWorkshopCargo cargo, int slots) {
            return cargo == null ? null : cargo.holds().stream().filter(h -> h.slots() == slots).findFirst().orElse(null);
        }

        private void chestTrack() {
            var east = Arrays.stream(RotationTuple.VALUES)
                .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                    && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST).findFirst().orElseThrow();
            for (int i = START - 1; i <= END; i++) {
                put(offset(rail(i), DOWN), "Rock_Stone", UP);
                test.expect(Blocks.place(world, ox + i, oy, oz + lane, Railways.track(gauge).get(Rail.STRAIGHT), east),
                    "lay track for an ordinary chest wagon");
            }
        }

        private void packChest() {
            long home = rail(START), floor = offset(home, UP), chest = offset(floor, UP);
            test.expect(ItemStack.isEmpty(use(home, frame, true, PARKED)), "park an empty chest wagon");
            put(floor, "Rock_Stone", UP);
            put(chest, "Furniture_Crude_Chest_Small", UP);
            test.expect(BlockMotion.movable(world, floor), "dry floor under cargo · "
                + Blocks.type(world, x(floor), y(floor), z(floor)).getId()
                + " · " + Fluids.fluid(world, x(floor), y(floor), z(floor)));
            var slots = BlockMotion.storage(world, chest);
            if (!test.expect(slots != null, "closed ordinary box on a full wagon floor")) return;
            lastSlot = (short) (slots.getCapacity() - 1);
            slots.setItemStackForSlot(lastSlot, parcel);
            test.expect(Bonds.join(world, floor, chest) == 1, "attach an ordinary chest to its wagon floor");
            long depot = offset(chest, NORTH);
            put(depot, "Kinetic_Depot", UP);
            var top = BlockMotion.storage(world, depot);
            if (!test.expect(top != null && top.getCapacity() == 5 && Bonds.join(world, chest, depot) == 1,
                    "glue a five-slot depot to the chest wagon")) return;
            top.setItemStackForSlot((short) 4, finished);
            long vault = offset(chest, SOUTH);
            put(vault, ItemVault.BLOCK, UP);
            var section = BlockMotion.storage(world, vault);
            if (!test.expect(section != null && section.getCapacity() == 20 && ItemVaults.turn(world, x(vault), y(vault), z(vault))
                && Bonds.join(world, chest, vault) == 1, "glue a turned vault section to the wagon")) return;
            section.setItemStackForSlot((short) 19, metal);
            long funnel = offset(floor, NORTH);
            test.expect(Blocks.place(world, x(funnel), y(funnel), z(funnel), "Kinetic_Filtered_Funnel", GatePlacement.towards(SOUTH))
                && Bonds.join(world, floor, funnel) == 1, "fit a side pickup funnel to the wagon floor");
            var gate = BeltGate.at(world, x(funnel), y(funnel), z(funnel));
            if (gate == null) return;
            gate.sample(0, grain);
            gate.amount(3);
            if (!gate.exact()) gate.toggleExact();
            long control = offset(depot, UP), link = offset(vault, UP), bell = offset(chest, UP), contact = offset(floor, SOUTH);
            put(control, "Kinetic_Pulse_Repeater", UP);
            put(link, Instruments.LINK, UP);
            put(bell, Instruments.BELL, UP);
            put(contact, LinearMotion.CONTACT, SOUTH);
            Controls.configure(world, x(control), y(control), z(control), 7123);
            Controls.mode(world, x(control), y(control), z(control), true, true);
            InstrumentUse.adjust(world, x(bell), y(bell), z(bell), false, null, true);
            LinearMotion.adjust(world, x(contact), y(contact), z(contact), false);
            test.expect(Instruments.configure(world, x(link), y(link), z(link), 9, Instrument.Port.RIGHT, Instrument.Mode.TEXT, 3, "FREIGHT", "")
                && Bonds.join(world, depot, control) == 1 && Bonds.join(world, chest, bell) == 1
                && Bonds.join(world, vault, link) == 1 && Bonds.join(world, floor, contact) == 1, "attach controls to an ordinary wagon");
            long drawers = offset(bell, UP);
            put(drawers, "Kinetic_Toolbox_Pink", UP);
            var supplies = Toolbox.at(world, x(drawers), y(drawers), z(drawers));
            test.expect(supplies != null && supplies.insert(metal, false) == 9
                && supplies.cycle() == com.hytaleinfinite.api.side.SideMode.OFF
                && Bonds.join(world, bell, drawers) == 1, "mount an automation-disabled pink toolbox with marked metal");
            long device = offset(drawers, NORTH);
            test.expect(Blocks.place(world, x(device), y(device), z(device), "Signals_Utility_Dispenser",
                com.hytaleinfinite.signals.SignalPlacement.along(0, -1)) && Bonds.join(world, drawers, device) == 1,
                "mount an outboard dispenser above the workshop controls");
            var feed = BlockMotion.storage(world, device);
            if (!test.expect(feed != null && feed.getCapacity() == 9, "load a wagon dispenser")) return;
            feed.setItemStackForSlot((short) 0, metal, false);
            feed.setItemStackForSlot((short) 8, finished, false);
            put(cell(DOCK, 4, 2), ItemVault.BLOCK, UP);
            put(cell(DOCK, 1, -2), LinearMotion.CONTACT, NORTH);
            long bed = offset(rail(DOCK), NORTH);
            put(bed, "Rock_Stone", UP);
            DroppedItems.drop(world, x(bed) + .5, y(bed) + 1.2, z(bed) + .5, grain);
            int n = WagonBody.attach(world, home, false);
            test.expect(n == 11 && feed.isEmpty() && section.isEmpty() && top.isEmpty() && slots.isEmpty(), "the ordinary chest leaves no second copy in its old slots · " + n + " " + at(home).bodyStatus());
            reload(home, ChunkStore.REGISTRY.getData().getComponentType("KineticRail"));
            var cargo = RailWorkshopCargo.aboard(at(home));
            var box = carried(cargo, lastSlot + 1);
            var rack = carried(cargo, 5);
            test.expect(cargo != null && cargo.holds().size() == 4 && box != null && box.ordinary()
                && box.contents().equals(List.of(parcel)), "wagon reload keeps the original inventory and metadata");
            test.expect(rack != null && rack.ordinary() && finished.equals(rack.boxSnapshot().getItemStack((short) 4)),
                "wagon reload preserves all depot positions including the last output");
            var bin = carried(cargo, 20);
            test.expect(bin != null && metal.equals(bin.boxSnapshot().getItemStack((short) 19)),
                "wagon reload preserves the marked vault load");
            var tools = carried(cargo, Toolbox.DRAWERS * Toolbox.STACKS);
            test.expect(tools != null && tools.contents().equals(List.of(metal))
                && tools.port(null).insert(new ItemStack("Kinetic_Toolbox_Blue"), false) == 0
                && tools.port(null).insert(finished, false) == 5 && finished.equals(tools.boxSnapshot().getItemStack((short) 4)),
                "wagon reload keeps the tool drawers grouped and refuses nested boxes");
        }

        private void watchContact() {
            long post = cell(DOCK, 1, -2);
            var source = SignalOutputs.source(Blocks.type(world, x(post), y(post), z(post)));
            if (source == null) return;
            boolean high = source.sample(world, x(post), y(post), z(post)).level() == 15;
            if (high) contactOn = true;
            if (!high && contactOn) contactOff = true;
        }

        private void unpackChest() {
            test.expect(contactOn && contactOff, "a fixed contact detects the wagon face and releases after the last car · "
                + contactOn + "/" + contactOff);
            long end = rail(END), floor = offset(end, UP), chest = offset(floor, UP);
            var r = at(end);
            if (!test.expect(r != null && r.occupied() && r.phase() == 0, "ordinary storage travels to the end of the track")) return;
            if (!r.parked()) use(end, null, false, PARKED);
            var cargo = RailWorkshopCargo.aboard(at(end));
            var box = carried(cargo, lastSlot + 1);
            var rack = carried(cargo, 5);
            if (!test.expect(box != null && rack != null, "the travelling chest and depot remain aboard")) return;
            var handle = box.port(null);
            int wheat = 0;
            for (var bin : cargo.holds()) {
                var picked = bin.port(null).extract(64, grain::isStackableWith, false);
                if (!ItemStack.isEmpty(picked)) wheat += picked.getQuantity();
            }
            test.expect(wheat == grain.getQuantity(), "a passing wagon collects the marked trackside wheat once · " + wheat);
            put(chest, "Rock_Stone", UP);
            test.expect(WagonBody.attach(world, end, true) < 0 && box.contents().equals(List.of(parcel)) && rack.contents().equals(List.of(finished)),
                "a blocked set-down keeps the original parcel aboard");
            put(chest, "air", UP);
            int n = WagonBody.attach(world, end, true);
            var slots = BlockMotion.storage(world, chest);
            if (!test.expect(n == 11 && slots != null, "restore the ordinary wagon chest · " + at(end).bodyStatus())) return;
            var feed = BlockMotion.storage(world, cell(END, 4, 1));
            var bin = BlockMotion.storage(world, cell(DOCK, 4, 2));
            test.expect(bin != null && Containers.stacks(bin).equals(List.of(metal.withQuantity(1)))
                && feed != null && metal.withQuantity(8).equals(feed.getItemStack((short) 0))
                && finished.equals(feed.getItemStack((short) 8)), "a wagon feeds the one matching stop once and retains its return tray");
            if (bin != null) bin.clear();
            if (feed != null) feed.clear();
            test.expect(parcel.equals(slots.getItemStack(lastSlot)), "a marked stack returns to its last slot · " + slots.getItemStack(lastSlot));
            test.expect(Containers.stacks(slots).equals(List.of(parcel)), "the set-down chest holds only the original parcel");
            test.expect(!handle.canExtract(), "a set-down wagon retires the former cargo port");
            long drawers = offset(offset(chest, UP), UP);
            var supplies = Toolbox.at(world, x(drawers), y(drawers), z(drawers));
            test.expect(supplies != null && supplies.mode() == com.hytaleinfinite.api.side.SideMode.OFF
                && supplies.contents().equals(List.of(metal, finished))
                && "Kinetic_Toolbox_Pink".equals(Blocks.withoutState(Blocks.type(world, x(drawers), y(drawers), z(drawers))).getId()),
                "the train sets down its toolbox with both drawers and the original mode");
            slots.clear();
            var top = BlockMotion.storage(world, offset(chest, NORTH));
            test.expect(top != null && finished.equals(top.getItemStack((short) 4)) && Containers.stacks(top).equals(List.of(finished)),
                "the travelling depot returns the original marked result exactly once");
            if (top != null) top.clear();
            long vault = offset(chest, SOUTH);
            var section = BlockMotion.storage(world, vault);
            test.expect(section != null && metal.equals(section.getItemStack((short) 19)) && BlockMotion.storageSetting(world, vault) == 1
                && Containers.stacks(section).equals(List.of(metal)), "the wagon preserves a vault's local slots and wrench orientation");
            if (section != null) section.clear();
            long funnel = offset(floor, NORTH);
            var gate = BeltGate.at(world, x(funnel), y(funnel), z(funnel));
            test.expect(gate != null && gate.exact() && gate.amount() == 3 && gate.flow() == BeltGate.Flow.AUTO
                && grain.withQuantity(1).equals(gate.samples().getItemStack((short) 0)),
                "a wagon restores the exact funnel settings and marked sample after reload");
            long control = offset(offset(chest, NORTH), UP), link = offset(vault, UP), bell = offset(chest, UP), contact = offset(floor, SOUTH);
            test.expect(Controls.setting(world, x(control), y(control), z(control)) == 7123
                && Controls.queue(world, x(control), y(control), z(control)) && Controls.inverted(world, x(control), y(control), z(control)),
                "a wagon retains a long inverted queued pulse after reload and a failed set-down");
            var display = Instrument.at(world, x(link), y(link), z(link));
            var sound = Instrument.at(world, x(bell), y(bell), z(bell));
            test.expect(display != null && display.channel() == 9 && display.line() == 3 && "FREIGHT".equals(display.caption())
                && display.port() == Instrument.Port.RIGHT && sound != null && sound.tone() != Instrument.Tone.MIDDLE
                && LinearDrive.at(world, x(contact), y(contact), z(contact)).reversed(),
                "display programme, tuned bell and contact polarity reach the end of the track");
            test.expect(sound != null && sound.count() == 1,
                "the tuned bell rings once when the wagon stops, never at rail seams · " + (sound == null ? -1 : sound.count()));
            test.expect(Bonds.release(world, floor) == 10, "all ten fittings stay attached to the wagon floor");
            test.expect(frame.equals(use(end, null, true, RECOVERED)), "recover the empty chest wagon once");
        }

        private void clearChest() {
            for (int i = START - 2; i <= END + 1; i++) for (int h = 4; h >= -1; h--) {
                for (int j = -2; j <= 2; j++) {
                    long p = cell(i, h, j);
                    if (Blocks.type(world, x(p), y(p), z(p)) != BlockType.EMPTY) put(p, "air", UP);
                    if (Fluids.fluid(world, x(p), y(p), z(p)) != null) Fluids.set(world, x(p), y(p), z(p), null, 0);
                }
            }
        }

        private void fill(long p, int n) {
            var port = FluidLookup.find(world, x(p), y(p), z(p), UP);
            test.expect(port != null && port.insert("Water", n, false) == n, "fill real dock tank with " + n + " mB");
        }

        private void assemble() {
            long home = rail(START), chest = cell(START, 1, 0), tank = cell(START, 2, 0);
            test.expect(ItemStack.isEmpty(use(home, frame, true, PARKED)) && frame.equals(at(home).frame()),
                "one marked bogie under the dock load on gauge " + gauge);
            put(chest, CHEST, UP);
            put(tank, TANK, UP);
            put(cell(START, 1, 1), ITEMS, side);
            put(cell(START, 2, 1), FLUID, side);
            if (loading) {
                for (long p : new long[]{chest, tank}) {
                    test.expect(MobileWorkshop.adjust(world, x(p), y(p), z(p)) != null && store(p).loading(),
                        "wrench sets the mounted store to load");
                }
            }
            long source = loading ? box : chest;
            var bin = ItemLookup.find(world, x(source), y(source), z(source), UP);
            test.expect(bin != null && bin.insert(parcel, false) == parcel.getQuantity(), "load a marked parcel");
            fill(loading ? vessel : tank, WATER);
            if (!loading) fill(vessel, PREFILL);
            test.expect(Bonds.join(world, chest, cell(START, 2, 1)) == 4, "glue both sockets to their stores");
            int n = WagonBody.attach(world, home, false);
            test.expect(n == 4 && RailWorkshopCargo.aboard(at(home)) != null && store(chest) == null && store(tank) == null,
                "capture all four dock attachments on lane " + lane + ", got " + n);
            if (loading) {
                var items = new HandlingFilter().matchData(true).sample(parcel);
                var filter = RoutingTools.write(new ItemStack(Handling.FILTER), items);
                var slotRule = RailWait.sampled(SLOTS, EXACT, 1, filter, false);
                test.expect(slotRule.sample().matches(parcel) && !slotRule.sample().matches(new ItemStack(parcel.getItemId())),
                    "a sampled timetable filter tests exact shipment metadata");
                var liquid = new HandlingFilter().sample(new ItemStack(LiquidMeasure.MILK)).change(false);
                var blacklist = RoutingTools.write(new ItemStack(Handling.FILTER), liquid);
                var volume = RailWait.sampled(RailWait.Kind.FLUID, EXACT, WATER, blacklist, false);
                test.expect(volume.sample().matches("Water") && !volume.sample().matches("Milk"),
                    "the station uses the pipe filter's excluded liquids");
                checks = List.of(
                    new RailWait(RailWait.Kind.ITEMS, AT_LEAST, 1, "*Gold", false),
                    new RailWait(RailWait.Kind.ITEMS, EXACT, parcel.getQuantity(), "*Bar_Copp*r", true),
                    lane % 2 == 0 ? slotRule : new RailWait(SLOTS, EXACT, 1, "", false),
                    lane % 2 == 0 ? volume : new RailWait(RailWait.Kind.FLUID, EXACT, WATER, "Wa*er", false),
                    new RailWait(RailWait.Kind.ITEMS, RailWait.Comparison.GREATER, parcel.getQuantity() - 1, "*Bar_Copp*r", false),
                    new RailWait(RailWait.Kind.FLUID, RailWait.Comparison.LESS, WATER + 1, "Wa*er", false),
                    new RailWait(RIDERS, AT_MOST, 0, "", false),
                    new RailWait(TIME, AT_LEAST, 0, "", false),
                    new RailWait(IDLE, AT_LEAST, 1, "", false),
                    new RailWait(RailWait.Kind.WIRELESS, EXACT, 15, "8", false));
                var schedule = new RailSchedule(List.of(
                    new RailSchedule.Visit("D*ck", RailSchedule.Action.VISIT, 0, 5, checks),
                    new RailSchedule.Visit("Terminus", RailSchedule.Action.VISIT, 0)), false);
                var copied = RailSchedule.readCard(schedule.write(new ItemStack(RailDispatch.TIMETABLE)));
                test.expect(copied != null && copied.visits().equals(schedule.visits())
                    && RailDispatch.name(world, rail(DOCK), "Dock") && RailDispatch.name(world, rail(END), "Terminus")
                    && RailDispatch.program(world, home, copied), "route the dock train with grouped freight requirements");
            }
        }

        private List<RailWait> checks = List.of();
        private boolean radio;

        /** Record the first bad tick rather than flooding the test report during a stalled visit. */
        private void observe() {
            if (fault != null) return;
            for (int i = START; i <= END; i++) {
                long p = rail(i);
                var r = at(p);
                if (r == null || !r.occupied()) continue;
                if (loading && (i == DOCK || i == END)) {
                    var meter = SignalReadings.read(world, x(p), y(p), z(p), SignalReadings.Kind.AUTO);
                    int expected = r.phase() == 0 && r.speed() == 0 ? 15 : 0;
                    if (meter == null || meter.kind() != SignalReadings.Kind.ACTIVITY || meter.level() != expected) {
                        fault = "station comparator at " + i + " expected " + expected + " with phase " + r.phase()
                            + " and speed " + r.speed() + " but got " + meter;
                        return;
                    }
                }
                if (r.gauge() != gauge || !frame.equals(r.frame())) {
                    fault = "dock bogie changed gauge or lost its mark at " + i;
                    return;
                }
                var cargo = RailWorkshopCargo.aboard(r);
                if (cargo == null || r.body() == null || cargo.holds().size() != 2) {
                    fault = "missing captured stores at " + i;
                    return;
                }
                var chest = cargo.holds().stream().filter(h -> !h.tank()).findFirst().orElse(null);
                var tank = cargo.holds().stream().filter(MobileHold::tank).findFirst().orElse(null);
                if (chest == null || tank == null || store(vessel) == null || store(box) == null) {
                    fault = "missing chest or tank at " + i;
                    return;
                }
                int aboard = tank.amount(), ashore = store(vessel).amount();
                boolean onTrain = chest.contents().equals(List.of(parcel)) && store(box).contents().isEmpty();
                boolean onShore = store(box).contents().equals(List.of(parcel)) && chest.contents().isEmpty();
                if (!(onTrain || onShore) || aboard + ashore != WATER + (loading ? 0 : PREFILL)) {
                    fault = "parcel or water changed in transit at " + i;
                    return;
                }
                boolean stopped = i == DOCK && r.phase() == 0;
                if (stopped) {
                    paused++;
                    if (loading && aboard != lastAboard) {
                        lastAboard = aboard;
                        lastTransfer = paused;
                    }
                    if (loading && (aboard < WATER || paused - lastTransfer < world.getTps())) {
                        var order = RailDispatch.order(world, p);
                        if (order == null || order.index() != 0 || !order.next().checks().equals(checks))
                            fault = "departure gate skipped, lost or completed before cargo settled";
                    }
                    if (loading && aboard == WATER && paused - lastTransfer == world.getTps() + 9) {
                        var remote = new ItemStack(RemoteControl.ITEM, 1);
                        var key = RemoteControl.tuned(remote, 8);
                        RemoteControl.press(world, p, new java.util.UUID(2, 5), key);
                        radio = true;
                    }
                }
                if (loading && i > DOCK && !radio) fault = "left before the wireless departure command";
                if (i < DOCK || i == DOCK && r.phase() < 0) {
                    if (onTrain == loading || aboard != (loading ? 0 : WATER)) fault = "transfer before alignment";
                }
                var parts = r.body().parts();
                var props = stopped ? WagonDisplays.bodyEntities(world, x(p), y(p), z(p)) : null;
                int opening = 0, latched = 0;
                for (int k = 0; k < parts.size(); k++) {
                    var part = parts.get(k);
                    var arm = cargo.tool(part);
                    if (arm == null) continue;
                    String action = arm.action(world.getTick());
                    if (!stopped && !Blocks.DEFAULT_STATE.equals(action)) fault = "sleeve extended during travel";
                    if (props == null || props.size() != parts.size()) continue;
                    var prop = props.get(k);
                    var animation = prop.getStore().getComponent(prop, ActiveAnimationComponent.getComponentType());
                    String clip = loading && !Blocks.DEFAULT_STATE.equals(action) ? action + "Far" : action;
                    if (animation == null || !clip.equals(animation.getActiveAnimations()[AnimationSlot.Action.getValue()])
                            || !clip.equals(mountedAction(world, cell(DOCK, part.dy(), stationOffset)))) continue;
                    if ("Extending".equals(action)) opening++;
                    if ("Linked".equals(action)) {
                        long station = cell(DOCK, part.dy(), stationOffset);
                        var reading = SignalReadings.read(world, x(station), y(station), z(station), SignalReadings.Kind.AUTO);
                        if (reading == null || reading.level() != 15) fault = "linked port did not drive its comparator";
                        if (ITEMS.equals(part.id()) && ItemLookup.find(world, x(station), y(station), z(station), UP) == null)
                            fault = "latched wagon chest missing from station";
                        if (FLUID.equals(part.id()) && FluidLookup.find(world, x(station), y(station), z(station), UP) == null)
                            fault = "latched wagon tank missing from station";
                        latched++;
                    }
                }
                extending |= opening == 2;
                linked |= latched == 2;
                if (stopped && loading && !saved && aboard > 0 && aboard < WATER) {
                    saved = true;
                    reload(p, ChunkStore.REGISTRY.getData().getComponentType("KineticRail"));
                }
                if (i > DOCK) {
                    departed = true;
                    if (onTrain != loading || ashore != (loading ? 0 : MobileHold.CAPACITY)) {
                        fault = "left before both transfers settled";
                    }
                }
                return;
            }
            fault = "lost carriage";
        }

        /** Replace just this rail between two water pulses. Neither endpoint may replay the earlier debit. */
        private <T extends Component<ChunkStore>> void reload(long p, ComponentType<ChunkStore, T> type) {
            var entity = BlockModule.getBlockEntity(world, x(p), y(p), z(p));
            if (!test.expect(type != null && entity != null && entity.isValid(), "live dock rail for reload")) return;
            var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
            var data = codec.encode(entity.getStore().getComponent(entity, type), new ExtraInfo());
            var copy = codec.decode(data, new ExtraInfo());
            test.expect(data.equals(codec.encode(copy, new ExtraInfo()))
                && data.equals(Rail.CODEC.encode(at(p).clone(), new ExtraInfo())), "partial dock transfer survives save and clone");
            entity.getStore().replaceComponent(entity, type, copy);
        }

        private void restore() {
            test.expect(fault == null && extending && linked && departed && (!loading || saved)
                    && paused >= 2 * world.getTps() && paused <= 6 * world.getTps(),
                "lane " + lane + " docked at centre for " + paused + " ticks, extended " + extending
                    + ", linked " + linked + ", departed " + departed + ", reloaded " + saved + ", fault " + fault);
            long end = rail(END);
            var r = at(end);
            if (!test.expect(r != null && r.occupied() && r.phase() == 0, "arrived at dock test terminus")) return;
            if (loading) {
                test.expect(r.parked() && radio && lastTransfer > 0 && paused - lastTransfer >= world.getTps(),
                    "idle delay starts over after the final water pulse and one-trip service parks automatically");
                test.expect(paused - lastTransfer <= com.hytaleinfinite.kinetic.KineticSettings.current().interfaceIdleTicks()
                    + world.getTps(), "a slow train finishes its active sockets on platform time");
            }
            if (!r.parked()) use(end, null, false, PARKED);
            test.expect(WagonBody.attach(world, end, true) == 4 && RailWorkshopCargo.aboard(at(end)) == null,
                "set all four blocks down with the original portable interfaces");
        }

        private void recover() {
            long chest = cell(END, 1, 0), tank = cell(END, 2, 0);
            var bin = store(chest);
            var water = store(tank);
            if (!test.expect(bin != null && water != null, "both restored stores are present")) return;
            test.expect(bin.loading() == loading && water.loading() == loading && "Water".equals(water.fluid())
                    && water.amount() == (loading ? WATER : WATER + PREFILL - MobileHold.CAPACITY)
                    && store(vessel).amount() == (loading ? 0 : MobileHold.CAPACITY)
                    && bin.contents().equals(loading ? List.of(parcel) : List.of())
                    && store(box).contents().equals(loading ? List.of() : List.of(parcel)),
                "exact water remainder, marked parcel and wrench modes survive set-down on lane " + lane);
            test.expect(Bonds.release(world, chest) == 4, "restore all four body seams without attaching to the track");
            for (var hold : List.of(bin, water, store(box), store(vessel))) {
                if (hold.tank()) hold.fluidPort(null).extract("Water", MobileHold.CAPACITY, false);
                else hold.port(null).extract(64, parcel::isStackableWith, false);
            }
            test.expect(frame.equals(use(rail(END), null, true, RECOVERED)) && !at(rail(END)).occupied(),
                "the original marked bogie returns exactly once on gauge " + gauge);
        }
    }
}
