package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.bearing.DoorDisplays;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.Sequencer.Mode;
import com.hytaleinfinite.kinetic.power.Sequencer.Step;
import com.hytaleinfinite.kinetic.power.Windmill;
import com.hytaleinfinite.kinetic.power.Windmills;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A timber rotor, two separately glued hands, a split turn, a switch on an arm and a ride. */
record RotationTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String WOOD = "Wood_Hardwood_Planks";
    private static final String GOLD = "Rock_Gold_Brick_Smooth";
    private static final String FRAME = "Kinetic_Sail_Frame";
    private static final int ARM = 14;
    private static final int CLOCK = 22;

    int schedule() {
        test.step(0, this::clear);
        test.step(12, this::build);
        largeCloth();
        test.step(26, this::prepare);
        test.step(38, this::blocked);
        test.step(46, this::start);
        test.step(67, this::waiting);
        test.step(86, this::spinning);
        test.step(110, this::landed);
        test.step(133, this::obstructed);
        test.step(174, this::restart);
        test.step(193, this::finish);
        connectedTanks();
        windmillDelivery();
        rotatingFunnel();
        return 493;
    }

    private void largeCloth() {
        int a = x + 16, b = y + 8, c = z + 15;
        long hub = pos(16, 9, 15);
        test.step(12, () -> {
            put(16, 8, 15, "Kinetic_Windmill_Bearing", UP);
            for (int i = 10; i <= 22; i++) for (int j = 10; j <= 20; j++)
                put(i, 9, j, i == 16 && j == 15 ? FRAME : "Cloth_Block_Wool_Blue", UP);
        });
        test.step(19, () -> {
            put(13, 10, 15, "Furniture_Crude_Chest_Small", UP);
            put(19, 10, 17, "Deco_Lantern", UP);
            put(17, 10, 15, MobileWorkshop.DRILL, UP);
            put(18, 10, 18, MobileWorkshop.TANK, UP);
            for (int i = 15; i <= 17; i++) for (int k = 14; k <= 16; k++)
                if (i != 16 || k != 15) put(i, 11, k, "Rock_Stone", UP);
        });
        test.step(26, () -> {
            test.expect(Bonds.join(world, pos(10, 9, 10), pos(22, 9, 20)) > 0
                    && Bonds.group(world, hub).length == 143,
                "a bonded cloth rotor can exceed the old 128-piece limit");
            var stock = BlockMotion.storage(world, pos(13, 10, 15));
            if (test.expect(stock != null, "a closed chest can ride the mill")) {
                stock.setItemStackForSlot((short) 0, new ItemStack("Kinetic_Shaft", 7));
            }
            test.expect(Bonds.join(world, pos(13, 9, 15), pos(13, 10, 15)) > 0
                    && Bonds.join(world, pos(18, 9, 18), pos(18, 10, 18)) > 0
                    && Bonds.join(world, pos(17, 9, 15), pos(17, 10, 15)) > 0
                    && Bonds.group(world, pos(19, 10, 17)).length == 1, "glue the drill and chest and leave the lantern on its support");
            var msg = Windmills.use(world, a, b, c);
            test.expect(msg == null && Windmills.at(world, a, b, c).rotorSize() == 147,
                "select wool, chest and attached lantern on the large rotor · " + msg);
        });
        test.step(78, () -> {
            var water = FluidLookup.find(world, x + 18, y + 10, z + 18, UP);
            test.expect(water != null && water.insert("Water", 1280, false) == 1280, "fill a tank on a turning windmill");
        });
        test.step(98, () -> {
            var mill = Windmills.at(world, a, b, c);
            test.expect(Windmills.displayed(world, a, b, c) == 147 && mill.sailCount() == 143
                    && Windmills.display(world, pos(16, 8, 15), pos(19, 10, 17)) != null,
                "a chest and supported lantern turn without contributing any sail area");
            test.expectSpeed(a, b, c, -16, "the larger selection still obeys the wind speed cap");
            if (mill.isTurning()) Windmills.use(world, a, b, c);
            test.expect(Bonds.release(world, hub) > 0 && Bonds.group(world, hub).length == 1,
                "separate the wool panels from the hub");
            var stock = BlockMotion.storage(world, pos(13, 10, 15));
            test.expect(stock != null && new ItemStack("Kinetic_Shaft", 7).equals(stock.getItemStack((short) 0)),
                "the chest keeps its seven shafts across the spin");
            int removed = 0, away = 0;
            for (int i = 15; i <= 17; i++) for (int k = 14; k <= 16; k++) {
                if (i == 16 && k == 15) continue;
                if (!has(i, 11, k, "Rock_Stone")) {
                    removed++;
                    if (i != 17 || k != 15) away++;
                } else put(i, 11, k, "air", UP);
            }
            var drops = stock == null ? 0 : com.hytaleinfinite.api.item.Containers.stacks(stock).stream()
                .filter(s -> s.getItemId().equals("Rock_Stone_Cobble")).mapToInt(ItemStack::getQuantity).sum();
            test.expect(away > 0 && drops == removed && has(17, 10, 15, MobileWorkshop.DRILL),
                "the windmill drill works away from its starting cell and deposits every cut · " + removed + "/" + drops);
            if (stock != null) stock.clear();
            var water = FluidLookup.find(world, x + 18, y + 10, z + 18, UP);
            test.expect(water != null && water.amount() == 1280 && water.extract("Water", 1280, false) == 1280,
                "the windmill keeps turning through a tank state change and retains all water");
            put(18, 10, 18, "air", UP);
            put(17, 10, 15, "air", UP);
            put(13, 10, 15, "air", UP);
        });
        test.step(108, () -> {
            var msg = Windmills.use(world, a, b, c);
            test.expect(msg == null && Windmills.at(world, a, b, c).rotorSize() == 144,
                "a bare frame carries a connected sheet of unglued wool and its lantern · " + msg);
        });
        test.step(186, () -> {
            var mill = Windmills.at(world, a, b, c);
            var saved = Windmill.CODEC.encode(mill, new ExtraInfo());
            var decoded = Windmill.CODEC.decode(saved, new ExtraInfo());
            test.expect(Windmills.displayed(world, a, b, c) == 144 && decoded.rotorSize() == 144
                    && decoded.sailCount() == 143 && saved.equals(Windmill.CODEC.encode(decoded, new ExtraInfo())),
                "an unglued wool bank survives save and load with all panels");
            if (mill.isTurning()) Windmills.use(world, a, b, c);
            test.expect(has(10, 9, 10, "Cloth_Block_Wool_Blue") && Windmills.displayed(world, a, b, c) == 0,
                "release the cloth rotor without losing any wool");
        });
    }

    private void connectedTanks() {
        long port = pos(3, 1, 17), bottom = pos(5, 1, 17), top = pos(5, 2, 17);
        test.step(12, () -> {
            put(3, 1, 17, MobileWorkshop.FLUID, SOUTH);
            put(3, 1, 19, MobileWorkshop.FLUID, Direction.NORTH);
            put(3, 1, 20, MobileWorkshop.TANK, UP);
            put(5, 1, 17, KineticTank.BLOCK, UP);
            put(5, 2, 17, KineticTank.BLOCK, UP);
        });
        test.step(19, () -> {
            var supply = FluidLookup.find(world, x + 5, y + 1, z + 17, UP);
            test.expect(supply != null && supply.capacity() == KineticTank.capacityPerSection() * 2
                    && supply.insert("Water", 8750, false) == 8750, "prime both sections of a regular carried tank");
        });
        for (int i = 20; i < 74; i++) {
            long[] payload = i < 34 ? new long[]{port, bottom} : new long[]{port, bottom, top};
            test.step(i, () -> WorkshopStep.prepare(world, payload, Direction.EAST, new LongOpenHashSet(), false, false, port));
        }
        test.step(33, () -> test.expect(MobileHold.at(world, x + 3, y + 1, z + 20).amount() == 0
                && FluidLookup.find(world, x + 3, y + 1, z + 19, UP) == null,
            "one carried section cannot expose or drain its stationary neighbour"));
        test.step(70, () -> {
            var ports = FluidLookup.findAll(world, x + 3, y + 1, z + 19, UP);
            if (!test.expect(ports.size() == 1 && ports.getFirst().capacity() == KineticTank.capacityPerSection() * 2,
                    "one port serves the whole two-section tank · " + ports.size())) return;
            var link = ports.getFirst();
            test.expect(link.amount() == 750 && MobileHold.at(world, x + 3, y + 1, z + 20).amount() == 8000,
                "the fixed tank fills and exactly 750 mB stay on the carriage · " + link.amount());
            test.later(9, () -> {
                test.expect(link.extract("Water", 1, false) == 0, "an expired station valve cannot drain a regular tank");
                test.expect(WorkshopStep.run(world, new long[]{port, bottom, top}, Direction.EAST, new LongOpenHashSet(),
                        false, true).servicing(), "a returning carriage reconnects before it moves");
            });
        });
    }

    private void windmillDelivery() {
        int a = x + 16, b = y + 8, c = z + 15;
        long spindle = pos(16, 9, 15);
        test.step(194, () -> {
            put(13, 10, 15, MobileWorkshop.ITEMS, UP);
            put(19, 10, 15, MobileWorkshop.FLUID, UP);
            put(16, 10, 14, MobileWorkshop.CHEST, UP);
            put(16, 10, 16, MobileWorkshop.TANK, UP);
            put(17, 10, 17, KineticTank.BLOCK, UP);
            put(17, 11, 17, KineticTank.BLOCK, UP);
            put(13, 12, 15, MobileWorkshop.ITEMS, Direction.DOWN);
            put(13, 13, 15, MobileWorkshop.CHEST, UP);
            put(19, 13, 15, MobileWorkshop.FLUID, Direction.DOWN);
            put(19, 14, 15, MobileWorkshop.TANK, UP);
            for (int j : new int[]{12, 18}) {
                put(16, 12, j, MobileWorkshop.ITEMS, Direction.DOWN);
                put(16, 13, j, MobileWorkshop.CHEST, UP);
            }
        });
        test.step(204, () -> {
            test.expect(Bonds.join(world, pos(10, 9, 10), pos(22, 9, 20)) > 0
                    && Bonds.join(world, pos(13, 9, 15), pos(13, 10, 15)) > 0
                    && Bonds.join(world, pos(19, 9, 15), pos(19, 10, 15)) > 0
                    && Bonds.join(world, pos(16, 9, 14), pos(16, 10, 14)) > 0
                    && Bonds.join(world, pos(16, 9, 16), pos(16, 10, 16)) > 0
                    && Bonds.join(world, pos(17, 9, 17), pos(17, 11, 17)) > 0,
                "mount both interfaces and both holds on the cloth rotor");
            var box = ItemLookup.find(world, a, y + 10, c - 1, UP);
            var tank = FluidLookup.find(world, a, y + 10, c + 1, UP);
            test.expect(box != null && box.insert(new ItemStack("Kinetic_Shaft", 17), false) == 17
                    && tank != null && tank.insert("Water", 1250, false) == 1250, "prime windmill cargo");
            var sections = FluidLookup.find(world, a + 1, b + 2, c + 2, UP);
            test.expect(sections != null && sections.insert("Water", 750, false) == 750, "add a standard tank beside the mobile tank");
            var result = Windmills.use(world, a, b, c);
            test.expect(result == null && Windmills.at(world, a, b, c).rotorSize() == 150,
                "assemble two windmill ports · " + result);
        });
        test.step(267, () -> {
            var items = MobileHold.at(world, x + 13, y + 13, c);
            var liquids = MobileHold.at(world, x + 19, y + 14, c);
            test.expect(items.contents().equals(java.util.List.of(new ItemStack("Kinetic_Shaft", 17)))
                    && liquids.amount() == 2000 && "Water".equals(liquids.fluid())
                    && MobileHold.at(world, a, y + 10, c - 1).contents().isEmpty()
                    && MobileHold.at(world, a, y + 10, c + 1).amount() == 0
                    && FluidLookup.find(world, a + 1, b + 2, c + 2, UP).amount() == 0,
                "transfer once across one and two clear cells from the real rotating holds · "
                    + items.contents() + "/" + liquids.amount());
            test.expectSpeed(a, b, c, 0, "a docked windmill pauses its power output");
            test.expect(Windmills.carries(world, pos(13, 10, 15))
                    && ItemLookup.find(world, x + 13, y + 12, c, UP) != null,
                "fixed interface offers direct access to the rotating hold until departure");
            test.when(() -> KineticNetworks.of(world).speed(a, b, c) != 0, 80, () -> {
                test.expectSpeed(a, b, c, -16, "windmill resumes after the transfer idle time");
                var box = ItemLookup.find(world, a, y + 10, c - 1, UP);
                test.expect(ItemLookup.find(world, x + 13, y + 12, c, UP) == null
                        && box != null && box.insert(new ItemStack("Kinetic_Gearbox", 3), false) == 3,
                    "unlatch before loading cargo for the next alignment");
            });
        });
        test.step(373, () -> {
            var south = MobileHold.at(world, a, y + 13, c + 3);
            var north = MobileHold.at(world, a, y + 13, c - 3);
            var expected = java.util.List.of(new ItemStack("Kinetic_Gearbox", 3));
            test.expect((north.contents().equals(expected) && south.contents().isEmpty()
                    || south.contents().equals(expected) && north.contents().isEmpty())
                    && MobileHold.at(world, a, y + 10, c - 1).contents().isEmpty(),
                "the rotated port docks at its new coordinates only · " + north.contents() + "/" + south.contents());
            if (Windmills.at(world, a, b, c).isTurning()) Windmills.use(world, a, b, c);
            test.expect(!Windmills.carries(world, pos(13, 10, 15))
                    && ItemLookup.find(world, a, y + 12, c - 3, UP) == null
                    && ItemLookup.find(world, a, y + 12, c + 3, UP) == null
                    && Bonds.release(world, spindle) > 0, "taking down a docked rotor closes its live ports");
        });
    }

    private void rotatingFunnel() {
        int a = x + 16, b = y + 8, c = z + 15;
        var marked = new ItemStack("Ingredient_Bar_Copper", 9).withMetadata("Rotor", com.hypixel.hytale.codec.Codec.INTEGER, 17);
        test.step(381, () -> {
            put(13, 10, 15, "air", UP);
            put(19, 10, 15, "air", UP);
            put(16, 10, 16, "air", UP);
            put(17, 11, 17, "air", UP);
            put(17, 10, 17, "air", UP);
            test.expect(Blocks.place(world, a - 3, b + 2, c, "Kinetic_Funnel", GatePlacement.towards(Direction.DOWN)),
                "fit a collecting funnel three cells off the spindle");
        });
        test.step(390, () -> {
            var gate = BeltGate.at(world, a - 3, b + 2, c);
            if (!test.expect(gate != null, "rotor has a funnel control")) return;
            gate.flow(BeltGate.Flow.COLLECT);
            test.expect(Bonds.join(world, pos(10, 9, 10), pos(22, 9, 20)) > 0
                    && Bonds.join(world, pos(13, 9, 15), pos(13, 10, 15)) > 0
                    && Bonds.join(world, pos(16, 9, 14), pos(16, 10, 14)) > 0,
                "attach the funnel and a separate chest to the same rotor");
            var result = Windmills.use(world, a, b, c);
            test.expect(result == null && Windmills.at(world, a, b, c).rotorSize() == 146,
                "start the windmill with its collecting lip · " + result);
            for (int side : new int[]{-2, 2}) {
                DroppedItems.spawn(world, new Vector3d(a - 1.5, b + 2.2, c + .5 + side), new Vector3d(), marked);
            }
        });
        test.step(463, () -> {
            var hold = MobileHold.at(world, a, b + 2, c - 1);
            test.expect(hold != null && hold.contents().stream().filter(s -> s.getItemId().equals(marked.getItemId()))
                    .toList().equals(java.util.List.of(marked)),
                "the funnel visits a diagonal cell and collects its entire marked stack · " + (hold == null ? null : hold.contents()));
            test.expect(Windmills.carries(world, pos(13, 10, 15)) && ItemLookup.find(world, a - 3, b + 2, c, UP) == null,
                "a moving funnel has no second inlet below the rotating display");
            if (Windmills.at(world, a, b, c).isTurning()) Windmills.use(world, a, b, c);
            test.expect(Bonds.release(world, pos(16, 9, 15)) > 0, "take down the collecting rotor");
        });
    }

    private void clear() {
        // The assigned chunk can generate below the water line. A waterlogged
        // board must stay immovable in gameplay, so drain the test cell first.
        for (int i = 0; i < 28; i++) {
            for (int j = 0; j <= 23; j++) {
                for (int h = 10; h >= 0; h--) {
                    int a = x + i, b = y + h, c = z + j;
                    if (Fluids.fluid(world, a, b, c) != null) Fluids.set(world, a, b, c, null, 0);
                    if (Blocks.type(world, a, b, c) != BlockType.EMPTY) Blocks.place(world, a, b, c, "air", UP);
                }
            }
        }
    }

    private long pos(int i, int h, int j) {
        return BlockPos.pack(x + i, y + h, z + j);
    }

    private void put(int i, int h, int j, String id, Direction d) {
        test.expect(Blocks.place(world, x + i, y + h, z + j, id, d), "rotary fixture places " + id + " at " + i + "/" + h + "/" + j);
    }

    private boolean has(int i, int h, int j, String name) {
        var type = Blocks.withoutState(Blocks.type(world, x + i, y + h, z + j));
        return type != null && name.equals(type.getId());
    }

    private void build() {
        put(5, 5, 3, "Kinetic_Windmill_Bearing", SOUTH);
        for (int i = -2; i <= 2; i++) {
            for (int h = -2; h <= 2; h++) {
                int r = Math.max(Math.abs(i), Math.abs(h));
                if (r == 2) put(5 + i, 5 + h, 4, Math.abs(i * h) == 4 ? FRAME
                    : h == 0 ? "Cloth_Block_Wool_Blue" : "Kinetic_Sail", SOUTH);
                else if (i == 0 || h == 0) put(5 + i, 5 + h, 4, WOOD, UP);
            }
        }
        put(ARM, 0, 5, MOTOR, UP);
        put(ARM, 1, 5, "Kinetic_Sequenced_Gearshift", UP);
        put(ARM, 2, 5, Bearings.MECHANICAL, UP);
        put(ARM, 3, 5, WOOD, UP);
        put(ARM, 3, 6, WOOD, UP);
        put(ARM, 3, 7, GOLD, SOUTH);
        put(CLOCK, 0, 6, MOTOR, UP);
        put(CLOCK, 1, 6, Bearings.CLOCKWORK, UP);
        for (int j = 3; j <= 6; j++) {
            put(CLOCK, 3, j, WOOD, UP);
            if (j >= 4) put(CLOCK, 2, j, GOLD, UP);
        }
        put(7, 0, 18, MOTOR, UP);
        put(7, 1, 18, Bearings.MECHANICAL, UP);
        put(7, 2, 18, WOOD, UP);
        put(7, 2, 19, WOOD, UP);
        put(7, 2, 20, LinearMotion.CONTROL, SOUTH);
        put(22, 0, 18, MOTOR, UP);
        put(22, 1, 18, Bearings.TABLE, UP);
    }

    private void prepare() {
        test.expect(Blocks.setState(world, x + 5, y + 7, z + 4, "TintPurpleLight"), "dye a panel on the timber rotor");
        test.expect(Bonds.join(world, pos(3, 3, 4), pos(7, 7, 4)) > 0
            && Bonds.group(world, pos(5, 5, 4)).length == 21, "rotor joins all sixteen cloth and frame tiles across five timber spokes");
        test.expect(Bonds.join(world, pos(ARM, 3, 5), pos(ARM, 3, 7)) == 2, "rotor index arm glued");
        test.expect(Bonds.join(world, pos(CLOCK, 2, 4), pos(CLOCK, 2, 6)) == 2
            && Bonds.join(world, pos(CLOCK, 3, 3), pos(CLOCK, 3, 6)) == 3, "rotor clock hands bonded separately without chassis");
        test.expect(Bonds.join(world, pos(7, 2, 18), pos(7, 2, 20)) == 2
            && Blocks.setState(world, x + 7, y + 2, z + 20, "Paused"), "rotor control joins the arm and pauses it");
        test.expect(KineticSource.set(world, x + ARM, y, z + 5, 37)
            && KineticSource.set(world, x + CLOCK, y, z + 6, 60)
            && KineticSource.set(world, x + 7, y, z + 18, 24)
            && KineticSource.set(world, x + 22, y, z + 18, 30), "rotary rig has four independent drives");
        var program = new Step[]{new Step(Mode.TURN, 45, 1), new Step(Mode.WAIT),
            new Step(Mode.TURN, 45, 1), new Step(Mode.DELAY, 50, 0), new Step(Mode.TURN, 90, -1)};
        for (int i = 0; i < program.length; i++) {
            test.expect(Sequencer.set(world, x + ARM, y + 1, z + 5, i, program[i]), "rotary split turn program step " + i);
        }
        put(6, 6, 4, "Rock_Stone", UP);
    }

    private Windmill mill() { return Windmills.at(world, x + 5, y + 5, z + 3); }
    private Bearing arm() { return Bearing.at(world, x + ARM, y + 2, z + 5); }
    private Bearing clock() { return Bearing.at(world, x + CLOCK, y + 1, z + 6); }
    private int blades() { return Windmills.displayed(world, x + 5, y + 5, z + 3); }
    private boolean reserved() { return KineticNetworks.of(world).isSwept(x + 6, y + 6, z + 4); }
    private boolean pulse() { return Sequencer.pulse(world, x + ARM, y + 1, z + 5); }

    private void blocked() {
        test.expect(BlockMotion.movable(world, pos(5, 5, 4)) && BlockMotion.movable(world, pos(ARM, 3, 5))
            && BlockMotion.movable(world, pos(CLOCK, 2, 6)) && BlockMotion.movable(world, pos(7, 2, 20)),
            "rotor fixtures are dry and movable, fluid at hub " + Fluids.fluid(world, x + 5, y + 5, z + 4));
        test.expect(Boolean.FALSE.equals(Windmills.clearance(world, x + 5, y + 5, z + 3)),
            "choose a clear arc for the obstruction check on a custom rotor");
        var msg = Windmills.use(world, x + 5, y + 5, z + 3);
        test.expect(msg != null && "kinetic.windmill.blocked".equals(msg.getMessageId()) && !mill().isTurning()
            && !reserved() && blades() == 0, "rotor refuses an obstruction inside the wheel before reserving cells ("
                + (msg == null ? "started" : msg.getMessageId()) + ")");
        put(6, 6, 4, "air", UP);
    }

    private void start() {
        test.expect(Windmills.use(world, x + 5, y + 5, z + 3) == null && mill().isTurning() && mill().sailCount() == 16
            && mill().rotorSize() == 21, "rotor counts sails, wool and bare frames without counting its spokes");
        test.expect(Bearings.toggle(world, x + ARM, y + 2, z + 5) && pulse(), "rotary arm starts from a stationary output");
        test.expect(Bearings.toggle(world, x + CLOCK, y + 1, z + 6) && clock().twoHands() && clock().size() == 7,
            "rotor clock attaches both native hands");
        test.expect("Quarter turn".equals(Bearings.cycle(world, x + 7, y + 1, z + 18))
            && Bearings.toggle(world, x + 7, y + 1, z + 18), "rotor accepts a glued stop panel");
    }

    private void waiting() {
        var program = Sequencer.get(world, x + ARM, y + 1, z + 5);
        var pivot = pos(ARM, 2, 5);
        double angle = arm().degrees(false);
        test.expect(program.playing() == 1 && Math.abs(angle - 45) < .001
            && has(ARM, 3, 7, GOLD) && DoorDisplays.count(world, pivot) == 3,
            "rotary drive stops at precisely 45 degrees between cells despite a fractional tick (" + angle + ")");
        var tip = DoorDisplays.at(world, pivot, 2);
        var pose = tip == null ? null : tip.getStore().getComponent(tip, TransformComponent.getComponentType());
        double diagonal = Math.sqrt(2);
        test.expect(pose != null && pose.getPosition().distanceSquared(x + ARM + .5 + diagonal, y + 3.5, z + 5.5 + diagonal) < 1e-6,
            "rotary tip remains at its true radius while waiting for a pulse");
        var saved = Bearing.CODEC.encode(arm(), new ExtraInfo());
        var read = Bearing.CODEC.decode(saved, new ExtraInfo());
        test.expect(read != null && read.degrees(false) == angle && read.size() == 3
            && saved.equals(Bearing.CODEC.encode(arm().clone(), new ExtraInfo())), "rotary intermediate angle and group survive save and clone");
        test.expect(Bearing.at(world, x + 7, y + 1, z + 18).state() == Bearing.State.PAUSED
            && has(7, 2, 20, LinearMotion.CONTROL), "rotor waits while its attached panel is paused");
        test.expect(Blocks.setState(world, x + 7, y + 2, z + 20, Blocks.DEFAULT_STATE), "rotor attached panel resumes");
        test.expect(pulse() && !pulse(), "rotary Wait consumes only one new pulse");
    }

    private void spinning() {
        test.expect(blades() == 21 && reserved() && has(5, 5, 4, WOOD)
                && Bonds.group(world, pos(5, 5, 4)).length == 21 && Bonds.release(world, pos(5, 5, 4)) < 0,
            "rotor displays every original, reserves the arc and keeps live glue intact");
        test.expectSpeed(x + 5, y + 5, z + 3, -2, "rotor spins a mixed construction at two RPM");
        var saved = Windmill.CODEC.encode(mill(), new ExtraInfo());
        var read = Windmill.CODEC.decode(saved, new ExtraInfo());
        test.expect(read != null && read.rotorSize() == 21 && read.sailCount() == 16
            && saved.equals(Windmill.CODEC.encode(read, new ExtraInfo())), "rotor preserves the relative selection and all orientations");
        test.expect(Boolean.FALSE.equals(Windmills.reverse(world, x + 5, y + 5, z + 3)), "rotor reverses without replacing the sails");
        var tip = Windmills.display(world, pos(5, 5, 3), pos(7, 7, 4));
        if (test.expect(tip != null && tip.isValid(), "rotor corner frame has a live display")) {
            var solid = Windmills.contacts(world, pos(5, 5, 3));
            test.expect(MovingSurfaceChecks.check(solid) == null, "native hard contacts span the rotor");
            var before = new Vector3d(tip.getStore().getComponent(tip, TransformComponent.getComponentType()).getPosition());
            test.later(15, () -> {
                var after = Windmills.display(world, pos(5, 5, 3), pos(7, 7, 4));
                if (!test.expect(tip.isValid() && tip.equals(after), "rotor reversal keeps the same native display")) return;
                var at = tip.getStore().getComponent(tip, TransformComponent.getComponentType()).getPosition();
                test.expect(at.distanceSquared(before) > 1e-10 && Math.abs(at.z - (z + 4.5)) < 1e-6
                    && Math.abs(at.distanceSquared(x + 5.5, y + 5.5, z + 4.5) - 8) < 1e-5,
                    "rotor corner follows a true circle in the vertical sail plane");
                var contacts = Windmills.contacts(world, pos(5, 5, 3));
                var spoke = Windmills.display(world, pos(5, 5, 3), pos(6, 5, 4));
                var center = spoke == null ? null : spoke.getStore().getComponent(spoke, TransformComponent.getComponentType());
                test.expect(contacts.equals(solid) && center != null
                    && MovingSurfaceChecks.solid(contacts, new Vector3d(center.getPosition()).add(0, 0, .49))
                    && !MovingSurfaceChecks.solid(contacts, new Vector3d(center.getPosition()).add(0, 0, .51))
                    && !MovingSurfaceChecks.solid(contacts, new Vector3d(at).lerp(new Vector3d(x + 5.5, y + 5.5, z + 4.5), .5)),
                    "rotor contacts reverse with the rim, preserving the wooden spoke and the gap beside it");
            });
        }
    }

    private void landed() {
        test.expectSpeed(x + 5, y + 5, z + 3, 2, "rotor reverse reaches the output");
        test.expect(blades() == 21 && Bonds.group(world, pos(5, 5, 4)).length == 21, "rotor retains all bonds across reversal");
        test.expect(Math.abs(arm().degrees(false) - 90) < .001 && arm().index() == 1 && has(ARM + 2, 3, 5, GOLD)
            && Bonds.group(world, pos(ARM, 3, 5)).length == 3 && DoorDisplays.count(world, pos(ARM, 2, 5)) == 0,
            "rotary second half commits the complete arm once with no static duplicates");
        test.expect(has(9, 2, 18, LinearMotion.CONTROL) && Bonds.group(world, pos(7, 2, 18)).length == 3
            && !Bearing.at(world, x + 7, y + 1, z + 18).attached(), "rotor panel moves with the load and releases on the far side");
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime();
        double minutes = time.getMinute() + (time.getSecond() + time.getNano() * 1e-9) / 60;
        double hours = time.getHour() + minutes / 60;
        double errorH = Math.abs(Math.IEEEremainder(clock().degrees(false) + hours * 30, 360));
        double errorM = Math.abs(Math.IEEEremainder(clock().degrees(true) + minutes * 6, 360));
        test.expect(errorH < 2 && errorM < 5 && Bonds.group(world, pos(CLOCK, 2, 6)).length == 3
            && Bonds.group(world, pos(CLOCK, 3, 6)).length == 4, "rotor clock tracks exact time on two independent hands, errors " + errorH + " and " + errorM);
        double lower = clock().degrees(false), upper = clock().degrees(true);
        test.expect(Bearings.clutch(world, x + CLOCK, y + 1, z + 6) && clock().held(), "rotor clutch holds both hands");
        test.later(12, () -> {
            var read = Bearing.CODEC.decode(Bearing.CODEC.encode(clock(), new ExtraInfo()), new ExtraInfo());
            test.expect(clock().state() == Bearing.State.PAUSED && read != null && read.held() && read.attached()
                && read.degrees(false) == lower && read.degrees(true) == upper, "rotor manual clutch persists both angles without detaching");
            test.expect(Bearings.clutch(world, x + CLOCK, y + 1, z + 6) && !clock().held(), "rotor clutch resumes clock tracking");
        });
        put(6, 6, 4, "Rock_Stone", UP);
    }

    private void obstructed() {
        test.expect(!mill().isTurning() && blades() == 0 && Windmills.contacts(world, pos(5, 5, 3)).isEmpty() && !reserved() && has(6, 6, 4, "Rock_Stone")
            && has(3, 3, 4, FRAME) && Bonds.group(world, pos(5, 5, 4)).length == 21,
            "rotor obstruction releases space without deleting the obstacle, original materials or bonds");
        put(6, 6, 4, "air", UP);
        test.expect(Windmills.use(world, x + 5, y + 5, z + 3) == null && mill().isTurning(), "rotor can restart after clearing");
    }

    private void restart() {
        test.expect(blades() == 21 && reserved(), "rotor redisplays the restored build");
        test.expect(Bearings.toggle(world, x + CLOCK, y + 1, z + 6) && DoorDisplays.count(world, pos(CLOCK, 1, 6)) == 0
            && DoorDisplays.count(world, pos(CLOCK, 2, 6)) == 0, "rotor clock release clears both views");
        test.expect(Sequencer.get(world, x + ARM, y + 1, z + 5).playing() < 0 && arm().index() == 0
            && Math.abs(Math.IEEEremainder(arm().degrees(false), 360)) < .001 && has(ARM, 3, 7, GOLD)
            && Bonds.group(world, pos(ARM, 3, 5)).length == 3, "rotary negative final step returns the exact original group");
        put(5, 5, 3, "air", UP);
    }

    private void finish() {
        test.expect(Blocks.state(world, x + 5, y + 7, z + 4).equals("TintPurpleLight"),
            "a rotor retains its dyed panel across reversal, a stop and disassembly");
        test.expect(blades() == 0 && !reserved() && Bonds.group(world, pos(5, 5, 4)).length == 21
            && Bonds.release(world, pos(5, 5, 4)) > 0, "rotor break retires displays and reservations, leaving the real build editable");
        test.expect(Bearings.toggle(world, x + ARM, y + 2, z + 5), "rotary program releases at home");
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var states = Pushing.states(ref.getStore(), ref);
        if (!test.expect(states != null, "rotary table player has movement state")) {
            then.run();
            return;
        }
        boolean crouched = states.crouching, flying = states.flying, falling = states.falling;
        states.crouching = false;
        states.flying = false;
        states.falling = false;
        visitor.stand(x + 22.5, y + 1.89, z + 18.8);
        visitor.forgetPushes();
        test.later(10, () -> {
            test.expect(visitor.pushes().stream().anyMatch(p -> p.x > .15 && Math.abs(p.y) < .001 && Math.abs(p.z) < .12),
                "rotary table pushes a standing player tangent to the platter with no lift");
            states.crouching = true;
        });
        test.later(12, visitor::forgetPushes);
        test.later(18, () -> {
            test.expect(visitor.pushes().isEmpty(), "rotary table leaves a crouching player still");
            KineticSource.set(world, x + 22, y, z + 18, -30);
        });
        test.later(22, () -> {
            visitor.forgetPushes();
            states.crouching = false;
        });
        test.later(30, () -> {
            test.expect(visitor.pushes().stream().anyMatch(p -> p.x < -.15 && Math.abs(p.y) < .001), "rotary table carries the player in reverse");
            visitor.stand(x + 24.5, y + 2, z + 18.5);
            states.crouching = crouched;
            states.flying = flying;
            states.falling = falling;
        });
        test.later(32, visitor::forgetPushes);
        test.later(38, () -> {
            test.expect(visitor.pushes().isEmpty(), "rotary table releases the visitor after stepping off");
            then.run();
        });
    }
}
