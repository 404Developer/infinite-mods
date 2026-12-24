package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.InputMode;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.RefineryChamber;
import com.hytaleinfinite.circuitry.machine.SplicerRack;
import com.hytaleinfinite.circuitry.ui.ForgePage;
import com.hytaleinfinite.circuitry.ui.GeneratorPage;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import java.util.function.BooleanSupplier;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.NORTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A live connection belongs to the hardware a player or a pipe actually reached. */
final class MachineInterfaceTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final PhysicalPageTests physical;
    private FluidPort lower, upper;
    private FluidProcessor original;

    MachineInterfaceTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        physical = new PhysicalPageTests(test, world, x + 3, y, z + 9);
    }

    private void assemble(int a, int b, int c) {
        for (var cell : Assemblies.of(world).missing(a, b, c)) {
            test.place(BlockPos.x(cell.pos()), BlockPos.y(cell.pos()), BlockPos.z(cell.pos()), cell.part(), UP);
        }
    }

    int schedule() {
        physical.schedule();
        new FilteredWithdrawalTests(test, world, x, y + 15, z).schedule();
        int blast = new RefineryBlastTests(test, world, x + 12, y + 46, z + 12).schedule();
        new GaugeReservationTests(test, world, x + 12, y, z + 9).schedule(24 + 7 * world.getTps());
        test.step(0, () -> {
            for (int dy = 4; dy >= 0; dy--) for (int dx = -2; dx <= 21; dx++) for (int dz = -2; dz <= 12; dz++) {
                if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz)))
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
            }
        });
        test.step(4, () -> {
            test.place(x + 12, y, z, PoweredMachine.ASSEMBLER, UP);
            test.place(x + 18, y, z, AtomicForges.ID, UP);
            test.place(x + 9, y, z + 6, GeneratorPage.ID, UP);
            test.place(x, y, z + 9, PoweredMachine.SPLICER, UP);
            for (int a : new int[]{x, x + 6}) {
                test.place(a, y, z, FluidProcessors.REFINERY, UP);
                test.place(a, y + 2, z, FluidProcessors.CHAMBER, UP);
                test.place(a, y + 3, z, FluidProcessors.CHAMBER, UP);
            }
        });
        test.step(13, () -> {
            assemble(x + 12, y, z);
            assemble(x + 18, y, z);
            assemble(x + 9, y, z + 6);
            assemble(x, y, z + 9);
            for (int a : new int[]{x, x + 6}) {
                assemble(a, y, z);
                assemble(a, y + 2, z);
                assemble(a, y + 3, z);
            }
        });
        int start = 24 + 5 * world.getTps();
        test.step(start, this::sideChange);
        test.step(start, () -> {
            int b = z + 9;
            var rear = NORTH.toWorld(Blocks.rotation(world, x, y, b));
            var side = rear.opposite();
            String speed = "Circuitry_Speed_Module";
            test.expect(ModulePlacement.support(world, x + rear.dx, y, b + rear.dz, speed, side) == side
                    && Blocks.place(world, x + rear.dx, y, b + rear.dz, speed, ModulePlacement.rotation(side)),
                "install a single rear fitting for a controlled press");
        });
        test.step(start, () -> {
            original = FluidProcessors.at(world, x, y, z);
            lower = FluidLookup.find(world, x, y + 2, z, UP);
            upper = FluidLookup.find(world, x, y + 3, z, UP);
            test.expect(original != null && original.chambers() == 2 && lower != null && upper != null,
                "two live chamber outlets initially reach their assembled controller");
            test.place(x, y, z, "air", UP);
        });
        test.step(start + 7, () -> {
            test.expect(FluidProcessors.at(world, x, y + 3, z) == null
                    && lower != null && upper != null && lower.amount() == 0 && upper.amount() == 0,
                "a missing refinery isolates both chambers");
            test.place(x, y, z, FluidProcessors.REFINERY, UP);
        });
        test.step(start + 16, () -> {
            assemble(x, y, z);
            assemble(x, y + 2, z);
            assemble(x, y + 3, z);
        });
        test.step(start * 2, () -> {
            var p = FluidProcessors.at(world, x, y, z);
            if (!test.expect(p != null && p != original && p.chambers() == 2,
                    "the same chambers reconnect to a fresh controller · " + towerStatus())) return;
            test.expect(p.inlet().insert("CrudeOil", 1000, false) == 1000 && p.select("oil"),
                "the new tower takes a measured oil feed");
            p.setEnergy(50_000);
        });
        int stop = start * 2 + 3 * world.getTps();
        test.step(stop, () -> {
            var p = FluidProcessors.at(world, x, y, z);
            if (!test.expect(p != null && p.outlet(1).amount() == 250 && p.outlet(2).amount() == 250
                    && lower != null && upper != null, "the replacement refinery makes its own two light cuts · " + towerStatus())) return;
            test.expect(!lower.canExtract() && !upper.canExtract() && lower.capacity() == 0
                    && lower.amount() == 0 && lower.extract("Naphtha", 100, true) == 0
                    && upper.amount() == 0 && upper.extract("Diesel", 100, true) == 0,
                "disconnected chamber handles never advertise a new controller's liquid");
            int stale = lower.extract("Naphtha", 100, false) + upper.extract("Diesel", 100, false);
            test.expect(stale == 0, "a retained chamber connection cannot take fresh product after replacement");
            lower = FluidLookup.find(world, x, y + 2, z, UP);
            upper = FluidLookup.find(world, x, y + 3, z, UP);
            if (!test.expect(lower != null && upper != null && lower.extract("Naphtha", 500, false) == 250
                    && upper.extract("Diesel", 500, true) == 250, "a fresh connection draws each full cut once")) return;
            reload(x, y + 2, z, ChunkStore.REGISTRY.getData().getComponentType(RefineryChamber.ID));
        });
        test.step(stop + 12, () -> {
            test.expect(upper != null && !upper.canExtract() && upper.extract("Diesel", 250, false) == 0,
                "an upper outlet expires when only its lower chamber is reloaded");
            var current = FluidLookup.find(world, x, y + 3, z, UP);
            test.expect(current != null && current.extract("Diesel", 500, false) == 250 && current.amount() == 0,
                "fresh upper access after a chamber reload preserves the full Diesel fraction");
        });
        return Math.max(stop + 13, blast);
    }

    private String towerStatus() {
        var status = new java.util.StringJoiner(" / ");
        var p = FluidProcessors.at(world, x, y, z);
        status.add(p == null ? "controller absent" : "new=" + (p != original) + " decks=" + p.chambers() + " " + p.status());
        for (int level : new int[]{y, y + 2, y + 3}) {
            status.add(Blocks.type(world, x, level, z).getId() + " r" + Blocks.rotation(world, x, level, z).index()
                + (Assemblies.isReady(world, x, level, z) ? " ready" : " missing " + Assemblies.of(world).missing(x, level, z).size())
                + " connected=" + (p != null && FluidProcessors.at(world, x, level, z) == p));
        }
        return status.toString();
    }

    private void sideChange() {
        var bench = PoweredMachines.at(world, x + 12, y, z);
        var top = ItemLookup.find(world, x + 12, y, z, UP);
        var held = new ItemStack("Circuitry_Biomass", 2);
        bench.output().setItemStackForSlot((short) 0, held);
        for (int i = 0; i < 3 && bench.inputMode() != InputMode.EVEN; i++) bench.cycleInputMode();
        if (!test.expect(top != null && top.canExtract() && held.equals(top.extract(2, s -> true, true)),
                "an open assembler top offers its output before a side change")) return;
        var result = top.extract(2, s -> {
            bench.cycleInputMode();
            return true;
        }, false);
        test.expect(ItemStack.isEmpty(result) && bench.inputMode() == InputMode.SIDED && !top.canExtract()
                && held.equals(bench.output().getItemStack((short) 0)),
            "a filter cannot take stock through a face that just became input-only");

        var forge = AtomicForges.at(world, x + 18, y, z);
        forge.output().setItemStackForSlot((short) 0, held);
        forge.cycleInputMode();
        forge.cycleInputMode();
        var head = ItemLookup.find(world, x + 18, y, z, UP);
        if (!test.expect(head != null && head.canExtract() && held.equals(head.extract(2, s -> true, true)),
                "switching the Atomic Forge to Even opens its top output")) return;
        var attempt = head.extract(2, s -> {
            forge.cycleInputMode();
            return true;
        }, false);
        test.expect(ItemStack.isEmpty(attempt) && forge.inputMode() == InputMode.SIDED && !head.canExtract()
                && held.equals(forge.output().getItemStack((short) 0)),
            "a closing Atomic Forge face also rejects the already filtered transfer");
    }

    private <T extends Component<ChunkStore>> void reload(int a, int b, int c, ComponentType<ChunkStore, T> type) {
        var entity = BlockModule.getBlockEntity(world, a, b, c);
        var store = entity.getStore();
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var data = codec.encode(store.getComponent(entity, type), new ExtraInfo());
        store.replaceComponent(entity, type, codec.decode(data, new ExtraInfo()));
    }

    void visit(Runnable done) {
        var player = new PretendPlayer();
        player.join();
        test.when(player::hasJoined, 60 * world.getTps(), () -> {
            if (test.expect(player.hasJoined(), "a player joins the refinery connection tests")) use(player, done);
            else done.run();
        });
    }

    void use(PretendPlayer player, Runnable done) {
        int a = x + 6;
        var p = FluidProcessors.at(world, a, y, z);
        player.stand(a + .5, y + 1, z + 1.5);
        player.keepUp(true);
        player.open(ProcessingPage.refinery(player.ref(), world, new Vector3i(a, y + 3, z)));
        test.later(5, () -> player.click("Plans"));
        test.later(10, () -> player.click("Pipes"));
        test.later(16, () -> {
            test.expect(player.hasPage() && p.sharedPipes(), "an upper chamber can switch the connected tower's pipes");
            test.place(a, y + 2, z, "air", UP);
            player.click("Pipes");
        });
        test.later(24, () -> {
            test.expect(!player.hasPage() && p.sharedPipes() && p.chambers() == 0,
                "a gap closes the upper chamber screen without allowing another pipe switch");
            player.dismiss();
            test.later(3, () -> replacement(player, done));
        });
    }

    private void replacement(PretendPlayer player, Runnable done) {
        int a = x + 6;
        var pos = new Vector3i(a, y, z);
        var previous = FluidProcessors.at(world, a, y, z);
        player.open(ProcessingPage.refinery(player.ref(), world, pos));
        test.later(5, () -> player.click("Plans"));
        test.later(10, () -> {
            test.expect(player.hasPage() && previous.sharedPipes(), "the controller page stays usable below a detached chamber");
            reload(a, y, z, ChunkStore.REGISTRY.getData().getComponentType(FluidProcessor.ID));
            player.click("Pipes");
        });
        test.later(18, () -> {
            var current = FluidProcessors.at(world, a, y, z);
            test.expect(!player.hasPage() && previous != current && current != null && current.sharedPipes(),
                "the stale controller page cannot switch a reloaded refinery's pipe selection");
            player.dismiss();
            test.later(3, () -> workshop(player, done));
        });
    }

    private void workshop(PretendPlayer player, Runnable done) {
        int a = x + 12;
        var pos = new Vector3i(a, y, z);
        player.stand(a + .5, y + 1, z + 1.5);
        player.open(WorkshopPage.assembler(player.ref(), world, pos));
        test.later(5, () -> player.click("InputMode"));
        test.later(10, () -> {
            var bench = PoweredMachines.at(world, a, y, z);
            test.expect(player.hasPage() && bench.inputMode() == InputMode.ORDERED,
                "the live assembler switches its input order from the native screen");
            reload(a, y, z, ChunkStore.REGISTRY.getData().getComponentType(PoweredMachine.ID));
            player.click("InputMode");
        });
        test.later(19, () -> {
            var bench = PoweredMachines.at(world, a, y, z);
            test.expect(!player.hasPage() && bench.inputMode() == InputMode.ORDERED,
                "an older assembler screen cannot retune the reloaded component");
            player.dismiss();
            test.later(3, () -> claims(player, done));
        });
    }

    private void claims(PretendPlayer player, Runnable done) {
        var tower = FluidProcessors.at(world, x, y, z);
        boolean previous = tower.sharedPipes();
        player.stand(x + .5, y + 1, z + 1.5);
        player.open(ProcessingPage.refinery(player.ref(), world, new Vector3i(x, y + 3, z)));
        test.later(5, () -> player.click("Plans"));
        test.later(10, () -> revoke(player, x, y + 2, () -> player.click("Pipes"),
            () -> tower.sharedPipes() == previous, "a revoked middle chamber stops edits from the top",
            () -> workshopClaim(player, done)));
    }

    private void workshopClaim(PretendPlayer player, Runnable done) {
        int a = x + 12;
        var bench = PoweredMachines.at(world, a, y, z);
        var stock = bench.output().getItemStack((short) 0);
        player.stand(a + .5, y + 1, z + 1.5);
        player.open(WorkshopPage.assembler(player.ref(), world, new Vector3i(a, y, z)));
        test.later(5, () -> revoke(player, a, y, () -> player.click("Output", 0, false),
            () -> !ItemStack.isEmpty(stock) && stock.equals(bench.output().getItemStack((short) 0)),
            "a revoked assembler keeps its output through a grid click", () -> forgeClaim(player, done)));
    }

    private void forgeClaim(PretendPlayer player, Runnable done) {
        int a = x + 18;
        var forge = AtomicForges.at(world, a, y, z);
        var previous = forge.inputMode();
        player.stand(a + .5, y + 1, z + 1.5);
        player.open(ForgePage.open(player.ref(), world, new Vector3i(a, y, z)));
        test.later(5, () -> revoke(player, a, y, () -> player.click("InputMode"),
            () -> forge.inputMode() == previous, "a revoked forge ignores the routing control",
            () -> {
                var count = new int[1];
                var policy = deny(player, a, y, count);
                player.open(ForgePage.open(player.ref(), world, new Vector3i(a, y, z)));
                test.later(8, () -> {
                    policy.close();
                    test.expect(!player.hasPage() && count[0] == 1,
                        "an initial claim refusal closes the page once without a polling loop");
                    player.dismiss();
                    test.later(3, () -> generator(player, done));
                });
            }));
    }

    private MachinePermissions.Registration deny(PretendPlayer player, int a, int b, int[] count) {
        return MachinePermissions.register(contact -> {
            if (contact.world() != world || contact.x() != a || contact.y() != b || contact.z() != z
                    || contact.kind() != MachinePermissions.Kind.USE
                    || !player.ref().getUuid().equals(contact.builder())) return MachinePermissions.Decision.PASS;
            count[0]++;
            return MachinePermissions.Decision.DENY;
        });
    }

    private void revoke(PretendPlayer player, int a, int b, Runnable click, BooleanSupplier unchanged,
                        String name, Runnable done) {
        var count = new int[1];
        var policy = deny(player, a, b, count);
        test.later(5, () -> {
            test.expect(player.hasPage() && count[0] == 0, name + " · no claim polling while idle");
            click.run();
        });
        test.later(12, () -> {
            policy.close();
            test.expect(!player.hasPage() && unchanged.getAsBoolean() && count[0] == 1, name);
            player.dismiss();
            test.later(3, done);
        });
    }

    private void generator(PretendPlayer player, Runnable done) {
        int a = x + 9, b = z + 6;
        var device = Generators.at(world, a, y, b);
        player.stand(a + .5, y + 1, b + 1.5);
        var page = GeneratorPage.open(player.ref(), BlockModule.getBlockEntity(world, a, y, b));
        if (!test.expect(device != null && page != null, "the installed generator opens a fuel page")) {
            physical.visit(player, () -> rack(player, done));
            return;
        }
        player.open(page);
        test.later(5, () -> {
            reload(a, y, b, ChunkStore.REGISTRY.getData().getComponentType(Generator.ID));
            var next = Generators.at(world, a, y, b);
            next.setEnergy(next.getCapacity());
            next.fuel().setItemStackForSlot((short) 0, new ItemStack("Ingredient_Charcoal", 4));
            player.click("Fuel", 0, false);
        });
        test.later(12, () -> {
            var next = Generators.at(world, a, y, b);
            var stock = next.fuel().getItemStack((short) 0);
            test.expect(!player.hasPage() && next != device && !ItemStack.isEmpty(stock) && stock.getQuantity() == 4,
                "a reloaded generator keeps the fuel inaccessible to its earlier page");
            player.dismiss();
            test.later(3, () -> physical.visit(player, () -> rack(player, done)));
        });
    }

    private void rack(PretendPlayer player, Runnable done) {
        int b = z + 9;
        long base = BlockPos.pack(x, y, b);
        var press = PoweredMachines.at(world, x, y, b);
        var preview = SplicerRack.inspect(world, base, press);
        press.setEnergy(SplicerRack.COST);
        player.stand(x + .5, y + 1, b + 1.5);
        if (test.expect(preview != null && preview.count() == 1, "the Splicer sees the live rear fitting")) {
            var checks = new int[1];
            try (var registration = MachinePermissions.register(contact -> {
                if (contact.world() == world && contact.kind() == MachinePermissions.Kind.BREAK
                        && PoweredMachine.SPLICER.equals(contact.action()) && contact.y() == y && ++checks[0] == 2) {
                    // Substitute a decoded component at the last approval without changing block type or position.
                    reload(contact.x(), y, contact.z(), ChunkStore.REGISTRY.getData().getComponentType("CircuitryModule"));
                }
                return MachinePermissions.Decision.PASS;
            })) {
                test.expect(!SplicerRack.press(world, base, press, preview, player.ref()) && checks[0] == 2
                        && press.getAmount() == SplicerRack.COST && press.output().isEmpty(),
                    "a final fitting replacement cancels the stale press without payment or output");
            }
            var fresh = SplicerRack.inspect(world, base, press);
            test.expect(fresh != null && fresh.count() == 1 && SplicerRack.press(world, base, press, fresh, player.ref())
                    && press.getAmount() == 0 && !press.output().isEmpty(),
                "a fresh preview can spend that reserve exactly once on the loaded module");
        }
        done.run();
    }
}
