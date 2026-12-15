package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.DroneStation.Status;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.transmission.LinkTool.Result;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transmission.TransmissionPole;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two electrically isolated yards and a spare route for flights interrupted at either end. */
final class GridLinkTests {
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String BATTERY = "Circuitry_Battery";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String STONE = "Rock_Stone";
    private static final String DRONE = "Circuitry_Cargo_Drone";
    private static final String ROTOR = "Circuitry_Drone_Rotor";
    private static final String WIRE = "Circuitry_Transmission_Span_";
    private static final UUID ALICE = new UUID(16, 1);
    private static final UUID BOB = new UUID(16, 2);
    private static final int LINE = 3;
    private static final int MAIN = 10;
    private static final int SPARE = 17;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private int droneId;
    private int rotorId;
    private float blade;
    private double firstX;
    private float pausedAt;
    private float interrupted;

    GridLinkTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(13, this::assemble);
        test.step(24, this::sealed);
        int t = 3 * world.getTps() + 58;
        test.step(t, this::connect);
        test.step(t + 7, this::powered);
        test.step(t + 14, this::split);
        test.step(t + 21, this::filter);
        test.step(t + 29, this::collect);
        test.step(t + 41, this::takeoff);
        test.step(t + 53, this::stop);
        test.step(t + 60, this::hold);
        test.step(t + 69, this::release);
        test.step(t + 78, this::obstruct);
        test.step(t + 88, this::resume);
        test.step(t + 106, this::moving);
        test.step(t + 114, this::repair);
        int landing = t + 98 + (int) Math.ceil(3.125 * world.getTps());
        test.step(landing, this::arrive);
        test.step(landing + 13, this::reverse);
        test.step(landing + 20, this::returned);
        return landing + 21;
    }

    private long pos(int dx, int dz) { return BlockPos.pack(x + dx, y, z + dz); }
    private void put(int dx, int dy, int dz, String id) { test.place(x + dx, y + dy, z + dz, id, UP); }
    private DroneStation pad(int dx, int dz) { return Transmission.at(world, x + dx, y, z + dz); }
    private DroneStation a() { return pad(4, MAIN); }
    private DroneStation b() { return pad(22, MAIN); }
    private DroneStation spare() { return pad(4, SPARE); }
    private TransmissionPole tower(int dx) { return Transmission.poleAt(world, x + dx, y, z + LINE); }

    private void clear() {
        for (int dx = 0; dx <= 27; dx++) {
            for (int dz = 0; dz <= 19; dz++) {
                for (int dy = 2; dy >= -1; dy--) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void display(String id) {
        Item asset = Item.getAssetMap().getAsset(id);
        test.expect(asset != null && id.equals(asset.getId()) && asset.isVariant() && !asset.hasBlockType()
            && asset.getModel() != null && asset.getTexture() != null, "hidden display mesh and material for " + id);
    }

    private void build() {
        display(DRONE);
        display(ROTOR);
        for (int length = 1; length <= 64; length *= 2) {
            display(WIRE + length);
        }
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 28, y + 6, z + 20),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
        for (int dx : new int[]{3, 13, 19}) {
            put(dx, 0, LINE, Transmission.POLE);
        }
        put(24, 0, LINE, Transmission.TERMINAL);
        put(24, 0, LINE + 1, "Circuitry_Cable");
        put(24, 0, LINE + 2, BATTERY);
        put(13, -1, LINE + 1, STONE);
        put(13, 0, LINE + 1, "Signals_Lever");
        for (int dx : new int[]{4, 22}) {
            put(dx, 0, MAIN, Transmission.STATION);
        }
        put(4, -1, MAIN + 1, STONE);
        put(4, 0, MAIN + 1, "Signals_Lever");
        for (int dx : new int[]{4, 15, 23}) {
            put(dx, 0, SPARE, Transmission.STATION);
        }
        for (int dx = 2; dx <= 6; dx++) {
            for (int dz = 15; dz <= 19; dz++) {
                put(dx, -1, dz, STONE);
            }
        }
    }

    private void fill(int dx, int dz, int count) {
        var sites = Assemblies.of(world).missing(x + dx, y, z + dz);
        test.expect(sites.size() == count && sites.stream().allMatch(s -> s.clear() && FRAME.equals(s.part())),
            "show " + count + " available core positions at " + dx + ", " + dz);
        for (var site : sites) {
            long p = site.pos();
            test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), FRAME, UP);
        }
    }

    private void assemble() {
        for (int dx : new int[]{3, 13, 19}) {
            fill(dx, LINE, 2);
        }
        for (int dx : new int[]{4, 22}) {
            fill(dx, MAIN, 11);
        }
        for (int dx : new int[]{4, 15, 23}) {
            fill(dx, SPARE, 11);
        }
    }

    private void sealed() {
        test.expect(!Transmission.link(world, pos(4, MAIN), pos(22, MAIN))
            && ItemLookup.find(world, x + 4, y, z + MAIN, UP) == null
            && EnergyLookup.find(world, x + 3, y, z + LINE, DOWN) == null, "closed sockets while fitting");
    }

    private void connect() {
        test.expect(a() == pad(4, MAIN - 1) && tower(3) == tower(2) && tower(24).terminal(),
            "a built frame resolves to the right socket");
        test.expect(LinkTool.use(world, ALICE, pos(2, LINE), false) == Result.SELECTED
            && LinkTool.use(world, BOB, pos(4, MAIN - 1), false) == Result.SELECTED
            && LinkTool.use(world, ALICE, pos(13, LINE), false) == Result.LINKED
            && LinkTool.use(world, BOB, pos(22, MAIN), false) == Result.LINKED,
            "two players can select different networks in interleaved order");
        test.expect(Transmission.link(world, pos(13, LINE), pos(24, LINE))
            && !Transmission.link(world, pos(3, LINE), pos(24, LINE))
            && !Transmission.link(world, pos(3, LINE), pos(22, MAIN))
            && !Transmission.link(world, pos(3, LINE), pos(3, LINE)), "terminals take one line and incompatible sockets reject links");
        test.expect(!Transmission.link(world, pos(3, LINE), pos(100_003, LINE))
            && !Transmission.link(world, pos(4, MAIN), pos(404, MAIN)),
            "a distant or unavailable target cannot open a connection");
        var relay = tower(13);
        var restored = TransmissionPole.CODEC.decode(TransmissionPole.CODEC.encode(relay, new ExtraInfo()), new ExtraInfo());
        test.expect(restored.links() == 2 && relay.clone().links() == 2 && !restored.terminal(), "relay stores both link identities");
        var source = EnergyLookup.find(world, x + 2, y, z + LINE, DOWN);
        test.expect(source.insert(Long.MAX_VALUE, true) == 5_000_000 && source.getAmount() == 0
            && source.insert(537, false) == 537 && source.extract(1, false) == 0, "the pole imports through its left frame");
        test.expect(BlockSides.nextEnergy(world, x + 4, y, z + MAIN - 1, WEST) == SideMode.OFF
            && EnergyLookup.find(world, x + 4, y, z + MAIN, WEST) == null
            && BlockSides.nextEnergy(world, x + 4, y, z + MAIN, WEST) == SideMode.IMPORT, "energy wrench applies across the deck");
        var top = ItemLookup.find(world, x + 4, y, z + MAIN, UP);
        var out = ItemLookup.find(world, x + 4, y, z + MAIN, DOWN);
        test.expect(top.canInsert() && !top.canExtract() && !out.canInsert() && out.canExtract(),
            "the two cargo trays have opposite vertical connections");
        a().filter(BATTERY);
        ItemStack charged = ItemEnergy.with(new ItemStack(BATTERY), 451, 100_000);
        test.expect(top.insert(charged, true) == 1 && a().contents().isEmpty()
            && top.insert(new ItemStack(IRON), false) == 0 && top.insert(charged, false) == 1,
            "the outbound type filter applies to real and simulated automation");
        a().filter("");
        test.expect(top.insert(new ItemStack(IRON, 8), false) == 8 && top.insert(new ItemStack(STONE, 5), false) == 5,
            "queue two more stacks behind a charged battery");
        a().address(7);
        b().address(8);
        test.expect(Transmission.link(world, pos(4, SPARE), pos(15, SPARE))
            && !Transmission.link(world, pos(4, SPARE), pos(23, SPARE)), "one aircraft serves one route");
        spare().insert(6_000, false);
        spare().port(UP).insert(new ItemStack(IRON, 7), false);
    }

    private long charge() {
        return EnergyLookup.find(world, x + 24, y, z + LINE + 2, null).getAmount();
    }

    private void powered() {
        test.expect(charge() == 537 && tower(3).networkSize() == 3 && tower(13).connected() == 2
            && !props(WIRE, 1, 5).isEmpty(), "a rendered two-span line feeds an ordinary cable and battery");
        test.expect(Inspector.inspect(world, x + 13, y, z + LINE).stream().anyMatch(s -> s.contains("3 sites")),
            "the Probe lists the loaded network");
        test.expect(a().status() == Status.ADDRESS && a().distance() == 18 && a().duration() == 3.125f
            && a().cost() == 1224, "both stations must agree on the address before dispatch");
        b().address(7);
        test.expect(LeverInteraction.use(world, x + 13, y, z + LINE + 1), "open the relay breaker");
        test.expect(spare().carrying() && spare().cargoCount() == 7, "the spare route launches independently");
        put(14, 0, SPARE, "air");
    }

    private void split() {
        test.expect(tower(3).networkSize() == 1 && tower(3).insert(1_001, false) == 1_001, "a signalled relay splits its line");
        test.expect(a().status() == Status.NO_ENERGY && a().getAmount() == 0
            && a().insert(Long.MAX_VALUE, true) == 10_000 && a().insert(6_000, false) == 6_000
            && a().insert(Long.MAX_VALUE, true) == 4_000 && a().extract(1, false) == 0, "flight battery limits and dry launch");
        b().filter(IRON);
        interrupted = spare().progress();
    }

    private void filter() {
        test.expect(a().status() == Status.FILTERED && a().getAmount() == 6_000 && a().contents().size() == 3,
            "the other station's filter holds the whole manifest without charge");
        b().filter("");
        b().output().setItemStackForSlot((short) 2, new ItemStack(STONE), false);
        test.expect(tower(3).getAmount() == 1_001 && charge() == 537, "no power slips across a paused relay");
        test.expect(LeverInteraction.use(world, x + 13, y, z + LINE + 1), "reconnect the relay");
        test.expect(spare().progress() == interrupted && spare().status() == Status.UNLOADED,
            "a folded receiver suspends the flight at the saved fraction");
        put(15, 0, SPARE, "air");
    }

    private void collect() {
        test.expect(a().status() == Status.FULL && a().getAmount() == 6_000 && !a().carrying(),
            "a partly occupied destination never consumes a launch");
        b().output().clear();
        test.expect(charge() == 1_538, "resuming sends even the odd final unit to the battery");
        test.expect(!spare().linked() && !spare().carrying() && spare().contents().size() == 1
            && spare().input().getItemStack((short) 0).getQuantity() == 7, "deleting a receiver returns the whole consignment");
        test.expect(Transmission.link(world, pos(4, SPARE), pos(23, SPARE)), "returned cargo can be sent to a fresh station");
        test.expect(Transmission.link(world, pos(3, LINE), pos(19, LINE))
            && Transmission.link(world, pos(19, LINE), pos(13, LINE))
            && tower(3).insert(197, false) == 197, "close a loop and inject an exact pulse");
    }

    private void takeoff() {
        test.expect(a().status() == Status.FLYING && b().status() == Status.RECEIVING
            && a().getAmount() == 4_776 && a().input().isEmpty() && b().contents().isEmpty()
            && a().cargoCount() == 14 && b().cargoCount() == 14 && a().progress() == b().progress(),
            "both ends see the same paid flight and only one holds its items");
        test.expect(!a().port(UP).canInsert() && !a().takes(new ItemStack(STONE))
            && a().port(DOWN).extract(1, stack -> true, true) == null, "a travelling stack cannot be extracted or overwritten");
        var saved = DroneStation.CODEC.decode(DroneStation.CODEC.encode(a(), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.linked() && saved.address() == 7 && saved.progress() == a().progress() && saved.distance() == 18
            && saved.getAmount() == 4_776 && saved.cargoCount() == 14 && ItemEnergy.get(saved.cargo()) == 451
            && a().clone().contents().size() == 3, "a flight restores its exact progress, charge and stack metadata");
        test.expect(Blocks.state(world, x + 4, y, z + MAIN).equals("Working")
            && Blocks.state(world, x + 22, y, z + MAIN).equals("Receiving")
            && SignalReadings.read(world, x + 4, y, z + MAIN, SignalReadings.Kind.ACTIVITY).level() == 15,
            "the two live models and activity reader agree");
        test.expect(Inspector.inspect(world, x + 4, y, z + MAIN - 1).stream().anyMatch(s -> s.contains("14 items")),
            "a frame reports all three stacks to the Probe");
        test.expect(tower(3).networkSize() == 4 && charge() == 1_735, "a closed loop cannot multiply energy");
        test.expect(LinkTool.use(world, ALICE, pos(19, LINE), true) == Result.CLEARED && tower(19).links() == 0
            && tower(13).links() == 2 && tower(3).links() == 1, "clear only the chosen junction's spans");
        var craft = props(DRONE, 7, 13);
        var rotors = props(ROTOR, 7, 13);
        if (test.expect(craft.size() == 1 && rotors.size() == 4 && props(BATTERY, 7, 13).size() == 1
            && entity(craft.getFirst()) != null && entity(rotors.getFirst()) != null,
            "one flight has a networked body, four rotors and a cargo sample")) {
            droneId = craft.getFirst();
            rotorId = rotors.getFirst();
            blade = angle(entity(rotorId));
            var ref = entity(droneId);
            firstX = at(ref).x;
            test.expect(ref.getStore().getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) != null
                && !DroppedItems.within(world, new Vector3d(x, y, z + 7), new Vector3d(x + 27, y + 10, z + 13)).contains(ref),
                "the aircraft is temporary and invisible to collectors");
        }
        test.expect(spare().carrying() && spare().getAmount() == 6_000 - 1_174 - 1_224, "the redirected flight pays once per departure");
        put(4, 0, SPARE, "air");
    }

    private void stop() {
        var rotor = entity(rotorId);
        test.expect(rotor != null && Math.abs(angle(rotor) - blade) > .01,
            "an individual rotor turns without replacing its network entity");
        int scattered = 0;
        var store = world.getEntityStore().getStore();
        for (var ref : DroppedItems.within(world, new Vector3d(x + 1, y - 1, z + 14), new Vector3d(x + 8, y + 6, z + 20))) {
            var stack = store.getComponent(ref, ItemComponent.getComponentType()).getItemStack();
            if (!ItemStack.isEmpty(stack) && IRON.equals(stack.getItemId())) {
                scattered += stack.getQuantity();
            }
        }
        test.expect(scattered == 7 && !pad(23, SPARE).linked() && pad(23, SPARE).contents().isEmpty()
            && props(DRONE, 14, 20).isEmpty(), "breaking a sender scatters just its real cargo once, found " + scattered);
        test.expect(LeverInteraction.use(world, x + 4, y, z + MAIN + 1), "hold a drone in flight");
    }

    private void hold() {
        pausedAt = a().progress();
        test.expect(pausedAt > 0 && pausedAt < 1 && a().status() == Status.PAUSED && b().status() == Status.PAUSED,
            "a signal at one end pauses both stations");
    }

    private void release() {
        test.expect(a().progress() == pausedAt && a().getAmount() == 4_776, "signal hold has no elapsed time or standing charge");
        b().address(6);
        test.expect(LeverInteraction.use(world, x + 4, y, z + MAIN + 1), "let the drone fly again");
    }

    private void obstruct() {
        test.expect(a().progress() == pausedAt && a().status() == Status.ADDRESS, "a changed address holds the old flight");
        b().address(7);
        b().output().setItemStackForSlot((short) 1, new ItemStack(STONE), false);
    }

    private void resume() {
        test.expect(a().status() == Status.FULL && a().progress() == pausedAt && a().cargoCount() == 14
            && b().contents().size() == 1 && a().getAmount() == 4_776, "a mid-flight obstruction never partially delivers");
        b().output().clear();
    }

    private void moving() {
        var craft = props(DRONE, 7, 13);
        var ref = entity(droneId);
        if (test.expect(craft.equals(List.of(droneId)) && ref != null && at(ref).x > firstX + 1 && at(ref).y > y + 2,
            "the same aircraft moves above the route after the hold")) {
            ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        }
    }

    private void repair() {
        test.expect(props(DRONE, 7, 13).size() == 1 && props(ROTOR, 7, 13).size() == 4
            && a().cargoCount() == 14 && a().getAmount() == 4_776, "a lost display repairs without charging again or duplicating cargo");
    }

    private void arrive() {
        test.expect(a().contents().isEmpty() && b().contents().size() == 3 && b().cargoCount() == 0
            && a().getAmount() == 4_776 && props(DRONE, 7, 13).isEmpty() && props(ROTOR, 7, 13).isEmpty(),
            "the whole payload lands once and every temporary part disappears");
        var port = ItemLookup.find(world, x + 22, y, z + MAIN, DOWN);
        test.expect(SignalReadings.read(world, x + 22, y, z + MAIN, SignalReadings.Kind.ITEMS).level() > 0
            && ItemEnergy.get(port.extract(1, s -> true, true)) == 451
            && ItemEnergy.get(port.extract(1, s -> true, false)) == 451, "an automated unload retains the battery's exact charge");
        var metal = port.extract(64, s -> IRON.equals(s.getItemId()), false);
        var stone = port.extract(64, s -> STONE.equals(s.getItemId()), false);
        test.expect(metal != null && metal.getQuantity() == 8 && stone != null && stone.getQuantity() == 5
            && b().contents().isEmpty(), "arrival preserves each item type and quantity");
        b().insert(3_000, false);
        b().port(UP).insert(new ItemStack(IRON, 2), false);
    }

    private void reverse() {
        test.expect(b().carrying() && a().status() == Status.RECEIVING && b().getAmount() == 1_776,
            "traffic can reverse without another link");
        test.expect(Transmission.link(world, pos(4, MAIN), pos(22, MAIN)), "repeat the pair to stop delivery");
        put(13, 0, LINE, "air");
    }

    private void returned() {
        test.expect(!a().linked() && !b().linked() && b().contents().size() == 1
            && b().input().getItemStack((short) 0).getQuantity() == 2 && a().contents().isEmpty()
            && props(DRONE, 7, 13).isEmpty(), "manual disconnection recovers the reverse shipment");
        b().input().clear();
        test.expect(tower(3).links() == 0 && tower(24).links() == 0 && props(WIRE, 1, 5).isEmpty(),
            "breaking a relay removes the abandoned spans at both ends");
        var inlet = ItemLookup.find(world, x + 22, y, z + MAIN, UP);
        var outlet = ItemLookup.find(world, x + 22, y, z + MAIN, DOWN);
        b().output().setItemStackForSlot((short) 1, new ItemStack(STONE), false);
        test.expect(inlet != null && inlet.canInsert() && outlet != null && outlet.extract(1, s -> true, true) != null,
            "the cached drone ports see a live input and a waiting delivery");
        put(22, 0, MAIN, "air");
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

    /** Count the actual networked props in one lane, including any orphaned copies. */
    private List<Integer> props(String prefix, int min, int max) {
        List<Integer> ids = new ArrayList<>();
        Query<EntityStore> query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType(),
            PreventPickup.getComponentType(), NetworkId.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (at.x < x || at.x > x + 28 || at.y < y - 1 || at.y > y + 10 || at.z < z + min || at.z > z + max) {
                    continue;
                }
                var stack = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                if (!ItemStack.isEmpty(stack) && stack.getItemId().startsWith(prefix)) {
                    ids.add(chunk.getComponent(i, NetworkId.getComponentType()).getId());
                }
            }
        });
        return ids;
    }
}
