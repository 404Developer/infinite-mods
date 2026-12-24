package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.InventoryModule;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.List;

import static com.hytaleinfinite.api.interaction.MachinePermissions.Decision.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.transmission.DroneStation.SLOTS;
import static com.hytaleinfinite.selftest.GridLinkTests.*;

/** Follow both 15-slot trays through the same side connections as a pipe and a wire. */
final class DroneSlotTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Direction inventory, control;
    private ItemPort prior;

    DroneSlotTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int start) {
        test.step(start, () -> mount(DOWN, SOUTH));
        test.step(start + 6, this::exercise);
        test.step(start + 13, this::restored);
        test.step(start + 19, () -> mount(SOUTH, DOWN));
        test.step(start + 25, this::exercise);
        test.step(start + 32, this::restored);
        test.step(start + 38, () -> {
            control = SOUTH;
            test.expect(Blocks.place(world, x, y - 1, z, "Circuitry_Fluid_Module", ModulePlacement.rotation(UP))
                    && Blocks.place(world, x, y, z + 1, "Circuitry_Control_Module", ModulePlacement.rotation(NORTH)),
                "combine a liquid fitting with a cargo reader");
        });
        test.step(start + 44, this::liquid);
        test.step(start + 50, this::savedLiquid);
        return start + 53;
    }

    private DroneStation pad() { return Transmission.at(world, x, y, z); }

    private void mount(Direction items, Direction meter) {
        inventory = items;
        control = meter;
        test.expect(Blocks.place(world, x + items.dx, y + items.dy, z + items.dz,
                "Circuitry_Inventory_Module", ModulePlacement.rotation(items.opposite()))
            && Blocks.place(world, x + meter.dx, y + meter.dy, z + meter.dz,
                "Circuitry_Control_Module", ModulePlacement.rotation(meter.opposite())),
            "mount the drone inventory and control on " + items + " and " + meter);
    }

    private ItemPort port() {
        return ItemLookup.find(world, x + inventory.dx, y + inventory.dy, z + inventory.dz, inventory);
    }

    private boolean next() {
        return InventoryModule.cycle(world, x + inventory.dx, y + inventory.dy, z + inventory.dz) != null;
    }

    private boolean select(ControlMode mode) {
        int a = x + control.dx, b = y + control.dy, c = z + control.dz;
        var module = MachineModule.at(world, a, b, c);
        return module != null && module.select(world, a, b, c, mode);
    }

    private int meter() {
        int a = x + control.dx, b = y + control.dy, c = z + control.dz;
        var source = SignalOutputs.source(Blocks.type(world, a, b, c));
        var reading = source == null ? null : source.sample(world, a, b, c);
        return reading != null && reading.face() == control ? reading.level() : -1;
    }

    private SignalReadings.Reading stock() {
        return SignalReadings.read(world, x, y, z, SignalReadings.Kind.ITEMS);
    }

    private static ItemStack load(int index) {
        var stone = new ItemStack(STONE).withMetadata("CargoSlot", Codec.INTEGER, index);
        return stone.withQuantity(stone.getItem().getMaxStack());
    }

    private boolean reload(int a, int b, int c, String id) {
        return CabinGlueTests.reload(world, BlockPos.pack(a, b, c), ChunkStore.REGISTRY.getData().getComponentType(id), null);
    }

    private void exercise() {
        if (!test.expect(pad() != null && !pad().linked() && pad().modules() == 2 && port() != null
                && select(ControlMode.STOCK) && meter() == 0 && stock().level() == 0,
            "both fittings are active and read an empty unlinked pad from " + inventory)) return;
        limits();
        for (int index = 0; index < 2 * SLOTS; index++) {
            if (index != 0 && !test.expect(next(), "cycle to cargo selection " + (index + 1))) return;
            slot(index);
        }
        test.expect(pad().contents().isEmpty(), "the module collected each distinct stack once");
        // Full rows of differently labelled stacks make a lost slot or off-by-one visible on reload.
        for (short i = 0; i < SLOTS; i++) {
            pad().slotPort(i, true).insert(load(i), false);
            pad().output().setItemStackForSlot(i, load(i + SLOTS), false);
        }
        test.expect(stock().amount() == 30 && stock().level() == 15 && meter() == 15
                && select(ControlMode.STOCK) && meter() == 15 && select(ControlMode.valueOf("OUTPUT_15")),
            "both full trays light all fifteen stages of the mounted stock reader");
        test.expect(reload(x, y, z, DroneStation.ID)
                && reload(x + inventory.dx, y + inventory.dy, z + inventory.dz, "CircuitryModule")
                && reload(x + control.dx, y + control.dy, z + control.dz, "CircuitryModule")
                && prior.extract(1, s -> true, false) == null,
            "replace the station and both fittings through their live save codecs, invalidating the old port");
    }

    private void limits() {
        var stack = load(0);
        for (short invalid : new short[]{-1, SLOTS}) {
            for (boolean outbound : new boolean[]{false, true}) {
                var port = pad().slotPort(invalid, outbound);
                test.expect(!port.canInsert() && !port.canExtract() && port.insert(stack, false) == 0
                        && port.extract(1, s -> true, false) == null,
                    "invalid cargo selection " + invalid + " fails closed on both trays");
            }
        }
        var port = port();
        var one = stack.withQuantity(1);
        var rest = stack.withQuantity(stack.getQuantity() - 1);
        var direct = pad().slotPort((short) 0, true);
        test.expect(direct.canInsertAll(List.of(one, rest)) && !direct.canInsertAll(List.of(stack, one))
                && !direct.canInsertAll(List.of(one, load(1).withQuantity(1))) && pad().input().isEmpty(),
            "single-slot batch previews account for every earlier piece and never combine metadata");
        test.expect(port.canInsertAll(List.of(one, rest)) && !port.canInsertAll(List.of(stack, one))
                && !port.canInsertAll(List.of(one, load(1).withQuantity(1))) && pad().input().isEmpty(),
            "the mounted cargo slot previews a split delivery without overbooking or mixing labels");
        pad().filter(IRON);
        test.expect(!port.canInsertAll(List.of(one, rest)), "dispatch filters apply to multi-stack previews");
        test.expect(port.insert(one, true) == 0 && port.insert(one, false) == 0, "a cached pipe respects a revised dispatch filter");
        pad().filter("");
        test.expect(port.insert(one, false) == 1 && port.insert(load(1), false) == 0
                && port.insert(stack, true) == rest.getQuantity() && port.insert(stack, false) == rest.getQuantity()
                && pad().contents().equals(List.of(stack)), "partial insertion fills one slot without spilling into its neighbour");
        test.expect(port.extract(1, ignored -> {
            pad().input().setItemStackForSlot((short) 0, load(1), false);
            return true;
        }, false) == null && load(1).equals(port.extract(999, s -> true, false)),
            "a predicate replacing the stack cannot withdraw a different item using an old preview");
    }

    private void slot(int index) {
        boolean outbound = index < SLOTS;
        short i = (short) (index % SLOTS);
        var mode = ControlMode.valueOf((outbound ? "INPUT_" : "OUTPUT_") + (i + 1));
        var pipe = port();
        var tray = outbound ? pad().input() : pad().output();
        var stack = load(index);
        var half = stack.withQuantity(stack.getQuantity() / 2);
        if (!test.expect(pipe != null && pipe.canInsert() == outbound && pipe.canExtract()
                && select(mode) && meter() == 0 && pipe.extract(1, s -> true, false) == null
                && (prior == null || !prior.canExtract() && prior.insert(stack, false) == 0),
            mode + " selects one empty slot and invalidates the old connection")) return;
        prior = pipe;
        if (outbound) {
            test.expect(pipe.insert(half, true) == half.getQuantity() && tray.isEmpty()
                    && pipe.insert(half, false) == half.getQuantity(),
                mode + " accepts just the simulated quantity through the module");
        } else {
            test.expect(pipe.insert(half, false) == 0 && tray.isEmpty(), mode + " only accepts cargo from a flight");
            tray.setItemStackForSlot(i, half, false);
        }
        test.expect(meter() > 0 && meter() < 15 && half.equals(tray.getItemStack(i))
                && pipe.extract(10, s -> false, false) == null && half.equals(pipe.extract(999, s -> true, true)),
            mode + " reads a partial stack and preserves it through filtered and simulated extraction");
        if (outbound) pipe.insert(stack, false);
        else tray.setItemStackForSlot(i, stack, false);
        var full = stock();
        boolean lit = meter() == 15 && select(ControlMode.STOCK) && meter() == full.level() && select(mode);
        short neighbour = (short) ((i + 1) % SLOTS);
        tray.setItemStackForSlot(i, ItemStack.EMPTY, false);
        tray.setItemStackForSlot(neighbour, stack, false);
        boolean empty = meter() == 0 && full.equals(stock()) && pipe.extract(1, s -> true, false) == null;
        tray.setItemStackForSlot(neighbour, ItemStack.EMPTY, false);
        tray.setItemStackForSlot(i, stack, false);
        test.expect(lit && empty && full.amount() == 1 && meter() == 15 && full.equals(stock()),
            mode + " follows full, empty, full while the combined reading stays constant");
        if (i == SLOTS - 1) {
            denied(pipe, x, y, z, true);
            denied(pipe, x + inventory.dx, y + inventory.dy, z + inventory.dz, false);
        }
        test.expect(stack.equals(pipe.extract(999, s -> true, false)) && meter() == 0 && tray.isEmpty()
                && pipe.extract(1, s -> true, false) == null,
            mode + " supplies an external consumer once, including the exact label");
    }

    private void denied(ItemPort pipe, int a, int b, int c, boolean host) {
        var rule = MachinePermissions.register(contact -> contact.world() == world
                && contact.kind() == MachinePermissions.Kind.USE && contact.x() == a && contact.y() == b && contact.z() == c
                ? DENY : PASS);
        try {
            test.expect(pipe.extract(1, s -> true, false) == null && !next()
                    && (!host || meter() == 0 && !select(ControlMode.STOCK)),
                "a claim at the " + (host ? "station" : "inventory fitting") + " blocks a retained module connection");
        } finally {
            rule.close();
        }
    }

    private void restored() {
        var before = port();
        var module = MachineModule.at(world, x + control.dx, y + control.dy, z + control.dz);
        if (test.expect(before != null && module != null && module.mode().name().equals("OUTPUT_15")
                && meter() == 15 && load(29).equals(before.extract(999, s -> true, true)),
            "reload preserves both last-slot selections and the labelled delivery on " + inventory)) {
            for (int index = 0; index < 2 * SLOTS; index++) {
                boolean next = next();
                var pipe = port();
                var mode = ControlMode.valueOf((index < SLOTS ? "INPUT_" : "OUTPUT_") + (index % SLOTS + 1));
                test.expect(next && pipe != null && select(mode) && meter() == 15
                        && load(index).equals(pipe.extract(999, s -> true, false)) && meter() == 0,
                    "saved " + mode + " still exposes only its own label on " + inventory);
                prior = pipe;
            }
        }
        var stack = load(29);
        pad().output().setItemStackForSlot((short) 14, stack, false);
        test.place(x + inventory.dx, y + inventory.dy, z + inventory.dz, "air", UP);
        test.place(x + control.dx, y + control.dy, z + control.dz, "air", UP);
        test.expect(prior != null && prior.extract(1, s -> true, false) == null && pad().contents().equals(List.of(stack)),
            "a detached module cannot reclaim its former slot");
        pad().output().clear();
    }

    private void liquid() {
        var module = MachineModule.at(world, x, y, z + 1);
        test.expect(pad().fluidEnabled() && pad().sendTank().insert("Water", DroneStation.VOLUME / 2, false) == DroneStation.VOLUME / 2
                && select(ControlMode.INPUT_15) && meter() == 0 && module != null && !module.includeLiquid()
                && module.toggleLiquid(world, x, y, z + 1) && meter() == 8,
            "include the dispatch tank with the selected slot only when opted in");
        test.expect(select(ControlMode.OUTPUT_15) && meter() == 0 && select(ControlMode.INPUT_15)
                && pad().slotPort((short) 14, true).insert(load(14), false) == load(14).getQuantity() && meter() == 15
                && reload(x, y, z + 1, "CircuitryModule"),
            "the higher item reading wins and the other tray never reports outbound liquid");
    }

    private void savedLiquid() {
        var module = MachineModule.at(world, x, y, z + 1);
        test.expect(module != null && module.includeLiquid() && meter() == 15
                && load(14).equals(pad().slotPort((short) 14, true).extract(999, s -> true, false)) && meter() == 8
                && module.toggleLiquid(world, x, y, z + 1) && meter() == 0,
            "the optional liquid reading survives a reload and can be switched back to stock alone");
        test.place(x, y - 1, z, "air", UP);
        test.place(x, y, z + 1, "air", UP);
        var liquid = SignalReadings.read(world, x, y, z, SignalReadings.Kind.FLUID);
        var send = pad().collectSend();
        test.expect(liquid != null && liquid.amount() == DroneStation.VOLUME / 2 && send != null
                && send.extract("Water", DroneStation.VOLUME, false) == DroneStation.VOLUME / 2, "recover the queued liquid");
    }
}
