package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Each style is a real pipe with its own booster, initially feeding a physically full target. */
record PipeFlowTests(SelfTest test, World world, int x, int y, int z) {
    int schedule() {
        int rate = world.getTps();
        int loaded = 15 + rate;
        exactBatches(x + 3, z + 19, loaded, rate);
        filterLoop(x + 3, z + 24, loaded);
        directFunnel(x + 7, z + 24, loaded, rate);
        for (String type : List.of("Item", "Fluid")) {
            int column = type.equals("Item") ? 3 : 14;
            int row = z + 3;
            for (String style : List.of(type + "_Pipe", "Framed_" + type + "_Pipe", type + "_Pipe_Duct")) {
                Run run = new Run(x + column, row, style, type.equals("Fluid"));
                test.step(2, run::place);
                test.step(loaded, run::fill);
                int open = loaded + 2 * rate;
                test.step(open, run::open);
                for (int i = 1; i <= 2 * rate; i++) {
                    int tick = i;
                    test.step(open + tick, () -> run.sample(tick));
                }
                test.step(open + 2 * rate + 1, run::verify);
                row += 4;
            }
        }
        int a = x + 14, b = z + 21;
        test.step(2, () -> test.place(a, y, b, "Circuitry_Drone_Station", UP));
        test.step(11, () -> {
            for (var part : Assemblies.of(world).missing(a, y, b)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        });
        int ready = 7 * rate + 20;
        test.step(ready, () -> {
            test.expect(Assemblies.isReady(world, a, y, b)
                && Blocks.place(world, a, y - 1, b, "Circuitry_Fluid_Module", ModulePlacement.rotation(UP)),
                "mount a Fluid Module below a Drone Station with its default face rules");
            test.place(a, y, b + 1, "Circuitry_Fluid_Pipe", UP);
            test.place(a, y, b + 2, FluidTank.BLOCK, UP);
        });
        test.step(ready + 12, () -> {
            var ports = FluidLookup.findAll(world, a, y, b, SOUTH);
            var first = FluidLookup.find(world, a, y, b, SOUTH);
            test.expect(ports.size() == 2 && ports.getFirst().canExtract() && ports.getLast().canInsert()
                    && first != null && first.canInsert() && first.canExtract(),
                "a single hose on the shared side can reach both the Take outlet and Send inlet");
            test.expect(tank(a, b + 2).insert("Water", 743, false) == 743
                    && "circuitry.fluidRouting.pull".equals(click(a, b + 1, SOUTH)),
                "feed a short final dose from the side into a split-face station");
        });
        int sent = ready + 12 + 2 * rate;
        test.step(sent, () -> {
            var pad = Transmission.at(world, a, y, b);
            test.expect(pad.sendTank().amount() == 743 && pad.takeTank().amount() == 0 && tank(a, b + 2).amount() == 0,
                "a pipe reaches the second tank without touching the first");
            test.expect("circuitry.routing.closed".equals(click(a, b + 1, SOUTH))
                    && "circuitry.fluidRouting.deliver".equals(click(a, b + 1, SOUTH))
                    && "circuitry.fluidRouting.pull".equals(click(a, b + 1, NORTH))
                    && tank(a, b + 2).amount() == 0 && pad.sendTank().amount() == 743,
                "reverse the actual pipe before withdrawing the module");
            test.place(a, y - 1, b, "air", UP);
        });
        test.step(sent + 2 * rate, () -> {
            var pad = Transmission.at(world, a, y, b);
            var returned = tank(a, b + 2);
            test.expect(!pad.fluidEnabled() && pad.sendTank().amount() == 0 && returned.amount() == 743
                    && "Water".equals(returned.fluid()), "removing the module releases undelivered liquid to a pulling pipe");
        });
        return sent + 2 * rate + 5;
    }

    private String click(int a, int b, Direction side) {
        return PipeInteraction.adjust(world, a, y, b, new BlockHit(side, .45 * side.dx, .45 * side.dy, .45 * side.dz));
    }

    private FluidPort tank(int a, int b) { return FluidLookup.find(world, a, y, b, null); }

    private ItemContainer stock(int a, int b) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, a, y, b).getItemContainer();
    }

    private int count(int a, int b) {
        return Containers.stacks(stock(a, b)).stream().mapToInt(ItemStack::getQuantity).sum();
    }

    private void directFunnel(int a, int b, int ready, int rate) {
        var cargo = new ItemStack("Ingredient_Stick", 9);
        test.step(2, () -> {
            test.place(a, y, b, "Furniture_Crude_Chest_Small", UP);
            test.place(a + 1, y, b, "Circuitry_Item_Pipe", UP);
            test.place(a + 3, y, b, "Furniture_Crude_Chest_Small", UP);
            test.expect(Blocks.place(world, a + 2, y, b, "Kinetic_Funnel", GatePlacement.towards(EAST)),
                "connect an ordinary item pipe directly to a collecting funnel");
        });
        test.step(ready, () -> {
            var inlet = ItemLookup.find(world, a + 2, y, b, WEST);
            test.expect(inlet.canInsert() && inlet.storageBase(BlockPos.pack(a + 2, y, b)) == BlockPos.pack(a + 3, y, b)
                    && inlet.insert(cargo, true) == 9 && count(a + 3, b) == 0,
                "probing a direct funnel resolves its actual chest without depositing");
            stock(a, b).addItemStack(cargo);
            test.expect(click(a + 1, b, WEST).endsWith(".pull"), "start two ordinary pulls into a direct funnel");
        });
        test.step(ready + 2 * rate, () -> test.expect(count(a, b) == 0 && count(a + 3, b) == 9,
            "ordinary pipe deliveries into a direct funnel arrive exactly once"));
    }

    private void filterLoop(int a, int b, int ready) {
        test.step(2, () -> {
            test.place(a, y, b, "Circuitry_Item_Filter", EAST);
            test.place(a + 1, y, b + 1, "Circuitry_Item_Filter", WEST);
            test.expect(Blocks.place(world, a + 1, y, b, "Kinetic_Funnel", GatePlacement.towards(SOUTH))
                    && Blocks.place(world, a, y, b + 1, "Kinetic_Funnel", GatePlacement.towards(NORTH)),
                "close a loop through alternating filters and collecting funnels");
        });
        var cargo = new ItemStack("Ingredient_Stick", 3);
        test.step(ready, () -> {
            ItemFilter.at(world, a, y, b).remember(cargo);
            ItemFilter.at(world, a + 1, y, b + 1).remember(cargo);
            var through = ItemLookup.find(world, a, y, b, WEST);
            through.storageBase(BlockPos.pack(a, y, b));
            test.expect(!through.canInsert() && through.insert(cargo, true) == 0 && through.insert(cargo, false) == 0,
                "a filter and funnel loop terminates both inventory discovery and delivery");
            test.place(a, y, b + 1, "Furniture_Crude_Chest_Small", UP);
        });
        test.step(ready + 5, () -> {
            var through = ItemLookup.find(world, a, y, b, WEST);
            test.expect(through.storageBase(BlockPos.pack(a, y, b)) == BlockPos.pack(a, y, b + 1)
                    && through.canInsert() && through.insert(cargo, false) == 3 && count(a, b + 1) == 3,
                "opening the loop onto a real inventory restores one exact delivery");
        });
    }

    /** A short stack of the same item precedes two complete lots. Only the latter may be pulled. */
    private void exactBatches(int a, int b, int ready, int rate) {
        var sticks = new ItemStack("Ingredient_Stick", 24);
        test.step(2, () -> {
            test.place(a, y, b, "Furniture_Crude_Chest_Small", UP);
            test.place(a + 1, y, b, "Circuitry_Item_Pipe", UP);
            test.place(a + 1, y + 1, b, "Circuitry_Pipe_Booster", DOWN);
            test.place(a + 2, y, b, "Circuitry_Item_Filter", EAST);
            test.place(a + 4, y, b, "Furniture_Crude_Chest_Small", UP);
            test.expect(Blocks.place(world, a + 3, y, b, "Kinetic_Filtered_Funnel", GatePlacement.towards(EAST)),
                "mount an exact batch funnel behind the pipe filter");
        });
        test.step(ready, () -> {
            var gate = BeltGate.at(world, a + 3, y, b);
            gate.flow(BeltGate.Flow.COLLECT);
            gate.amount(12);
            if (!gate.exact()) gate.toggleExact();
            ItemFilter.at(world, a + 2, y, b).remember(sticks);
            var through = ItemLookup.find(world, a + 2, y, b, WEST);
            test.expect(through.minimumInsert() == 12 && through.insert(sticks, true) == 12
                    && through.insert(sticks.withQuantity(11), true) == 0 && count(a + 4, b) == 0,
                "a filtered funnel advertises an exact lot and rejects short previews");
            try (var denied = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.USE
                    && c.x() == a + 4 && c.y() == y && c.z() == b
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                int preview = through.insert(sticks, true);
                int sent = through.insert(sticks, false);
                test.expect(!through.canInsert() && preview == 0 && sent == 0 && count(a + 4, b) == 0,
                    "a live filter checks the inventory behind the funnel before allowing a delivery");
                stock(a + 4, b).clear();
            }
            stock(a, b).setItemStackForSlot((short) 0, sticks.withQuantity(5));
            stock(a, b).setItemStackForSlot((short) 1, sticks);
            test.expect(EnergyLookup.find(world, a + 1, y + 1, b, UP).insert(31, false) == 31
                    && click(a + 1, b, WEST).endsWith(".pull"), "set up one underpowered exact batch route");
        });
        test.step(ready + 2 * rate, () -> {
            var unit = EnergyLookup.find(world, a + 1, y + 1, b, UP);
            test.expect(unit.getAmount() == 31 && count(a, b) == 29 && count(a + 4, b) == 0,
                "eight ordinary items cannot meet a twelve-item minimum");
            unit.insert(1, false);
        });
        test.step(ready + 4 * rate, () -> {
            var unit = EnergyLookup.find(world, a + 1, y + 1, b, UP);
            test.expect(unit.getAmount() == 0 && count(a, b) == 5 && count(a + 4, b) == 24
                    && sticks.withQuantity(5).equals(stock(a, b).getItemStack((short) 0)),
                "a single paid pull skips the short slot and delivers two exact lots through a filter");
            BeltGate.at(world, a + 3, y, b).amount(5);
        });
        test.step(ready + 6 * rate, () -> test.expect(count(a, b) == 0 && count(a + 4, b) == 29,
            "lowering the lot to five lets ordinary pipes recover the remainder after power loss"));
    }

    private final class Run {
        private final int a, b;
        private final String style;
        private final boolean fluid;
        private final List<Integer> moves = new ArrayList<>(), when = new ArrayList<>();
        private int previous;
        Run(int a, int b, String style, boolean fluid) {
            this.a = a;
            this.b = b;
            this.style = style;
            this.fluid = fluid;
        }

        void place() {
            String store = fluid ? FluidTank.BLOCK : "Furniture_Crude_Chest_Small";
            test.place(a, y, b, store, UP);
            test.place(a + 1, y, b, "Circuitry_" + style, UP);
            test.place(a + 2, y, b, store, UP);
            test.place(a + 1, y + 1, b, "Circuitry_Pipe_Booster", DOWN);
        }

        private long energy() { return EnergyLookup.find(world, a + 1, y + 1, b, UP).getAmount(); }

        private ItemContainer chest(int dx) {
            return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, a + dx, y, b).getItemContainer();
        }

        private int quantity(int dx) {
            return fluid ? tank(a + dx, b).amount()
                : Containers.stacks(chest(dx)).stream().mapToInt(ItemStack::getQuantity).sum();
        }

        void fill() {
            if (fluid) {
                var out = tank(a + 2, b);
                test.expect(tank(a, b).insert("Water", 101_000, false) == 101_000
                    && out.insert("Water", out.capacity(), false) == out.capacity(), style + " fill liquid target");
            } else {
                var stone = new ItemStack("Rock_Stone");
                var full = stone.withQuantity(stone.getItem().getMaxStack());
                for (short i = 0; i < chest(2).getCapacity(); i++) chest(2).setItemStackForSlot(i, full);
                var port = ItemLookup.find(world, a, y, b, EAST);
                for (int i = 0; i < 3; i++) {
                    test.expect(port.insert(new ItemStack("Ingredient_Stick", 48), false) == 48, style + " queue items");
                }
            }
            test.expect(EnergyLookup.find(world, a + 1, y + 1, b, UP).insert(95, false) == 95
                && click(a + 1, b, WEST).endsWith(".pull"), style + " configure two boosted pulls plus 31 spare E");
        }

        void open() {
            test.expect(energy() == 95 && quantity(0) == (fluid ? 101_000 : 144), style + " blocked target spends nothing");
            if (fluid) tank(a + 2, b).extract("Water", FluidTank.CAPACITY, false);
            else chest(2).clear();
        }

        void sample(int tick) {
            int current = quantity(2);
            if (current == previous) return;
            moves.add(current - previous);
            when.add(tick);
            previous = current;
        }

        void verify() {
            List<Integer> expected = fluid ? List.of(50_000, 50_000, 500, 500) : List.of(64, 64, 8, 8);
            int rate = world.getTps();
            int period = fluid ? 3 : 5;
            test.expect(moves.equals(expected) && energy() == 31 && quantity(0) == 0 && previous == (fluid ? 101_000 : 144),
                style + " two powered batches, two ordinary batches and no loss, moved " + moves + " with " + energy() + " E left");
            test.expect(when.size() == 4 && when.get(1) - when.get(0) <= Math.ceilDiv(rate, 20)
                    && Math.abs((when.get(3) - when.get(2)) * 20 - period * rate) < 20,
                style + " accelerated and normal intervals at " + rate + " TPS, observed " + when);
        }
    }
}
