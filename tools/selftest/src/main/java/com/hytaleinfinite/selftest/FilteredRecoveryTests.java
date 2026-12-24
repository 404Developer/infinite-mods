package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.ItemSplitter;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import static com.hytaleinfinite.api.world.Direction.*;

/** The first positive filter in a live chain explicitly names the item a pipe should request. */
record FilteredRecoveryTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FILTER = "Circuitry_Item_Filter";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final ItemStack TOOL = new ItemStack(Equipment.DRILL.id());

    void schedule() {
        test.step(2, () -> {
            test.place(x, y, z, Batteries.HIGH_CAPACITY, UP);
            test.place(x + 1, y, z, FILTER, WEST);
            test.place(x + 2, y, z, FILTER, WEST);
            test.place(x + 3, y, z, "Circuitry_Item_Pipe", UP);
            test.place(x + 4, y, z, CHEST, UP);
            test.place(x, y, z + 4, CHEST, UP);
            test.place(x + 1, y, z + 4, FILTER, WEST);
        });
        test.step(20, this::setup);
        test.step(25, this::stale);
        test.step(26, this::reservations);
        int ready = 30 + world.getTps();
        test.step(ready, this::allow);
        test.step(ready + 2 * world.getTps(), this::delivered);
    }

    private ItemPort port(int dx, int dz) { return ItemLookup.find(world, x + dx, y, z + dz, EAST); }
    private ItemFilter filter(int dx) { return ItemFilter.at(world, x + dx, y, z); }

    private void setup() {
        var bank = port(0, 0);
        test.expect(bank.insert(TOOL, false) == 1 && bank.outputsOnly().extract(1, s -> true, true) == null,
            "the unfinished drill stays in a battery during ordinary automatic collection");
        var outer = filter(2);
        outer.configure(true, false, false);
        var inner = filter(1);
        inner.remember(TOOL);
        var chain = port(2, 0).outputsOnly();
        test.expect(TOOL.equals(chain.extract(1, s -> true, true))
                && chain.extract(1, s -> false, true) == null && inner.lastPass() == 0,
            "an inner positive allowlist targets the unfinished tool through a second filter");
        inner.toggleDirection();
        test.expect(chain.extract(1, s -> true, false) == null,
            "changing the last positive filter to input only prevents a held targeted pull");
        inner.toggleDirection();
        try (var veto = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.USE
            && c.x() == x && c.y() == y && c.z() == z ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            test.expect(chain.extract(1, s -> true, false) == null && port(2, 0).insert(TOOL, false) == 0,
                "a live permission change blocks a cached filter chain");
        }
        test.expect(chain.extract(1, s -> {
            inner.configure(true, false, false);
            return true;
        }, false) == null && TOOL.equals(bank.extract(1, s -> true, true)),
            "a filter changed during a callback cannot take the rejected stack");
        inner.samples().clear();
        test.expect("circuitry.routing.pull".equals(PipeInteraction.adjust(world, x + 3, y, z, new BlockHit(WEST, -.45, 0, 0))),
            "set a real item pipe to pull from the chain");
    }

    private void allow() {
        test.expect(TOOL.equals(port(0, 0).extract(1, s -> true, true))
                && port(4, 0).extract(1, s -> true, true) == null,
            "a deny list alone never opts automation into pulling ingredients");
        filter(1).configure(false, false, false);
        filter(1).remember(TOOL);
    }

    private void delivered() {
        var sink = port(4, 0);
        test.expect(TOOL.equals(sink.extract(1, s -> true, false)) && sink.extract(1, s -> true, true) == null
                && port(0, 0).extract(1, s -> true, true) == null && filter(1).lastPass() != 0,
            "the live pipe recovers the single explicitly requested drill, with no duplicate");
    }

    private void reservations() {
        var splitter = new ItemSplitter();
        var cargo = new ItemStack("Ingredient_Stick", 8);
        splitter.setOutput(EAST, true);
        splitter.setOutput(WEST, true);
        var east = splitter.port(EAST);
        var west = splitter.port(WEST);
        test.expect(splitter.port(UP).insert(cargo, false) == 8 && splitter.reserved(EAST) == 4
            && splitter.reserved(WEST) == 4, "reserve four items on each of two splitter outputs");
        var duplicate = east.extract(4, offered -> {
            test.expect(cargo.withQuantity(4).equals(east.extract(4, i -> true, false)),
                "a nested delivery takes a single east reservation");
            return true;
        }, false);
        test.expect(duplicate == null && splitter.count() == 4 && splitter.reserved(WEST) == 4
            && splitter.reserved(EAST) == 0 && cargo.withQuantity(4).equals(west.extract(4, i -> true, false)),
            "the outer request cannot spend an already consumed share and steal the other exit's reservation");
        var revised = new ItemSplitter();
        revised.port(UP).insert(cargo, false);
        var south = revised.port(SOUTH);
        test.expect(south.extract(1, offered -> {
                revised.setOutput(SOUTH, false);
                return true;
            }, false) == null && !revised.output(SOUTH) && revised.count() == 8 && !south.canExtract(),
            "reconfiguring a proposed exit during withdrawal cannot silently turn an input into an output");
        revised.setOutput(NORTH, true);
        var north = revised.port(NORTH);
        test.expect(north.extract(1, offered -> {
                revised.cycle();
                return true;
            }, false) == null && revised.mode() == ItemSplitter.Mode.OVERFLOW && revised.reserved(NORTH) == 8
                && cargo.equals(north.extract(8, i -> true, false)) && revised.count() == 0,
            "a mode change invalidates the previous request while preserving the new distribution");
    }

    private void stale() {
        var rule = ItemFilter.at(world, x + 1, y, z + 4);
        rule.configure(true, false, false);
        var through = port(1, 4);
        var direct = port(0, 4);
        test.expect(through.insert(TOOL, false) == 1 && through.extract(1, s -> {
            test.place(x + 1, y, z + 4, "air", UP);
            return true;
        }, false) == null && !through.canExtract() && TOOL.equals(direct.extract(1, s -> true, true)),
            "removing the mounted filter in a predicate invalidates its held connection");
        var replacement = new ItemStack("Ingredient_Bar_Iron", 3);
        test.expect(direct.extract(1, held -> {
            if (TOOL.equals(held)) {
                direct.extract(1, TOOL::equals, false);
                direct.insert(replacement, false);
                return true;
            }
            return false;
        }, false) == null && replacement.equals(direct.extract(3, s -> true, true)),
            "a stack exchanged inside a request is never removed or reported as the earlier item");
        test.place(x, y, z + 4, "air", UP);
        test.expect(!direct.canInsert() && !direct.canExtract() && direct.extract(1, s -> true, false) == null
            && direct.insert(TOOL, false) == 0, "removed native inventories cannot serve stale pipe handles");
    }
}
