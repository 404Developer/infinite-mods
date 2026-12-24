package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.fluid.PumpPlacement;

import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A loop with two outlets, a direct vertical lift and a long run from a creative supply. */
final class MechanicalPumpTests {
    private static final String TANK = "Kinetic_Fluid_Tank";
    private static final String STORE = "Circuitry_Fluid_Tank";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String COG = "Kinetic_Cogwheel";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private int before;
    private int shut;

    MechanicalPumpTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        return schedule(230);
    }

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, this::build);
        test.step(start + 5, this::fill);
        test.step(start + 20, this::split);
        test.step(start + 32, this::isolate);
        test.step(start + 37, () -> before = source().amount());
        test.step(start + 47, this::restart);
        test.step(start + 57, this::wrench);
        test.step(start + 67, this::bridge);
        test.step(start + 75, this::reopen);
        test.step(start + 85, this::cut);
        test.step(start + 92, this::reconnect);
        test.step(start + 102, this::finish);
        test.step(start + 110, this::openLine);
        test.step(start + 117, this::partial);
        test.step(start + 125, () -> {
            test.expect(source().amount() == 600 && mouth().buffered() == 0, "a deliberately capped pipe never spills");
            test.expect(MechanicalPumps.adjust(world, x + 5, y + 1, z + 2, mouth(), new BlockHit(EAST, .2, 0, 0)),
                "wrench the exposed cut face to deliberately open the end");
        });
        test.step(start + 148, this::reserve);
        test.step(start + 177, this::topUp);
        test.step(start + 209, this::placed);
        test.step(start + 224, this::uncap);
        test.step(start + 256, this::drawn);
        test.step(start + 271, this::suspended);
        test.step(start + 298, this::renewable);
        test.step(start + 330, this::protectedEnd);
        test.step(start + 340, this::openLine);
        test.step(start + 348, () -> motor(-256));
        int when = start + 353;
        for (var job : new String[][] {
                {"Water", "Lava", "Rock_Magma_Cooled"}, {"Lava", "Water", "Rock_Stone"},
                {"Lava", "Honey", "Rock_Calcite"}, {"Lava", "Chocolate", "Rock_Volcanic"}}) {
            test.step(when, () -> contact(job[0], job[1]));
            test.step(when + 25, () -> cooled(job[2]));
            when += 62;
        }
        test.step(when, this::restorePit);
        test.step(when + 1, this::opposed);
        test.step(when + 7, () -> {
            var settings = KineticSettings.CODEC.decode(new BsonDocument("PipeReactions", BsonBoolean.FALSE), new ExtraInfo());
            test.expect(!settings.pipeReactions() && KineticSettings.current().pipeReactions(), "servers can disable stone inside pipes");
            test.expect(source().insert("Water", 500, false) == 500 && straight().insert("Lava", 249, false) == 249,
                "prime two pumps one drop short");
        });
        test.step(when + 20, () -> {
            test.expect(mouth() != null && straight().amount() == 249 && source().amount() == 500,
                "both tanks hold their liquid below the reaction threshold");
            straight().insert("Lava", 1, false);
        });
        test.step(when + 34, () -> {
            test.expect(mouth() == null && "Rock_Stone_Cobble".equals(Blocks.type(world, x + 5, y + 1, z + 2).getId())
                && source().amount() == 250 && straight().amount() == 0, "opposed pumps pay 250 mB per tank to harden one ordinary pipe");
            var recovered = new SimpleItemContainer((short) 4);
            int count = DroppedItems.collect(world, new Vector3d(x + 3, y - 1, z),
                new Vector3d(x + 8, y + 4, z + 5), ContainerPort.of(recovered));
            test.expect(count == 1 && new ItemStack(FluidPipe.BLOCK).equals(recovered.getItemStack((short) 0)),
                "the hardened joint returns exactly one reusable pipe");
            clear();
        });
        int bare = when + 42;
        test.step(bare, () -> {
            openLine();
            Blocks.place(world, x + 5, y + 1, z + 2, "air", UP);
            test.place(x + 6, y + 1, z + 2, "Rock_Stone", UP);
        });
        test.step(bare + 7, () -> {
            var old = MechanicalPump.CODEC.decode(new BsonDocument("Flipped", BsonBoolean.FALSE), new ExtraInfo());
            test.expect(!old.clone().worldEnds() && barePump().worldEnds(), "old pumps stay sealed while new bare sockets open");
            source().insert("Water", 600, false);
            motor(-256);
        });
        test.step(bare + 33, () -> {
            var saved = MechanicalPump.CODEC.decode(MechanicalPump.CODEC.encode(barePump(), new ExtraInfo()), new ExtraInfo());
            test.expect(source().amount() == 0 && saved.clone().buffered() == 600 && saved.worldEnds()
                && Inspector.inspect(world, x + 4, y + 1, z + 2).stream().anyMatch(s -> s.contains("600 mB")),
                "a bare pump keeps and reports the paid fraction at its socket");
            MechanicalPumps.reverse(world, x + 4, y + 1, z + 2);
        });
        test.step(bare + 57, () -> {
            test.expect(source().amount() == 600 && barePump().buffered() == 0,
                "reversing a bare pump recovers its original balance");
            source().insert("Water", 400, false);
            MechanicalPumps.reverse(world, x + 4, y + 1, z + 2);
        });
        test.step(bare + 84, () -> {
            var water = Fluids.fluid(world, x + 5, y + 1, z + 2);
            test.expect(source().amount() == 0 && barePump().buffered() == 0 && water != null && "Water_Source".equals(water.getId()),
                "a bare pump pours one full bucket without a pipe");
            barePump().bind(java.util.UUID.randomUUID());
            MechanicalPumps.reverse(world, x + 4, y + 1, z + 2);
        });
        test.step(bare + 108, () -> {
            test.expect(source().amount() == 0 && barePump().buffered() == 0
                && Fluids.fluid(world, x + 5, y + 1, z + 2) != null, "an absent pump owner cannot draw a source");
            restorePit();
        });
        return firefighting(bare + 117);
    }

    private int firefighting(int start) {
        int tx = x + 6, ty = y + 1, tz = z + 2;
        test.step(start, () -> {
            openLine();
            test.place(tx, ty, tz, "Furniture_Crude_Candle", UP);
            test.expect(Blocks.setState(world, tx, ty, tz, "On"), "light a candle in front of a pipe");
        });
        test.step(start + 7, () -> {
            source().insert("Water", 1000, false);
            motor(-256);
        });
        test.step(start + 41, () -> {
            test.expect(source().amount() == 0 && "Off".equals(Blocks.state(world, tx, ty, tz))
                && Fluids.fluid(world, tx, ty, tz) == null, "a water outlet snuffs a candle without replacing it");
            test.place(tx, ty, tz, "air", UP);
            test.place(tx, ty - 2, tz, "Rock_Stone", UP);
            test.place(tx, ty - 1, tz, "Deco_Fire", UP);
        });
        test.step(start + 51, () -> source().insert("Water", 250, false));
        test.step(start + 76, () -> {
            test.expect(Blocks.type(world, tx, ty - 1, tz).getId().equals(com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY_KEY)
                && mouth().buffered() == 250, "a partial water stream puts out a loose flame in the cell below");
            test.place(tx, ty - 1, tz, "Rock_Stone", UP);
            test.place(tx, ty, tz, "Bench_Campfire", UP);
        });
        test.step(start + 82, () -> {
            var processor = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, tx, ty, tz);
            var bench = BlockEntities.get(BenchBlock.getComponentType(), world, tx, ty, tz);
            var info = BlockEntities.get(BlockModule.BlockStateInfo.getComponentType(), world, tx, ty, tz);
            test.expect(processor != null && bench != null && info != null
                && ItemStack.isEmpty(processor.getFuelContainer().addItemStack(new ItemStack("Ingredient_Charcoal", 4)).getRemainder())
                && ItemStack.isEmpty(processor.getInputContainer().addItemStack(new ItemStack("Food_Wildmeat_Raw", 2)).getRemainder())
                && processor.setActive(true, bench, info), "light a campfire with a meal in progress under the pipe");
        });
        test.step(start + 94, () -> source().insert("Water", 750, false));
        test.step(start + 128, () -> {
            var processor = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, tx, ty, tz);
            test.expect(source().amount() == 0 && mouth().buffered() == 0 && processor != null && !processor.isActive()
                && !processor.getInputContainer().isEmpty() && !processor.getFuelContainer().isEmpty(),
                "water turns off a lit campfire, leaving the food and spare fuel intact");
            test.place(tx, ty - 2, tz, "air", UP);
            restorePit();
        });
        return incompatible(start + 139);
    }

    private int incompatible(int start) {
        test.step(start, () -> {
            // The shaft normally runs high above the ground. Catch loose pipes falling through a burst.
            for (int i = 3; i <= 7; i++) for (int j = 0; j <= 4; j++) test.place(x + i, y, z + j, "Rock_Stone", UP);
            opposed();
            test.place(x + 5, y + 1, z + 2, FluidPipe.FILTERED, UP);
        });
        test.step(start + 7, () -> {
            test.expect(source().insert("Water", 250, false) == 250 && straight().insert("Water", 250, false) == 250,
                "face two supplies of the same liquid through an unrestricted filtered pipe");
        });
        test.step(start + 30, () -> {
            test.expect(mouth() != null && source().amount() == 250 && straight().extract("Water", 250, false) == 250,
                "matching supplies leave the shared pipe and both charges intact");
            straight().insert("Honey", 250, false);
        });
        test.step(start + 53, () -> {
            var recovered = new SimpleItemContainer((short) 4);
            int count = DroppedItems.collect(world, new Vector3d(x + 3, y - 1, z),
                new Vector3d(x + 8, y + 4, z + 5), ContainerPort.of(recovered));
            test.expect(mouth() == null && Blocks.isClear(Blocks.type(world, x + 5, y + 1, z + 2))
                && source().amount() == 0 && straight().amount() == 0,
                "opposed water and honey burst their joint without leaving stone");
            test.expect(count == 1 && new ItemStack(FluidPipe.FILTERED).equals(recovered.getItemStack((short) 0)),
                "a burst filter drops its own pipe exactly once · " + count + " / " + recovered.getItemStack((short) 0));
            clear();
        });
        test.step(start + 63, () -> {
            opposed();
            test.place(x + 5, y + 2, z + 2, TANK, UP);
        });
        test.step(start + 70, () -> {
            test.expect(source().insert("Water", 1000, false) == 1000 && straight().insert("Lava", 1000, false) == 1000,
                "two pressurized lines share an active tee into a tank above");
        });
        test.step(start + 94, () -> {
            var outlet = port(5, 2, 2);
            test.expect(outlet.amount() > 0 && source().amount() + straight().amount() + outlet.amount() == 1500
                && "Rock_Stone_Cobble".equals(Blocks.type(world, x + 5, y + 1, z + 2).getId()),
                "the live tee hardens once and keeps the liquid already delivered to its branch");
            var recovered = new SimpleItemContainer((short) 4);
            test.expect(DroppedItems.collect(world, new Vector3d(x + 3, y - 1, z),
                new Vector3d(x + 8, y + 4, z + 5), ContainerPort.of(recovered)) == 1,
                "the tee returns one pipe");
            for (int i = 3; i <= 7; i++) for (int j = 0; j <= 4; j++) test.place(x + i, y, z + j, "air", UP);
            clear();
        });
        int vented = exhaust(start + 95, "SelfTest_Coolant", false);
        return exhaust(vented + 5, "Steam", true);
    }

    private int exhaust(int start, String liquid, boolean hasSpring) {
        int tx = x + 6, ty = y + 1, tz = z + 2;
        test.step(start, () -> {
            test.expect(KineticSettings.current().spillUnplaceableFluids()
                && !KineticSettings.CODEC.decode(new BsonDocument(), new ExtraInfo()).spillUnplaceableFluids()
                && !KineticSettings.CODEC.decode(new BsonDocument("SpillUnplaceableFluids", BsonBoolean.FALSE), new ExtraInfo()).spillUnplaceableFluids()
                && KineticSettings.CODEC.decode(new BsonDocument("SpillUnplaceableFluids", BsonBoolean.TRUE), new ExtraInfo()).spillUnplaceableFluids(),
                "new settings allow discharge and existing settings keep their prior outlet behaviour");
            openLine();
            test.place(tx, ty, tz, "Rock_Stone", UP);
            if (hasSpring) test.place(tx, ty + 2, tz, "Rock_Stone", UP);
        });
        test.step(start + 7, () -> {
            test.expect(source().insert(liquid, 1500, false) == 1500, "feed " + liquid + " to an obstructed outlet");
            motor(-256);
        });
        int opened = start + 25;
        test.step(opened, () -> {
            test.expect(source().amount() == 1500 && mouth().buffered() == 0,
                "a full solid block prevents all discharge");
            test.place(tx, ty, tz, "air", UP);
        });
        // Plain stone has no block entity. Opening the outlet can take a full one-second joint refresh.
        // At 256 RPM the full bucket and remainder need separate 128 mB strokes at 20 steps per second.
        int tps = world.getTps();
        int strokes = Math.ceilDiv(1000, 128) + Math.ceilDiv(500, 128);
        int discharged = opened + tps + Math.ceilDiv(strokes * tps, 20);
        test.step(discharged, () -> {
            int tank = source().amount(), held = mouth().buffered();
            var fluid = Fluids.fluid(world, tx, ty, tz);
            boolean warning = Inspector.inspect(world, tx - 1, ty, tz).stream().anyMatch(line -> line.contains("lost in full buckets"));
            boolean paid = hasSpring ? tank == 500 && held == 0 && Fluids.isSource(fluid)
                && (liquid + "_Source").equals(fluid.getId()) : tank == 0 && held == 500 && fluid == null;
            test.expect(paid && warning,
                (hasSpring ? "a real steam source stops the pump with half a bucket left in storage"
                    : "discharge one unplaceable bucket and keep the remaining half at the mouth")
                    + " · tank " + tank + " · pipe " + held + " · fluid " + fluid + " · warning " + warning);
            MechanicalPumps.reverse(world, x + 4, y + 1, z + 2);
        });
        int recovered = discharged + (hasSpring ? 2 * tps : 25);
        test.step(recovered, () -> {
            test.expect(source().amount() == (hasSpring ? 1500 : 500) && source().fluid().equals(liquid)
                    && mouth().buffered() == 0 && Fluids.fluid(world, tx, ty, tz) == null,
                "reverse to recover the remaining " + liquid + " exactly once");
            restorePit();
        });
        return recovered + 2;
    }

    private MechanicalPump barePump() {
        return MechanicalPump.at(world, x + 4, y + 1, z + 2);
    }

    private void opposed() {
        drive(4, 2, -1);
        drive(6, 2, 1);
        test.place(x + 1, y + 1, z + 2, TANK, UP);
        test.place(x + 7, y + 1, z + 2, TANK, UP);
        for (int i : new int[] {2, 3, 5}) pipe(i, 2);
        motor(-256);
        test.expect(KineticSource.set(world, x + 5, y + 1, z + 3, -256)
            && MechanicalPumps.reverse(world, x + 6, y + 1, z + 2), "point two pumps into one pipe");
    }

    private void contact(String liquid, String target) {
        test.expect(Fluids.set(world, x + 6, y + 1, z + 2, target + "_Source", 1)
            && source().insert(liquid, 1_000, false) == 1_000, "pour " + liquid + " into " + target);
    }

    private void cooled(String expected) {
        String made = Blocks.type(world, x + 6, y + 1, z + 2).getId();
        test.expect(expected.equals(made) && source().amount() == 0 && mouth().buffered() == 0
            && Fluids.fluid(world, x + 6, y + 1, z + 2) == null, "cool a full measure to " + expected + " · " + made);
        Blocks.place(world, x + 6, y + 1, z + 2, "air", UP);
        // Wait for the normal connection refresh after removing the cooled rock.
    }

    private FluidPipe mouth() { return FluidPipe.at(world, x + 5, y + 1, z + 2); }

    private void openLine() {
        drive(4, 2, -1);
        test.place(x + 1, y + 1, z + 2, TANK, UP);
        pipe(2, 2);
        pipe(3, 2);
        pipe(5, 2);
        for (int i = 5; i <= 7; i++) {
            for (int j = 0; j <= 4; j++) {
                test.place(x + i, y, z + j, "Rock_Stone", UP);
                if (j == 0 || j == 4 || i == 7 || i == 5 && j != 2) test.place(x + i, y + 1, z + j, "Rock_Stone", UP);
            }
        }
    }

    private void partial() {
        var settings = KineticSettings.CODEC.decode(new BsonDocument("OpenPipeEnds", BsonBoolean.FALSE), new ExtraInfo());
        test.expect(!settings.openPipeEnds() && KineticSettings.current().openPipeEnds(), "servers can disable world ports");
        test.expect(Inspector.inspect(world, x + 5, y + 1, z + 2).stream().anyMatch(s -> s.contains("Open end"))
                && MechanicalPumps.adjust(world, x + 5, y + 1, z + 2, mouth(), new BlockHit(EAST, .2, 0, 0)),
            "a new terminal pipe opens automatically and the wrench caps its exposed cut face");
        var data = FluidPipe.CODEC.encode(mouth(), new ExtraInfo());
        test.expect(data.asDocument().getInt32("OpenEnd").getValue() == 0
            && data.equals(FluidPipe.CODEC.encode(FluidPipe.CODEC.decode(data, new ExtraInfo()).clone(), new ExtraInfo())),
            "a saved closed pipe stays closed across reload and clone");
        test.expect(source().insert("Water", 600, false) == 600, "supply a partial bucket");
        motor(-256);
    }

    private boolean spring(int j) {
        var fluid = Fluids.fluid(world, x + 6, y + 1, z + j);
        return fluid != null && "Water_Source".equals(fluid.getId());
    }

    private void reserve() {
        var pipe = mouth();
        var saved = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(pipe, new ExtraInfo()), new ExtraInfo());
        test.expect(source().amount() == 0 && !spring(2) && pipe.buffered() == 600 && saved.clone().buffered() == 600,
            "an open end saves the paid 600 mB without lending a source to the world · " + pipe.buffered());
        test.expect(Inspector.inspect(world, x + 5, y + 1, z + 2).stream().anyMatch(s -> s.contains("600 mB")),
            "inspect the amount held at the open end");
        MechanicalPumps.reverse(world, x + 4, y + 1, z + 2);
    }

    private void topUp() {
        test.expect(source().amount() == 600 && mouth().buffered() == 0 && source().insert("Water", 400, false) == 400,
            "reversing recovers all 600 mB before a top up");
        test.place(x + 6, y + 1, z + 2, "Rock_Stone_Half", UP);
        MechanicalPumps.reverse(world, x + 4, y + 1, z + 2);
    }

    private void placed() {
        test.expect(source().amount() == 0 && mouth().buffered() == 0 && spring(2),
            "the full bucket creates exactly one source");
        test.expect(spring(2) && "Rock_Stone_Half".equals(Blocks.type(world, x + 6, y + 1, z + 2).getId()),
            "an open end fills the available space of a half block without replacing it");
        MechanicalPumps.toggle(world, x + 5, y + 1, z + 2, EAST);
        MechanicalPumps.reverse(world, x + 4, y + 1, z + 2);
    }

    private void uncap() {
        test.expect(source().amount() == 0 && spring(2), "a wrench cap isolates the source even with suction");
        MechanicalPumps.toggle(world, x + 5, y + 1, z + 2, EAST);
    }

    private void drawn() {
        test.expect(source().amount() == 1000 && mouth().buffered() == 0 && !spring(2),
            "the exposed inlet takes one finite source, even at fractional rates · " + source().amount());
        test.expect("Rock_Stone_Half".equals(Blocks.type(world, x + 6, y + 1, z + 2).getId()),
            "reversing the outlet leaves the drained half block intact");
        test.place(x + 6, y + 1, z + 2, "air", UP);
        test.place(x + 6, y, z + 2, "air", UP);
        for (int j = 1; j <= 3; j++) Fluids.set(world, x + 6, y + 1, z + j, "Water_Source", 1);
    }

    private void suspended() {
        int total = source().amount() + mouth().buffered();
        test.expect(total == 2000 && !spring(2) && spring(1) && spring(3),
            "two neighbours over an open floor provide exactly one more bucket · " + total);
        Fluids.set(world, x + 6, y, z + 2, null, 0);
        test.place(x + 6, y, z + 2, "Rock_Stone", UP);
        Fluids.set(world, x + 6, y + 1, z + 2, "Water_Source", 1);
    }

    private void renewable() {
        test.expect(source().amount() > 2000 && spring(1) && spring(2) && spring(3),
            "water between two renewable neighbours supplies repeated buckets · " + source().amount());
        mouth().bind(java.util.UUID.randomUUID());
        before = source().amount() + mouth().buffered();
    }

    private void protectedEnd() {
        test.expect(source().amount() + mouth().buffered() == before && spring(2),
            "an absent pipe owner cannot withdraw another source");
        restorePit();
    }

    private void restorePit() {
        for (int i = 5; i <= 7; i++) {
            for (int j = 0; j <= 4; j++) {
                Fluids.set(world, x + i, y + 1, z + j, null, 0);
                Blocks.place(world, x + i, y, z + j, "air", UP);
            }
        }
        clear();
    }

    private void clear() {
        for (int i = 0; i <= 20; i++) {
            for (int j = 0; j <= 7; j++) {
                for (int h = 1; h <= 3; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private FluidPort port(int i, int h, int j) {
        return FluidLookup.find(world, x + i, y + h, z + j, UP);
    }

    private FluidPort source() { return port(1, 1, 2); }
    private FluidPort straight() { return port(7, 1, 2); }
    private FluidPort corner() { return port(6, 1, 4); }

    private void pipe(int i, int j) {
        test.place(x + i, y + 1, z + j, FluidPipe.BLOCK, UP);
    }

    private void drive(int i, int j, int side) {
        test.place(x + i, y + 1, z + j, MechanicalPump.BLOCK, EAST);
        test.place(x + i, y + 1, z + j + side, COG, EAST);
        test.place(x + i - 1, y + 1, z + j + side, MOTOR, EAST);
    }

    private void motor(float rpm) {
        test.expect(KineticSource.set(world, x + 3, y + 1, z + 1, rpm), "set pump drive to " + rpm);
    }

    private void build() {
        test.expect(MechanicalPump.rate(0) == 0 && MechanicalPump.rate(1) == 1
            && MechanicalPump.rate(33) == 16 && MechanicalPump.rate(-256) == 128, "pump rate follows absolute RPM");
        drive(4, 2, -1);
        test.place(x + 1, y + 1, z + 2, TANK, UP);
        pipe(2, 2);
        pipe(3, 2);
        pipe(5, 2);
        pipe(5, 3);
        pipe(6, 2);
        pipe(6, 3);
        test.place(x + 7, y + 1, z + 2, STORE, UP);
        test.place(x + 6, y + 1, z + 4, TANK, UP);

        test.place(x + 11, y + 1, z + 1, STORE, UP);
        test.place(x + 11, y + 2, z + 1, MechanicalPump.BLOCK, UP);
        test.place(x + 11, y + 3, z + 1, TANK, UP);
        test.place(x + 12, y + 2, z + 1, COG, UP);
        test.place(x + 12, y + 1, z + 1, MOTOR, UP);
        test.place(x + 15, y + 2, z + 1, MechanicalPump.BLOCK, UP);
        test.place(x + 15, y + 1, z + 1, MOTOR, UP);

        drive(2, 6, 1);
        test.place(x + 1, y + 1, z + 6, "Kinetic_Creative_Fluid_Tank", UP);
        for (int i = 3; i <= 18; i++) {
            pipe(i, 6);
        }
        test.place(x + 19, y + 1, z + 6, STORE, UP);
    }

    private void fill() {
        var settings = KineticSettings.CODEC.decode(new BsonDocument("PumpRange", new BsonInt32(200))
            .append("PumpFollowsRotation", BsonBoolean.TRUE), new ExtraInfo());
        test.expect(settings.pumpRange() == 128 && settings.pumpFollowsRotation()
            && KineticSettings.current().pumpRange() == 16 && !KineticSettings.current().pumpFollowsRotation(),
            "pump reach is bounded and the old reversing option is opt-in");
        test.expect(PumpPlacement.align(world, x + 4, y + 1, z + 2, UP).axis() == EAST.axis(),
            "pump placement follows a matching pair of pipe sockets");
        test.expectSpeed(x + 15, y + 2, z + 1, 0, "a motor cannot drive a pump through its lower fluid socket");
        test.expect(source().insert("Water", 4000, false) == 4000, "prime split line");
        test.expect(port(11, 1, 1).insert("Water", 1000, false) == 1000
            && port(11, 3, 1).insert("Lava", 100, false) == 100, "prime lift with incompatible contents");
        motor(-32);
        KineticSource.set(world, x + 12, y + 1, z + 1, -16);
        KineticSource.set(world, x + 1, y + 1, z + 7, -32);
    }

    private void conserve() {
        test.expect(source().amount() + straight().amount() + corner().amount() == 4000,
            "all four buckets accounted for through the split");
    }

    private void split() {
        test.expectSpeed(x + 4, y + 1, z + 2, 32, "a side cog powers the pump");
        int a = straight().amount();
        test.expect(a > 0 && a == corner().amount() && a % 8 == 0, "two equal shares despite duplicate pipe paths");
        conserve();
        test.expect("Pipe56".equals(Blocks.state(world, x + 6, y + 1, z + 2)), "tee has west, east and south arms");
        test.expect(Inspector.inspect(world, x + 4, y + 1, z + 2).stream().anyMatch(s -> s.contains("320 / 320 mB/s")),
            "pump probe shows the shared budget");
        test.expect(Inspector.inspect(world, x + 3, y + 1, z + 2).stream().anyMatch(s -> s.contains("320 mB/s")),
            "inlet pipe sees the full flow");
        test.expect(port(11, 1, 1).amount() == 1000 && port(11, 3, 1).amount() == 100,
            "incompatible fluid causes no loss");
        port(11, 3, 1).extract("Lava", 100, false);
        test.expect(port(19, 1, 6).amount() == 0, "a tank 17 blocks away has no pressure");
        Blocks.place(world, x + 18, y + 1, z + 6, "air", UP);
        test.place(x + 18, y + 1, z + 6, STORE, UP);
        test.expect(MechanicalPumps.toggle(world, x + 6, y + 1, z + 2, EAST), "close one branch");
        shut = a;
    }

    private void isolate() {
        test.expect(straight().amount() == shut && corner().amount() > shut, "the other branch takes the spare flow");
        test.expect("Pipe24".equals(Blocks.state(world, x + 6, y + 1, z + 2)), "closed arm retracts");
        FluidPipe pipe = FluidPipe.at(world, x + 6, y + 1, z + 2);
        var saved = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(pipe, new ExtraInfo()), new ExtraInfo());
        test.expect(!saved.open(EAST), "a closed branch survives saving");
        test.expect(port(11, 3, 1).amount() > 0 && port(11, 3, 1).amount() + port(11, 1, 1).amount() == 1000,
            "lift moves water directly between two types of tank");
        test.expect(port(18, 1, 6).amount() > 0 && port(1, 1, 6).amount() == 8000,
            "creative supply reaches a tank 16 blocks away");
        motor(0);
    }

    private void restart() {
        test.expect(source().amount() == before, "stopped pump holds its contents");
        motor(16);
    }

    private void wrench() {
        test.expect(source().amount() < before && straight().amount() == shut, "shaft reversal keeps pumping along the arrow");
        test.expect("ReverseFlipped".equals(Blocks.state(world, x + 4, y + 1, z + 2)), "reverse gear clip keeps the original arrow");
        conserve();
        before = source().amount();
        test.expect(MechanicalPumps.reverse(world, x + 4, y + 1, z + 2), "wrench reverses the pump");
    }

    private void bridge() {
        test.expect(source().amount() > before, "wrench changes outlet under continuous drive");
        test.expect("Reverse".equals(Blocks.state(world, x + 4, y + 1, z + 2)),
            "the wrench flips the arrow without changing the direction of the cog");
        var pump = MechanicalPump.at(world, x + 4, y + 1, z + 2);
        var saved = MechanicalPump.CODEC.decode(MechanicalPump.CODEC.encode(pump, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.flipped() && pump.clone().flipped(), "pump wrench setting survives saving and cloning");
        before = source().amount();
        test.expect(MechanicalPumps.reverse(world, x + 4, y + 1, z + 2), "return to forward flow");
        pipe(3, 3);
        pipe(4, 3);
    }

    private void reopen() {
        test.expect(source().amount() == before, "short circuit between pump ends cannot recirculate fluid");
        Blocks.place(world, x + 4, y + 1, z + 3, "air", UP);
        MechanicalPumps.toggle(world, x + 6, y + 1, z + 2, EAST);
    }

    private void cut() {
        test.expect(source().amount() < before && straight().amount() > shut, "both branches resume after isolating the bypass");
        conserve();
        before = source().amount();
        Blocks.place(world, x + 3, y + 1, z + 2, "air", UP);
    }

    private void reconnect() {
        test.expect(source().amount() == before, "broken line retains all fluid");
        pipe(3, 2);
    }

    private void finish() {
        test.expect(source().amount() < before, "repaired line restarts without a second wrench action");
        conserve();
        clear();
    }
}
