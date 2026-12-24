package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.duct.IndustrialDucts;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.SteamBoiler;
import com.hytaleinfinite.circuitry.machine.SteamTurbine;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.TankPour;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.circuitry.ui.FuelGeneratorPage;
import com.hytaleinfinite.circuitry.ui.SteamTurbinePage;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** A shaft line, two closed pipes, a paired boiler installation and a refinery supplied with lava. */
record SteamTurbineTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String PIPE = "Circuitry_Fluid_Pipe";
    private static final String BATTERY = "Circuitry_Battery";
    private static final String LARGE = "Circuitry_Large_Generator";

    private record Build(int dx, int dz, String id, int frames, Direction axle) {
        Build(int dx, int dz) { this(dx, dz, SteamTurbines.TURBINE, 3, EAST); }
    }

    private static final List<Build> PLANS = List.of(
        new Build(3, 4), new Build(9, 4), new Build(10, 4), new Build(11, 4),
        new Build(12, 4, SteamTurbines.TURBINE, 3, WEST), new Build(19, 4),
        new Build(3, 10, CompactGenerators.LAVA, 1, EAST), new Build(6, 10),
        new Build(12, 10, CompactGenerators.BIO, 1, EAST), new Build(19, 12, LARGE, 17, EAST),
        new Build(7, 14, CompactGenerators.LAVA, 1, EAST),
        new Build(3, 17, FluidProcessors.REFINERY, 9, EAST), new Build(3, 20),
        new Build(16, 18, SteamTurbines.TURBINE, 3, SOUTH), new Build(16, 19, SteamTurbines.TURBINE, 3, SOUTH),
        new Build(11, 18, SteamTurbines.TURBINE, 3, NORTH), new Build(11, 19, SteamTurbines.TURBINE, 3, NORTH)
    );

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::place);
        test.step(10, this::assemble);
        test.step(20, this::fitting);
        test.step(140, this::mount);
        extendedBoilers();
        test.step(150, this::pipe);
        test.step(164, this::supply);
        test.step(165, this::pressure);
        test.step(179, this::saved);
        test.step(182, this::condensing);
        test.step(195, this::delivery);
        if ("layouts".equals(System.getProperty("infinite.test"))) controls();
        test.step(215, this::toggle);
        test.step(228, this::paused);
        test.step(242, this::toggle);
        test.step(258, this::split);
        test.step(259, () -> {
            test.expect(loose(10, 4) && looseFrame(10, 1, 3) && looseFrame(10, 2, 4)
                && !rotor(10, 4).working() && rotor(9, 4).chainSize() == 1 && rotor(11, 4).chainSize() == 1,
                "the turbine separates into its base and both surviving frames on the first tick");
        });
        test.step(272, this::isolated);
        test.step(282, () -> put(10, 2, 3, FRAME));
        test.step(284, () -> test.expect(Assembly.FIT.equals(Blocks.state(world, x + 10, y + 1, z + 4))
            && !Assemblies.isReady(world, x + 10, y + 1, z + 4) && fluid(10, 1, 4, SOUTH) == null,
            "replacing the rear frame starts a new fit without opening the steam inlet"));
        test.step(310, () -> put(19, 2, 12, "air"));
        test.step(308, () -> {
            var cached = fluid(19, 1, 9, UP);
            test.later(6, () -> test.expect(cached != null && !cached.canExtract()
                && cached.extract("Steam", 1, true) == 0, "a cached boiler valve seals with a broken generator"));
        });
        test.step(311, () -> test.expect(loose(19, 12) && looseFrame(19, 1, 10)
            && !boiler(19, 1, 9).attached(), "the generator and boiler separate as soon as the frame is missing"));
        test.step(325, this::repairGenerator);
        // Hold the inlet near capacity until the condensate tank is the limiting factor.
        int blocked = Math.max(485, 185 + 14 * world.getTps());
        for (int tick = 210; tick < blocked; tick += 30) {
            test.step(tick, () -> rotor(19, 4).steam().insert("Steam", 8000, false));
        }
        test.step(412, this::products);
        test.step(416, () -> put(19, 2, 9, "Circuitry_Fluid_Tank"));
        test.step(421, () -> {
            var tank = fluid(19, 2, 9, UP);
            test.expect(tank != null && tank.insert("Water", 123, false) == 123,
                "a gravity tank sits above the boiler exhaust");
        });
        test.step(431, () -> {
            var tank = fluid(19, 2, 9, UP);
            test.expect(tank != null && tank.amount() == 0 && boiler(19, 1, 9).water().amount() == 4027,
                "the full gravity delivery enters the second port without losing water to the steam outlet");
        });
        test.step(420, () -> pull(14, 2, 10, WEST));
        test.step(448, this::crossFeed);
        test.step(452, this::detach);
        test.step(454, () -> {
            jacket(19, 1, 13, NORTH);
            put(18, 1, 13, "Signals_Lever");
        });
        test.step(462, this::largePair);
        test.step(blocked, this::blocked);
        test.step(blocked + 28, this::drained);
        test.step(blocked + 32, this::brokenSupply);
        alternateTaps();
        timedShaft();
        return blocked + 58;
    }

    /** Connect a duct, pump and ordinary pipe to former inlet faces and recover actual condensate. */
    private void alternateTaps() {
        var fan = BlockPos.pack(x + 4, y + 1, z + 4);
        var before = new int[2];
        test.step(4, () -> put(19, 1, 18, PoweredMachine.CENTRIFUGE));
        test.step(10, () -> {
            for (var part : Assemblies.of(world).missing(x + 19, y + 1, z + 18)) {
                long p = part.pos();
                test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), UP);
            }
        });
        test.step(280, () -> test.expect(SteamTurbines.at(world, x + 17, y + 1, z + 18) == rotor(16, 18)
            && Blocks.place(world, x + 18, y + 1, z + 18, "Circuitry_Fluid_Module", ModulePlacement.rotation(EAST)),
            "a real Centrifuge intake touches the east frame of the south-facing turbine"));
        test.step(317, () -> {
            // The layouts visitor has exercised Condense again since the first two strokes.
            before[0] = rotor(12, 4).water().amount();
            before[1] = rotor(12, 4).steam().amount();
            test.expect(before[0] >= 71 && before[0] == (8_000 - before[1]) * 9 / 10,
                "all condensate is still present before opening the side pipe");
            test.place(x + 4, y + 1, z + 4, IndustrialDucts.FAN, EAST);
            test.place(x + 5, y + 1, z + 4, IndustrialDucts.SECTION, EAST);
            test.place(x + 6, y + 1, z + 4, IndustrialDucts.COVER, EAST);
            put(7, 1, 4, "Circuitry_Fluid_Tank");
            put(13, 1, 4, PIPE);
            put(14, 1, 4, "Circuitry_Fluid_Tank");
        });
        test.step(328, () -> {
            test.expect("FLUID".equals(IndustrialDucts.adjust(world, fan, UP, true, false))
                && "ALWAYS".equals(IndustrialDucts.adjust(world, fan, UP, false, false)),
                "a fluid duct reaches a lateral rotor valve");
            pull(13, 1, 4, WEST);
        });
        test.step(408, () -> {
            var pump = fluid(18, 1, 18, WEST);
            var pair = rotor(16, 18);
            int produced = (11_200 - pair.steam().amount()) * 9 / 10;
            test.expect(pump != null && pump.canInsert() && "Water".equals(pump.fluid()) && pump.amount() > 0
                && Math.abs(pump.amount() + pair.water().amount() - produced) <= 1,
                "a pump finds condensate through the frame's secondary valve and accounts for both rotors");
            var duct = fluid(7, 1, 4, WEST);
            var pipe = fluid(14, 1, 4, WEST);
            var t = rotor(3, 4);
            test.expect(duct != null && duct.amount() > 0 && "Water".equals(duct.fluid())
                && duct.amount() + t.water().amount() == (5600 - t.steam().amount()) * 9 / 10,
                "a duct drains the secondary valve without duplicating water or taking steam");
            test.expect(pipe != null && pipe.amount() == before[0] && "Water".equals(pipe.fluid())
                && rotor(12, 4).water().amount() == 0 && rotor(12, 4).steam().amount() == before[1],
                "a side pipe can select the water return without draining the steam supply, got "
                    + (pipe == null ? "no tank" : pipe.amount() + "/" + before[0]) + " mB");
        });
    }

    /** A north-facing shaft at constant pressure should make twenty strokes per second. */
    private void timedShaft() {
        int[] used = { 0 };
        test.step(305, () -> {
            var t = rotor(11, 18);
            t.setSingleTank(true);
            test.expect(t.chainSize() == 2 && reload(t).singleTank() && t.clone().singleTank(),
                "One tank survives both save and clone on a north-facing shaft");
        });
        test.step(308, () -> {
            var t = rotor(11, 19);
            test.expect(t.sharedChamber() && !t.singleTank() && t.steam().capacity() == 8000
                && t.steam().insert("Steam", 5600, false) == 5600,
                "a second rotor shares one 8000 mB pressure chamber through the opposite end");
        });
        for (int i = 1; i <= world.getTps(); i++) {
            test.step(308 + i, () -> {
                var t = rotor(11, 19);
                used[0] += t.steam().insert("Steam", 5600 - t.steam().amount(), false);
            });
        }
        test.step(308 + world.getTps(), () -> {
            var a = rotor(11, 18);
            var b = rotor(11, 19);
            test.expect(used[0] == 1120 && a.water().amount() == 1008 && a.getAmount() + b.getAmount() == 32_312
                && a.working() && b.working(),
                "at " + world.getTps() + " TPS two rotors at 70 percent convert 1120 mB/s to 1008 water and 32312 E");
        });
    }

    /** Drive both directions through the actual screen binding as well as testing the saved setting. */
    private void controls() {
        var visitor = new PretendPlayer(59);
        test.step(435, () -> handValves(visitor));
        test.step(211, () -> {
            visitor.join();
            test.when(visitor::hasJoined, 4 * world.getTps(), () -> {
                visitor.keepUp(true);
                visitor.stand(x + 12.5, y + 1, z + 5.5);
                test.later(8, () -> visitor.open(SteamTurbinePage.open(visitor.ref(), world,
                    new Vector3i(x + 12, y + 1, z + 4))));
                test.later(15, () -> {
                    test.expect(!rotor(12, 4).condense() && "Save steam".equals(visitor.text("Condense #Caption")),
                        "a player sees the selected steam policy on the live turbine");
                    visitor.click("Condense");
                });
                test.later(21, () -> {
                    test.expect(rotor(12, 4).condense() && !rotor(11, 4).condense()
                            && "Condense".equals(visitor.text("Condense #Caption")),
                        "clicking Condense changes only the addressed rotor and refreshes the caption");
                    visitor.click("Condense");
                });
                test.later(27, () -> {
                    test.expect(!rotor(12, 4).condense() && "Save steam".equals(visitor.text("Condense #Caption")),
                        "a second click returns the same rotor to Save steam");
                    visitor.click("Pressure");
                });
                test.later(33, () -> {
                    test.expect(rotor(12, 4).singleTank() && !rotor(11, 4).sharedChamber()
                        && "One tank".equals(visitor.text("Pressure #Caption")),
                        "clicking One tank changes only this shaft and refreshes the caption");
                    visitor.click("Pressure");
                });
                test.later(39, () -> {
                    test.expect(!rotor(12, 4).singleTank() && "Pooled".equals(visitor.text("Pressure #Caption")),
                        "a second pressure click restores pooled storage");
                    test.expect("Keep water".equals(visitor.text("WaterPolicy #Caption")),
                        "the default full return policy is visible");
                    visitor.click("WaterPolicy");
                });
                test.later(45, () -> {
                    test.expect("Vent extra".equals(visitor.text("WaterPolicy #Caption")),
                        "the water policy has a separate control from surplus power");
                    visitor.click("WaterPolicy");
                });
                test.later(51, () -> {
                    test.expect("Keep water".equals(visitor.text("WaterPolicy #Caption")),
                        "the water policy returns to the conservative default");
                    int[] checks = { 0 };
                    var guard = MachinePermissions.register(contact -> {
                        if (contact.world() != world || contact.x() != x + 12 || contact.y() != y + 1 || contact.z() != z + 4
                            || contact.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
                        if (visitor.ref().getUuid().equals(contact.builder())) checks[0]++;
                        return MachinePermissions.Decision.DENY;
                    });
                    visitor.click("Pressure");
                    visitor.click("WaterPolicy");
                    test.later(6, () -> {
                        guard.close();
                        test.expect(checks[0] > 0 && !rotor(12, 4).singleTank() && "Pooled".equals(visitor.text("Pressure #Caption")),
                            "a claim revocation on an open turbine page prevents changing shaft pressure");
                        test.expect("Keep water".equals(visitor.text("WaterPolicy #Caption")),
                            "the same revocation prevents venting water");
                        visitor.click(BlockScreen.CLOSE);
                        test.later(6, () -> lavaControls(visitor));
                    });
                });
            });
        });
    }

    private void handValves(PretendPlayer visitor) {
        visitor.stand(x + 12.5, y + 1, z + 18.5);
        var ref = visitor.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var hand = bar.getInventory();
        short slot = bar.getActiveSlot();
        var empty = new ItemStack(PortableTank.SMALL);
        hand.setItemStackForSlot(slot, empty, false);
        var frame = new Vector3i(x + 11, y + 2, z + 18);
        var rotor = rotor(11, 18);
        int before = rotor.water().amount();
        int[] checks = { 0 };
        try (var policy = MachinePermissions.register(contact -> {
            if (contact.world() != world || contact.x() != frame.x || contact.y() != y + 1 || contact.z() != frame.z
                    || contact.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            if (visitor.ref().getUuid().equals(contact.builder()) && empty.equals(contact.hand())) checks[0]++;
            return MachinePermissions.Decision.DENY;
        })) {
            test.expect(before > 0 && !TankPour.transfer(world, ref, frame, EAST, false)
                && checks[0] > 0 && empty.equals(hand.getItemStack(slot)) && rotor.water().amount() == before,
                "a refused controller keeps the water and the player's tank empty at its frame");
        }
        test.expect(TankPour.transfer(world, ref, frame, EAST, false) && rotor.water().amount() == 0
            && PortableTank.unpack(hand.getItemStack(slot)).amount() == before
            && "Water".equals(PortableTank.unpack(hand.getItemStack(slot)).fluid()),
            "a portable tank finds the water return through a turbine frame's steam face");
        visitor.stand(x + 18.5, y + 1, z + 8.5);
        var water = boiler(19, 1, 9).water();
        int original = water.amount();
        int amount = Math.min(before, water.capacity() - original);
        test.expect(amount > 0 && TankPour.transfer(world, ref, new Vector3i(x + 19, y + 1, z + 9), NORTH, true)
            && water.amount() == original + amount && PortableTank.unpack(hand.getItemStack(slot)).amount() == before - amount,
            "pouring through an outward steam face credits the water jacket and leaves any remainder in hand");
    }

    private void lavaControls(PretendPlayer visitor) {
        visitor.stand(x + 2.5, y + 1, z + 10.5);
        test.later(8, () -> visitor.open(FuelGeneratorPage.openLava(visitor.ref(), world,
            new Vector3i(x + 3, y + 1, z + 10))));
        test.later(15, () -> {
            test.expect("Fill only".equals(visitor.text("FuelValve #Caption"))
                && !fluid(3, 1, 10, NORTH).canExtract(), "a new Lava Generator protects queued fuel");
            visitor.click("FuelValve");
        });
        test.later(21, () -> {
            var valve = fluid(3, 1, 10, NORTH);
            var g = CompactGenerators.at(world, x + 3, y + 1, z + 10);
            double burning = g.burning();
            test.expect("Fill + drain".equals(visitor.text("FuelValve #Caption"))
                && valve.canExtract() && valve.insert("Lava", 1, false) == 1
                && valve.extract("Lava", 5, true) == 1 && valve.extract("Lava", 1, false) == 1
                && valve.extract("Lava", 1, false) == 0 && burning == g.burning(),
                "the open valve gives back only waiting fuel");
            var doc = CompactGenerator.CODEC.encode(g, new ExtraInfo()).asDocument();
            var copy = CompactGenerator.CODEC.decode(doc, new ExtraInfo());
            doc.remove("FuelDrain");
            var legacy = CompactGenerator.CODEC.decode(doc, new ExtraInfo());
            test.expect(copy.fuelDrain() && g.clone().fuelDrain() && !legacy.fuelDrain()
                && legacy.burning() == burning, "current heaters retain the drain and old saves preserve burning and fill only");
            for (Direction face : Direction.ALL) {
                var port = copy.fluidPort(face);
                test.expect(port.insert("SheolFire", 51, false) == 51 && port.extract("Lava", 51, false) == 0
                    && port.extract("SheolFire", 99, false) == 51 && copy.fluidAmount() == 0,
                    "the selected valve can recover an unlit Sheol Fire dose from " + face);
            }
            visitor.click("FuelValve");
            test.later(6, () -> {
                test.expect(!valve.canExtract() && "Fill only".equals(visitor.text("FuelValve #Caption")),
                    "a held connection cannot drain a closed fuel valve");
                var guard = MachinePermissions.register(contact -> contact.world() == world && contact.x() == x + 3
                    && contact.y() == y + 1 && contact.z() == z + 10 && contact.kind() == MachinePermissions.Kind.USE
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                visitor.click("FuelValve");
                test.later(6, () -> {
                    guard.close();
                    test.expect(!g.fuelDrain() && !valve.canExtract(), "a revoked owner cannot reopen a fuel valve");
                    visitor.click(BlockScreen.CLOSE);
                });
            });
        });
    }

    private void clear() {
        for (int dx = 1; dx <= 21; dx++) {
            for (int dz = 2; dz <= 21; dz++) {
                for (int dy = 2; dy >= 0; dy--) {
                    if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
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
        for (var plan : PLANS) {
            for (var rotation : RotationTuple.VALUES) {
                if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Direction.of(plan.id.equals(SteamTurbines.TURBINE)
                        ? Blocks.rotate(rotation, 0, 0, -1) : Blocks.rotate(rotation, 1, 0, 0)) == plan.axle) {
                    test.expect(Blocks.place(world, x + plan.dx, y + 1, z + plan.dz, plan.id, rotation),
                        "place " + plan.id + " on the " + plan.axle + " axis");
                    break;
                }
            }
        }
        put(10, 1, 5, "Signals_Lever");
        put(4, 1, 11, "Signals_Lever");
        put(8, 2, 3, BATTERY);
        put(4, 2, 20, BATTERY);
        put(16, 1, 17, "Circuitry_Ultimate_Cable");
        put(16, 1, 16, "Circuitry_High_Capacity_Battery");
    }

    private void assemble() {
        for (var plan : PLANS) {
            var missing = Assemblies.of(world).missing(x + plan.dx, y + 1, z + plan.dz);
            test.expect(missing.size() == plan.frames && fluid(plan.dx, 1, plan.dz, UP) == null,
                plan.id + " needs " + plan.frames + " parts before fluid can enter");
            if (SteamTurbines.TURBINE.equals(plan.id)) {
                test.expect(missing.stream().allMatch(part -> FRAME.equals(part.part())),
                    "all three turbine positions accept the same structural frame");
            }
            for (var part : missing) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()),
                    plan.dx == 7 && plan.dz == 14 && Cores.tier(part.part()) > 0 ? "Circuitry_Core_Prism" : part.part(), UP);
            }
        }
    }

    private FluidPort fluid(int dx, int dy, int dz, Direction face) {
        return FluidLookup.find(world, x + dx, y + dy, z + dz, face);
    }

    private SteamTurbine rotor(int dx, int dz) {
        return SteamTurbines.at(world, x + dx, y + 1, z + dz);
    }

    private SteamBoiler boiler(int dx, int dy, int dz) {
        return SteamTurbines.boiler(world, x + dx, y + dy, z + dz);
    }

    private Direction support(int dx, int dy, int dz, Direction side) {
        return ModulePlacement.support(world, x + dx, y + dy, z + dz, SteamTurbines.BOILER, side);
    }

    private void fitting() {
        test.expect(fluid(3, 2, 3, UP) == null && EnergyLookup.find(world, x + 3, y + 1, z + 4, SOUTH) == null
            && support(4, 1, 10, WEST) == null, "no working ports or boiler attachments before the frames unfold");
    }

    private void jacket(int dx, int dy, int dz, Direction side) {
        test.expect(support(dx, dy, dz, side) == side && Blocks.place(world, x + dx, y + dy, z + dz,
            SteamTurbines.BOILER, ModulePlacement.rotation(side)), "mount a Steam Boiler toward " + side + " at " + dx + " " + dy);
        test.expect(Assembly.of(Blocks.type(world, x + dx, y + dy, z + dz)) == null,
            "a mounted boiler needs no frame of its own");
    }

    private void branch(int dx, int dy, int dz, String id, Direction support) {
        test.expect(ModulePlacement.support(world, x + dx, y + dy, z + dz, id, support) == support
                && Blocks.place(world, x + dx, y + dy, z + dz, id, ModulePlacement.rotation(support)),
            "mount " + id + " on a selected generator branch at " + dx + " " + dy + " " + dz);
    }

    private void extendedBoilers() {
        test.step(141, () -> {
            branch(8, 1, 14, "Circuitry_Extender_Module", WEST);
            branch(8, 2, 14, "Circuitry_Bank_Module", WEST);
            branch(8, 1, 15, "Circuitry_Extender_Module", NORTH);
        });
        test.step(149, () -> {
            jacket(8, 1, 13, SOUTH);
            jacket(9, 1, 15, WEST);
            jacket(9, 2, 14, WEST);
        });
        test.step(155, () -> {
            var valve = fluid(8, 1, 13, EAST);
            var fuel = fluid(7, 1, 14, WEST);
            var heater = CompactGenerators.at(world, x + 7, y + 1, z + 14);
            if (!test.expect(valve != null && fuel != null && heater.boilerCount() == 3
                    && valve.capacity() == 24_000 && valve.insert("Water", 2000, false) == 2000
                    && fluid(8, 1, 13, SOUTH) == null && fuel.insert("Lava", 100, false) == 100,
                    "both direct pads carry extenders and three branch jackets share one Lava charge")) return;
            var policy = MachinePermissions.register(c -> c.world() == world && c.x() == x + 8 && c.y() == y + 1
                    && c.z() == z + 14 ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            test.later(8, () -> {
                policy.close();
                test.expect(!heater.generating() && heater.fluidAmount() == 100 && heater.getAmount() == 0
                        && boiler(8, 1, 13).water().amount() == 2000 && boiler(8, 1, 13).steam().amount() == 0,
                    "a denied extender cannot light the charge or redirect heat to an empty sibling");
            });
            test.later(world.getTps() * 7 + 12, this::branchSteam);
        });
    }

    private void branchSteam() {
        var source = boiler(8, 1, 13);
        var tap = fluid(9, 2, 14, UP);
        var heater = CompactGenerators.at(world, x + 7, y + 1, z + 14);
        if (!test.expect(tap != null && heater.fluidAmount() == 0 && heater.getAmount() == 0 && heater.burning() == 0
                && source.water().amount() == 464 && tap.amount() == 1536 && source.steam().amount() == 1536,
                "one 100 mB Lava charge makes only 1536 mB regardless of the number of extended jackets")) return;
        var restored = SteamBoiler.CODEC.decode(SteamBoiler.CODEC.encode(source, new ExtraInfo()), new ExtraInfo());
        test.expect(!restored.attached() && restored.water().amount() == 464 && restored.steam().amount() == 1536
                && restored.fluidPort(UP) == null, "a reloaded jacket keeps its own liquid without carrying a live route");
        var gauge = SteamTurbines.boilerReturn(world, x + 7, y + 1, z + 14, false, true);
        test.expect(gauge != null && gauge.capacity() == 24_000 && gauge.amount() == 1536,
            "the burner gauge reaches its Bank and bent branch");
        boolean[] touched = {false};
        try (var change = MachinePermissions.register(c -> {
            if (!touched[0] && c.world() == world && c.x() == x + 8 && c.y() == y + 1 && c.z() == z + 15) {
                touched[0] = true;
                put(8, 1, 15, "air");
            }
            return MachinePermissions.Decision.PASS;
        })) {
            test.expect(tap.extract("Steam", 800, false) == 0 && touched[0] && source.steam().amount() == 1536,
                "a branch break during a permission callback cancels the entire steam draw");
        }
        test.later(6, () -> {
            var fresh = fluid(9, 2, 14, UP);
            test.expect(!tap.canExtract() && gauge != null && gauge.amount() == 0 && fresh != null
                    && fresh.capacity() == 16_000 && fresh.extract("Steam", 3000, false) == 1536
                    && source.steam().amount() == 0 && fresh.extract("Steam", 1, false) == 0,
                "after branch removal only a fresh hose can draw the remaining steam once");
            for (int dx = 9; dx <= 14; dx++) branch(dx, 1, 14, "Circuitry_Extender_Module", WEST);
        });
        test.later(11, () -> {
            jacket(13, 1, 13, SOUTH);
            test.expect(support(14, 1, 13, SOUTH) == null && Blocks.place(world, x + 14, y + 1, z + 13,
                    SteamTurbines.BOILER, ModulePlacement.rotation(SOUTH)),
                "the eighth extender is not a generator socket even if a saved jacket materializes there");
        });
        test.later(18, this::limitBranches);
        test.later(28 + 3 * world.getTps(), () -> {
            test.expect(source.water().amount() == 0 && source.steam().amount() == 464 && heater.burning() > 0
                    && !heater.generating() && heater.getAmount() == 0,
                "after a repair only the remaining 464 mB boil and a dry branch saves the rest of the charge");
        });
    }

    private void limitBranches() {
        var heater = CompactGenerators.at(world, x + 7, y + 1, z + 14);
        var last = fluid(13, 1, 13, UP);
        if (!test.expect(last != null && last.capacity() == 24_000 && heater.boilerCount() == 3
                && fluid(14, 1, 13, UP) == null && !boiler(14, 1, 13).attached(),
                "only seven extensions can carry active outlets despite a physically present eighth branch")) return;
        test.expect(fluid(7, 1, 14, WEST).insert("Lava", 100, false) == 100, "reserve a second Lava charge");
        boolean[] broke = {false};
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !SteamTurbines.BOILER.equals(c.action()) || !"Heat".equals(c.product()))
                return MachinePermissions.Decision.PASS;
            if (broke[0]) return MachinePermissions.Decision.DENY;
            if (c.x() == x + 9 && c.y() == y + 1 && c.z() == z + 14) {
                broke[0] = true;
                put(9, 1, 14, "air");
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(5, () -> {
            policy.close();
            test.expect(broke[0] && heater.fluidAmount() == 100 && heater.burning() == 0 && heater.getAmount() == 0
                    && !last.canExtract() && boiler(8, 1, 13).water().amount() == 464,
                "a branch loss during the heating policy cannot spend water, take a fuel dose or mint power");
        });
    }

    private void mount() {
        test.expect(support(2, 1, 10, EAST) == null && support(4, 1, 4, WEST) == null
            && support(2, 1, 17, EAST) == null, "reject unmarked generator sides, turbines and refinery walls");
        jacket(4, 1, 10, WEST);
        jacket(13, 1, 10, WEST);
        jacket(13, 2, 10, WEST);
        jacket(19, 1, 9, SOUTH);
        test.expect(rotor(9, 4).chainSize() == 3 && rotor(11, 4).chainSize() == 3 && rotor(12, 4).chainSize() == 1
            && rotor(16, 18).chainSize() == 2 && rotor(16, 19).chainSize() == 2,
            "rotated turbines link along their shaft without coupling to a reversed neighbour");
        test.expect(SteamTurbines.at(world, x + 3, y + 2, z + 3) == rotor(3, 4)
            && BlockSides.setEnergy(world, x + 9, y + 2, z + 3, WEST, SideMode.OFF),
            "the rear upper frame shares the controller and can isolate its west side");
        put(5, 1, 10, PIPE);
        put(4, 0, 10, PIPE);
        put(6, 0, 10, PIPE);
        for (int dx = 4; dx <= 6; dx++) {
            put(dx, 0, 11, PIPE);
        }
        put(3, 1, 18, PIPE);
    }

    private void pull(int dx, int dy, int dz, Direction d) {
        String message = PipeInteraction.adjust(world, x + dx, y + dy, z + dz,
            new BlockHit(d, d.dx * .45, d.dy * .45, d.dz * .45));
        test.expect("circuitry.fluidRouting.pull".equals(message), "draw fluid from " + d + " at " + dx + " " + dz);
    }

    private void pipe() {
        pull(5, 1, 10, WEST);
        pull(6, 0, 10, UP);
        pull(3, 1, 18, NORTH);
        var water = fluid(4, 1, 10, DOWN);
        var steam = fluid(4, 1, 10, UP);
        test.expect(water != null && water.canInsert() && !water.canExtract() && water.insert("Lava", 1000, false) == 0
            && steam != null && !steam.canInsert() && steam.canExtract() && fluid(4, 1, 10, WEST) == null
            && EnergyLookup.find(world, x + 4, y + 1, z + 10, null) == null,
            "boilers separate steam and water and have no electrical input");
        test.expect(fluid(3, 1, 10, SOUTH).insert("Lava", 100, false) == 100
            && fluid(19, 1, 12, EAST).insert("Diesel", 100, false) == 100, "meter one unlit fuel charge per generator");
    }

    private void supply() {
        var lava = CompactGenerators.at(world, x + 3, y + 1, z + 10);
        var large = Generators.at(world, x + 19, y + 1, z + 12);
        test.expect(!lava.generating() && lava.fluidAmount() == 100 && large.burning() == 0
            && fluid(19, 1, 12, EAST).amount() == 100, "dry boilers leave both fuel charges intact");
        test.expect(fluid(4, 1, 10, SOUTH).insert("Water", 4000, false) == 4000
            && fluid(19, 1, 9, EAST).insert("Water", 1, false) == 1, "a boiler can throttle down to a single mB");
        for (int dy = 1; dy <= 2; dy++) {
            test.expect(fluid(13, dy, 10, SOUTH).insert("Water", 1000, false) == 1000, "fill jacket " + dy);
        }
        test.expect(ItemLookup.find(world, x + 12, y + 2, z + 10, UP)
            .insert(new ItemStack("Plant_Crop_Wheat_Item", 1), false) == 1, "provide wheat through the upper frame");
        var inlet = fluid(3, 2, 3, UP);
        test.expect(inlet != null && inlet.insert("Water", 1, false) == 0 && inlet.insert("Steam", 5600, true) == 5600
            && inlet.amount() == 0 && inlet.insert("Steam", 5600, false) == 5600 && !inlet.canExtract()
            && !fluid(3, 1, 4, DOWN).canInsert(), "charge a turbine to 70 percent through its upper frame");
        test.expect(fluid(9, 1, 4, SOUTH).insert("Steam", 16_800, false) == 16_800
            && rotor(11, 4).steam().amount() == 16_800 && rotor(11, 4).steam().capacity() == 24_000,
            "feed all three rotors through one port");
        rotor(19, 4).setEnergy(249_999);
        rotor(19, 4).steam().insert("Steam", 8000, false);
        test.expect(rotor(16, 19).steam().insert("Steam", 11_200, false) == 11_200,
            "feed the far end of a two-rotor shaft with only one cable at its near end");
        var refinery = FluidProcessors.at(world, x + 3, y + 1, z + 17);
        refinery.setEnergy(50_000);
        test.expect(fluid(3, 1, 17, WEST).insert("Lava", 1000, false) == 1000, "start the refinery steam line");
    }

    private void pressure() {
        var bank = EnergyLookup.find(world, x + 16, y + 1, z + 16, null);
        test.expect(bank != null && bank.getAmount() == 1_614
            && rotor(16, 18).getAmount() == 0 && rotor(16, 19).getAmount() == 0,
            "one physical cable delivers both rotors' first stroke to a battery");
        var t = rotor(3, 4);
        GaugeRecoveryTests.steam(test, t.clone());
        GaugeRecoveryTests.heating(test, SteamTurbines.boilerReturn(world, x + 12, y + 1, z + 10, false, false),
            boiler(13, 1, 10), boiler(13, 2, 10));
        GaugeRecoveryTests.fuels(test, CompactGenerators.at(world, x + 3, y + 1, z + 10).clone(),
            Generators.at(world, x + 19, y + 1, z + 12).clone());
        test.expect(t.working() && t.speed() == 17.5f && Math.abs(t.efficiency() - 1.4425f) < .0001f
            && t.steamPerTick() == 28 && t.waterPerTick() == 25 && t.madePerTick() == 807
            && t.steam().amount() == 5572 && t.water().amount() == 25 && t.getAmount() == 807,
            "at 70 percent fill one stroke uses 28 mB and retains the fractional output");
        var full = rotor(19, 4);
        test.expect(full.status() == SteamTurbine.Status.ENERGY_FULL && full.steam().amount() == 8000
            && full.water().amount() == 0 && full.getAmount() == 249_999, "an incomplete stroke wastes no steam");
        test.expect(full.extract(100_000, true) == 50_000 && full.extract(100_000, false) == 50_000
            && full.extract(1, false) == 0 && full.insert(1, false) == 0, "the export cap covers every pull in a tick");
        full.setEnergy(0);
    }

    private SteamTurbine reload(SteamTurbine rotor) {
        return SteamTurbine.CODEC.decode(SteamTurbine.CODEC.encode(rotor, new ExtraInfo()), new ExtraInfo());
    }

    private InstrumentSnapshot screen() {
        return InstrumentSnapshot.read(SteamTurbinePage.open(InstrumentSnapshot.viewer(), world,
            new Vector3i(x + 12, y + 1, z + 4)));
    }

    private void condensing() {
        var t = rotor(12, 4);
        var ui = screen();
        test.expect(!t.condense() && ui.controls().contains("#Condense")
            && "Save steam".equals(ui.labels().get("#Condense #Caption")), "the default turbine control saves steam");
        t.setEnergy(249_999);
        t.setCondense(true);
        t.steam().insert("Steam", 8_000, false);
        test.later(1, () -> {
            var saved = reload(t);
            test.expect(t.spilling() && t.working() && t.getAmount() == 250_000 && t.madePerTick() == 1
                && t.water().amount() == 36 && t.steam().amount() == 7_960 && t.clone().condense()
                && saved.condense() && saved.getAmount() == 250_000 && saved.water().amount() == 36
                && "Condense".equals(screen().labels().get("#Condense #Caption")),
                "Condense persists and returns water while retaining only the last 1 E that fits");
        });
        test.later(2, () -> {
            test.expect(t.spilling() && t.madePerTick() == 0 && t.getAmount() == 250_000
                && t.water().amount() == 71 && t.steam().amount() == 7_921,
                "Condense continues at full charge without creating usable power");
            t.setCondense(false);
        });
        test.later(3, () -> test.expect(!reload(t).condense() && t.status() == SteamTurbine.Status.ENERGY_FULL
            && t.water().amount() == 71 && t.steam().amount() == 7_921, "Save steam stops further condensation immediately"));
    }

    private void saved() {
        for (Direction d : Direction.ALL) {
            var rotorPorts = FluidLookup.findAll(world, x + 3, y + 1, z + 4, d);
            test.expect(paired(rotorPorts, "Steam", "Water"),
                "the turbine can receive steam and drain only water from " + d);
            var jacketPorts = FluidLookup.findAll(world, x + 13, y + 2, z + 10, d);
            test.expect(d == WEST ? jacketPorts.isEmpty() : paired(jacketPorts, "Water", "Steam"),
                "the boiler exposes both directions on " + d + " unless it faces the support");
        }
        var t = rotor(3, 4);
        var saved = reload(t);
        test.expect(saved.getAmount() == t.getAmount() && saved.steam().amount() == t.steam().amount()
            && saved.water().amount() == (5600 - t.steam().amount()) * 9 / 10,
            "save steam, power and exact 90 percent water return");
        var line = rotor(9, 4);
        int stored = 0;
        long charge = 0;
        for (int dx = 9; dx <= 11; dx++) {
            var unit = rotor(dx, 4);
            test.expect(unit.working() && unit.getAmount() > 0 && unit.madePerTick() == line.madePerTick(),
                "one feed powers rotor " + dx);
            stored += reload(unit).steam().amount();
            charge += reload(unit).getAmount();
        }
        test.expect(charge == line.extract(Long.MAX_VALUE, true) && charge == line.getAmount() * 3,
            "every rotor saves its own charge exactly once even though one tap can drain the whole shaft");
        test.expect(stored == line.steam().amount() && rotor(12, 4).getAmount() == 0,
            "saving each member once conserves the shared steam without crossing a reversed axle");
        var reading = SignalReadings.read(world, x + 3, y + 2, z + 3, SignalReadings.Kind.ACTIVITY);
        test.expect(reading != null && reading.level() == 15 && "Working".equals(Blocks.state(world, x + 3, y + 1, z + 4))
            && Inspector.inspect(world, x + 3, y + 2, z + 3).stream().anyMatch(s -> s.contains("efficiency")),
            "the Probe, machine reader and upper frame show the active turbine");
        var large = Generators.at(world, x + 19, y + 1, z + 12);
        test.expect(large.boiling() && large.getAmount() == 0 && Math.abs(large.burning() - (4 - 10.0 / (512 * 20))) < 1e-6
            && boiler(19, 1, 9).steam().amount() == 1, "one mB consumes exactly ten units of the large burner's fuel budget");
        fluid(19, 1, 9, EAST).insert("Water", 7999, false);
        var jacket = boiler(13, 2, 10);
        var copy = SteamBoiler.CODEC.decode(SteamBoiler.CODEC.encode(jacket, new ExtraInfo()), new ExtraInfo());
        test.expect(jacket.working() && "Working".equals(Blocks.state(world, x + 13, y + 2, z + 10))
            && copy.water().amount() == jacket.water().amount() && copy.steam().amount() == jacket.steam().amount()
            && copy.water().amount() + copy.steam().amount() == 1000, "the second jacket holds its own saved contents");
        test.expect(EnergyLookup.find(world, x + 8, y + 2, z + 3, null).getAmount() == 0
            && BlockSides.setEnergy(world, x + 9, y + 1, z + 4, WEST, SideMode.EXPORT),
            "a disabled frame side blocks the battery until reopened");
    }

    private static boolean paired(List<FluidPort> ports, String input, String output) {
        if (ports.size() != 2) return false;
        var first = ports.getFirst();
        var last = ports.getLast();
        var in = first.canInsert() ? first : last;
        var out = first.canInsert() ? last : first;
        return in.canInsert() && !in.canExtract() && !out.canInsert() && out.canExtract()
            && in.insert(input, 1, true) == 1 && in.insert(output, 1, true) == 0
            && out.extract(output, 1, true) == 1 && out.extract(input, 1, true) == 0;
    }

    private void delivery() {
        test.expect(EnergyLookup.find(world, x + 8, y + 2, z + 3, null).getAmount() > 0 && rotor(9, 4).outPerTick() > 0,
            "the frame exports through its configured side");
        test.expect(rotor(6, 10).getAmount() > 0 && boiler(4, 1, 10).working()
            && CompactGenerators.at(world, x + 3, y + 1, z + 10).getAmount() == 0,
            "the lava burner makes steam for a separate turbine without double credit");
    }

    private void toggle() {
        test.expect(LeverInteraction.use(world, x + 10, y + 1, z + 5)
            && LeverInteraction.use(world, x + 4, y + 1, z + 11), "operate the turbine and boiler stop levers");
    }

    private void paused() {
        var t = rotor(10, 4);
        var lava = CompactGenerators.at(world, x + 3, y + 1, z + 10);
        int steam = t.steam().amount();
        long energy = t.getAmount();
        double left = lava.burning();
        test.expect(t.paused() && t.extract(1000, false) == 0 && rotor(9, 4).chainSize() == 1
            && rotor(11, 4).chainSize() == 1 && boiler(4, 1, 10).paused(), "a stopped shaft isolates its neighbours");
        test.later(9, () -> test.expect(rotor(10, 4).steam().amount() == steam && rotor(10, 4).getAmount() == energy
            && CompactGenerators.at(world, x + 3, y + 1, z + 10).burning() == left,
            "a stop signal preserves the isolated steam, charge and unspent fuel"));
    }

    private void split() {
        test.expect(rotor(10, 4).working() && rotor(10, 4).chainSize() == 3 && boiler(4, 1, 10).working(),
            "both controls resume real work");
        // A single cable can now leave every linked rotor empty. Give the centre a known local reserve.
        rotor(10, 4).setEnergy(12_345);
        put(10, 2, 3, "air");
    }

    private boolean loose(int dx, int dz) {
        return Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + dx, y + 1, z + dz))
            && !Assemblies.isReady(world, x + dx, y + 1, z + dz)
            && Assemblies.parts(world, BlockPos.pack(x + dx, y + 1, z + dz)).length == 0;
    }

    private boolean looseFrame(int dx, int dy, int dz) {
        int bx = x + dx, by = y + dy, bz = z + dz;
        return Blocks.DEFAULT_STATE.equals(Blocks.state(world, bx, by, bz))
            && FRAME.equals(Blocks.type(world, bx, by, bz).getId())
            && Blocks.base(world, bx, by, bz) == BlockPos.pack(bx, by, bz);
    }

    private void isolated() {
        var t = rotor(10, 4);
        test.expect(loose(10, 4)
            && fluid(10, 1, 4, SOUTH) == null && EnergyLookup.find(world, x + 10, y + 1, z + 4, WEST) == null
            && t.chainSize() == 1 && t.getAmount() == 12_345 && rotor(9, 4).chainSize() == 1,
            "a missing frame closes the machine and seals its reserve");
        long energy = t.getAmount();
        int steam = t.steam().amount();
        int water = t.water().amount();
        test.later(30, () -> test.expect(rotor(10, 4).getAmount() == energy && rotor(10, 4).steam().amount() == steam
            && rotor(10, 4).water().amount() == water && !Assemblies.isReady(world, x + 10, y + 1, z + 4),
            "starting a fresh fit spends nothing until fully assembled"));
    }

    private void products() {
        test.expect(rotor(10, 4).chainSize() == 3 && rotor(10, 4).working()
            && SteamTurbines.at(world, x + 10, y + 2, z + 3) == rotor(10, 4)
            && fluid(10, 1, 4, SOUTH) != null, "the repaired shaft reconnects its upper frame and steam inlet");
        var lava = CompactGenerators.at(world, x + 3, y + 1, z + 10);
        var source = boiler(4, 1, 10);
        var sink = rotor(6, 10);
        int used = 1536 - source.steam().amount() - sink.steam().amount();
        int recovered = source.water().amount() - (4000 - 1536);
        test.expect(lava.getAmount() == 0 && lava.burning() == 0 && lava.fluidAmount() == 0
            && recovered > 0 && recovered + sink.water().amount() == used * 9 / 10
            && sink.getAmount() > 0 && sink.getAmount() <= used * 29L,
            "one lava charge yields 1536 mB and a separate pipe returns only its condensate");
        var bio = CompactGenerators.at(world, x + 12, y + 1, z + 10);
        test.expect(!bio.generating() && bio.getAmount() == 0 && boiler(13, 1, 10).steam().amount() == 1000
            && boiler(13, 2, 10).steam().amount() == 1000
            && Math.abs(bio.burning() - (15 - 20_000.0 / (128 * 20))) < 1e-6,
            "paired boilers split one fuel budget, stop when dry and retain the rest of the charge");
        var large = Generators.at(world, x + 19, y + 1, z + 12);
        var jacket = boiler(19, 1, 9);
        test.expect(large.getAmount() == 0 && large.burning() == 0 && jacket.water().amount() == 3904
            && jacket.steam().amount() == 4096, "the rear boiler spends exactly the four-second diesel charge");
        var refinery = FluidProcessors.at(world, x + 3, y + 1, z + 17);
        var downstream = rotor(3, 20);
        test.expect(refinery.inlet().amount() == 0 && refinery.outlet(0).amount() == 0
            && downstream.water().amount() == (4000 - downstream.steam().amount()) * 9 / 10
            && EnergyLookup.find(world, x + 4, y + 2, z + 20, null).getAmount() > 0,
            "refinery steam reaches a turbine and powers a battery beside its upper frame");
        GaugeRecoveryTests.boilers(test, SteamTurbines.boilerReturn(world, x + 12, y + 1, z + 10, false, true));
        var inlet = fluid(13, 1, 10, SOUTH);
        test.expect(inlet.capacity() == 16_000 && inlet.insert("Water", 16_001, true) == 16_000
                && inlet.amount() == 0, "either jacket previews the free space of both attached water tanks");
        test.expect(inlet.insert("Water", 75, false) == 75 && boiler(13, 2, 10).water().amount() == 0,
            "feed only the lower jacket and meter the last 75 mB against the paid burn");
        put(14, 2, 10, PIPE);
        put(15, 2, 10, "Circuitry_Fluid_Tank");
    }

    private void crossFeed() {
        var tank = fluid(15, 2, 10, UP);
        test.expect(tank != null && tank.amount() == 75 && "Steam".equals(tank.fluid())
                && boiler(13, 1, 10).steam().amount() == 0 && boiler(13, 2, 10).steam().amount() == 0,
            "an unattended pipe on the upper jacket collects the entire lower charge once");
        var cached = fluid(13, 1, 10, SOUTH);
        put(13, 2, 10, "air");
        test.expect(cached.insert("Water", 16_000, true) <= 8_000,
            "removing the other jacket immediately closes its water capacity");
    }

    private void largePair() {
        var front = fluid(19, 1, 13, UP);
        var feed = fluid(19, 1, 13, EAST);
        var rear = boiler(19, 1, 9);
        test.expect(front != null && front.extract("Steam", 8_000, true) == 4096
                && rear.steam().amount() == 4096, "the front valve can quote the rear jacket without drawing steam");
        if (front == null || feed == null) return;
        try (var denied = MachinePermissions.register(c -> c.world() == world && c.x() == x + 19
                && c.y() == y + 1 && c.z() == z + 9
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            test.expect(front.extract("Steam", 1, false) == 0 && front.amount() == 0 && rear.steam().amount() == 4096
                    && feed.insert("Water", 8_001, true) == 8_000,
                "denying the far jacket stops remote draws and overflow but leaves the local inlet usable");
        }
        int[] nested = {-1};
        try (var reenter = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == x + 19 && c.y() == y + 1 && c.z() == z + 9 && nested[0] < 0) {
                nested[0] = 0;
                nested[0] = front.extract("Steam", 1, true)
                    + fluid(19, 1, 9, EAST).insert("Water", 1, true);
            }
            return MachinePermissions.Decision.PASS;
        })) {
            test.expect(front.extract("Steam", 12, true) == 12 && nested[0] == 0 && rear.steam().amount() == 4096,
                "a protection callback cannot quote either jacket recursively");
        }
        int local = rear.water().amount();
        test.expect(feed.insert("Water", 8_013, false) == 8_013
                && boiler(19, 1, 13).water().amount() == 8_000 && rear.water().amount() == local + 13,
            "a real delivery fills the local jacket first and spills only 13 mB to the far jacket");
        var back = fluid(19, 1, 9, NORTH);
        var gauge = SteamTurbines.boilerReturn(world, x + 19, y + 1, z + 12, true, true);
        test.expect(LeverInteraction.use(world, x + 18, y + 1, z + 13), "pause the front boiler only");
        test.later(4, () -> {
            test.expect(boiler(19, 1, 13).paused() && !rear.paused() && front.extract("Steam", 1, false) == 0
                    && back != null && back.extract("Steam", 1, true) == 1,
                "a paused jacket cannot reach through to an operating one");
            LeverInteraction.use(world, x + 18, y + 1, z + 13);
        });
        test.later(8, () -> {
            var water = SteamTurbines.boilerReturn(world, x + 19, y + 1, z + 12, true, false);
            test.expect(front.amount() == 4096 && water != null && water.extract("Water", 8000, false) == 8000
                    && rear.water().amount() == local + 13, "resuming opens the pair and preserves the far delivery");
            var rearIn = fluid(19, 1, 9, EAST);
            var old = boiler(19, 1, 13);
            int space = rear.water().capacity() - rear.water().amount();
            try (var removed = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == x + 19 && c.y() == y + 1 && c.z() == z + 13
                        && boiler(19, 1, 13) == old) put(19, 1, 13, "air");
                return MachinePermissions.Decision.PASS;
            })) {
                test.expect(rearIn.insert("Water", space + 7, false) == 0 && rear.water().amount() == local + 13
                        && old.water().amount() == 0 && boiler(19, 1, 13) == null,
                    "removing the far jacket in the last claim check cancels the entire split delivery");
            }
            test.expect(!front.canExtract() && !feed.canInsert(), "retained front valves close after removal");
        });
        test.later(12, () -> jacket(19, 1, 13, NORTH));
        test.later(18, () -> {
            var renewed = fluid(19, 1, 13, UP);
            test.expect(!front.canExtract() && back != null && !back.canExtract()
                    && gauge != null && gauge.amount() == 0 && gauge.extract("Steam", 1, false) == 0
                    && renewed != null && renewed.amount() == 4096,
                "neither old hose nor old gauge reaches a remounted jacket");
        });
    }

    private void brokenSupply() {
        var front = fluid(19, 1, 13, EAST);
        var rear = boiler(19, 1, 9);
        int before = rear.water().amount();
        boolean[] called = {false};
        try (var removed = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == x + 19 && c.y() == y + 1 && c.z() == z + 9 && !called[0]) {
                called[0] = true;
                put(19, 2, 12, "air");
            }
            return MachinePermissions.Decision.PASS;
        })) {
            test.expect(front.insert("Water", 8007, false) == 0 && called[0] && rear.water().amount() == before
                    && boiler(19, 1, 13).water().amount() == 0,
                "a frame removed in the final policy check cancels both legs before the assembly tick");
        }
    }

    private void repairGenerator() {
        var jacket = boiler(19, 1, 9);
        test.expect(loose(19, 12) && !jacket.attached() && fluid(19, 1, 9, UP) == null && jacket.steam().amount() == 4096,
            "removing another generator part seals the mounted boiler without emptying it");
        put(19, 2, 12, FRAME);
    }

    private void detach() {
        var bio = CompactGenerators.at(world, x + 12, y + 1, z + 10);
        test.expect(bio.boiling() && bio.getAmount() == 0 && !bio.generating(),
            "one remaining dry jacket still locks out direct generation");
        put(13, 1, 10, "air");
    }

    private void blocked() {
        var restored = fluid(19, 1, 9, UP);
        test.expect(restored != null && restored.extract("Steam", 8000, false) == 4096 && restored.amount() == 0
                && fluid(19, 1, 13, UP).extract("Steam", 1, false) == 0,
            "after a generator repair the same steam can be drawn exactly once");
        var bio = CompactGenerators.at(world, x + 12, y + 1, z + 10);
        test.expect(!bio.boiling() && bio.getAmount() > 0 && bio.generating(), "removing both jackets resumes electrical generation");
        var t = rotor(19, 4);
        long energy = t.getAmount();
        test.expect(t.status() == SteamTurbine.Status.WATER_FULL && t.steam().amount() == 8000
            && t.water().amount() == 8000, "a full condensate tank holds all incoming steam");
        t.setCondense(true);
        test.later(8, () -> {
            test.expect(t.status() == SteamTurbine.Status.WATER_FULL && t.steam().amount() == 8_000,
                "Condense still stops with no room for water");
            var port = fluid(19, 1, 4, DOWN);
            test.expect(rotor(19, 4).getAmount() == energy && port.extract("Water", 90, true) == 90
                && port.amount() == 8000 && port.extract("Water", 90, false) == 90, "drain exactly 90 mB from underneath");
        });
    }

    private void drained() {
        var t = rotor(19, 4);
        test.expect(t.status() == SteamTurbine.Status.WATER_FULL && t.steam().amount() == 7900 && t.water().amount() == 8000,
            "the resumed rotor takes only the 100 mB of steam whose water fits");
        test.expect(!t.ventWater() && t.water().extract("Water", 7, false) == 7, "open a seven mB gap");
        t.setEnergy(0);
        t.setCondense(false);
        t.setVentWater(true);
        var doc = SteamTurbine.CODEC.encode(t, new ExtraInfo()).asDocument();
        doc.remove("VentWater");
        var legacy = SteamTurbine.CODEC.decode(doc, new ExtraInfo());
        test.expect(t.clone().ventWater() && reload(t).ventWater() && !legacy.ventWater()
            && legacy.steam().amount() == 7900 && legacy.water().amount() == 7993,
            "the water option survives saves while a legacy rotor keeps its water and conservative policy");
        test.later(8, () -> {
            int steam = t.steam().amount();
            test.expect(t.working() && steam < 7892 && t.water().amount() == 8000 && t.waterRate() == 0
                && t.getAmount() > 0, "venting retains all seven mB that fit and generates past the overflow");
            t.setEnergy(250_000);
            test.later(6, () -> {
                test.expect(t.status() == SteamTurbine.Status.ENERGY_FULL && t.steam().amount() == steam,
                    "a full battery still saves steam while water may overflow");
                t.setCondense(true);
                test.later(6, () -> {
                    int left = t.steam().amount();
                    test.expect(t.working() && left < steam && t.getAmount() == 250_000 && t.water().amount() == 8000,
                        "both overflow controls consume steam without inflating either reserve");
                    t.setVentWater(false);
                    test.later(6, () -> test.expect(t.status() == SteamTurbine.Status.WATER_FULL
                        && t.steam().amount() == left && t.water().amount() == 8000,
                        "disabling water venting stops the next stroke even with power overflow enabled"));
                });
            });
        });
    }
}
