package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.DroneStation.Status;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.GridLinkTests.*;

/** The main route of the link yard. Follow the same shipment from link-tool click to collection. */
final class DroneBayTests {
    private static final float FLIGHT_SECONDS = 4.125f; // 18 blocks at 16 blocks/s plus two 1.5 s manoeuvres.
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Lane lane;
    private List<ItemStack> shipment;
    private ItemPort cachedQueue;
    private ItemPort incoming;
    private int droneId, rotorId;
    private float blade, pausedAt, heading;
    private Vector3d held;
    private double firstX, firstY;

    DroneBayTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        lane = new Lane(world, x, y, z);
    }

    static int stowTicks(World world) {
        return (int) Math.ceil(DroneStation.STOW_SECONDS * world.getTps());
    }

    private int ticks(float seconds) { return Math.round(seconds * world.getTps()); }

    int schedule(int link) {
        test.step(link, this::load);
        test.step(link + ticks(.8f), this::stowing);
        int ready = link + stowTicks(world) + 5;
        test.step(ready, this::idle);
        test.step(ready + 7, this::paused);
        test.step(ready + 14, this::address);
        test.step(ready + 21, this::fuel);
        test.step(ready + 28, this::filter);
        int launch = ready + 36;
        test.step(launch, this::dispatch);
        test.step(launch + ticks(.17f), this::takeoff);
        int pause = launch + ticks(.60f);
        test.step(pause, this::stop);
        test.step(pause + 7, this::hold);
        test.step(pause + 16, this::release);
        test.step(pause + 25, this::obstruct);
        test.step(pause + 35, this::resume);
        // Only active ticks move the cargo. Follow the two hatch tracks on the same clock.
        int active = launch + 35;
        test.step(active + ticks(1.12f), this::clearRoof);
        test.step(active + ticks(1.95f), this::moving);
        test.step(active + ticks(2.22f), this::repair);
        test.step(active + ticks(FLIGHT_SECONDS - 1.12f), this::approach);
        test.step(active + ticks(FLIGHT_SECONDS - .60f), this::descend);
        test.step(active + ticks(FLIGHT_SECONDS - .17f), this::close);
        int landing = active + ticks(FLIGHT_SECONDS) + 6;
        test.step(landing, this::arrive);
        test.step(landing + 13, this::reverse);
        test.step(landing + 20, this::returned);
        int parked = landing + 20 + stowTicks(world);
        test.step(parked, this::parked);
        return new DroneSlotTests(test, world, x + 4, y, z).schedule(parked + 3);
    }

    private long pos(int dx) { return BlockPos.pack(x + dx, y, z); }
    private DroneStation a() { return Transmission.at(world, x + 4, y, z); }
    private DroneStation b() { return Transmission.at(world, x + 22, y, z); }
    private float frame(int dx) { return BlockFrames.of(world).frame(x + dx, y, z); }

    private boolean both(String state) {
        return state.equals(Blocks.state(world, x + 4, y, z)) && state.equals(Blocks.state(world, x + 22, y, z));
    }

    private boolean doors() {
        return "Working".equals(Blocks.state(world, x + 4, y, z)) && "Receiving".equals(Blocks.state(world, x + 22, y, z))
            && frame(4) == 30 * a().doorOpen() && frame(22) == 30 * b().doorOpen();
    }

    private boolean paid() {
        return a().carrying() && !b().carrying() && a().getAmount() == 4_776 && a().input().isEmpty()
            && a().contents().equals(shipment) && a().cargoCount() == 14 && b().cargoCount() == 14
            && a().progress() == b().progress() && ItemEnergy.get(a().cargo()) == 451;
    }

    private void load() {
        test.expect(both("Stowing") && frame(4) == 0 && frame(22) == 0 && a().linked() && b().linked()
            && a().status() == Status.STOWING && b().status() == Status.STOWING && lane.clearFlight(BATTERY),
            "both link lights switch on at the click, with no second aircraft");
        deniedLink();
        test.expect(Blocks.place(world, x + 4, y - 1, z, "Circuitry_Inventory_Module", ModulePlacement.rotation(UP))
                && Blocks.place(world, x + 22, y, z + 1, "Circuitry_Inventory_Module", ModulePlacement.rotation(NORTH)),
            "attach real cargo connections at both ends of the paired route");
        test.expect(BlockSides.nextEnergy(world, x + 4, y, z - 1, WEST) == SideMode.OFF
            && EnergyLookup.find(world, x + 4, y, z, WEST) == null
            && BlockSides.nextEnergy(world, x + 4, y, z, WEST) == SideMode.IMPORT, "energy wrench applies across the deck");
        var top = ItemLookup.find(world, x + 4, y, z, UP);
        var out = ItemLookup.find(world, x + 4, y, z, DOWN);
        test.expect(top.canInsert() && !top.canExtract() && !out.canInsert() && out.canExtract(),
            "the two cargo trays have opposite vertical connections");
        a().filter(BATTERY);
        ItemStack charged = ItemEnergy.with(new ItemStack(BATTERY), 451, 100_000);
        test.expect(top.insert(charged, true) == 1 && a().contents().isEmpty()
            && top.insert(new ItemStack(IRON), false) == 0 && top.insert(charged, false) == 1,
            "the outbound type filter applies to real and simulated automation");
        a().filter("");
        var metal = new ItemStack(IRON, 8);
        var stone = new ItemStack(STONE, 5);
        shipment = List.of(charged, metal, stone);
        test.expect(top.insert(metal, false) == 8 && top.insert(stone, false) == 5
            && a().contents().equals(shipment), "queue two more stacks behind a charged battery");
        var queued = SignalReadings.read(world, x + 4, y, z, SignalReadings.Kind.ITEMS);
        test.expect(queued != null && queued.level() > 0 && queued.capacity() == 2 * DroneStation.SLOTS
                && queued.amount() == SignalReadings.inventory(a().input()).amount(),
            "the cargo reader sees three queued stacks across both trays, got " + queued);
        a().address(7);
        b().address(7);
    }

    private void deniedLink() {
        var user = new UUID(16, 91);
        long frame = BlockPos.pack(x + 4, y, z - 1);
        test.expect(LinkTool.use(world, user, frame, false) == LinkTool.Result.SELECTED,
            "select a fitted frame before a claim changes");
        var claim = MachinePermissions.register(contact -> contact.world() == world && contact.x() == x + 4
                && contact.y() == y && contact.z() == z && contact.kind() == MachinePermissions.Kind.USE
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try {
            test.expect(LinkTool.use(world, user, pos(22), false) == LinkTool.Result.BLOCKED
                    && LinkTool.use(world, user, frame, false) == LinkTool.Result.BLOCKED
                    && LinkTool.use(world, user, pos(4), true) == LinkTool.Result.BLOCKED && a().linked() && b().linked(),
                "a denied controller blocks new and retained frame selections and leaves the linked pair intact");
        } finally {
            claim.close();
        }
    }

    private void stowing() {
        cachedQueue = ItemLookup.find(world, x + 4, y - 1, z, DOWN);
        var receiving = MachineModule.at(world, x + 22, y, z + 1);
        test.expect(receiving != null && receiving.route(world, x + 22, y, z + 1, DroneStation.SLOTS, false),
            "choose the first delivery slot for an external unloader");
        incoming = ItemLookup.find(world, x + 22, y, z + 1, SOUTH);
        test.expect(cachedQueue != null && ItemEnergy.get(cachedQueue.extract(1, s -> true, true)) == 451
                && incoming != null && incoming.extract(1, s -> true, true) == null,
            "a retained pipe can inspect the dispatch battery before launch but cannot claim it at the arrival pad");
        test.expect(both("Stowing") && a().stowProgress() > 0 && !a().stowed() && frame(4) == 96 * a().stowProgress()
            && frame(4) == frame(22) && a().doorOpen() == 1 && b().doorOpen() == 1 && lane.clearFlight(BATTERY),
            "both parked aircraft lower through the open hatches in sync");
        var saved = DroneStation.CODEC.decode(DroneStation.CODEC.encode(a(), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.linked() && saved.stowProgress() == a().stowProgress() && saved.doorOpen() == 1
            && a().clone().stowProgress() == saved.stowProgress() && !saved.carrying() && saved.contents().equals(shipment)
            && ItemEnergy.get(saved.input().getItemStack((short) 0)) == 451,
            "saving during stow preserves the exact hangar frame and all queued stacks");
    }

    private void idle() {
        test.expect(a().stowed() && b().stowed() && both("Linked") && frame(4) == -1 && frame(22) == -1
            && a().doorOpen() == 0 && b().doorOpen() == 0 && lane.clearFlight(BATTERY),
            "closed hangars retain both link lights after stowing");
        test.expect(LeverInteraction.use(world, x + 4, y, z + 1), "pause an idle route");
    }

    private void paused() {
        test.expect(both("Paused") && a().status() == Status.PAUSED && b().status() == Status.PAUSED
            && a().linked() && b().linked() && !a().carrying(), "both ends show a held link");
        b().address(8);
        test.expect(LeverInteraction.use(world, x + 4, y, z + 1), "release the idle route");
    }

    private void address() {
        test.expect(a().status() == Status.ADDRESS && b().status() == Status.ADDRESS && both("Full")
            && a().distance() == 18 && a().duration() == FLIGHT_SECONDS && a().cost() == 1224,
            "both stations must agree on the address before dispatch");
        b().address(7);
    }

    private void fuel() {
        test.expect(a().status() == Status.NO_ENERGY && a().getAmount() == 0
            && a().insert(Long.MAX_VALUE, true) == 10_000 && a().insert(6_000, false) == 6_000
            && a().insert(Long.MAX_VALUE, true) == 4_000 && a().extract(1, false) == 0, "flight battery limits and dry launch");
        b().filter(IRON);
    }

    private void filter() {
        test.expect(both("Full") && a().status() == Status.FILTERED && a().getAmount() == 6_000 && a().contents().size() == 3,
            "the other station's filter holds the whole manifest without charge");
        b().filter("");
        b().output().setItemStackForSlot((short) 2, new ItemStack(STONE), false);
    }

    private void dispatch() {
        test.expect(both("Full") && a().status() == Status.FULL && a().getAmount() == 6_000 && !a().carrying(),
            "a partly occupied destination never consumes a launch");
        b().output().clear();
    }

    private void takeoff() {
        test.expect(SignalReadings.read(world, x + 4, y, z, SignalReadings.Kind.ITEMS).level() == 0
                && SignalReadings.read(world, x + 22, y, z, SignalReadings.Kind.ITEMS).level() == 0,
            "neither reader counts freight in flight or its mirrored display");
        test.expect(a().status() == Status.FLYING && b().status() == Status.RECEIVING && paid() && b().contents().isEmpty(),
            "both ends see the same paid flight and only one holds its items");
        test.expect(!a().port(UP).canInsert() && !a().takes(new ItemStack(STONE))
            && a().port(DOWN).extract(1, stack -> true, true) == null, "a travelling stack cannot be extracted or overwritten");
        var document = DroneStation.CODEC.encode(a(), new ExtraInfo()).asDocument();
        var saved = DroneStation.CODEC.decode(document, new ExtraInfo());
        for (var port : List.of(cachedQueue, saved.slotPort((short) 0, true), a().clone().slotPort((short) 14, true))) {
            test.expect(!port.canInsert() && !port.canExtract() && port.insert(new ItemStack(STONE), false) == 0
                    && port.extract(1, s -> true, false) == null,
                "live, saved and cloned departure slots stay reserved during flight");
        }
        var delivery = incoming;
        var independent = b().slotPort((short) 0, true);
        test.expect(!delivery.canInsert() && delivery.insert(new ItemStack(STONE), false) == 0
                && delivery.extract(1, s -> true, false) == null && independent.insert(new ItemStack(STONE), false) == 1
                && new ItemStack(STONE).equals(independent.extract(1, s -> true, false)) && b().contents().isEmpty(),
            "an incoming flight exposes neither the manifest nor a writable landing slot, leaving the dispatch queue free");
        test.expect(saved.linked() && saved.stowed() && saved.address() == 7 && saved.progress() == a().progress()
            && saved.doorOpen() == a().doorOpen() && saved.distance() == 18 && saved.getAmount() == 4_776
            && saved.cargoCount() == 14 && ItemEnergy.get(saved.cargo()) == 451 && saved.contents().equals(shipment)
            && a().clone().contents().equals(shipment),
            "a flight restores its exact progress, charge and stack metadata");
        var receiver = DroneStation.CODEC.decode(DroneStation.CODEC.encode(b(), new ExtraInfo()), new ExtraInfo());
        test.expect(receiver.linked() && receiver.stowed() && receiver.contents().isEmpty() && receiver.cargoCount() == 0,
            "the receiving display never saves a second copy of the shipment");
        document.remove("Stow");
        var legacy = DroneStation.CODEC.decode(document, new ExtraInfo());
        test.expect(legacy.stowed() && legacy.progress() == saved.progress() && legacy.cargoCount() == 14
            && legacy.getAmount() == 4_776 && legacy.contents().equals(shipment),
            "an older paid shipment skips the new stow animation on load");
        test.expect(doors() && frame(4) > 0 && frame(4) < 30 && frame(22) == 0
            && SignalReadings.read(world, x + 4, y, z, SignalReadings.Kind.ACTIVITY).level() == 15
            && SignalReadings.read(world, x + 22, y, z, SignalReadings.Kind.ACTIVITY).level() == 15,
            "the launch door starts opening while the destination stays shut and both readers see the flight");
        test.expect(Inspector.inspect(world, x + 4, y, z - 1).stream().anyMatch(s -> s.contains("14 items")),
            "a frame reports all three stacks to the Probe");
        var craft = lane.parts(DRONE);
        var rotors = lane.parts(ROTOR);
        if (test.expect(craft.size() == 1 && rotors.size() == 4 && lane.parts(BATTERY).size() == 1
            && entity(craft.getFirst().id()) != null && entity(rotors.getFirst().id()) != null,
            "one flight has a networked body, four rotors and a cargo sample")) {
            droneId = craft.getFirst().id();
            rotorId = rotors.getFirst().id();
            blade = angle(entity(rotorId));
            var ref = entity(droneId);
            firstX = at(ref).x;
            firstY = at(ref).y;
            heading = angle(ref);
            test.expect(over(ref, 4) && Math.abs(firstY - y - .45) < .01,
                "the aircraft begins inside the bay below the opening hatch");
            test.expect(ref.getStore().getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) != null
                && !DroppedItems.within(world, new Vector3d(x, y, z - 3), new Vector3d(x + 27, y + 10, z + 3)).contains(ref),
                "the aircraft is temporary and invisible to collectors");
        }
    }

    private boolean over(Ref<EntityStore> ref, int dx) {
        return ref != null && Math.abs(at(ref).x - (x + dx + .5)) < .01 && Math.abs(at(ref).z - (z - .5)) < .01;
    }

    private void stop() {
        var rotor = entity(rotorId);
        test.expect(rotor != null && Math.abs(angle(rotor) - blade) > .01,
            "an individual rotor turns without replacing its network entity");
        var body = entity(droneId);
        test.expect(doors() && frame(4) == 30 && frame(22) == 0 && over(body, 4)
            && at(body).y > firstY && angle(body) == heading,
            "the same aircraft rises straight through a fully open door before turning");
        test.expect(LeverInteraction.use(world, x + 4, y, z + 1), "hold a drone in flight");
        test.expect(Blocks.place(world, x + 22, y - 1, z, "Circuitry_Control_Module", ModulePlacement.rotation(UP)),
            "fit an independent control to the receiver while the sender is held");
    }

    private void hold() {
        pausedAt = a().progress();
        test.expect(pausedAt > 0 && pausedAt < 1 && a().status() == Status.PAUSED && b().status() == Status.PAUSED
            && paid() && doors() && frame(4) == 30, "a signal at one end pauses both stations with the launch bay open");
        var body = entity(droneId);
        var rotor = entity(rotorId);
        if (test.expect(body != null && rotor != null && lane.oneFlight(BATTERY), "the signal keeps one aircraft in place")) {
            held = new Vector3d(at(body));
            blade = angle(rotor);
        }
        var receiver = MachineModule.at(world, x + 22, y - 1, z);
        test.expect(receiver != null && receiver.select(world, x + 22, y - 1, z, ControlMode.HIGH),
            "require a high signal on the receiving control");
        test.expect(LeverInteraction.use(world, x + 4, y, z + 1), "release the sender while the receiver is held");
    }

    private boolean frozen() {
        var body = entity(droneId);
        var rotor = entity(rotorId);
        return paid() && a().progress() == pausedAt && doors() && frame(4) == 30 && frame(22) == 0
            && body != null && at(body).equals(held) && rotor != null && angle(rotor) == blade;
    }

    private void release() {
        test.expect(frozen() && a().status() == Status.PAUSED && b().status() == Status.PAUSED,
            "receiver control holds the aircraft, blades, manifest and battery after the sender releases");
        b().address(6);
        var receiver = MachineModule.at(world, x + 22, y - 1, z);
        test.expect(receiver != null && receiver.select(world, x + 22, y - 1, z, ControlMode.LOW),
            "let the drone fly again under the receiving module's low signal setting");
    }

    private void obstruct() {
        test.expect(frozen() && a().status() == Status.ADDRESS, "a changed address holds the old flight");
        b().address(7);
        b().output().setItemStackForSlot((short) 1, new ItemStack(STONE), false);
    }

    private void resume() {
        test.expect(a().status() == Status.FULL && frozen() && b().contents().size() == 1,
            "a mid-flight obstruction never partially delivers");
        test.expect(new ItemStack(STONE).equals(b().slotPort((short) 1, false).extract(1, s -> true, false)),
            "selected collection clears just the obstruction while the reserved shipment waits");
        test.place(x + 22, y - 1, z, "air", UP);
    }

    private void clearRoof() {
        var body = entity(droneId);
        test.expect(doors() && frame(4) > 0 && frame(4) < 30 && frame(22) == 0 && over(body, 4)
            && at(body).y > y + 2.3 && Math.abs(angle(body) - heading) > .01,
            "the sender shuts the hatch and the aircraft turns only after clearing the towers");
    }

    private void moving() {
        var ref = entity(droneId);
        if (test.expect(lane.oneFlight(BATTERY) && ref != null && at(ref).x > firstX + 1 && at(ref).x < x + 22
            && at(ref).y > y + 4 && Math.abs(Math.sin(angle(ref)) - 1) < .01
            && doors() && frame(4) == 0 && frame(22) == 0 && paid(),
            "the same aircraft flies east above two closed hangars after the hold")) {
            ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        }
    }

    private void repair() {
        var craft = lane.parts(DRONE);
        if (test.expect(craft.size() == 1 && lane.parts(ROTOR).size() == 4 && lane.parts(BATTERY).size() == 1
            && paid() && b().contents().isEmpty(), "a lost display repairs without charging again or duplicating cargo")) {
            droneId = craft.getFirst().id();
        }
    }

    private void approach() {
        var body = entity(droneId);
        test.expect(doors() && frame(4) == 0 && frame(22) > 0 && frame(22) < 30
            && over(body, 22) && at(body).y > y + 2.3 && paid() && b().contents().isEmpty(),
            "the receiving hatch opens underneath the incoming aircraft");
    }

    private void descend() {
        var body = entity(droneId);
        test.expect(doors() && frame(4) == 0 && frame(22) == 30 && over(body, 22)
            && at(body).y > firstY && at(body).y < y + 1.3 && Math.abs(angle(body) - heading) < .01 && paid(),
            "the aircraft aligns with the receiver and descends through its open door");
    }

    private void close() {
        var body = entity(droneId);
        test.expect(doors() && frame(4) == 0 && frame(22) > 0 && frame(22) < 30
            && over(body, 22) && Math.abs(at(body).y - firstY) < .01 && paid() && b().contents().isEmpty(),
            "the cargo remains in the aircraft below the roof until the doors have shut");
    }

    private void arrive() {
        test.expect(a().contents().isEmpty() && b().contents().equals(shipment) && b().cargoCount() == 0
            && a().getAmount() == 4_776 && lane.clearFlight(BATTERY) && both("Linked")
            && frame(4) == -1 && frame(22) == -1 && a().doorOpen() == 0 && b().doorOpen() == 0,
            "the whole payload lands once and every temporary part disappears");
        var port = ItemLookup.find(world, x + 22, y, z, DOWN);
        var deliveries = SignalReadings.read(world, x + 22, y, z, SignalReadings.Kind.ITEMS);
        test.expect(deliveries.level() > 0 && deliveries.capacity() == 2 * DroneStation.SLOTS
                && deliveries.amount() == SignalReadings.inventory(b().output()).amount(),
            "the two-tray reader counts landed deliveries, got " + deliveries);
        test.expect(deliveries.level() > 0
            && ItemEnergy.get(port.extract(1, s -> true, true)) == 451
            && ItemEnergy.get(incoming.extract(1, s -> true, false)) == 451
            && incoming.extract(1, s -> true, false) == null,
            "the retained automated unloader gets the battery once with its exact charge");
        test.place(x + 4, y - 1, z, "air", UP);
        var metal = port.extract(64, s -> IRON.equals(s.getItemId()), false);
        var stone = port.extract(64, s -> STONE.equals(s.getItemId()), false);
        test.expect(metal != null && metal.getQuantity() == 8 && stone != null && stone.getQuantity() == 5
            && b().contents().isEmpty(), "arrival preserves each item type and quantity");
        var receiving = MachineModule.at(world, x + 22, y, z + 1);
        test.expect(receiving != null && receiving.route(world, x + 22, y, z + 1, 14, false) && !incoming.canExtract(),
            "switch the unloader to the last dispatch position, revoking the old port");
        cachedQueue = ItemLookup.find(world, x + 22, y, z + 1, SOUTH);
        test.expect(b().insert(3_000, false) == 3_000 && cachedQueue.insert(new ItemStack(IRON, 2), false) == 2,
            "load the reverse route through just the last dispatch slot");
    }

    private void reverse() {
        test.expect(b().carrying() && a().status() == Status.RECEIVING && b().getAmount() == 1_776
            && "Receiving".equals(Blocks.state(world, x + 4, y, z)) && "Working".equals(Blocks.state(world, x + 22, y, z))
            && lane.oneFlight(IRON), "traffic can reverse without another link");
        b().filter(STONE);
        test.expect(!cachedQueue.canInsert() && cachedQueue.insert(new ItemStack(STONE), false) == 0
                && Transmission.link(world, pos(4), pos(22)), "stop delivery after changing the filter in flight");
        test.expect(both("Retrieving") && frame(4) == 96 && frame(22) == 96,
            "disconnecting immediately extinguishes the link lights and reverses both hangars");
    }

    private void returned() {
        test.expect(!a().linked() && !b().linked() && b().contents().size() == 1
            && new ItemStack(IRON, 2).equals(cachedQueue.extract(2, s -> true, true)) && a().contents().isEmpty()
            && lane.clearFlight(IRON) && b().getAmount() == 1_776, "manual disconnection recovers the reverse shipment");
        var saved = DroneStation.CODEC.decode(DroneStation.CODEC.encode(b(), new ExtraInfo()), new ExtraInfo());
        test.expect(both("Retrieving") && frame(4) == frame(22) && frame(4) > 0 && frame(4) < 96
            && saved.stowProgress() == b().stowProgress() && !saved.linked() && saved.contents().size() == 1,
            "both embedded aircraft return to their decks with the cancellation saved");
    }

    private void parked() {
        test.place(x + 4, y, z + 1, "air", UP);
        test.expect(both("Built") && a().status() == Status.UNLINKED && b().status() == Status.UNLINKED
            && frame(4) == -1 && frame(22) == -1 && lane.clearFlight(IRON)
            && new ItemStack(IRON, 2).equals(b().input().getItemStack((short) 14)) && b().contents().size() == 1,
            "both stations finish parked and the returned cargo stays in the input");
        test.expect(new ItemStack(IRON, 2).equals(cachedQueue.extract(2, s -> true, false))
                && cachedQueue.extract(1, s -> true, false) == null && b().contents().isEmpty(),
            "a late filter never strands or duplicates the returned stack");
        b().filter("");
        var inlet = ItemLookup.find(world, x + 22, y, z, UP);
        var outlet = ItemLookup.find(world, x + 22, y, z, DOWN);
        b().output().setItemStackForSlot((short) 1, new ItemStack(STONE), false);
        test.expect(inlet != null && inlet.canInsert() && outlet != null && outlet.extract(1, s -> true, true) != null,
            "the cached drone ports see a live input and a waiting delivery");
        breakController(test, world, pos(22), 11);
        test.expect(!cachedQueue.canInsert() && cachedQueue.insert(new ItemStack(IRON), false) == 0,
            "a module on a destroyed controller cannot accept an orphan stack");
        test.expect(inlet != null && !inlet.canInsert() && inlet.insert(new ItemStack(IRON), false) == 0
            && outlet != null && !outlet.canExtract() && outlet.extract(1, s -> true, false) == null,
            "cached drone ports cannot insert or reclaim scattered cargo after the station is broken");
    }

    private Ref<EntityStore> entity(int networkId) {
        return world.getEntityStore().getRefFromNetworkId(networkId);
    }

    private static float angle(Ref<EntityStore> ref) {
        return ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getRotation().yaw();
    }

    private static Vector3d at(Ref<EntityStore> ref) {
        return ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
    }
}
