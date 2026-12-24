package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.forge.AtomicForge;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.machine.InputMode;
import com.hytaleinfinite.circuitry.machine.InventoryModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.ui.ForgePage;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import java.util.List;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.*;

/** Route independent deliveries through assembled machines, then finish jobs while switching modes. */
record InputModeTests(SelfTest test, World world, int x, int y, int z) {
    private static final int BENCH = 0, CAST = 6, FORGE = 12;
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String SILICON = "Circuitry_Silicon";
    private static final String MOUNT = "Circuitry_Inventory_Module";

    private PoweredMachine machine(int dx) { return PoweredMachines.at(world, x + dx, y, z); }
    private AtomicForge forge() { return AtomicForges.at(world, x + FORGE, y, z); }

    private ItemPort port(int dx, Direction face) {
        if (dx == FORGE && face != null && face.dy == 0) {
            return ItemLookup.find(world, x + dx + face.dx, y, z + face.dz, face);
        }
        return ItemLookup.find(world, x + dx, y, z, face);
    }

    private static boolean amounts(SimpleItemContainer items, int... expected) {
        for (short slot = 0; slot < expected.length; slot++) {
            var item = items.getItemStack(slot);
            if ((ItemStack.isEmpty(item) ? 0 : item.getQuantity()) != expected[slot]) return false;
        }
        return true;
    }

    void schedule(int ready) {
        test.step(0, () -> {
            for (int base : new int[]{BENCH, CAST, FORGE}) {
                for (int a = -2; a <= 2; a++) for (int b = 0; b <= 2; b++) for (int c = -2; c <= 2; c++) {
                    if (!Blocks.isClear(Blocks.type(world, x + base + a, y + b, z + c))) {
                        Blocks.place(world, x + base + a, y + b, z + c, "air", UP);
                    }
                }
            }
        });
        test.step(3, () -> {
            test.place(x, y, z, PoweredMachine.ASSEMBLER, UP);
            test.place(x + CAST, y, z, PoweredMachine.FOUNDRY, UP);
            test.place(x + FORGE, y, z, AtomicForges.ID, UP);
        });
        test.step(12, () -> {
            for (int dx : new int[]{BENCH, CAST, FORGE}) {
                for (var spot : Assemblies.of(world).missing(x + dx, y, z)) {
                    test.place(BlockPos.x(spot.pos()), BlockPos.y(spot.pos()), BlockPos.z(spot.pos()), spot.part(), UP);
                }
            }
        });
        test.step(ready - 10, () -> test.expect(
            ModulePlacement.support(world, x + CAST, y, z - 1, MOUNT, SOUTH) == SOUTH
                && Blocks.place(world, x + CAST, y, z - 1, MOUNT, ModulePlacement.rotation(SOUTH)),
            "mount a dedicated inventory slot beside the Foundry"));
        test.step(ready, this::assembler);
        test.step(ready, this::foundry);
        test.step(ready, this::charge);
        test.step(ready + 5, this::hot);
        test.step(ready + 4 * world.getTps() + 12, this::finish);
    }

    private void assembler() {
        var a = machine(BENCH);
        var trays = a.input();
        var up = port(BENCH, UP);
        var down = port(BENCH, DOWN);
        var bar = new ItemStack(COPPER);
        var iron = new ItemStack(IRON);
        int max = bar.getItem().getMaxStack();
        var tagged = bar.withMetadata("Shipment", Codec.STRING, "A");
        test.expect(a.inputMode() == InputMode.ORDERED && down.canInsert() && up.canExtract()
                && up.canInsertAll(List.of(tagged.withQuantity(max), bar, iron)) && trays.isEmpty()
                && up.insert(tagged, false) == 1 && up.insert(bar.withQuantity(max + 1), true) == max + 1
                && up.insert(bar.withQuantity(max + 1), false) == max + 1 && amounts(trays, 1, max, 1, 0)
                && tagged.equals(trays.getItemStack((short) 0)),
            "Ordered fills left to right without merging a labelled delivery or spending simulated capacity");
        trays.clear();
        a.cycleInputMode();
        boolean stream = true;
        for (int i = 0; i < 7; i++) stream &= down.insert(bar, false) == 1;
        test.expect(a.inputMode() == InputMode.EVEN && stream && amounts(trays, 2, 2, 2, 1)
                && down.insert(iron, false) == 0 && up.insert(bar, true) == 1 && amounts(trays, 2, 2, 2, 1),
            "Even balances seven independent bars and refuses to mix iron with copper");
        trays.removeItemStackFromSlot((short) 1);
        test.expect(up.insert(iron, false) == 1 && down.insert(bar.withQuantity(7), false) == 7
                && amounts(trays, 4, 1, 4, 4) && iron.equals(trays.getItemStack((short) 1)),
            "Even levels uneven stacks around a different ingredient");
        trays.clear();
        a.cycleInputMode();
        var north = port(BENCH, NORTH);
        test.expect(a.inputMode() == InputMode.SIDED && !up.canExtract() && !down.canInsert()
                && down.insert(iron, false) == 0 && !north.canInsertAll(List.of(bar, iron))
                && !north.canInsertAll(List.of(bar.withQuantity(max), bar))
                && up.canInsertAll(List.of(bar, iron)) && port(BENCH, null).canInsertAll(List.of(iron, bar))
                && north.insert(bar, false) == 1 && north.insert(iron, false) == 0
                && north.insert(bar.withQuantity(max), true) == max - 1
                && port(BENCH, WEST).insert(bar, false) == 1 && port(BENCH, SOUTH).insert(bar, false) == 1
                && port(BENCH, EAST).insert(iron, false) == 1 && amounts(trays, 1, 1, 1, 1)
                && iron.equals(trays.getItemStack((short) 1)) && north.extract(1, s -> true, false) == null,
            "Sided handles all four compass inputs, batch previews and already connected vertical pipes");
        var saved = PoweredMachine.CODEC.encode(a, new ExtraInfo()).asDocument();
        var copy = PoweredMachine.CODEC.decode(saved, new ExtraInfo());
        saved.remove("InputMode");
        var legacy = PoweredMachine.CODEC.decode(saved, new ExtraInfo());
        copy.copySettingsFrom(legacy);
        test.expect(legacy.inputMode() == InputMode.ORDERED && copy.inputMode() == InputMode.SIDED
                && amounts(copy.input(), 1, 1, 1, 1) && copy.port(EAST).insert(bar, false) == 0,
            "old Assembler saves default to Ordered and recipe updates leave saved Sided routing intact");
        a.setEnergy(50_000);
    }

    private void foundry() {
        var f = machine(CAST);
        var copper = new ItemStack("Circuitry_Dust_Copper");
        var gold = new ItemStack("Circuitry_Dust_Gold");
        f.cycleInputMode();
        f.cycleInputMode();
        test.expect(port(CAST, SOUTH).insert(gold, false) == 1 && port(CAST, NORTH).insert(copper, true) == 0
                && port(CAST, WEST).insert(copper, true) == 1 && port(CAST, EAST).insert(copper, true) == 1
                && amounts(f.input(), 1, 0), "the Foundry wraps north and south to 1, east and west to 2");
        int mx = x + CAST;
        test.expect(InventoryModule.cycle(world, mx, y, z - 1) != null
                && ItemLookup.find(world, mx, y, z - 1, NORTH).insert(copper, false) == 1
                && amounts(f.input(), 1, 1) && copper.equals(f.input().getItemStack((short) 1)),
            "an Inventory Module aimed at slot 2 keeps its choice even when fed from the north");
        f.setEnergy(50_000);
    }

    private void charge() {
        var f = forge();
        var trays = f.input();
        var silicon = new ItemStack(SILICON);
        var carbon = new ItemStack("Circuitry_Carbon_Fibre");
        var top = port(FORGE, UP);
        test.expect(f.inputMode() == InputMode.AUTO && port(FORGE, EAST) == null
                && top.canInsertAll(List.of(silicon, silicon, carbon)) && trays.isEmpty(),
            "the Forge defaults to automatic matching through the original upper port");
        f.cycleInputMode();
        var east = port(FORGE, EAST);
        test.expect(f.inputMode() == InputMode.ORDERED && top.canExtract() && east.canInsert()
                && east.insert(silicon.withQuantity(5), false) == 5
                && !f.balance() && amounts(trays, 0, 5, 0),
            "Ordered keeps repeated ingredients in the first matching tray until full");
        f.cycleInputMode();
        var cold = AtomicForge.CODEC.decode(AtomicForge.CODEC.encode(f, new ExtraInfo()), new ExtraInfo());
        test.expect(!f.balance() && !cold.balance() && amounts(cold.input(), 0, 5, 0) && amounts(trays, 0, 5, 0)
                && east.insert(silicon, false) == 1 && !f.balance() && amounts(trays, 0, 5, 1)
                && east.insert(silicon.withQuantity(5), false) == 5 && amounts(trays, 0, 6, 5),
            "Even balances new deliveries without moving existing stock on a click, a reload or the next tick");
        trays.clear();
        f.cycleInputMode();
        var steel = new ItemStack("Circuitry_Ingot_Starsteel");
        test.expect(f.select(6) && port(FORGE, NORTH).insert(steel, true) == 0
                && port(FORGE, NORTH).insert(steel, false) == 0 && f.selected() == 6 && trays.isEmpty()
                && port(FORGE, SOUTH).insert(steel, false) == 1 && amounts(trays, 0, 0, 1),
            "Starsteel on the wrong face cannot redirect a selected Prism Array into a Superconductor");
        trays.clear();
        test.expect(f.select(0), "return the empty Forge to wafers");
        var dust = new ItemStack("Circuitry_Crystal_Copper");
        test.expect(port(FORGE, EAST).insert(silicon, false) == 1 && port(FORGE, NORTH).insert(dust, false) == 0
                && f.selected() == 0 && amounts(trays, 0, 1, 0),
            "Sided never reassigns silicon from a fixed tray to make room for a different recipe");
        trays.clear();
        test.expect(port(FORGE, NORTH).insert(dust, false) == 1 && f.recipe().id().equals("Dust_Copper")
                && port(FORGE, null).insert(silicon, false) == 1 && amounts(trays, 1, 0, 1),
            "a compatible first delivery can select a recipe and an unsided request can still reach its third tray");
        trays.clear();
        test.expect(f.select(0), "reset the Forge after routing a dust recipe");
        test.expect(f.inputMode() == InputMode.SIDED && !top.canExtract() && !port(FORGE, DOWN).canInsert()
                && east.insert(carbon, false) == 0 && port(FORGE, NORTH).insert(silicon, false) == 0
                && port(FORGE, SOUTH).insert(silicon.withQuantity(4), false) == 4
                && !f.balance() && amounts(trays, 0, 0, 4)
                && east.insert(silicon, false) == 1 && port(FORGE, WEST).insert(carbon, false) == 1
                && amounts(trays, 1, 1, 4) && f.fluidPort(NORTH).insert("Water", 125, false) == 125,
            "Sided rejects a wrong Forge tray, wraps west to tray 1 and does not rebalance the delivery");
        f.setEnergy(f.cost());
    }

    private void hot() {
        for (int dx : new int[]{BENCH, CAST}) {
            var m = machine(dx);
            float paid = m.progressShare();
            m.cycleInputMode();
            test.expect(paid > 0 && m.progressShare() == paid && m.inputMode() == InputMode.ORDERED,
                "switching a working " + (dx == BENCH ? "Assembler" : "Foundry") + " retains the paid cycle");
            m.cycleInputMode();
            m.cycleInputMode();
        }
        var f = forge();
        var east = port(FORGE, EAST);
        float paid = f.progressShare();
        var saved = AtomicForge.CODEC.encode(f, new ExtraInfo()).asDocument();
        var copy = AtomicForge.CODEC.decode(saved, new ExtraInfo());
        saved.remove("InputMode");
        var legacy = AtomicForge.CODEC.decode(saved, new ExtraInfo());
        test.expect(paid > 0 && copy.inputMode() == InputMode.SIDED && legacy.inputMode() == InputMode.AUTO
                && copy.clone().inputMode() == InputMode.SIDED && amounts(copy.input(), 1, 1, 4)
                && copy.progressShare() == paid && copy.getAmount() == f.getAmount(),
            "a hot Forge saves its sided trays and heat, while earlier saves keep automatic matching");
        f.cycleInputMode();
        test.expect(f.busy() && !east.canInsert() && !east.canExtract() && east.insert(new ItemStack(SILICON), false) == 0
                && !f.select(1) && port(FORGE, UP).insert(new ItemStack("Circuitry_Crystal_Copper"), false) == 0
                && f.progressShare() == paid && !f.balance(),
            "Auto closes cached horizontal Forge ports without allowing heat transfer or rebalancing stock");
        for (int n = 0; n < 3; n++) f.cycleInputMode();
    }

    private void finish() {
        for (int dx : new int[]{BENCH, CAST, FORGE}) {
            String product = dx == BENCH ? "Circuitry_Heating_Coil" : dx == CAST ? "Circuitry_Ingot_Rose_Gold"
                : "Circuitry_Silicon_Wafer";
            var wanted = new ItemStack(product, dx == FORGE ? 1 : 2);
            var top = port(dx, UP);
            var bottom = port(dx, DOWN);
            test.expect(top.extract(8, s -> true, false) == null
                    && wanted.equals(port(dx, SOUTH).extract(8, s -> true, true))
                    && wanted.equals(port(dx, null).extract(8, s -> true, true))
                    && wanted.equals(bottom.extract(8, s -> true, false)) && bottom.extract(8, s -> true, true) == null,
                "Sided offers only finished " + product + " through sides and below, never through the top");
        }
        test.expect(machine(BENCH).getAmount() == 50_000 - 24 * 128 && machine(BENCH).input().isEmpty()
                && machine(CAST).getAmount() == 50_000 - 64 * 128 && machine(CAST).input().isEmpty()
                && forge().getAmount() == 0 && forge().water() == 0 && amounts(forge().input(), 0, 0, 3),
            "all three recipes consume exactly one paid batch with no hidden tray movement");
    }

    int screens(int start, PretendPlayer visitor) {
        int next = start;
        for (int dx : new int[]{BENCH, CAST, FORGE}) {
            var pos = new Vector3i(x + dx, y, z);
            test.step(next, () -> {
                visitor.stand(pos.x + .5, y, z + 2.5);
                visitor.open(dx == BENCH ? WorkshopPage.assembler(visitor.ref(), world, pos)
                    : dx == CAST ? WorkshopPage.foundry(visitor.ref(), world, pos) : ForgePage.open(visitor.ref(), world, pos));
            });
            var cycle = dx == FORGE ? List.of("Sided", "Auto", "Ordered", "Even", "Sided")
                : List.of("Sided", "Ordered", "Even", "Sided");
            for (int n = 0; n < cycle.size(); n++) {
                var label = cycle.get(n);
                boolean last = n + 1 == cycle.size();
                next += 6;
                test.step(next, () -> {
                    var mode = dx == FORGE ? forge().inputMode() : machine(dx).inputMode();
                    test.expect(visitor.hasPage() && visitor.text("InputModeText").equals("Input · " + label)
                            && mode.name().equalsIgnoreCase(label),
                        "controller menu at " + pos.x + " displays the active " + label + " setting");
                    visitor.click(last ? BlockScreen.CLOSE : "InputMode");
                });
            }
            next += 6;
        }
        return next;
    }
}
