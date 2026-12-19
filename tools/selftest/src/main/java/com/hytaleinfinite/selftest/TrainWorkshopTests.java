package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafters;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.machine.Drills;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailWorkshopCargo;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Three survival-built trains exercise work before movement and cargo across handoffs. */
final class TrainWorkshopTests {
    private static final int MINE = 5, FARM = 14, FULL = 24, TRAILER = 15;
    private static final int START = 4, END = 11, WATER = 1375;
    private static final String STONE = "Rock_Stone", COBBLE = "Rock_Stone_Cobble", ORE = "Ore_Iron_Slate";
    private static final String DIRT = "Soil_Dirt", LOG = "Wood_Oak_Trunk", WHEAT = "Plant_Crop_Wheat_Block";
    private static final RotationTuple EASTBOUND = Arrays.stream(RotationTuple.VALUES)
        .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST)
        .findFirst().orElseThrow();

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final boolean standard;
    private final String bit, hand;
    private final ItemStack copper = new ItemStack("Ingredient_Bar_Copper", 4).withMetadata("Lot", Codec.INTEGER, 73);
    private final ItemStack reserve = new ItemStack("Ingredient_Bar_Copper", 2).withMetadata("Lot", Codec.INTEGER, 74);
    private final ItemStack freight = new ItemStack("Ingredient_Bar_Copper", 5).withMetadata("Lot", Codec.INTEGER, 75);
    private final long home, farm, full, mineStop, farmStop, bonded, safe, ripe, young, oak, paved;
    private ItemPort oldBox;
    private FluidPort oldTank;
    private boolean working, reloaded, rollingCut;

    TrainWorkshopTests(SelfTest test, World world, int x, int y, int z) {
        this(test, world, x, y, z, false);
    }

    TrainWorkshopTests(SelfTest test, World world, int x, int y, int z, boolean standard) {
        this.standard = standard;
        bit = standard ? MountedMachines.DRILL : DRILL;
        hand = standard ? Deployer.BLOCK : DEPLOYER;
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 3;
        this.z = z;
        home = track(START, MINE);
        farm = track(START, FARM);
        full = track(START, FULL);
        mineStop = track(8, MINE);
        farmStop = track(END, FARM);
        bonded = deck(7, FULL);
        safe = deck(10, MINE);
        ripe = deck(7, FARM - 2);
        young = deck(8, FARM - 2);
        oak = deck(6, FARM + 2);
        paved = deck(6, MINE - 3);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(14, this::equip);
        test.step(22, this::load);
        test.step(29, this::assemble);
        test.step(36, this::depart);
        for (int i = 37; i <= 100; i++) test.step(i, this::observe);
        test.step(103, this::checkFull);
        test.step(111, this::makeRoom);
        test.step(210, this::arrivals);
        test.step(218, this::setDown);
        test.step(226, this::inspect);
        test.step(234, this::breakRail);
        test.step(246, this::recover);
        test.step(254, this::cleanup);
        test.step(266, this::sweep);
        if (!standard) return 267;
        for (int lane : List.of(MINE, FARM, FULL)) production(lane);
        test.step(533, this::clear);
        test.step(541, this::sweep);
        for (int lane : List.of(MINE, FARM, FULL)) crafting(lane);
        test.step(826, this::clear);
        test.step(834, this::sweep);
        for (int lane : List.of(MINE, FARM, FULL)) chutes(lane);
        test.step(1115, this::clear);
        test.step(1124, this::sweep);
        for (int lane : List.of(MINE, FARM, FULL)) electrical(lane);
        test.step(1395, this::clear);
        test.step(1403, this::sweep);
        return 1404;
    }

    /** Reuse the three cleared tracks for two self-contained drives and one left on the platform. */
    private void production(int lane) {
        long car = track(START, lane), stop = track(END, lane);
        boolean heated = lane == MINE;
        long anchor = offset(car, UP), bowl = heated ? offset(anchor, UP) : anchor, head = offset(bowl, 0, 2, 0);
        boolean mixer = lane == FARM, platform = lane == FULL;
        long motor = platform ? offset(head, WEST) : offset(head, mixer ? 1 : 2, mixer ? 1 : 0, 0);
        int count = platform ? 5 : heated ? 10 : 7;
        String machine = mixer ? CarriedProduction.MIXER : CarriedProduction.PRESS;
        test.step(270, () -> line(lane, Rail.STANDARD));
        test.step(278, () -> {
            use(car, frame(lane), PARKED);
            if (heated) {
                put(anchor, "Kinetic_Burner");
                put(offset(anchor, NORTH), STONE);
                put(offset(anchor, EAST), CHEST);
            }
            put(bowl, CarriedProduction.BASIN);
            for (int h = 0; h <= 2; h++) put(offset(bowl, 0, h, -1), STONE);
            put(head, machine);
            if (!platform) place(offset(head, EAST), mixer ? "Kinetic_Cogwheel" : "Kinetic_Shaft", mixer ? UP : EAST);
            place(motor, CarriedProduction.MOTOR, mixer ? DOWN : platform ? EAST : WEST);
        });
        test.step(285, () -> test.expect(KineticSource.set(world, x(motor), y(motor), z(motor), 128),
            "power the wagon's " + machine));
        test.step(294, () -> {
            var basin = Basins.at(world, x(bowl), y(bowl), z(bowl));
            test.expectSpeed(x(head), y(head), z(head), platform || mixer ? 128 : -128,
                "solve the drive before lifting " + machine);
            if (!test.expect(basin != null && Basins.configure(world, x(bowl), y(bowl), z(bowl), mixer ? DOWN : EAST, null),
                    "set the " + lane + " basin outlet")) return;
            if (mixer) {
                test.expect(basin.insert(new ItemStack("Ingredient_Flour"), false) == 1
                    && basin.insert(new ItemStack("Food_Egg", 2), false) == 2
                    && basin.insert(new ItemStack("*Deco_Tankard_State_Filled_Water"), false) == 1,
                    "load one dough recipe before boarding");
            } else {
                if (heated) test.expect(Burners.use(world, x(anchor), y(anchor), z(anchor), new ItemStack("Ingredient_Charcoal")) == 1,
                    "light the wagon's furnace before boarding");
                test.expect(basin.insert(new ItemStack(heated ? "Soil_Clay_Raw_Brick" : "Soil_Clay", 4), false) == 4,
                    "give the press four pieces of clay");
                if (platform) test.expect(basin.fluidPort(null).insert("Water", 375, false) == 375, "fill an idle basin");
            }
            test.expect(Bonds.join(world, offset(anchor, NORTH), platform ? head : motor) >= count - 1,
                "glue the overhead drive, supports and basin at " + lane);
            var feed = FluidLookup.find(world, x(bowl), y(bowl), z(bowl), null);
            var lines = FluidLookup.findAll(world, x(bowl), y(bowl), z(bowl), null);
            if (exchange(car, false, count)) {
                test.expect(feed != null && !lines.isEmpty() && !feed.canInsert()
                        && feed.insert("Water", 100, false) == 0 && lines.stream().allMatch(port ->
                            !port.canExtract() && port.amount() == 0 && port.extract("Water", 375, false) == 0),
                    "the basin closes old single and shared pipe connections at pickup");
                test.expect(air(bowl) && air(head) && air(motor) != platform, "lift only the bonded production parts");
                var current = rail(car);
                var saved = Rail.CODEC.encode(current, new ExtraInfo());
                var read = Rail.CODEC.decode(saved, new ExtraInfo());
                test.expect(saved.equals(Rail.CODEC.encode(read, new ExtraInfo()))
                    && saved.equals(Rail.CODEC.encode(current.clone(), new ExtraInfo())),
                    "the loaded production wagon survives saving and cloning");
            }
        });
        test.step(301, () -> use(car, null, RELEASED));
        test.step(321, () -> reloadAt(lane));
        test.step(501, () -> {
            if (!test.expect(stopped(stop, lane), "the production wagon reaches the other end at " + lane)) return;
            park(stop);
        });
        test.step(510, () -> {
            if (!exchange(stop, true, count)) return;
            long to = offset(stop, 0, heated ? 2 : 1, 0), machineCell = offset(to, 0, 2, 0);
            var basin = Basins.at(world, x(to), y(to), z(to));
            if (!test.expect(basin != null && is(machineCell, machine)
                    && basin.route() == (mixer ? DOWN : EAST), "land the " + machine + " and its selected outlet")) return;
            if (platform) {
                test.expect(basin.contents().equals(List.of(new ItemStack("Soil_Clay", 4))) && basin.fluidPort(null).amount() == 375
                        && is(motor, CarriedProduction.MOTOR), "the platform motor stays home with the idle basin's materials intact");
            } else {
                long source = offset(machineCell, mixer ? 1 : 2, mixer ? 1 : 0, 0);
                test.expect(is(offset(machineCell, EAST), mixer ? "Kinetic_Cogwheel" : "Kinetic_Shaft"),
                    "land the same drive part behind the " + machine);
                test.expect(Float.valueOf(128).equals(KineticSource.get(world, x(source), y(source), z(source))),
                    "land the original 128 RPM motor");
                var made = basin.contents();
                if (mixer) {
                    test.expect(made.size() == 2 && made.contains(new ItemStack("Ingredient_Dough"))
                            && made.contains(new ItemStack("Deco_Tankard")), "mix once and return the empty cup aboard · " + made);
                } else {
                    var chest = hold(offset(to, 1, -1, 0));
                    var stored = chest == null ? List.of() : chest.contents();
                    test.expect(made.isEmpty() && stored.equals(List.of(new ItemStack("Soil_Clay_Brick", 4))),
                        "heated press delivers four bricks into the wagon's chest before landing · " + made + " / " + stored);
                    if (chest != null) chest.port(null).extract(4, item -> true, false);
                }
            }
            Bonds.release(world, to);
        });
    }

    private void reloadAt(int lane) {
        for (int i = START; i <= END; i++) {
            long p = track(i, lane);
            Rail moving = rail(p);
            if (moving == null || moving.body() == null) continue;
            reloadProduction(p, moving, ChunkStore.REGISTRY.getData().getComponentType("KineticRail"));
            return;
        }
        test.expect(false, "find the production rig after departure");
    }

    private MechanicalCrafter face(long p) { return MechanicalCrafter.at(world, x(p), y(p), z(p)); }

    /** Two gears mesh vertically. One outlet is blocked, one is clear and one has no onboard motor. */
    private void crafting(int lane) {
        boolean blocked = lane == FARM, external = lane == FULL;
        long car = track(START, lane), stop = track(END, lane);
        long chest = offset(car, UP), lower = offset(chest, UP), upper = offset(lower, UP);
        long source = offset(lower, NORTH), brace = offset(upper, NORTH);
        long landed = offset(stop, UP), root = offset(landed, UP);
        int size = external ? 3 : 5;
        var bronze = new ItemStack("Ingredient_Bar_Bronze");
        var shaft = new ItemStack("Kinetic_Shaft");
        var product = new ItemStack("Kinetic_Cogwheel");
        test.step(550, () -> line(lane, Rail.STANDARD));
        test.step(558, () -> {
            use(car, frame(lane), PARKED);
            put(chest, CHEST);
            for (long p : List.of(lower, upper)) {
                test.expect(Blocks.place(world, x(p), y(p), z(p), MechanicalCrafters.BLOCK, RotationTuple.NONE),
                    "install a crafting face on the wagon");
            }
            if (!external) put(brace, STONE);
            place(source, CarriedProduction.MOTOR, SOUTH);
        });
        test.step(566, () -> test.expect(KineticSource.set(world, x(source), y(source), z(source), 96),
            "drive the two crafting faces from the back"));
        test.step(576, () -> {
            if (blocked) {
                var port = box(chest);
                int inserted = 0;
                for (int i = 0; port != null && i < MobileHold.SLOTS; i++) inserted += port.insert(new ItemStack(TANK), false);
                test.expect(inserted == MobileHold.SLOTS && port.insert(product, true) == 0, "fill the onboard craft destination");
            }
            if (!test.expect(face(lower) != null && face(upper) != null
                    && MechanicalCrafters.select(world, x(lower), y(lower), z(lower), product)
                    && face(upper).insert(bronze, false) == 1 && face(lower).insert(shaft, false) == 1,
                    "pay for one cogwheel before boarding")) return;
            test.expect(Bonds.join(world, chest, external ? upper : brace) >= size - 1, "join the entire crafting wall");
            exchange(car, false, size);
        });
        test.step(583, () -> use(car, null, RELEASED));
        test.step(596, () -> reloadAt(lane));
        test.step(782, () -> {
            if (!test.expect(stopped(stop, lane), "the crafting wall reaches the far end at " + lane)) return;
            var hold = aboard(rail(stop), false);
            test.expect(hold != null && (blocked ? count(hold, TANK) == MobileHold.SLOTS
                    : external ? hold.contents().isEmpty() : hold.contents().equals(List.of(product))),
                "only a powered wall with room delivers a cogwheel in transit at " + lane);
            if (blocked) reloadAt(lane);
            park(stop);
        });
        test.step(792, () -> {
            if (!exchange(stop, true, size)) return;
            var outlet = face(root);
            var top = face(offset(root, UP));
            if (!test.expect(outlet != null && top != null && product.getItemId().equals(outlet.product()),
                    "restore the selected product on the landed wall")) return;
            if (external) {
                test.expect(shaft.equals(outlet.item()) && bronze.equals(top.item()) && outlet.progress() == 0,
                    "an external motor cannot power a detached wall");
            } else if (blocked) {
                test.expect(top.item() == null && outlet.finished() && product.equals(outlet.item()),
                    "the blocked outlet retains exactly one completed cogwheel through another save");
                var port = box(landed);
                if (port != null) port.extract(1, item -> true, false);
            } else {
                test.expect(top.item() == null && outlet.item() == null && hold(landed).contents().equals(List.of(product)),
                    "landing does not repeat a completed wall recipe");
            }
            Bonds.release(world, landed);
        });
        if (blocked) test.step(807, () -> {
            var result = hold(landed);
            test.expect(result != null && count(result, TANK) == MobileHold.SLOTS - 1 && count(result, product.getItemId()) == 1
                    && face(root).item() == null, "freeing one slot lets the saved wall deliver exactly once");
        });
    }

    private Chute chute(long pos) { return Chutes.at(world, x(pos), y(pos), z(pos)); }

    /** Falling through a window, rising through a bend, or waiting for a receiver. */
    private void chutes(int lane) {
        boolean up = lane == FARM, blocked = lane == FULL;
        long car = track(START, lane), stop = track(END, lane);
        long base = offset(car, UP), lower = offset(base, UP);
        long upper = offset(lower, up ? 1 : 0, 1, 0), motor = offset(upper, 0, 2, 0);
        long feed = up ? base : offset(upper, UP), end = up ? offset(upper, EAST) : base;
        int size = up ? 7 : 4;
        var bars = new ItemStack("Ingredient_Bar_Iron", 10);
        var other = new ItemStack("Ingredient_Stick", 2);
        test.step(840, () -> line(lane, Rail.STANDARD));
        test.step(848, () -> {
            use(car, frame(lane), PARKED);
            put(base, blocked ? STONE : CHEST);
            put(lower, CarriedProduction.SMART_CHUTE);
            put(upper, CarriedProduction.CHUTE);
            if (up) {
                put(offset(lower, EAST), STONE);
                put(end, CHEST);
                place(offset(upper, UP), CarriedProduction.FAN, DOWN);
                place(motor, CarriedProduction.MOTOR, DOWN);
            } else put(feed, CHEST);
        });
        test.step(856, () -> {
            if (up) {
                test.expect(Chutes.aim(world, x(upper), y(upper), z(upper), WEST)
                        && KineticSource.set(world, x(motor), y(motor), z(motor), -128),
                    "aim an onboard fan up a sloping chute");
            } else test.expect(Chutes.cover(world, x(upper), y(upper), z(upper), Chute.Cover.WINDOW),
                "fit a window to the carried intake");
        });
        test.step(866, () -> {
            var smart = chute(lower);
            if (!test.expect(smart != null && smart.smart(), "load the smart chute on lane " + lane)) return;
            smart.amount(4);
            if (!smart.exact()) smart.toggleExact();
            smart.sample(bars);
            var stock = box(feed);
            test.expect(stock != null && stock.insert(other, false) == 2 && stock.insert(bars, false) == 10,
                "load two full batches, a short remainder and a rejected item");
            test.expect(Bonds.join(world, base, up ? motor : feed) >= (up ? 5 : 3)
                    && (!up || Bonds.join(world, upper, end) == 1), "bond the chute workshop on lane " + lane);
            exchange(car, false, size);
        });
        test.step(873, () -> use(car, null, RELEASED));
        test.step(881, () -> reloadAt(lane));
        test.step(1072, () -> {
            if (test.expect(stopped(stop, lane), "carry the chute column to the terminal at " + lane)) park(stop);
        });
        test.step(1081, () -> {
            if (!exchange(stop, true, size)) return;
            int distance = END - START;
            var source = hold(offset(feed, distance, 0, 0));
            var target = hold(offset(end, distance, 0, 0));
            var smart = chute(offset(lower, distance, 0, 0));
            var plain = chute(offset(upper, distance, 0, 0));
            test.expect(smart != null && smart.exact() && smart.amount() == 4 && smart.isEmpty()
                    && bars.withQuantity(1).equals(smart.sample()) && plain != null && plain.isEmpty()
                    && (up ? plain.outlet() == WEST : plain.cover() == Chute.Cover.WINDOW),
                "restore the chute settings, bend and window at " + lane);
            test.expect(source != null && count(source, bars.getItemId()) == (blocked ? 10 : 2)
                    && count(source, other.getItemId()) == 2
                    && (blocked ? target == null : target != null && target.contents().equals(List.of(bars.withQuantity(8)))),
                "route only complete matching batches to an actual receiver at " + lane + " · "
                    + (source == null ? "-" : source.contents()) + " / " + (target == null ? "-" : target.contents()));
            Bonds.release(world, offset(stop, UP));
        });
    }

    private void electrical(int lane) {
        long car = track(START, lane), stop = track(END, lane), wire = offset(car, UP);
        long source = offset(wire, NORTH), load = offset(wire, SOUTH);
        boolean generator = lane == MINE, closed = lane == FULL;
        test.step(1129, () -> line(lane, Rail.STANDARD));
        test.step(1137, () -> {
            use(car, frame(lane), PARKED);
            put(wire, "Circuitry_Cable");
            put(load, "Circuitry_Pulverizer");
            put(source, generator ? "Circuitry_Fuel_Generator" : "Circuitry_Battery");
            if (closed) put(offset(wire, EAST), "Circuitry_Powered_Furnace");
        });
        if (closed) test.step(1144, () -> {
            long shell = offset(wire, EAST);
            test.expect(Bonds.join(world, wire, shell) == 1 && WagonBody.attach(world, car, false) < 0
                    && rail(car).body() == null && is(shell, "Circuitry_Powered_Furnace") && is(wire, "Circuitry_Cable")
                    && Bonds.linked(world, wire, shell),
                "an incomplete electrical machine cannot skip its required parts by boarding");
            Bonds.release(world, wire);
            Blocks.place(world, x(shell), y(shell), z(shell), "air", RotationTuple.NONE);
        });
        test.step(1149, () -> {
            var machine = PoweredMachines.at(world, x(load), y(load), z(load));
            if (!test.expect(machine != null, "install a pulverizer on track " + lane)) return;
            machine.input().setItemStackForSlot((short) 0, new ItemStack("Ore_Copper"), false);
            if (generator) {
                Generators.at(world, x(source), y(source), z(source)).fuel()
                    .setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick"), false);
            } else {
                Batteries.at(world, x(source), y(source), z(source)).setEnergy(8192);
                BlockSides.setEnergy(world, x(source), y(source), z(source), SOUTH, SideMode.EXPORT);
            }
            if (closed) BlockSides.setEnergy(world, x(load), y(load), z(load), NORTH, SideMode.OFF);
            var oldSource = EnergyLookup.find(world, x(source), y(source), z(source), null);
            var oldLoad = EnergyLookup.find(world, x(load), y(load), z(load), null);
            test.expect(oldSource != null && oldSource.canExtract() && oldLoad != null && oldLoad.canInsert(),
                "open the supply and load before moving " + lane);
            assemble(car, NORTH, SOUTH);
            test.expect(oldSource != null && oldLoad != null && !oldSource.canExtract() && !oldLoad.canInsert()
                    && oldSource.getAmount() == 0 && oldLoad.getCapacity() == 0
                    && oldSource.extract(64, true) == 0 && oldSource.extract(64, false) == 0
                    && oldLoad.insert(64, true) == 0 && oldLoad.insert(64, false) == 0,
                "the old electrical connections release their stores when boarding " + lane);
        });
        test.step(1156, () -> use(car, null, RELEASED));
        test.step(1176, () -> reloadAt(lane));
        test.step(1356, () -> {
            if (test.expect(stopped(stop, lane), "bring the electrical rig to its stop on " + lane)) park(stop);
        });
        test.step(1365, () -> {
            if (!exchange(stop, true, 3)) return;
            long center = offset(stop, UP), mill = offset(center, SOUTH), supply = offset(center, NORTH);
            var machine = PoweredMachines.at(world, x(mill), y(mill), z(mill));
            if (!test.expect(machine != null, "unload the pulverizer on " + lane)) return;
            var items = machine.contents();
            if (closed) {
                test.expect(items.equals(List.of(new ItemStack("Ore_Copper"))) && machine.getAmount() == 0
                        && BlockSides.energy(world, x(mill), y(mill), z(mill), NORTH) == SideMode.OFF,
                    "a closed port stays shut through travel and reload " + items);
            } else {
                test.expect(items.equals(List.of(new ItemStack("Circuitry_Dust_Copper"),
                            new ItemStack("Circuitry_Dust_Small_Copper", 3))),
                    "grind one ore aboard using the " + (generator ? "generator" : "battery") + " " + items);
            }
            long stored = generator ? Generators.at(world, x(supply), y(supply), z(supply)).getAmount()
                : Batteries.at(world, x(supply), y(supply), z(supply)).getAmount();
            long total = stored + machine.getAmount() + (closed ? 0 : 2400);
            test.expect(total == (generator ? 7680 : 8192), "account for production, work and storage on "
                + lane + " with " + total + " E");
            Bonds.release(world, center);
        });
    }

    private <T extends Component<ChunkStore>> void reloadProduction(long pos, Rail before, ComponentType<ChunkStore, T> type) {
        var entity = BlockModule.getBlockEntity(world, x(pos), y(pos), z(pos));
        if (!test.expect(type != null && entity != null && entity.isValid(), "the production rig has a live carrier")) return;
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var data = codec.encode(entity.getStore().getComponent(entity, type), new ExtraInfo());
        var read = codec.decode(data, new ExtraInfo());
        entity.getStore().replaceComponent(entity, type, read);
        var after = rail(pos);
        test.expect(after == read && after != before && after.phase() == before.phase()
                && data.equals(codec.encode(read, new ExtraInfo())), "restore the working rig at the current train position");
    }

    private long track(int i, int lane) { return pack(x + i, y, z + lane); }
    private long deck(int i, int lane) { return offset(track(i, lane), UP); }
    private Rail rail(long p) { return Rail.at(world, x(p), y(p), z(p)); }
    private MobileHold hold(long p) { return MobileHold.at(world, x(p), y(p), z(p)); }
    private boolean air(long p) { return Blocks.type(world, x(p), y(p), z(p)) == BlockType.EMPTY; }
    private void place(long p, String id, Direction face) { test.place(x(p), y(p), z(p), id, face); }
    private void put(long p, String id) { place(p, id, UP); }

    private boolean is(long p, String id) {
        var type = Blocks.type(world, x(p), y(p), z(p));
        return type != null && id.equals(Blocks.withoutState(type).getId());
    }

    private void clear() {
        for (int lane : List.of(MINE, FARM, FULL)) {
            for (int i = 1; i <= 15; i++) {
                for (int side = -3; side <= 3; side++) {
                    for (int h = 5; h >= -1; h--) {
                        long p = offset(track(i, lane), 0, h, side);
                        if (!air(p)) Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
                        if (Fluids.fluid(world, x(p), y(p), z(p)) != null) {
                            Fluids.set(world, x(p), y(p), z(p), null, 0);
                        }
                    }
                }
            }
        }
    }

    private int collect(int lane, ItemPort port) {
        return DroppedItems.collect(world, new Vector3d(x, y - 2, z + lane - 4),
            new Vector3d(x + 17, y + 7, z + lane + 4), port);
    }

    private void sweep() {
        for (int lane : List.of(MINE, FARM, FULL)) collect(lane, ContainerPort.of(new SimpleItemContainer((short) 64)));
    }

    private void line(int lane, int gauge) {
        for (int i = 1; i <= 15; i++) {
            for (int side = -3; side <= 3; side++) put(offset(track(i, lane), 0, -1, side), STONE);
        }
        for (int i = START - 1; i <= END; i++) {
            long p = track(i, lane);
            int kind = i == START ? Rail.DETECTOR : Rail.STRAIGHT;
            test.expect(Blocks.place(world, x(p), y(p), z(p), Railways.track(gauge).get(kind), EASTBOUND),
                "lay workshop track " + gauge + " at " + i);
        }
    }

    private void build() {
        sweep();
        line(MINE, Rail.COMPACT);
        line(FARM, Rail.STANDARD);
        line(FULL, Rail.WIDE);
        put(deck(6, MINE), STONE);
        put(deck(7, MINE), ORE);
        put(safe, CHEST);
        // The standard hand can now bridge air. Keep its first two targets occupied and leave the third unsupported.
        if (standard) {
            put(deck(START, MINE - 3), DIRT);
            put(deck(START + 1, MINE - 3), DIRT);
        } else put(offset(paved, DOWN), DIRT);
        put(offset(paved, 1, -1, 0), DIRT);
        for (long plant : List.of(oak, ripe, young)) put(offset(plant, DOWN), DIRT);
        for (int h = 0; h < 3; h++) put(offset(oak, 0, h, 0), LOG);
        put(offset(oak, 0, 3, 0), "Plant_Leaves_Oak");
        put(ripe, WHEAT + "_Eternal");
        put(young, WHEAT);
        put(deck(6, FULL), STONE);
        put(bonded, STONE);
        put(offset(bonded, SOUTH), STONE);
    }

    private static ItemStack frame(int lane) {
        return new ItemStack(Railways.WAGON).withMetadata("Chassis", Codec.INTEGER, lane);
    }

    private void use(long p, ItemStack item, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (item != null) hand.setItemStackForSlot((short) 0, item);
        var result = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, expected == PARKED && item != null);
        test.expect(result == expected && ItemStack.isEmpty(hand.getItemStack((short) 0)),
            "workshop wagon at " + BlockPos.toString(p) + " expected " + expected + " with empty hand, got " + result);
    }

    private void detect(long p, ItemStack sample) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, sample);
        test.expect(RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, false) == FILTERED
            && sample.equals(hand.getItemStack((short) 0)), "configure a workshop detector before assembly");
    }

    private void equip() {
        detect(home, new ItemStack(FluidContainers.WATER, 1));
        detect(farm, freight);
        detect(full, new ItemStack(FluidContainers.WATER, 1));
        for (int lane : List.of(MINE, FARM, FULL)) {
            use(track(START, lane), frame(lane), PARKED);
        }
        use(farm, frame(TRAILER), COUPLED);
        use(offset(farm, WEST), freight, LOADED);
        test.expect(rail(farm).cargo() == null && rail(farm).detects(world, farm),
            "an empty leading car still reports the matching cargo in its coupled trailer");
        for (int lane : List.of(MINE, FARM, FULL)) put(deck(START, lane), CHEST);
        place(deck(5, MINE), bit, EAST);
        place(deck(4, MINE - 1), hand, standard ? SOUTH : NORTH);
        put(offset(home, 0, 2, 0), standard ? KineticTank.BLOCK : TANK);
        place(deck(4, FARM + 1), standard ? MountedMachines.SAW : SAW, SOUTH);
        if (standard) {
            long reel = deck(4, FARM - 1);
            var north = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, 1)) == NORTH).findFirst().orElseThrow();
            test.expect(Blocks.place(world, x(reel), y(reel), z(reel), MountedMachines.HARVESTER, north),
                "mount an ordinary shaft harvester facing the crop");
        } else place(deck(4, FARM - 1), HARVESTER, NORTH);
        place(deck(5, FULL), bit, EAST);
        test.expect(Bonds.join(world, bonded, offset(bonded, SOUTH)) == 1, "protect a glued rock beyond the first cut");
        test.expect(Blocks.setState(world, x(ripe), y(ripe), z(ripe), "StageFinal"), "ripen one perennial");
    }

    private ItemPort box(long p) {
        var chest = hold(p);
        return chest == null ? null : chest.port(null);
    }

    private boolean configured(MobileTool tool) {
        return tool != null && STONE.equals(tool.sample()) && tool.extended() && (standard ? "USE" : "BUILD").equals(tool.operation(DEPLOYER));
    }

    private void load() {
        long chest = offset(home, UP), head = offset(chest, NORTH);
        if (standard) {
            var drill = deck(5, FULL);
            test.expect(Drills.sample(world, x(drill), y(drill), z(drill))
                    && Deployers.filter(world, x(head), y(head), z(head), new ItemStack(STONE)),
                "configure a regular shaft drill and a filtered Deployer before boarding");
        } else {
            MobileWorkshop.configure(world, x(head), y(head), z(head), new ItemStack(STONE), false);
            MobileWorkshop.configure(world, x(head), y(head), z(head), null, true);
        }
        MobileWorkshop.adjust(world, x(chest), y(chest), z(chest));
        long tank = offset(chest, UP);
        oldBox = box(chest);
        oldTank = FluidLookup.find(world, x(tank), y(tank), z(tank), UP);
        if (standard) test.expect(KineticTanks.wrench(world, x(tank), y(tank), z(tank)),
            "cover the regular fluid tank before boarding");
        test.expect(configured(MobileTool.at(world, head)) && oldBox != null && oldBox.insert(copper, false) == 4
            && oldBox.insert(new ItemStack(STONE), false) == 1 && oldTank != null && oldTank.insert("Water", WATER, false) == WATER,
            "supply a filtered long-reach builder, marked copper and a partially filled tank");
        var protectedBox = box(safe);
        test.expect(protectedBox != null && protectedBox.insert(reserve, false) == 2, "stock a separate machine in the drill path");
        var stopBox = offset(full, UP);
        test.expect(MobileWorkshop.adjust(world, x(stopBox), y(stopBox), z(stopBox), true) != null
            && hold(stopBox).waitForSpace(), "set the full wagon to wait before assembly");
        var blocked = box(stopBox);
        int inserted = 0;
        for (int i = 0; blocked != null && i < MobileHold.SLOTS; i++) inserted += blocked.insert(new ItemStack(TANK), false);
        test.expect(inserted == MobileHold.SLOTS && blocked.insert(new ItemStack(COBBLE), true) == 0,
            "no room aboard the third drill wagon");
    }

    private void assemble(long p, Direction... sides) {
        long anchor = offset(p, UP);
        for (var side : sides) {
            test.expect(Bonds.join(world, anchor, offset(anchor, side)) == 1, "glue a mobile attachment " + side);
        }
        if (!exchange(p, false, sides.length + 1)) return;
        test.expect(air(anchor) && Arrays.stream(sides).allMatch(d -> air(offset(anchor, d))
            && !Bonds.linked(world, anchor, offset(anchor, d))), "capture removes the placed cells and their glue");
    }

    private boolean exchange(long p, boolean release, int expected) {
        int actual = WagonBody.attach(world, p, release);
        var car = rail(p);
        return test.expect(actual == expected, (release ? "lower" : "lift") + " workshop at " + BlockPos.toString(p)
            + " expected " + expected + ", got " + actual + (car == null ? " missing rail" : " " + car.bodyStatus()));
    }

    private static MobileHold aboard(Rail car, boolean tank) {
        var cargo = RailWorkshopCargo.aboard(car);
        if (cargo == null) return null;
        for (var hold : cargo.holds()) if (hold.tank() == tank) return hold;
        return null;
    }

    private static MobileTool head(Rail car, String id) {
        var cargo = RailWorkshopCargo.aboard(car);
        if (cargo == null || car.body() == null) return null;
        for (var part : car.body().parts()) if (id.equals(part.id())) return cargo.tool(part);
        return null;
    }

    private static int count(MobileHold chest, String id) {
        if (chest == null) return 0;
        return chest.contents().stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private static boolean water(MobileHold tank) {
        return tank != null && tank.tank() && tank.amount() == WATER && "Water".equals(tank.fluid());
    }

    private boolean payload(Rail car) {
        var chest = aboard(car, false);
        return chest != null && chest.loading() && chest.contents().contains(copper) && water(aboard(car, true))
            && configured(head(car, hand)) && head(car, bit) != null && frame(MINE).equals(car.frame());
    }

    private void assemble() {
        assemble(home, EAST, NORTH, UP);
        assemble(farm, NORTH, SOUTH);
        assemble(full, EAST);
        if (standard) {
            var hold = aboard(rail(home), true);
            var valve = hold == null ? null : hold.fluidPort(null);
            test.expect(hold != null && hold.section() != null && "Covered".equals(hold.section().carriedState())
                    && valve != null && valve.capacity() == KineticTank.capacityPerSection()
                    && valve.insert("Lava", 500, false) == 0 && valve.extract("Water", 234, false) == 234
                    && valve.insert("Water", 234, false) == 234,
                "a regular wagon tank keeps its shutters and exact working capacity");
        }
        test.expect(rail(home).detects(world, home) && !rail(full).detects(world, full),
            "a filled canister selects the matching onboard tank and ignores plain storage");
        test.expect(payload(rail(home)) && count(aboard(rail(home), false), STONE) == 1
            && WagonBody.attach(world, home, false) == -5, "the loaded workshop is attached exactly once");
        test.expect(oldBox != null && oldBox.extract(99, s -> true, false) == null && oldBox.insert(copper, false) == 0
            && oldTank != null && oldTank.extract("Water", WATER, false) == 0 && oldTank.insert("Water", WATER, false) == 0,
            "cached item and fluid ports cannot modify captured inventory");
    }

    private void depart() {
        for (long p : List.of(home, farm, full)) use(p, null, RELEASED);
        test.expect(WagonBody.attach(world, home, true) == -1 && payload(rail(home)),
            "the brake must be set before unloading a workshop");
    }

    private void observe() {
        if (reloaded) {
            var current = rail(home);
            if (current != null && current.phase() > 0 && is(deck(6, MINE), STONE)) {
                var cutter = head(current, bit);
                rollingCut |= cutter != null && "Working".equals(cutter.action(world.getTick()));
            }
            return;
        }
        var car = rail(home);
        var drill = head(car, bit);
        if (drill == null) return;
        if (car.phase() == 0 && "Working".equals(drill.action(world.getTick())) && is(deck(6, MINE), STONE)) {
            working = true;
        }
        if (car.phase() <= 0) return;
        reloaded = true;
        test.expect(working && air(deck(6, MINE)) && is(deck(7, MINE), ORE)
            && count(aboard(car, false), COBBLE) == 1, "drill winds up before rolling and cuts only the first cell");
        var surfaces = RailPlatforms.entities(world, x(home), y(home), z(home));
        test.expect(surfaces.size() > 2 && surfaces.stream().allMatch(ref -> {
            var model = ref.getStore().getComponent(ref, ModelComponent.getComponentType());
            return model != null && "Kinetic_Rail_Contact".equals(model.getModel().getModelAssetId());
        }), "moving drill and deck collisions use only invisible contacts");
        reload(car, ChunkStore.REGISTRY.getData().getComponentType("KineticRail"));
        // A new obstruction after the departure check must stop this stroke in flight, then clear exactly once.
        put(deck(6, MINE), STONE);
    }

    /** Replace the moving component in place so the next cut runs on the decoded cargo. */
    private <T extends Component<ChunkStore>> void reload(Rail before, ComponentType<ChunkStore, T> type) {
        var entity = BlockModule.getBlockEntity(world, x(home), y(home), z(home));
        if (!test.expect(type != null && entity != null && entity.isValid(), "live workshop rail for reload")) return;
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var data = codec.encode(entity.getStore().getComponent(entity, type), new ExtraInfo());
        var copy = codec.decode(data, new ExtraInfo());
        var clone = before.clone();
        test.expect(data.equals(codec.encode(copy, new ExtraInfo())) && data.equals(Rail.CODEC.encode(clone, new ExtraInfo()))
            && payload(clone) && aboard(clone, false) != aboard(before, false) && aboard(clone, true) != aboard(before, true)
            && head(clone, hand) != head(before, hand), "clone and save retain independent mobile settings and holds");
        entity.getStore().replaceComponent(entity, type, copy);
        var after = rail(home);
        test.expect(after == copy && after != before && payload(after) && after.phase() == before.phase()
            && after.contents().equals(before.contents()) && after.heading() == EAST,
            "restore the in-flight workshop with its paid frame, first drop, settings, heading and motion");
        test.expect(after.detects(world, home), "the selected tank liquid still matches after a rail reload");
    }

    private boolean stopped(long p, int lane) {
        var car = rail(p);
        return car != null && car.phase() == 0 && car.heading() == EAST && frame(lane).equals(car.frame())
            && car.body() != null;
    }

    private void park(long p) {
        var car = rail(p);
        if (car != null && car.occupied() && !car.parked()) use(p, null, PARKED);
    }

    private void checkFull() {
        var chest = aboard(rail(full), false);
        var drill = head(rail(full), bit);
        test.expect(stopped(full, FULL) && drill != null && !drill.done() && !drill.status().isBlank()
            && count(chest, TANK) == MobileHold.SLOTS && is(deck(6, FULL), STONE)
            && count(chest, COBBLE) == 0, "a full wagon waits through repeated impacts without removing the rock");
        park(full);
        exchange(full, true, 2);
    }

    private void makeRoom() {
        if (standard) {
            long bitCell = deck(5, FULL);
            var saved = Drills.at(world, x(bitCell), y(bitCell), z(bitCell));
            test.expect(saved != null && STONE.equals(saved.material()), "set-down restores the shaft drill's material filter");
        }
        var chest = box(offset(full, UP));
        test.expect(chest != null && new ItemStack(TANK).equals(chest.extract(1, s -> true, false))
            && count(hold(offset(full, UP)), TANK) == MobileHold.SLOTS - 1, "unload exactly one of the full wagon's tanks");
        if (exchange(full, false, 2)) use(full, null, RELEASED);
    }

    private boolean mined(MobileHold chest) {
        return chest != null && chest.loading() && chest.contents().size() == 4 && chest.contents().contains(copper)
            && count(chest, COBBLE) == 2 && count(chest, "Ore_Iron") == 1 && count(chest, "Rock_Slate_Cobble") == 1;
    }

    private void arrivals() {
        var car = rail(mineStop);
        test.expect(rollingCut, "an in-flight drill winds up on a new obstruction between rail centres");
        test.expect(reloaded && stopped(mineStop, MINE) && payload(car) && mined(aboard(car, false))
            && air(deck(6, MINE)) && air(deck(7, MINE)), "mine both stones and the ore once each across the moving reload");
        test.expect(is(paved, STONE) && air(offset(paved, SOUTH)) && air(offset(paved, EAST)),
            "an extended side deployer spends its only stone on the first eligible cell");
        if (standard) test.expect(is(deck(START, MINE - 3), DIRT) && is(deck(START + 1, MINE - 3), DIRT)
            && air(offset(paved, DOWN)), "the regular deployer skips occupied cells before bridging an air gap");
        var protectedBox = hold(safe);
        test.expect(protectedBox != null && protectedBox.contents().equals(List.of(reserve)),
            "the drill stops before a loaded machine without taking or replacing its stock");
        long resumed = track(5, FULL);
        var chest = aboard(rail(resumed), false);
        test.expect(stopped(resumed, FULL) && air(deck(6, FULL)) && count(chest, TANK) == MobileHold.SLOTS - 1
            && count(chest, COBBLE) == 1 && is(bonded, STONE) && is(offset(bonded, SOUTH), STONE)
            && Bonds.linked(world, bonded, offset(bonded, SOUTH)), "resume after making room and stop before a bonded obstacle");
        var trailer = rail(offset(farmStop, WEST));
        test.expect(trailer != null && trailer.coupled() && trailer.length() == 2 && trailer.index() == 1
            && trailer.contents().equals(List.of(frame(TRAILER), freight)) && RailWorkshopCargo.aboard(trailer) == null,
            "the trailing wagon follows both working heads with its own paid frame and marked cargo intact");
        var harvest = aboard(rail(farmStop), false);
        test.expect(stopped(farmStop, FARM) && count(harvest, LOG) == 3 && air(oak) && air(offset(oak, UP))
            && air(offset(oak, 0, 2, 0)) && is(offset(oak, DOWN), DIRT), "side saw takes all three logs and leaves the soil");
        test.expect(count(harvest, "Plant_Crop_Wheat_Item") >= 1 && is(ripe, WHEAT + "_Eternal")
            && "Stage1".equals(Blocks.state(world, x(ripe), y(ripe), z(ripe))) && is(young, WHEAT),
            "harvester resets a ripe perennial, gathers the grain and leaves the immature neighbor");
        for (long p : List.of(mineStop, farmStop, resumed)) park(p);
        put(offset(mineStop, 0, 2, 0), STONE);
    }

    private void setDown() {
        long chest = offset(mineStop, UP);
        exchange(mineStop, true, -4);
        test.expect(payload(rail(mineStop)) && mined(aboard(rail(mineStop), false))
            && is(offset(chest, UP), STONE) && air(chest) && air(offset(chest, NORTH)) && air(offset(chest, EAST)),
            "an obstructed tank prevents the entire set-down without unloading cargo");
        put(offset(chest, UP), "air");
        var mountedChest = aboard(rail(mineStop), false);
        var mountedTank = aboard(rail(mineStop), true);
        var hatch = mountedChest == null ? null : mountedChest.port(null);
        var valve = mountedTank == null ? null : mountedTank.fluidPort(null);
        if (exchange(mineStop, true, 4)) {
            test.expect(hatch != null && hatch.extract(99, s -> true, false) == null && hatch.insert(copper, false) == 0
                && valve != null && valve.extract("Water", WATER, false) == 0 && valve.insert("Water", WATER, false) == 0,
                "set-down invalidates the detached cargo ports");
        }
        for (long p : List.of(farmStop, track(5, FULL))) {
            var chestAboard = aboard(rail(p), false);
            if (chestAboard == null) continue;
            var cargo = chestAboard.contents();
            if (!exchange(p, true, p == farmStop ? 3 : 2)) continue;
            var placed = hold(offset(p, UP));
            test.expect(placed != null && cargo.equals(placed.contents()) && RailWorkshopCargo.aboard(rail(p)) == null,
                "all collected stacks pass from one wagon to one placed chest at " + BlockPos.toString(p));
        }
    }

    private boolean facing(long p, String id, Direction face) {
        return is(p, id) && MobileWorkshop.face(world, p) == face;
    }

    private void take(long p, RailOrders.Result expected, ItemStack paid) {
        var hand = new SimpleItemContainer((short) 1);
        var result = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, true);
        test.expect(result == expected && paid.equals(hand.getItemStack((short) 0)),
            "recover " + paid.getItemId() + " at " + BlockPos.toString(p) + " with original metadata, got " + result);
    }

    private void inspect() {
        long chest = offset(mineStop, UP), deployer = offset(chest, NORTH), tank = offset(chest, UP);
        var car = rail(mineStop);
        test.expect(car != null && car.contents().equals(List.of(frame(MINE))) && RailWorkshopCargo.aboard(car) == null
            && mined(hold(chest)), "the bare chassis retains no second inventory");
        var fluid = FluidLookup.find(world, x(tank), y(tank), z(tank), UP);
        test.expect(fluid != null && fluid.amount() == WATER && "Water".equals(fluid.fluid())
                && (standard ? "Covered".equals(Blocks.state(world, x(tank), y(tank), z(tank))) : water(hold(tank))),
            "the original tank lands with its shutters and all 1,375 mB");
        test.expect(facing(offset(chest, EAST), bit, EAST) && facing(deployer, hand, NORTH)
            && configured(MobileTool.at(world, deployer)) && Bonds.group(world, chest).length == 4
            && Bonds.linked(world, chest, deployer) && Bonds.linked(world, chest, tank)
            && Bonds.linked(world, chest, offset(chest, EAST)), "restore every seam, head direction and builder setting");
        if (standard) {
            var arm = Deployer.at(world, x(deployer), y(deployer), z(deployer));
            test.expect(arm != null && arm.hand() == null && arm.insert(new ItemStack(STONE), false) == 1,
                "put a paid stone in the recovered hand before the emergency lift");
        }
        if (exchange(mineStop, false, 4)) {
            test.expect(payload(rail(mineStop)) && mined(aboard(rail(mineStop), false)),
                "lift the recovered workshop without consuming a second load");
        }
        take(offset(farmStop, WEST), COLLECTED, freight);
        take(offset(farmStop, WEST), RECOVERED, frame(TRAILER));
        take(farmStop, RECOVERED, frame(FARM));
        take(track(5, FULL), RECOVERED, frame(FULL));
    }

    private void breakRail() {
        for (int lane : List.of(MINE, FULL)) {
            int loose = collect(lane, ContainerPort.of(new SimpleItemContainer((short) 64)));
            test.expect(loose == 0, "no loose items from mobile storage or drilling on lane " + lane + ", got " + loose);
        }
        put(mineStop, "air");
    }

    private void recover() {
        var drops = ContainerPort.of(new SimpleItemContainer((short) 32));
        int actual = collect(MINE, drops);
        var expected = new java.util.ArrayList<>(List.of(frame(MINE), new ItemStack(CHEST), new ItemStack(bit), new ItemStack(hand),
            copper, new ItemStack(COBBLE, 2), new ItemStack("Ore_Iron"), new ItemStack("Rock_Slate_Cobble")));
        if (standard) expected.add(new ItemStack(STONE));
        int total = 1; // One sealed tank in addition to the paid blocks and their cargo.
        boolean complete = true;
        for (var stack : expected) {
            total += stack.getQuantity();
            complete &= stack.equals(drops.extract(99, stack::equals, false));
        }
        var shell = drops.extract(1, s -> (standard ? KineticTank.BLOCK : TANK).equals(s.getItemId()), false);
        var section = KineticTank.stored(shell);
        var water = standard ? (section == null ? null : section.carriedPort()) : MobileHold.stored(shell);
        if (standard) test.expect(section != null && "Covered".equals(section.carriedState()),
            "a recovered regular tank still has its shutters");
        test.expect(complete && water != null && water.amount() == WATER && "Water".equals(water.fluid())
            && actual == total && drops.extract(99, s -> true, false) == null,
            "rail break returns the exact frame, tools, sealed water, marked load and all four drops once, got " + actual);
        long chest = offset(mineStop, UP);
        test.expect(air(chest) && air(offset(chest, UP)) && air(offset(chest, NORTH)) && air(offset(chest, EAST)),
            "breaking the frame cannot also rebuild its machine");
    }

    static void recoveredSection(SelfTest test, World world, PretendPlayer visitor, int x, int y, int z) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var items = bar.getInventory();
        byte before = bar.getActiveSlot();
        short slot = (short) Math.max(0, before);
        var held = items.getItemStack(slot);
        if (!test.expect(Blocks.type(world, x, y, z) == BlockType.EMPTY, "clear shelf for the recovered tank")) return;
        try {
            if (before < 0) bar.setActiveSlot((byte) slot, actor, store);
            var section = new KineticTank();
            section.carriedPort().insert("Water", WATER, false);
            var shell = section.sealed();
            for (boolean cancel : new boolean[]{true, false}) {
                items.setItemStackForSlot(slot, shell, false);
                var placement = new PlaceBlockEvent(world.getChunkStore(), shell, new Vector3i(x, y, z), RotationTuple.NONE);
                store.invoke(actor, placement);
                test.expect(!placement.isCancelled(), "accept a single sealed section from the selected hotbar slot");
                if (cancel) placement.setCancelled(true);
                // A cancelled placement can be followed by an unrelated bare shell in the same cell.
                var placed = Blocks.place(world, x, y, z, KineticTank.BLOCK, UP);
                var tank = FluidLookup.find(world, x, y, z, UP);
                test.expect(placed && tank != null && (cancel ? tank.amount() == 0
                        : tank.amount() == WATER && tank.extract("Water", WATER, false) == WATER),
                    cancel ? "a cancelled tank placement cannot fill a later shell" : "restore every mB from the recovered rail section");
                Blocks.place(world, x, y, z, "air", UP);
            }
        } finally {
            if (ItemStack.isEmpty(held)) items.removeItemStackFromSlot(slot, false);
            else items.setItemStackForSlot(slot, held, false);
            if (before < 0) bar.setActiveSlot(before, actor, store);
        }
    }

    private void cleanup() {
        test.expect(collect(MINE, ContainerPort.of(new SimpleItemContainer((short) 32))) == 0,
            "no delayed duplicate workshop drops");
        for (long p : List.of(safe, offset(farmStop, UP), deck(5, FULL))) {
            var port = box(p);
            if (port == null) continue;
            for (int slot = 0; slot < MobileHold.SLOTS; slot++) {
                if (port.extract(999, s -> true, false) == null) break;
            }
        }
        Bonds.release(world, bonded);
        clear();
    }
}
