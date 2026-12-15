package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.SteamBoiler;
import com.hytaleinfinite.circuitry.machine.SteamTurbine;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;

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
        new Build(3, 17, FluidProcessors.REFINERY, 9, EAST), new Build(3, 20),
        new Build(16, 18, SteamTurbines.TURBINE, 3, SOUTH), new Build(16, 19, SteamTurbines.TURBINE, 3, SOUTH)
    );

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::place);
        test.step(10, this::assemble);
        test.step(20, this::fitting);
        test.step(140, this::mount);
        test.step(150, this::pipe);
        test.step(164, this::supply);
        test.step(165, this::pressure);
        test.step(179, this::saved);
        test.step(195, this::delivery);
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
        test.step(311, () -> test.expect(loose(19, 12) && looseFrame(19, 1, 10)
            && !boiler(19, 1, 9).attached(), "the generator and boiler separate as soon as the frame is missing"));
        test.step(325, this::repairGenerator);
        // Hold the inlet near capacity until the condensate tank is the limiting factor.
        for (int tick = 210; tick <= 450; tick += 30) {
            test.step(tick, () -> rotor(19, 4).steam().insert("Steam", 8000, false));
        }
        test.step(412, this::products);
        test.step(427, this::detach);
        test.step(455, this::blocked);
        test.step(483, this::drained);
        return 484;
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
                if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(rotation, 1, 0, 0)) == plan.axle) {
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
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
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
        var refinery = FluidProcessors.at(world, x + 3, y + 1, z + 17);
        refinery.setEnergy(50_000);
        test.expect(fluid(3, 1, 17, WEST).insert("Lava", 1000, false) == 1000, "start the refinery steam line");
    }

    private void pressure() {
        var t = rotor(3, 4);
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

    private void saved() {
        var t = rotor(3, 4);
        var saved = reload(t);
        test.expect(saved.getAmount() == t.getAmount() && saved.steam().amount() == t.steam().amount()
            && saved.water().amount() == (5600 - t.steam().amount()) * 9 / 10,
            "save steam, power and exact 90 percent water return");
        var line = rotor(9, 4);
        int stored = 0;
        for (int dx = 9; dx <= 11; dx++) {
            var unit = rotor(dx, 4);
            test.expect(unit.working() && unit.getAmount() > 0 && unit.madePerTick() == line.madePerTick(),
                "one feed powers rotor " + dx);
            stored += reload(unit).steam().amount();
        }
        test.expect(stored == line.steam().amount() && rotor(12, 4).getAmount() == 0,
            "saving each member once conserves the shared steam without crossing a reversed axle");
        var reading = SignalReadings.read(world, x + 3, y + 2, z + 3, SignalReadings.Kind.ACTIVITY);
        test.expect(reading != null && reading.level() == 15 && "Working".equals(Blocks.state(world, x + 3, y + 1, z + 4))
            && Inspector.inspect(world, x + 3, y + 2, z + 3).stream().anyMatch(s -> s.contains("efficiency")),
            "the Probe, machine reader and upper frame show the active turbine");
        var large = Generators.at(world, x + 19, y + 1, z + 12);
        test.expect(large.boiling() && large.getAmount() == 0 && Math.abs(large.burning() - (4 - 10.0 / (512 * world.getTps()))) < 1e-6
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
            && t.chainSize() == 1 && t.getAmount() > 0 && rotor(9, 4).chainSize() == 1,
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
        int used = 2304 - source.steam().amount() - sink.steam().amount();
        int recovered = source.water().amount() - (4000 - 2304);
        test.expect(lava.getAmount() == 0 && lava.burning() == 0 && lava.fluidAmount() == 0
            && recovered > 0 && recovered + sink.water().amount() == used * 9 / 10
            && sink.getAmount() > 0 && sink.getAmount() <= used * 29L,
            "one lava charge yields 2304 mB and a separate pipe returns only its condensate");
        var bio = CompactGenerators.at(world, x + 12, y + 1, z + 10);
        test.expect(!bio.generating() && bio.getAmount() == 0 && boiler(13, 1, 10).steam().amount() == 1000
            && boiler(13, 2, 10).steam().amount() == 1000
            && Math.abs(bio.burning() - (15 - 20_000.0 / (128 * world.getTps()))) < 1e-6,
            "paired boilers split one fuel budget, stop when dry and retain the rest of the charge");
        var large = Generators.at(world, x + 19, y + 1, z + 12);
        var jacket = boiler(19, 1, 9);
        test.expect(large.getAmount() == 0 && large.burning() == 0 && jacket.water().amount() == 1856
            && jacket.steam().amount() == 6144, "the rear boiler spends exactly the four-second diesel charge");
        var refinery = FluidProcessors.at(world, x + 3, y + 1, z + 17);
        var downstream = rotor(3, 20);
        test.expect(refinery.inlet().amount() == 0 && refinery.outlet(0).amount() == 0
            && downstream.water().amount() == (4000 - downstream.steam().amount()) * 9 / 10
            && EnergyLookup.find(world, x + 4, y + 2, z + 20, null).getAmount() > 0,
            "refinery steam reaches a turbine and powers a battery beside its upper frame");
        put(13, 2, 10, "air");
    }

    private void repairGenerator() {
        var jacket = boiler(19, 1, 9);
        test.expect(loose(19, 12) && !jacket.attached() && fluid(19, 1, 9, UP) == null && jacket.steam().amount() == 6144,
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
        var bio = CompactGenerators.at(world, x + 12, y + 1, z + 10);
        test.expect(!bio.boiling() && bio.getAmount() > 0 && bio.generating(), "removing both jackets resumes electrical generation");
        var restored = fluid(19, 1, 9, UP);
        test.expect(restored != null && restored.extract("Steam", 8000, false) == 6144 && restored.amount() == 0,
            "after a generator repair the same steam can be drawn exactly once");
        var t = rotor(19, 4);
        long energy = t.getAmount();
        test.expect(t.status() == SteamTurbine.Status.WATER_FULL && t.steam().amount() == 8000
            && t.water().amount() == 8000, "a full condensate tank holds all incoming steam");
        test.later(8, () -> {
            var port = fluid(19, 1, 4, DOWN);
            test.expect(rotor(19, 4).getAmount() == energy && port.extract("Water", 90, true) == 90
                && port.amount() == 8000 && port.extract("Water", 90, false) == 90, "drain exactly 90 mB from underneath");
        });
    }

    private void drained() {
        var t = rotor(19, 4);
        test.expect(t.status() == SteamTurbine.Status.WATER_FULL && t.steam().amount() == 7900 && t.water().amount() == 8000,
            "the resumed rotor takes only the 100 mB of steam whose water fits");
    }
}
