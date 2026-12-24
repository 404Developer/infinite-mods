package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Select shared liquid connections through Recipes. Old handles may never bypass a closed face. */
record ProcessingPipeTests(SelfTest test, World world, int x, int y, int z) {
    int schedule() {
        int rate = world.getTps(), ready = rate * 8 + 20;
        var types = List.of(FluidProcessors.REFINERY, FluidProcessors.TAINTED, FluidProcessors.CHILLER,
            PoweredMachine.CENTRIFUGE);
        var player = new PretendPlayer(262);
        for (int i = 0; i < types.size(); i++) {
            var id = types.get(i);
            int a = x + 4 + 7 * i;
            test.step(1, () -> {
                for (int dx = -2; dx <= 2; dx++) for (int dz = -3; dz <= 3; dz++) {
                    for (int h = y + 3; h >= y - 1; h--) {
                        if (!Blocks.isClear(Blocks.type(world, a + dx, h, z + dz))) test.place(a + dx, h, z + dz, "air", UP);
                    }
                }
            });
            test.step(4, () -> test.place(a, y, z, id, UP));
            test.step(11, () -> {
                for (var part : Assemblies.of(world).missing(a, y, z)) {
                    long pos = part.pos();
                    test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.part(), UP);
                }
            });
            if (i == 3) spinner(a, ready, rate);
            else if (SelfTest.productionScreens()) {
                new Station(a, id).run(player, ready + i * (rate * 3 + 45), rate);
            }
        }
        if (SelfTest.productionScreens()) {
            test.step(16, () -> {
                player.join();
                test.when(player::hasJoined, rate * 6, () -> player.keepUp(true));
            });
            return ready + 3 * (rate * 3 + 45);
        }
        return ready + rate * 8 + 25;
    }

    private static FluidPort matching(List<FluidPort> ports, boolean supply) {
        for (var port : ports) if (supply ? port.canInsert() : port.canExtract()) return port;
        return null;
    }

    private final class Station {
        final int a;
        final String id;
        FluidPort cached;
        Station(int a, String id) { this.a = a; this.id = id; }

        FluidProcessor block() { return FluidProcessors.at(world, a, y, z); }
        List<FluidPort> ports(Direction side) { return FluidLookup.findAll(world, a, y, z, side); }

        void run(PretendPlayer player, int start, int rate) {
            boolean cold = FluidProcessors.CHILLER.equals(id);
            test.step(start, () -> {
                if (!test.expect(player.hasJoined(), "open the liquid settings on " + id)) return;
                player.stand(a + .5, y + .1, z + 2.5);
                var at = new Vector3i(a, y, z);
                player.open(cold ? ProcessingPage.chiller(player.ref(), world, at)
                    : ProcessingPage.refinery(player.ref(), world, at));
                test.expect(ports(UP).size() == 1 && ports(UP).getFirst().canInsert()
                        && !ports(UP).getFirst().canExtract(), "default intake remains one-way on " + id);
            });
            test.step(start + 5, () -> player.click("Plans"));
            test.step(start + 10, () -> {
                test.expect(!player.text("PipesText").isEmpty(), "Recipes shows the liquid access control for " + id);
                player.click("Pipes");
            });
            test.step(start + 16, () -> {
                var p = block();
                var data = FluidProcessor.CODEC.encode(p, new ExtraInfo()).asDocument();
                var saved = FluidProcessor.CODEC.decode(data, new ExtraInfo());
                data.remove("SharedPipes");
                var legacy = FluidProcessor.CODEC.decode(data, new ExtraInfo());
                test.expect(matching(saved.fluidPorts(UP), false) != null && matching(p.clone().fluidPorts(UP), false) != null
                        && matching(legacy.fluidPorts(UP), false) == null,
                    "pipe mode survives new saves and copies without opening old installations " + id);
                String fluid = cold ? "Water" : "CrudeOil";
                test.expect(p.select(cold ? "ice" : "fractionate"), "choose a known single liquid pass on " + id);
                for (var side : Direction.ALL) {
                    var both = ports(side);
                    var supply = matching(both, true);
                    var take = matching(both, false);
                    test.expect(supply != null && take != null && supply.insert(fluid, 1, true) == 1
                            && supply.insert("Diesel", 1, true) == 0 && p.inlet().amount() == 0,
                        "two-way automation accepts only a matching liquid without spending it " + id + " " + side);
                }
                var inlet = matching(ports(DOWN), true);
                cached = matching(ports(UP), false);
                int dose = cold ? 1250 : 1000;
                test.expect(inlet != null && inlet.insert(fluid, dose, false) == dose,
                    "supply through a former product face " + id);
                p.setEnergy(500_000_000L);
            });
            test.step(start + 20, () -> {
                if (!cold) return;
                test.expect(cached != null && block().progressShare() > 0 && cached.extract("Water", 4000, true) == 250
                        && block().inlet().amount() == 1250 && cached.extract("Water", 4000, false) == 250
                        && cached.extract("Water", 1, false) == 0 && block().inlet().amount() == 1000,
                    "a Chiller can return surplus without withdrawing the paid cooling dose");
            });
            int end = start + rate * 3 + 24;
            test.step(end, () -> {
                if (!cold) {
                    var product = block().outlet(0);
                    int made = product.amount();
                    test.expect(cached != null && made > 0 && block().inlet().amount() == 0 && product.fluid().equals("HeavyOil")
                            && cached.extract("HeavyOil", 1, false) == 1 && product.amount() == made - 1,
                        "collect a paid fraction through a former inlet " + id);
                } else block().inlet().insert("Water", 500, false);
                player.click("Pipes");
            });
            test.step(end + 6, () -> {
                test.expect(cached != null && !cached.canExtract() && cached.extract(cold ? "Water" : "HeavyOil", 1, false) == 0
                        && matching(ports(UP), false) == null,
                    "returning to separate connections closes the old drain " + id);
                player.click(BlockScreen.CLOSE);
                if (!cold) {
                    var stale = FluidLookup.find(world, a, y, z, UP);
                    block().reverse(UP);
                    test.expect(stale != null && !stale.canInsert() && stale.insert("CrudeOil", 1, false) == 0
                            && matching(ports(UP), false) != null, "a wrench invalidates the old inlet " + id);
                }
            });
        }
    }

    private void spinner(int a, int ready, int rate) {
        test.step(ready - 10, () -> {
            test.place(a, y, z + 1, "Circuitry_Fluid_Pipe", UP);
            test.place(a, y, z + 2, FluidTank.BLOCK, UP);
        });
        test.step(ready, () -> {
            var store = FluidLookup.find(world, a, y, z + 2, NORTH);
            test.expect(store != null && store.insert("Water", 250, false) == 250
                    && "circuitry.fluidRouting.pull".equals(PipeInteraction.adjust(world, a, y, z + 1,
                        new BlockHit(SOUTH, 0, 0, .45))), "set an independent pulling pipe on the bare Centrifuge");
        });
        test.step(ready + rate, () -> {
            test.expect(matching(FluidLookup.findAll(world, a, y, z, SOUTH), true) == null
                    && FluidLookup.find(world, a, y, z + 2, NORTH).amount() == 250,
                "a bare Centrifuge cannot swallow piped ingredients");
            mount(a);
        });
        test.step(ready + rate * 2, () -> {
            var p = PoweredMachines.at(world, a, y, z);
            for (var side : Direction.ALL) {
                var ports = FluidLookup.findAll(world, a, y, z, side);
                var in = matching(ports, true);
                var out = matching(ports, false);
                test.expect(in != null && out != null && in != out && in.capacity() == 16_000 && out.capacity() == 16_000
                        && in.amount() == 250 && out.amount() == 0 && !in.canExtract() && !out.canInsert(),
                    "the body of a fitted Centrifuge exposes separate input and output on " + side);
            }
            var saved = matching(FluidLookup.findAll(world, a, y, z, NORTH), true);
            test.place(a - 1, y, z, "air", UP);
            test.expect(saved != null && !saved.canInsert() && saved.insert("Water", 1000, false) == 0
                    && p.feed(world, a, y, z).inlet().amount() == 250, "old body port closes immediately when the module moves");
        });
        test.step(ready + rate * 2 + 3, () -> mount(a));
        test.step(ready + rate * 2 + 8, () -> {
            var p = PoweredMachines.at(world, a, y, z);
            p.setEnergy(640);
            test.expect(p.port(UP).insert(new ItemStack("Circuitry_Biomass"), false) == 1, "deliver one biomass after refitting");
        });
        test.step(ready + rate * 3 + 8, () -> {
            var p = PoweredMachines.at(world, a, y, z);
            var out = matching(FluidLookup.findAll(world, a, y, z, SOUTH), false);
            test.expect(out != null && out.extract("Biofuel", 1000, false) == 100 && p.getAmount() == 0 && p.input().isEmpty()
                    && p.feed(world, a, y, z).inlet().amount() == 0, "same body side supplies exactly one paid Biofuel batch");
        });
        var cow = new MobContainer.Imprint("Cow", 2, 2, 3).item();
        test.step(ready + rate * 3 + 9, () -> {
            var p = PoweredMachines.at(world, a, y, z);
            var in = matching(FluidLookup.findAll(world, a, y, z, SOUTH), true);
            p.input().setItemStackForSlot((short) 0, cow, false);
            p.setEnergy(8000);
            test.expect(in != null && in.insert("SulfuricAcid", 1000, false) == 1000
                    && CabinGlueTests.reload(world, BlockPos.pack(a, y, z),
                        ChunkStore.REGISTRY.getData().getComponentType(PoweredMachine.ID), null),
                "restore a Centrifuge with a captured creature bypassing normal insertion");
        });
        test.step(ready + rate * 3 + 18, () -> {
            var p = PoweredMachines.at(world, a, y, z);
            test.expect(cow.equals(p.input().getItemStack((short) 0)) && p.progressShare() == 0
                    && p.getAmount() == 8000 && p.output().isEmpty() && p.feed(world, a, y, z).inlet().amount() == 1000,
                "a restored imprint cannot start a bath or pay with acid or energy");
            p.input().setItemStackForSlot((short) 0, new ItemStack(MobContainer.ITEM, 2));
        });
        test.step(ready + rate * 8 + 20, () -> {
            var p = PoweredMachines.at(world, a, y, z);
            test.expect(new ItemStack(MobContainer.ITEM).equals(p.input().getItemStack((short) 0))
                    && p.getAmount() == 1600 && new ItemStack("Circuitry_Power_Pack", 8).equals(p.output().getItemStack((short) 0))
                    && p.feed(world, a, y, z).inlet().amount() == 0, "one empty carrier and one bath make eight Power Packs");
        });
    }

    private void mount(int a) {
        test.expect(Blocks.place(world, a - 1, y, z, "Circuitry_Fluid_Module", ModulePlacement.rotation(EAST)),
            "install the Centrifuge plumbing from its back");
    }
}
