package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.circuitry.reactor.FissionPort;
import com.hytaleinfinite.circuitry.reactor.FissionReactor;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.reactor.FissionGrid.Part.*;
import static com.hytaleinfinite.circuitry.reactor.FissionReactor.CAPACITY;

/** A rectangular shell with windows, a monitor, one outlet and all four feeds on the same live plant. */
record ReactorInputTests(SelfTest test, World world, int x, int y, int z) {
    private static final Part[] PLAN = { SINGLE, SINK, SINGLE, VENT, PIPE, VENT, SINGLE, SINK, SINGLE, VENT, MIRROR, VENT };
    private static final String[] PELLETS = {"Small_Uranium", "Uranium", "Small_Plutonium", "Plutonium"};
    private static final int[] COLUMNS = {0, 2, 6, 8};

    private FissionReactor plant() { return FissionPlants.reactor(world, x + 2, y + 1, z); }
    private FissionPort monitor() { return FissionPlants.port(world, BlockPos.pack(x, y + 1, z + 1)); }
    private int signal() {
        var out = SignalOutputs.source(Blocks.type(world, x, y + 1, z + 1)).sample(world, x, y + 1, z + 1);
        return out.face() == WEST ? out.level() : -1;
    }

    void schedule() {
        test.step(7, this::assemble);
        test.step(46, this::reserve);
        test.step(54, () -> test.place(x - 1, y + 1, z + 1, "Signals_Constant", UP));
        test.step(61, this::feed);
        test.step(69, () -> {
            test.expect(plant().held() && plant().production() == 0 && plant().feed(0).remaining() == 0,
                "incoming power on the monitor holds fresh pellets");
            test.place(x - 1, y + 1, z + 1, "air", UP);
        });
        test.step(77, this::burn);
        test.step(87, () -> test.expect(plant().held() && plant().grid().active() == 4 && plant().production() > 0,
            "a new hold permits only prepaid fuel to keep generating"));
        test.step(80 + 12 * world.getTps(), this::spent);
    }

    private static Part part(int dx, int dy, int dz) {
        if (dx == 2 && dy == 1 && dz == 0) return PANEL;
        if (dx == 0 && dy == 1 && dz == 1) return SENSOR;
        if (dx == 4 && dy == 1 && dz == 1) return OUTLET;
        if (dx == 0 || dx == 4 || dz == 0 || dz == 5 || dy == 0) return dy == 2 ? WINDOW : WALL;
        var part = PLAN[(dz - 1) * 3 + dx - 1];
        return dy < 3 ? part : part == SINGLE ? FUEL : part == SINK ? COOLANT : WALL;
    }

    private void assemble() {
        for (int dx = 0; dx < 5; dx++) for (int dy = 0; dy < 4; dy++) for (int dz = 0; dz < 6; dz++)
            test.place(x + dx, y + dy, z + dz, part(dx, dy, dz).id, UP);
        for (int dz = 1; dz <= 5; dz++) test.place(x + 2, y + 1, z - dz, "air", UP);
    }

    private void reserve() {
        var plant = plant();
        if (!test.expect(plant != null && plant.grid() != null && plant.grid().dimensions().equals("5 × 6 × 4")
                && plant.grid().rods() == 4 && plant.outlets() == 1,
            "a rectangular 5 × 6 × 4 shell with a window belt accepts mixed components")) return;
        var beam = EnergyLookup.find(world, x + 2, y + 1, z, null);
        boolean closed = true;
        for (var side : Direction.ALL) {
            closed &= EnergyLookup.find(world, x + 2, y + 1, z, side) == null
                && !EnergyLookup.connects(world, x + 2, y + 1, z, side);
        }
        test.expect(closed, "the controller has no cable face, even with a shared optical reserve");
        test.expect(beam != null && beam.canInsert() && !beam.canExtract() && beam.insert(Long.MAX_VALUE, true) == CAPACITY
                && plant.stored() == 0 && beam.insert(4096, false) == 4096 && beam.extract(1, false) == 0
                && beam.insert(Long.MAX_VALUE, false) == CAPACITY - 4096 && beam.insert(1, false) == 0,
            "optical charging is one-way, simulated exactly and clipped at 50 million E");
        var energy = SignalReadings.read(world, x + 2, y + 1, z, SignalReadings.Kind.ENERGY);
        var heat = SignalReadings.read(world, x + 2, y + 1, z, SignalReadings.Kind.AUTO);
        test.expect(energy != null && energy.level() == 15 && energy.amount() == CAPACITY
                && heat != null && heat.kind() == SignalReadings.Kind.ACTIVITY && heat.level() == 0,
            "the energy reader sees direct charge while automatic readers continue to track heat");
        monitor().advanceMeter();
        monitor().advanceMeter();
        test.expect(signal() == 15, "stored-energy mode sees a full reserve without burning a pellet");
        var outlet = EnergyLookup.find(world, x + 4, y + 1, z + 1, EAST);
        test.expect(outlet != null && outlet.extract(CAPACITY, false) == FissionPort.RATE
                && outlet.extract(1, false) == 0 && plant.stored() == CAPACITY - FissionPort.RATE,
            "only the outlet can extract the optical reserve and the per-tick limit still applies");
        boolean loaded = CabinGlueTests.reload(world, BlockPos.pack(x + 2, y + 1, z),
            ChunkStore.REGISTRY.getData().getComponentType(FissionReactor.ID), null);
        test.expect(loaded && plant() != plant && beam != null && !beam.canInsert() && beam.insert(1, false) == 0
                && plant().stored() == CAPACITY - FissionPort.RATE, "controller reload preserves optical charge and revokes its old handle");
    }

    private void feed() {
        monitor().advanceMeter();
        var reflector = Blocks.type(world, x + 2, y + 1, z + 4).getLight();
        test.expect(reflector != null && reflector.green == 15,
            "the reflector gives steady light before any fuel is loaded");
        test.expect(signal() == 0 && plant().held(), "an unheated rectangular plant reports zero heat");
        monitor().advanceMeter();
        for (int i = 0; i < COLUMNS.length; i++) {
            int column = COLUMNS[i];
            var port = ItemLookup.find(world, x + 1 + column % 3, y + 3, z + 1 + column / 3, UP);
            var stack = new ItemStack("Circuitry_" + PELLETS[i] + "_Pellet", 2);
            test.expect(port != null && port.insert(stack, false) == 2, "real fuel port accepts " + PELLETS[i]);
        }
        for (int column : new int[]{1, 7}) {
            var coolant = ItemLookup.find(world, x + 2, y + 3, z + 1 + column / 3, UP);
            test.expect(coolant != null && coolant.insert(new ItemStack("Rock_Ice", 2), false) == 2,
                "an actual absorber accepts coolant on its roof");
        }
        plant().setSafety(true);
        plant().setEnabled(true);
    }

    private void burn() {
        var grid = plant().grid();
        test.expect(grid.active() == 4 && signal() == 4 && plant().production() == 4 * 2 * 128,
            "the monitor counts four burning columns and output reflects their two-block height");
        int[] capacities = {400, 4_000, 4_000, 40_000};
        for (int i = 0; i < COLUMNS.length; i++) {
            var port = plant().feed(COLUMNS[i]);
            test.expect(port.capacity() == capacities[i] && port.remaining() > 0 && port.remaining() < port.capacity(),
                "actual burn capacity for " + PELLETS[i] + " is " + capacities[i]);
        }
        test.place(x - 1, y + 1, z + 1, "Signals_Constant", UP);
    }

    private void spent() {
        var worn = plant().feed(0);
        test.expect(FissionTests.rod(world, x + 1, y + 2, z + 1, SINGLE, false)
            && FissionTests.rod(world, x + 3, y + 2, z + 1, SINGLE, true),
            "a signal holds new fuel while the window shows which columns are still burning");
        test.expect(plant().held() && signal() == 3 && worn.remaining() == 0
                && worn.input().getItemStack((short) 0).getQuantity() == 1,
            "the shortest pellet runs dry without consuming a spare while longer reserves burn");
        test.place(x - 1, y + 1, z + 1, "air", UP);
    }

    void shoot(PretendPlayer player) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot() < 0) bar.setActiveSlot((byte) 0, actor, store);
        short slot = bar.getActiveSlot();
        bar.getInventory().setItemStackForSlot(slot,
            Equipment.toggle(EquipmentTests.item(Equipment.RAILGUN, 250_000)), false);
        player.stand(x + 2.5, y, z - 4.5);
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        head.setRotation(Rotation3f.lookAt(0, 0, 1));
        var eye = TargetUtil.getLook(actor, store).getPosition();
        head.setRotation(Rotation3f.lookAt(x + 2.5 - eye.x, y + 1.5 - eye.y, z + .5 - eye.z));
        var outlet = EnergyLookup.find(world, x + 4, y + 1, z + 1, EAST);
        if (outlet != null) outlet.extract(4096, false);
        long before = plant().stored();
        boolean fired = FieldTools.activate(world, player.ref(), InteractionType.Primary);
        test.expect(fired && plant().stored() == before + 4096 && Equipment.energy(bar.getInventory().getItemStack(slot)) == 245_904,
            "the player fires a paid 4,096 E optical pulse into the controller, got " + (plant().stored() - before));
        bar.getInventory().setItemStackForSlot(slot, ItemStack.EMPTY, false);
    }
}
