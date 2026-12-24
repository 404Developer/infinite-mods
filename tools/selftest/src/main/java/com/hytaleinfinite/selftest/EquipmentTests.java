package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStation;
import com.hytaleinfinite.circuitry.equipment.ChargeStation.Status;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.signals.LeverInteraction;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.equipment.Equipment.*;

/** Live workbench row and a separate, bounded plot for the handheld tools. */
record EquipmentTests(SelfTest test, World world, int x, int y, int z) {
    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final String STONE = "Rock_Stone";
    private static final String IRON = "Ore_Iron_Stone";
    private static final String OAK = "Wood_Oak_Trunk";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String MARK = "EquipmentTest";
    private static final short SLOT = 0;
    private static final int ROW = 9;

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::place);
        test.step(10, this::equipment);
        test.step(12, this::feed);
        test.step(18, this::working);
        test.step(23, this::survey);
        test.step(36, this::blocked);
        test.step(44, this::release);
        test.step(46, () -> test.expect(station(13).insert(775, false) == 775,
            "a later intake window accepts the remaining 775 E for the forestry tool"));
        test.step(55, this::check);
        test.step(60, () -> fillPortable(PortableTank.SMALL, PortableTank.STANDARD));
        test.step(64, () -> checkPortable(PortableTank.STANDARD));
        test.step(68, () -> fillPortable(PortableTank.LARGE, PortableTank.REINFORCED));
        test.step(72, () -> checkPortable(PortableTank.REINFORCED));
        test.step(76, () -> test.expect(station(17).inlet().insert("MosshornMilk", 1_037, false) == 1_037
                && port(17).insert(new ItemStack(FluidContainers.EMPTY), false) == 1,
            "the empty station accepts a liquid that uses a labelled sample canister"));
        test.step(80, this::checkSample);
        test.step(82, () -> {
            chargeValves(11, PortableTank.SMALL, PortableTank.STANDARD);
            chargeValves(19, PortableTank.LARGE, PortableTank.REINFORCED);
        });
        new PackServiceTests(test, world, x + 21, y, z + ROW).schedule();
        // A 1M bank needs two full buffers. Keep the screen active during the shared viewing window.
        for (int t = 12; t < 212; t += 2) {
            test.step(t, () -> EnergyLookup.find(world, x + 3, y, z + 3, WEST).insert(10_000, false));
        }
        test.step(225, this::finished);
        return 226;
    }

    private void clear() {
        for (int dx = 1; dx <= 26; dx++) {
            for (int dz = 1; dz <= 26; dz++) {
                if ((dx < 7 || dz < 7) && (dx != 3 || dz != 3)) {
                    continue;
                }
                for (int dy = 6; dy >= -1; dy--) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private void place() {
        for (int dx : new int[]{3, 9, 11, 13, 17, 19, 21, 22, 25}) {
            int dz = dx == 3 ? 3 : ROW;
            put(dx, -1, dz, STONE);
            put(dx, 0, dz, ChargeStations.ID);
        }
        put(14, -1, ROW, STONE);
        put(14, 0, ROW, "Signals_Lever");
        for (int dx = 9; dx <= 12; dx++) {
            for (int dz = 16; dz <= 18; dz++) {
                put(dx, 0, dz, IRON);
            }
        }
        put(10, 0, 15, "Ore_Copper_Stone");
        put(15, 0, 17, STONE);
        put(15, 1, 17, CHEST);
        put(15, 0, 20, "Rock_Bedrock");
        put(18, 0, 20, "Ore_Mithril_Stone");
        for (int dx : new int[]{21, 25}) {
            put(dx, -1, 17, "Soil_Dirt");
            for (int dy = 0; dy < 3; dy++) {
                put(dx, dy, 17, OAK);
            }
        }
        put(21, -1, 17, OAK);
        put(21, 2, 17, OAK + "_Full");
        put(21, 3, 17, "Plant_Leaves_Oak");
        put(20, -1, 17, OAK);
        put(20, 0, 17, OAK);
        put(20, 1, 17, OAK);
    }

    private ChargeStation station(int dx) {
        return ChargeStations.at(world, x + dx, y, z + (dx == 3 ? 3 : ROW));
    }

    private ItemPort port(int dx) {
        return ItemLookup.find(world, x + dx, y, z + ROW, UP);
    }

    static ItemStack item(Equipment kind, long energy) {
        return Equipment.charged(new ItemStack(kind.id()), energy);
    }

    /** Read the translated messages the client receives, including their actual substitution values. */
    static boolean tooltip(ItemStack stack, String mode) {
        return EquipmentMeterTests.tooltip(stack, mode);
    }

    private static ChargeStation reload(ChargeStation station) {
        return ChargeStation.CODEC.decode(ChargeStation.CODEC.encode(station, new ExtraInfo()), new ExtraInfo());
    }

    private void equipment() {
        for (var kind : new Equipment[]{DRILL, FORESTRY, BANK, PACK}) {
            var fresh = new ItemStack(kind.id()).withMetadata(MARK, Codec.INTEGER, 17);
            test.expect(fresh.isValid() && fresh.getItem().getMaxStack() == 1 && Equipment.energy(fresh) == 0,
                "single uncharged equipment " + kind);
            for (int percent : new int[]{0, 1, 33, 34, 66, 67, 100}) {
                String suffix = percent == 0 ? "" : percent <= 33 ? "_Low" : percent <= 66 ? "_Half" : "_Full";
                var charged = Equipment.charged(fresh, kind.capacity() * percent / 100);
                var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(charged, new ExtraInfo()), new ExtraInfo());
                test.expect(saved.isValid() && saved.getItemId().equals(kind.id() + suffix)
                        && saved.getItem().getMaxStack() == 1 && Equipment.of(saved) == kind
                        && ItemEnergy.get(saved) == kind.capacity() * percent / 100
                        && Integer.valueOf(17).equals(saved.getFromMetadataOrNull(MARK, Codec.INTEGER)),
                    "model, data and charge survive saving " + kind + " " + percent);
                test.expect(tooltip(saved, kind.tool() ? "single" : kind == BANK ? "on" : "worn"),
                    kind + " at " + percent + "% keeps a plain name and shows its meter above the original description");
                if (kind.tool() && (percent == 0 || percent == 1 || percent == 34 || percent == 67)) {
                    HeldToolAssetTests.check(test, saved);
                }
            }
            if (kind != PACK) {
                var switched = Equipment.toggle(item(kind, 1_234));
                test.expect(tooltip(switched, kind == BANK ? "off" : kind == DRILL ? "seam" : "tree"),
                    kind + " refreshes the mode and exact charge in the description on a toggle");
            }
            test.expect(Equipment.energy(item(kind, Long.MAX_VALUE)) == kind.capacity()
                    && Equipment.energy(item(kind, Long.MIN_VALUE)) == 0
                    && Equipment.energy(new ItemStack(kind.id() + "_Full")) == 0,
                "only bounded stack data supplies charge " + kind);
        }
        var armor = new SimpleItemContainer((short) 4);
        var bar = new SimpleItemContainer((short) 3);
        var storage = new SimpleItemContainer((short) 2);
        var bank = item(BANK, 600);
        bar.setItemStackForSlot(SLOT, Equipment.toggle(bank));
        bar.setItemStackForSlot((short) 1, Equipment.toggle(item(DRILL, 9_900)));
        storage.setItemStackForSlot(SLOT, item(FORESTRY, 0));
        storage.setItemStackForSlot((short) 1, item(PACK, 500));
        test.expect(Equipment.supply(armor, bar, storage) == 0, "a switched-off bank and a stowed pack keep their charge");
        bar.setItemStackForSlot(SLOT, bank);
        test.expect(Equipment.supply(armor, bar, storage) == 600
                && Equipment.energy(bar.getItemStack(SLOT)) == 0
                && Equipment.energy(bar.getItemStack((short) 1)) == 10_000
                && Equipment.alternate(bar.getItemStack((short) 1))
                && Equipment.energy(storage.getItemStack(SLOT)) == 500,
            "the hotbar bank tops off a tool before spending the exact remainder in storage");
        armor.setItemStackForSlot((short) 1, storage.getItemStack((short) 1));
        storage.removeItemStackFromSlot((short) 1);
        bar.setItemStackForSlot(SLOT, bank);
        test.expect(Equipment.supply(armor, bar, storage) == 500
                && Equipment.energy(storage.getItemStack(SLOT)) == 1_000
                && Equipment.energy(armor.getItemStack((short) 1)) == 0
                && Equipment.energy(bar.getItemStack(SLOT)) == 600,
            "a worn pack is used before a second supply");
        test.expect(ChargeStations.onPad(y + .5, y, true, false) && !ChargeStations.onPad(y + .56, y, true, false)
                && !ChargeStations.onPad(y + .5, y, false, false) && !ChargeStations.onPad(y + .5, y, true, true),
            "only grounded feet on the half-height plate engage the pad");
    }

    private void feed() {
        var demo = station(3);
        demo.input().setItemStackForSlot(SLOT, new ItemStack(BANK.id()));
        demo.inlet().insert("Water", 8_000, false);
        for (var side : Direction.ALL) {
            var power = EnergyLookup.find(world, x + 9, y, z + ROW, side);
            test.expect(power != null && power.canInsert() && !power.canExtract() && power.insert(Long.MAX_VALUE, true) == 10_000
                    && power.getAmount() == 0 && power.getCapacity() == 500_000,
                "pad offers one shared input buffer on " + side);
        }
        test.expect(BlockSides.nextEnergy(world, x + 9, y, z + ROW, WEST) == SideMode.EXPORT
                && EnergyLookup.find(world, x + 9, y, z + ROW, WEST).canExtract()
                && !EnergyLookup.find(world, x + 9, y, z + ROW, WEST).canInsert()
                && BlockSides.nextEnergy(world, x + 9, y, z + ROW, WEST) == SideMode.BOTH
                && BlockSides.nextEnergy(world, x + 9, y, z + ROW, WEST) == SideMode.OFF
                && EnergyLookup.find(world, x + 9, y, z + ROW, WEST) == null
                && BlockSides.nextEnergy(world, x + 9, y, z + ROW, WEST) == SideMode.IMPORT,
            "the side control enables output, sharing, isolation and input on a pad");
        var power = EnergyLookup.find(world, x + 9, y, z + ROW, WEST);
        test.expect(power.insert(4_000, false) == 4_000 && station(9).insert(Long.MAX_VALUE, false) == 6_000
                && station(9).insert(1, true) == 0 && power.extract(1, false) == 0,
            "all sockets share the station's insertion ceiling");
        var load = Equipment.toggle(new ItemStack(DRILL.id()).withMetadata(MARK, Codec.INTEGER, 42));
        test.expect(port(9).insert(new ItemStack(STONE), false) == 0
                && !station(9).takes(new ItemStack(TANK, 2)) && !station(9).takes(new ItemStack(DRILL.id(), 2))
                && port(9).insert(load, true) == 1 && station(9).input().isEmpty()
                && port(9).insert(load, false) == 1 && port(9).insert(load, false) == 0
                && port(9).extract(1, stack -> true, false) == null,
            "the service socket filters input and never exposes a charging tool to extraction");
        test.expect(LeverInteraction.use(world, x + 14, y, z + ROW), "pause an empty station before loading");
        var supply = FluidLookup.find(world, x + 17, y, z + ROW, EAST);
        test.expect(supply != null && supply.insert("Water", 99_999, true) == 16_000 && supply.amount() == 0
                && supply.insert("Water", 1_999, false) == 1_999 && supply.insert("Lava", 1, false) == 0
                && port(17).insert(new ItemStack(FluidContainers.EMPTY, 2), false) == 2,
            "a single-fluid reservoir accepts canisters as a stack");
        var contents = new FluidStore(FluidTank.CAPACITY);
        contents.set("Water", FluidTank.CAPACITY - 145);
        var tank = PackExchangeTests.labelled(new ItemStack(TANK)).withMetadata("InfiniteFluid", FluidStore.CODEC, contents);
        test.expect(port(21).insert(tank, true) == 1 && port(21).insert(tank, false) == 1
                && port(21).insert(tank, true) == 0 && port(21).insert(tank, false) == 0
                && station(21).inlet().insert("Lava", 500, false) == 500,
            "load a partially filled water tank with a mismatched feed");
    }

    private void working() {
        var pad = station(9);
        var saved = reload(pad);
        var activity = SignalReadings.read(world, x + 9, y, z + ROW, SignalReadings.Kind.ACTIVITY);
        test.expect(pad.working() && pad.status() == Status.CHARGING && pad.itemEnergy() > 0
                && pad.itemEnergy() % DRILL.rate() == 0 && pad.itemEnergy() + pad.getAmount() == 10_000
                && "Working".equals(Blocks.state(world, x + 9, y, z + ROW))
                && activity != null && activity.level() == 15
                && Inspector.inspect(world, x + 9, y, z + ROW).stream().anyMatch(s -> s.contains("Equipment")),
            "drill, charge meter, Probe, animation and signal reading agree during transfer");
        test.expect(saved.getAmount() == pad.getAmount() && saved.itemEnergy() == pad.itemEnergy()
                && saved.input().getItemStack(SLOT).equals(pad.input().getItemStack(SLOT))
                && saved.itemCapacity() == 10_000 && saved.output().isEmpty(),
            "a partially charged drill and its buffer survive a save");
        var copy = pad.clone();
        copy.input().removeItemStackFromSlot(SLOT);
        test.expect(!pad.input().isEmpty() && copy.input().isEmpty(), "a pad clone owns separate trays");
        station(13).setEnergy(1_225);
        port(13).insert(new ItemStack(FORESTRY.id()), false);
        var cans = station(17);
        test.expect(cans.status() == Status.NEED_FLUID && cans.inlet().amount() == 999
                && cans.input().getItemStack(SLOT).getQuantity() == 1
                && "Water".equals(FluidContainers.fluid(port(17).extract(1, s -> true, false))),
            "no half-filled canister and no lost remainder");
        cans.inlet().insert("Water", 1, false);
        var tank = station(21);
        test.expect(tank.status() == Status.NEED_FLUID && reload(tank).inlet().amount() == 500
                && TankItems.contents(tank.input().getItemStack(SLOT)).amount() == FluidTank.CAPACITY - 145,
            "a mismatched tank retains its contents and the station retains its supply");
        tank.fluidPort(null).extract("Lava", 500, false);
        tank.inlet().insert("Water", 120, false);
    }

    private void survey() {
        var drill = item(DRILL, 1000);
        var seam = Equipment.toggle(drill);
        var start = new Vector3i(x + 10, y, z + 17);
        var first = EquipmentWork.preview(world, drill, start);
        var group = EquipmentWork.preview(world, seam, start);
        test.expect(first.blocks() == 1 && first.cost() > 0 && group.blocks() == 9 && group.cost() == first.cost() * 9,
            "ore seams stop after nine matching cells and charge per block " + first + " / " + group);
        var eye = new Vector3d(x + 10.5, y + .5, z + 12.5);
        test.expect(new Vector3i(x + 10, y, z + 15).equals(EquipmentWork.target(world, eye, new Vector3d(0, 0, 1)))
                && EquipmentWork.target(world, eye, new Vector3d()) == null
                && EquipmentWork.target(world, eye, new Vector3d(Double.NaN, 0, 0)) == null
                && EquipmentWork.target(world, new Vector3d(eye).add(0, 0, -3), new Vector3d(0, 0, 1)) == null,
            "the server eye ray respects the nearest face, the five-block reach and invalid directions");
        for (var cell : new Vector3i[]{
                new Vector3i(x + 15, y + 1, z + 17), new Vector3i(x + 15, y, z + 17),
                new Vector3i(x + 15, y, z + 20), new Vector3i(x + 9, y, z + ROW), new Vector3i(x + 10, -1, z + 17)}) {
            test.expect(EquipmentWork.preview(world, seam, cell).blocks() == 0,
                "the drill rejects storage, supports, unbreakable rock, machinery and invalid height at " + cell);
        }
        test.expect(EquipmentWork.preview(world, seam, new Vector3i(x + 18, y, z + 20)).blocks() == 1,
            "the electric drill uses the native high-tier pickaxe quality on mithril");
        var saw = item(FORESTRY, 1000);
        var trunk = new Vector3i(x + 21, y, z + 17);
        var one = EquipmentWork.preview(world, saw, trunk);
        var tree = EquipmentWork.preview(world, Equipment.toggle(saw), trunk);
        test.expect(one.blocks() == 1 && tree.blocks() == 6 && tree.cost() == one.cost() + 20,
            "a wide buried oak costs one root stroke plus four wood cuts and includes the foliage " + one + " / " + tree);
        test.expect(EquipmentWork.preview(world, Equipment.toggle(saw), new Vector3i(x + 25, y, z + 17)).blocks() == 0
                && EquipmentWork.preview(world, saw, start).blocks() == 0,
            "whole-tree mode rejects bare posts and neither forestry mode mines ores");
        put(22, -1, 17, STONE);
        put(22, 0, 17, CHEST);
        test.expect(EquipmentWork.preview(world, Equipment.toggle(saw), trunk).blocks() == 0,
            "a newly placed chest beside a natural trunk invalidates the previous survey");
    }

    private void blocked() {
        var pad = station(9);
        var output = port(9).extract(1, s -> true, true);
        var reading = SignalReadings.read(world, x + 9, y, z + ROW, SignalReadings.Kind.ITEMS);
        test.expect(Equipment.of(output) == DRILL && Equipment.energy(output) == 10_000 && Equipment.alternate(output)
                && Integer.valueOf(42).equals(output.getFromMetadataOrNull(MARK, Codec.INTEGER))
                && pad.input().isEmpty() && pad.getAmount() == 0 && reading != null && reading.level() == 15,
            "one whole drill on the output, with its data and exactly the supplied energy");
        test.expect(port(9).insert(item(BANK, 1_000_000), false) == 1, "a charged bank can wait behind a drill");
        var paused = station(13);
        test.expect(paused.status() == Status.PAUSED && paused.itemEnergy() == 0 && paused.getAmount() == 1_225,
            "a signal holds both stores still");
        test.expect(LeverInteraction.use(world, x + 14, y, z + ROW), "release the charging interlock");
        test.expect("Water".equals(FluidContainers.fluid(port(17).extract(1, stack -> true, false)))
                && station(17).input().isEmpty() && station(17).inlet().amount() == 0,
            "one last millibucket completes exactly one more canister");
        var stored = TankItems.contents(reload(station(21)).input().getItemStack(SLOT));
        test.expect(stored != null && stored.amount() == FluidTank.CAPACITY - 25 && stored.fluid().equals("Water")
                && station(21).inlet().amount() == 0, "partial fill is saved on the carried tank");
        station(21).inlet().insert("Water", 500, false);
    }

    private void release() {
        var jam = station(9);
        test.expect(jam.status() == Status.BLOCKED && Equipment.of(reload(jam).input().getItemStack(SLOT)) == BANK
                && port(9).extract(1, s -> Equipment.of(s) == BANK, false) == null
                && Equipment.of(port(9).extract(1, s -> true, false)) == DRILL,
            "back pressure never swaps a complete tool for the next job");
        var stopped = station(13);
        test.expect(stopped.status() == Status.NO_ENERGY && stopped.itemEnergy() == 1_225 && stopped.getAmount() == 0,
            "consume the exact last partial charge without rounding up");
        test.expect(stopped.insert(FORESTRY.capacity() - stopped.itemEnergy(), false) == 10_000
                && stopped.insert(775, false) == 0,
            "resuming the pad still limits the first intake window to 10,000 E");
        var completed = port(21).extract(1, s -> true, false);
        var tank = TankItems.contents(completed);
        test.expect(PackExchangeTests.named(completed) && tank != null && tank.amount() == FluidTank.CAPACITY
                && station(21).inlet().amount() == 475,
            "the final tank stroke charges only for remaining space");
    }

    private void check() {
        test.expect(station(9).input().isEmpty() && Equipment.of(port(9).extract(1, s -> true, false)) == BANK
                && port(9).extract(1, s -> true, false) == null && !station(9).working(),
            "freeing the exit releases exactly one waiting bank");
        var battery = item(BATTERY, BATTERY.capacity() - 1);
        port(9).insert(battery, false);
        station(9).insert(1, false);
        test.expect(station(13).getAmount() + station(13).itemEnergy() == FORESTRY.capacity(),
            "a resumed pad conserves charge throughout the second run");
    }

    private void fillPortable(String shell, int capacity) {
        var tank = PortableTank.unpack(new ItemStack(shell));
        tank.insert("Water", capacity - 145, false);
        var item = tank.packed();
        test.expect(station(21).takes(new ItemStack(shell)) && port(21).insert(item, true) == 1
                && port(21).insert(item, false) == 1 && reload(station(21)).progressShare() > .98f,
            "the socket accepts empty and partially filled " + shell + " with the correct gauge");
    }

    private void checkPortable(int capacity) {
        var tank = PortableTank.unpack(port(21).extract(1, s -> true, false));
        test.expect(tank != null && tank.capacity() == capacity && tank.amount() == capacity && tank.fluid().equals("Water")
                && station(21).inlet().amount() == (capacity == PortableTank.STANDARD ? 330 : 185),
            "a portable tank keeps its payload and draws exactly 145 mB from the station");
    }

    private void chargeValves(int dx, String shell, int capacity) {
        var pad = station(dx);
        var sample = PortableTank.unpack(new ItemStack(shell));
        sample.insert("MosshornMilk", capacity - 145, false);
        var data = PortableTank.CODEC.encode(sample, new ExtraInfo()).asDocument();
        var empty = PackExchangeTests.labelled(new ItemStack(shell));
        var port = port(dx);
        for (String flow : new String[]{"Off", "Export"}) {
            data.put("Valve", new org.bson.BsonString(flow));
            var item = PortableTank.CODEC.decode(data, new ExtraInfo()).write(empty);
            test.expect(port.insert(item, true) == 0 && port.insert(item, false) == 0 && pad.input().isEmpty(),
                "the station respects " + flow + " on a partly full " + shell);
        }
        data.put("Valve", new org.bson.BsonString("Import"));
        var incoming = PortableTank.CODEC.decode(data, new ExtraInfo()).write(empty);
        test.expect(pad.inlet().insert("MosshornMilk", 171, false) == 171
            && port.insert(incoming, true) == 1 && port.insert(incoming, false) == 1, "queue a named import-only " + shell);
        test.later(1, () -> {
            var copy = reload(pad);
            var item = copy.input().getItemStack(SLOT);
            var partial = PortableTank.unpack(item);
            test.expect(copy.inlet().amount() == 71 && copy.output().isEmpty() && partial != null
                && partial.amount() == capacity - 45 && partial.canInsert() && !partial.canExtract()
                && PackExchangeTests.named(item) && port.extract(1, any -> true, true) == null,
                "a partial 100 mB stroke keeps the label and valve on reload for " + shell);
        });
        test.later(4, () -> {
            var item = port.extract(1, any -> true, false);
            var full = PortableTank.unpack(item);
            test.expect(full != null && full.amount() == capacity && full.canInsert() && !full.canExtract()
                && "MosshornMilk".equals(full.fluid()) && PackExchangeTests.named(item) && pad.inlet().amount() == 26
                && port.extract(1, any -> true, false) == null, "return the named " + shell + " once after its final 45 mB");
        });
    }

    private void checkSample() {
        var saved = reload(station(17));
        var sample = saved.output().getItemStack(SLOT);
        var label = ItemStack.isEmpty(sample) ? null : sample.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        test.expect(saved.input().isEmpty() && saved.inlet().amount() == 37 && label != null
                && "Mosshorn Milk Canister".equals(label.getName().getRawText())
                && FluidContainers.SAMPLE.equals(sample.getItemId())
                && "MosshornMilk".equals(FluidContainers.fluid(sample))
                && FluidContainers.empty(FluidContainers.drain(sample)),
            "a Charge Station sample keeps its liquid ID and label after reload and drains to one empty canister");
    }

    private void finished() {
        var demo = station(3);
        test.expect(demo.getAmount() == 0 && demo.itemEnergy() == BANK.capacity() && demo.progressShare() == 1
                && demo.input().isEmpty() && !demo.output().isEmpty() && !demo.working()
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 3, y, z + 3)),
            "100 deliveries of 10,000 E fill one bank and return the coil to rest");
        var battery = port(9).extract(1, s -> true, false);
        test.expect(Equipment.of(battery) == BATTERY && ItemEnergy.get(battery) == BATTERY.capacity()
                && station(9).getAmount() == 0, "a placeable battery uses the same portable energy metadata");
        test.expect(Equipment.energy(port(13).extract(1, s -> true, false)) == FORESTRY.capacity()
                && station(13).getAmount() == 0, "the forestry tool leaves the resumed pad ready to use");
    }

    // In the open-air test plot a falling NPC's spatial entry can lag its transform.
    // Wait for the real ray to select this target before making the one paid attempt.
    static boolean lineUp(World world, Ref<EntityStore> player, Ref<EntityStore> target, Vector3d point, int reach) {
        if (!player.isValid() || !target.isValid()) return false;
        var store = player.getStore();
        var body = store.getComponent(target, TransformComponent.getComponentType());
        if (body == null) return false;
        body.setPosition(new Vector3d(point));
        var look = TargetUtil.getLook(player, store);
        return target.equals(FieldRay.aim(world, player, look.getPosition(), look.getDirection(), reach).target());
    }

    /** Run only with the shared test player. Restore their hand, movement and pose before handing back. */
    static void use(SelfTest test, World world, PretendPlayer player, int x, int y, int z, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var pad = ChargeStations.at(world, x + 25, y, z + ROW);
        if (!test.expect(motion != null && head != null && bar != null && pad != null,
                "a test player can visit the live pad")) {
            then.run();
            return;
        }
        var position = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var rotation = new Rotation3f(head.getRotation());
        var states = motion.getMovementStates();
        byte active = bar.getActiveSlot();
        short slot = active >= 0 ? active : SLOT;
        var previous = bar.getInventory().getItemStack(slot);
        var grounded = new MovementStates();
        grounded.onGround = true;
        motion.setMovementStates(grounded);
        player.stand(x + 25.5, y + .5, z + ROW + .5);
        pad.setEnergy(50_000);
        pad.input().setItemStackForSlot(SLOT, new ItemStack(FORESTRY.id()));
        bar.getInventory().setItemStackForSlot(slot, Equipment.toggle(item(BANK, 0)), false);
        if (active < 0) {
            bar.setActiveSlot((byte) slot, ref, store);
        }
        test.later(5, () -> {
            long bank = Equipment.energy(bar.getInventory().getItemStack(slot));
            long delivered = 50_000 - pad.getAmount();
            test.expect(pad.occupied() && bank > 0 && pad.itemEnergy() > 0 && delivered == bank + pad.itemEnergy()
                    && delivered == pad.itemEnergy() / FORESTRY.rate() * pad.transferLimit(),
                "standing player and socket split exactly one transfer budget per tick " + bank + " / " + delivered);
            player.stand(x + 17.5, y, z + 23.5);
            head.setRotation(new Rotation3f());
            bar.getInventory().setItemStackForSlot(slot, item(DRILL, 1_000), false);
        });
        Runnable restore = () -> {
            if (ItemStack.isEmpty(previous)) {
                bar.getInventory().removeItemStackFromSlot(slot, false);
            } else {
                bar.getInventory().setItemStackForSlot(slot, previous, false);
            }
            if (active < 0) {
                bar.setActiveSlot(active, ref, store);
            }
            motion.setMovementStates(states);
            head.setRotation(rotation);
            player.stand(position.x, position.y, position.z);
            then.run();
        };
        test.later(8, () -> {
            test.expect(!pad.occupied(), "stepping off immediately releases the pad");
            var look = TargetUtil.getLook(ref, store);
            var goal = new Vector3d(look.getPosition()).fma(2.5, look.getDirection());
            int bx = (int) Math.floor(goal.x), by = (int) Math.floor(goal.y), bz = (int) Math.floor(goal.z);
            if (!test.expect(bx >= x + 14 && bx <= x + 20 && by >= y && by <= y + 4
                    && bz >= z + 20 && bz <= z + 26 && Blocks.type(world, bx, by, bz) == BlockType.EMPTY,
                    "the server eye ray lands inside the empty handheld tool plot")) {
                restore.run();
                return;
            }
            test.place(bx, by, bz, STONE, UP);
            var aimed = EquipmentWork.target(world, look.getPosition(), look.getDirection());
            if (!test.expect(new Vector3i(bx, by, bz).equals(aimed), "the placed stone is the first face")) {
                restore.run();
                return;
            }
            var tools = new HeldToolTests(test, world, player, bar, slot, aimed);
            int toggle = EquipmentInteraction.strokeTicks(world, DRILL) + 2;
            test.later(toggle, () -> test.expect(EquipmentInteraction.activate(world, player.ref(), InteractionType.Secondary)
                    && Equipment.alternate(bar.getInventory().getItemStack(slot)),
                "the held drill switches mode when the stroke is over"));
            var fixtures = new DrillFixtureTests(test, world, player, bar, slot, aimed);
            var field = new FieldGearTests(test, world, player, bar, slot, aimed);
            var surveys = new ResonatorTests(test, world, player, bar, slot, aimed);
            var cuts = new RuneCutTests(test, world, player, bar, slot, aimed);
            test.later(toggle + world.getTps() / 5 + 2, () -> cuts.run(() -> tools.use(() -> fixtures.run(() ->
                field.use(() -> surveys.run(() -> new CompostBinTests(test, world, bx, by, bz)
                    .hand(player, bar, slot, restore)))))));
            long cost = EquipmentWork.preview(world, bar.getInventory().getItemStack(slot), aimed).cost();
            boolean worked = EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary);
            test.expect(worked && cost > 0 && Blocks.type(world, bx, by, bz) == BlockType.EMPTY
                    && Equipment.energy(bar.getInventory().getItemStack(slot)) == 1_000 - (Creatures.isCreative(store, ref) ? 0 : cost),
                "a player mines one real stone, paying the estimated cost outside Creative");
            test.expect(!EquipmentInteraction.activate(world, player.ref(), InteractionType.Secondary),
                "a second click cannot bypass the stroke timer");
        });
    }
}
