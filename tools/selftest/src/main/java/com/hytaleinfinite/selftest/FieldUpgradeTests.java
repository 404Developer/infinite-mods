package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.machine.CropHarvest;
import com.hytaleinfinite.circuitry.machine.FieldGantry;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

final class FieldUpgradeTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Vector3d start;
    private MachinePermissions.Registration protection;

    FieldUpgradeTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        int rate = world.getTps();
        int armed = 5 * rate + 40;
        new FieldArmTests(test, world, x, y - 12, z).schedule(armed, rate);
        int wide = "field".equals(System.getProperty("infinite.test")) ? widePlot(rate, armed) : 0;
        protectedBeds(rate, armed);
        test.step(3, this::build);
        test.step(12, () -> {
            put(2, 0, 14, "Circuitry_Machine_Frame");
            put(4, 0, 14, "Circuitry_Machine_Frame");
        });
        test.step(armed, this::equip);
        test.step(armed + 3, () -> {
            depthChoices(8, 64, 512);
            attach(5, 14, WEST, "Quarry_Module");
        });
        test.step(armed + 6, () -> {
            depthChoices(64, 512);
            attach(3, 13, SOUTH, "Quarry_Module");
        });
        test.step(armed + 10, this::supply);
        test.step(armed + 14, () -> {
            start = carriage();
            test.expect(field(12, 1).working(), "the second placer starts an unobstructed stroke");
            protection = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.PLACE
                && c.x() == x + 12 && c.y() == y && c.z() == z + 2
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        });
        test.step(armed + 10 + Math.max(6, rate / 3), () -> {
            var next = carriage();
            test.expect(start != null && next != null && next.distance(start) > .1,
                "gantry carries the placer head across the frame");
        });
        test.step(armed + rate * 2, () -> {
            protection.close();
            test.expect(Blocks.type(world, x+12, y, z+2) == BlockType.EMPTY && !field(12, 1).input().isEmpty()
                && field(12, 1).getAmount() == 55_000, "a claim added in mid-stroke preserves block, stock and energy");
        });
        test.step(armed + rate * 3, this::check);
        test.step(armed + rate * 4, () -> test.expect("Soil_Dirt".equals(Blocks.type(world, x+12, y, z+2).getId())
                && field(12, 1).input().isEmpty(), "the freed plot resumes normally"));
        test.step(armed + rate * 10, () -> {
            var trunk = Blocks.type(world, x+18, y, z+18);
            test.expect(trunk != null && trunk.getId().equals("Wood_Oak_Trunk")
                && field(18, 10).inlet().amount() == 0, "the native farming system grew an oak on the marked plot");
            var saw = EquipmentTests.item(Equipment.FORESTRY, Equipment.FORESTRY.capacity());
            var root = new Vector3i(x + 18, y, z + 18);
            var group = Equipment.toggle(saw);
            var single = EquipmentWork.preview(world, saw, root);
            var whole = EquipmentWork.preview(world, group, root);
            test.expect(single.blocks() == 1 && whole.blocks() > 1,
                "a hand tool can work on the trunk left by the native sapling component · " + single + " · " + whole);
            // Small oak variants may grow only one foot. Exercise a wide foot on every seed.
            var foot = new Vector3i(root).add(1, 0, 0);
            if (Blocks.type(world, foot.x, foot.y, foot.z) == BlockType.EMPTY) put(19, 0, 18, "Wood_Oak_Trunk_Full");
            var side = EquipmentWork.preview(world, saw, foot);
            test.expect(side.blocks() == 1 && EquipmentWork.preview(world, group, root).blocks() > 2,
                "a grown oak's farming component allows its own side trunk to be cut · " + side);
            test.expect(carriage() == null, "idle gantry releases transient parts");
        });
        return Math.max(wide, armed + rate * 10);
    }

    /** Protection at a second cell must be able to veto the whole job, even after the head has started. */
    private void protectedBeds(int rate, int armed) {
        boolean[] hit = new boolean[3];
        MachinePermissions.Registration[] guards = new MachinePermissions.Registration[1];
        int[] generation = new int[1];
        test.step(3, () -> {
            put(24, 0, 1, FieldMachines.FERTILIZER);
            put(24, -1, 2, "Soil_Dirt_Tilled");
            put(24, 0, 2, "Plant_Crop_Wheat_Block");
            put(27, 0, 1, FieldMachines.FERTILIZER);
            put(27, -1, 2, "Soil_Grass");
            put(25, 0, 5, FieldMachines.BREAKER);
            put(25, -1, 6, "Soil_Dirt_Tilled");
            put(25, 0, 6, "Plant_Crop_Wheat_Block_Eternal");
        });
        test.step(12, () -> {
            put(24, 0, 5, "Circuitry_Machine_Frame");
            put(26, 0, 5, "Circuitry_Machine_Frame");
            test.expect(Blocks.setState(world, x+25, y, z+6, "StageFinal"), "prepare a tall perennial crop");
        });
        test.step(armed, () -> {
            var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x+24, y-1, z+2);
            soil.setWateredUntil(null);
            for (var head : new FieldMachine[]{field(24, 1), field(27, 1)}) {
                head.inlet().insert("Water", 250, false);
                head.setEnergy(10_000);
            }
            var breaker = field(25, 5);
            var ready = CropHarvest.inspect(world, BlockPos.pack(x+25, y, z+6), CropHarvest.Mode.PICK, 0, List.of());
            test.expect(ready != null && ready.stalk(), "the protected wheat has a second cell");
            if (ready != null) {
                generation[0] = ready.generation() + 1;
                ready.plant().setGeneration(generation[0]);
                test.expect(!ready.collect(world, breaker.output()) && breaker.output().isEmpty()
                    && "StageFinal".equals(Blocks.state(world, x+25, y, z+6)), "a replaced crop generation cannot pay stale loot");
            }
            breaker.setEnergy(10_000);
        });
        test.step(armed + 12, () -> {
            test.expect(field(25, 5).working() && field(24, 1).working() && field(27, 1).working(),
                "the three jobs start before protection is applied");
            guards[0] = MachinePermissions.register(c -> {
                if (c.world() == world) {
                    int index = c.kind() == MachinePermissions.Kind.BREAK && c.x() == x+25 && c.y() == y+1 && c.z() == z+6 ? 0
                        : c.kind() == MachinePermissions.Kind.USE && c.x() == x+24 && c.y() == y-1 && c.z() == z+2 ? 1
                        : c.kind() == MachinePermissions.Kind.USE && c.x() == x+27 && c.y() == y && c.z() == z+2 ? 2 : -1;
                    if (index >= 0) {
                        hit[index] = true;
                        return MachinePermissions.Decision.DENY;
                    }
                }
                return MachinePermissions.Decision.PASS;
            });
        });
        test.step(armed + rate * 4, () -> {
            guards[0].close();
            test.expect(hit[0] && field(25, 5).getAmount() == 10_000 && field(25, 5).output().isEmpty()
                && "StageFinal".equals(Blocks.state(world, x+25, y, z+6)), "a claim on the upper stalk prevents the entire harvest");
            test.expect(hit[1] && field(24, 1).getAmount() == 10_000 && field(24, 1).inlet().amount() == 250,
                "denying the dry soil beneath a crop keeps the complete dose, claim called " + hit[1]
                    + ", left " + field(24, 1).getAmount() + " E and " + field(24, 1).inlet().amount() + " mB");
            test.expect(hit[2] && field(27, 1).getAmount() == 10_000 && Blocks.type(world, x+27, y, z+2) == BlockType.EMPTY,
                "denying the air above grass keeps the new tuft out of the claim");
        });
        test.step(armed + rate * 8, () -> {
            var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, x+25, y, z+6);
            test.expect(plant != null && plant.getGeneration() == generation[0] + 1
                    && "Stage1".equals(Blocks.state(world, x+25, y, z+6))
                    && !field(25, 5).output().isEmpty() && field(25, 5).getAmount() == 4760,
                "freeing the upper stalk awards exactly one harvest and starts the next generation");
            test.expect(field(24, 1).inlet().amount() == 10 && field(27, 1).inlet().amount() == 10
                    && "Plant_Grass_Lush".equals(Blocks.type(world, x+27, y, z+2).getId()),
                "the two protected sprinklers resume when both spaces are free");
        });
    }

    /** Extra sections in the focused suite allow a full-size plot and a shaft through three chunks. */
    private int widePlot(int rate, int armed) {
        interruptedTree(rate, armed);
        submergedShaft(rate, armed);
        var pinned = new ArrayList<CompletableFuture<Boolean>>();
        test.step(2, () -> {
            for (int dx = 0; dx < 96; dx += 32) for (int dz = 96; dz < 192; dz += 32)
                pinned.add(PeerWorld.prepare(world, x + dx, y, z + dz, () -> true));
            for (int dy : new int[]{32, 64}) pinned.add(PeerWorld.prepare(world, x + 4, y - dy, z + 114, () -> true));
        });
        test.step(2 * rate, () -> {
            if (!test.expect(pinned.size() == 11 && pinned.stream().allMatch(f -> f.getNow(false)),
                    "the test plot and the lower shaft are loaded")) return;
            put(45, 0, 109, FieldMachines.PLACER);
            put(24, 0, 109, FieldMachines.BREAKER);
            frame(14, 77, 110, 173);
            put(15, -1, 172, "Rock_Stone");
            put(4, 0, 113, FieldMachines.BREAKER);
            put(4, -70, 114, "Rock_Stone");
            put(4, -71, 114, "Rock_Bedrock");
        });
        test.step(2 * rate + 8, () -> {
            put(23, 0, 109, "Circuitry_Machine_Frame");
            put(25, 0, 109, "Circuitry_Machine_Frame");
            put(3, 0, 113, "Circuitry_Machine_Frame");
            put(5, 0, 113, "Circuitry_Machine_Frame");
        });
        test.step(armed, () -> {
            field(45, 109).cycleSize();
            field(24, 109).cycleSize();
            field(4, 113).toggleCrops();
            attach(2, 113, EAST, "Quarry_Module");
        });
        test.step(armed + 10, () -> {
            var wide = field(45, 109);
            test.expect(wide.framed() && !wide.extended() && wide.plotWidth() == 62 && wide.plotDepth() == 62,
                "an unextended field accepts a 62 by 62 interior");
            wide.setEnergy(20_000);
            wide.input().addItemStack(new ItemStack("Soil_Dirt"));
            test.expect(field(4, 113).digDepth() == 8, "one quarry module reaches eight layers");
            field(4, 113).setEnergy(100_000);
            attach(6, 113, WEST, "Quarry_Module");
        });
        test.step(armed + 2 * rate, () -> {
            test.expect(Blocks.type(world, x+15, y, z+172).getId().equals("Soil_Dirt")
                    && field(45, 109).getAmount() == 19_600,
                "the unextended gantry places at the far corner across chunk boundaries");
            var deep = field(4, 113);
            test.expect(deep.digDepth() == 64 && deep.getAmount() == 100_000, "two quarry modules stop short of layer 71");
            attach(4, 112, SOUTH, "Quarry_Module");
            for (int j = 110; j <= 173; j++) {
                if (j != 110 && j != 173) put(77, 0, j, "air");
                put(78, 0, j, WorkArea.MARKER);
            }
            // The old rail is a real planting column after extending the rectangle.
            put(77, -1, 172, "Rock_Stone");
            field(45, 109).input().addItemStack(new ItemStack("Soil_Dirt"));
        });
        test.step(armed + 3 * rate, () -> {
            test.expect(field(45, 109).frameState() == WorkArea.State.TOO_LARGE, "a 63rd column requires an extension");
            test.expect(Blocks.type(world, x+77, y, z+172) == BlockType.EMPTY
                && field(45, 109).getAmount() == 19_600 && !field(45, 109).input().isEmpty()
                && FieldGantry.position(world, BlockPos.pack(x+45, y, z+109)) == null,
                "an oversized frame retracts the carriage and holds the paid stock");
            test.expect(Inspector.inspect(world, x + 24, y, z + 109).stream()
                    .anyMatch(line -> line.contains("Range Module") && line.contains("frame") && line.contains("back")),
                "the oversized breaker plot points to the frame and rear sockets");
            attach(22, 109, EAST, "Range_Module");
            attach(44, 109, EAST, "Range_Module");
            test.expect(Blocks.type(world, x+4, y-70, z+114) == BlockType.EMPTY
                && field(4, 113).getAmount() == 100_000 - 4 * 5240, "the third quarry module cuts layer 71");
        });
        test.step(armed + 4 * rate, () -> {
            var wide = field(45, 109);
            test.expect(wide.extended() && wide.plotWidth() == 63 && wide.plotDepth() == 62,
                "the Range Module opens a wider plot");
            var breaker = field(24, 109);
            test.expect(breaker.extended() && breaker.plotWidth() == 63 && breaker.plotDepth() == 62,
                "a Range Module beyond the breaker frame opens the same wider plot");
        });
        // Detection of a changed rail and the 32-cell scan run on separate ticks.
        // The saved cursor can already be past the target when the larger plot opens.
        int swept = armed + 5 * rate + Math.ceilDiv(63 * 62, 32);
        test.step(swept, () -> {
            test.expect("Soil_Dirt".equals(Blocks.type(world, x+77, y, z+172).getId())
                && field(45, 109).getAmount() == 19_200 && field(45, 109).input().isEmpty()
                && WorkArea.MARKER.equals(Blocks.type(world, x+78, y, z+172).getId()),
                "the Range gantry reaches the far corner for one paid stroke and preserves the new rail"
                + rangeReadings());
            put(44, 0, 109, "air");
            put(77, -1, 171, "Rock_Stone");
            field(45, 109).input().addItemStack(new ItemStack("Soil_Dirt"));
        });
        test.step(swept + rate, () -> {
            var wide = field(45, 109);
            test.expect(!wide.extended() && wide.frameState() == WorkArea.State.TOO_LARGE
                && wide.getAmount() == 19_200 && !wide.input().isEmpty()
                && Blocks.type(world, x+77, y, z+171) == BlockType.EMPTY,
                "removing Range closes the extra column again without spending the next stroke"
                + rangeReadings());
        });
        return swept + rate;
    }

    private String rangeReadings() {
        var wide = field(45, 109);
        return " (" + wide.getAmount() + " E, " + wide.status() + " " + wide.frameState() + ", stock "
            + wide.input().getItemStack((short) 0) + ", rail " + Blocks.type(world, x+78, y, z+172).getId()
            + ", corners " + Blocks.type(world, x+77, y, z+172).getId() + " "
            + Blocks.type(world, x+77, y, z+171).getId() + ")";
    }

    /** Check water both in an empty shaft cell and in the block below it. */
    private void submergedShaft(int rate, int armed) {
        int cx = 55, cz = 182;
        test.step(2 * rate + 1, () -> {
            put(cx, 0, cz - 1, FieldMachines.BREAKER);
            put(cx, -2, cz, "Rock_Bedrock");
            put(cx, -1, cz, "Rock_Stone");
            for (int dy = -1; dy <= 0; dy++) {
                put(cx - 1, dy, cz, "Rock_Stone");
                put(cx + 1, dy, cz, "Rock_Stone");
                put(cx, dy, cz + 1, "Rock_Stone");
            }
            put(cx, -1, cz - 1, "Rock_Stone");
        });
        test.step(2 * rate + 9, () -> {
            put(cx - 1, 0, cz - 1, "Circuitry_Machine_Frame");
            put(cx + 1, 0, cz - 1, "Circuitry_Machine_Frame");
        });
        test.step(armed, () -> {
            var head = field(cx, cz - 1);
            head.toggleCrops();
            head.cycleMode();
            head.cycleMode();
            head.toggleLiquids();
            test.expect(head.digDepth() == 8 && head.clearLiquids()
                    && Fluids.set(world, x+cx, y, z+cz, "Water_Source", 8)
                    && Fluids.set(world, x+cx, y-1, z+cz, "Water_Source", 8),
                "prepare a Dig 8 shaft with liquid above and inside its first target");
            head.setEnergy(5240);
        });
        test.step(armed + rate, () -> {
            var head = field(cx, cz - 1);
            test.expect(head.working() && head.progressShare() > 0, "start the submerged clearance job");
            head.toggleLiquids();
            test.expect(!head.clearLiquids() && head.progressShare() == 0 && head.getAmount() == 5240
                && Fluids.isWater(Fluids.fluid(world, x+cx, y, z+cz)),
                "changing liquid policy cancels the stroke before it can discard anything");
            head.toggleLiquids();
            var denied = new java.util.concurrent.atomic.AtomicBoolean();
            var guard = MachinePermissions.register(c -> {
                if (c.world() == world && c.kind() == MachinePermissions.Kind.USE
                        && c.x() == x+cx && c.y() == y && c.z() == z+cz) {
                    denied.set(true);
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            test.later(4 * rate, () -> {
                guard.close();
                test.expect(denied.get() && head.getAmount() == 5240 && head.output().isEmpty()
                        && "Rock_Stone".equals(Blocks.type(world, x+cx, y-1, z+cz).getId())
                        && Fluids.isWater(Fluids.fluid(world, x+cx, y, z+cz))
                        && Fluids.isWater(Fluids.fluid(world, x+cx, y-1, z+cz)),
                    "a use veto on the upper liquid protects both water cells and the solid below");
            });
        });
        test.step(armed + 9 * rate, () -> {
            var head = field(cx, cz - 1);
            test.expect(head.getAmount() == 0 && !head.output().isEmpty()
                    && Blocks.type(world, x+cx, y-1, z+cz) == BlockType.EMPTY
                    && "Rock_Bedrock".equals(Blocks.type(world, x+cx, y-2, z+cz).getId())
                    && Fluids.fluid(world, x+cx, y, z+cz) == null && Fluids.fluid(world, x+cx, y-1, z+cz) == null,
                "one authorized Dig stroke removes the original shaft water and the wet block, keeping bedrock");
        });
    }

    /** A batch of nineteen logs removes one of the four feet that identify a shared trunk. */
    private void interruptedTree(int rate, int armed) {
        int cx = 10, cz = 182;
        String log = "Wood_Oak_Trunk";
        test.step(2 * rate + 1, () -> {
            for (int dx : new int[]{0, 2}) {
                put(cx + dx, -1, cz, "Soil_Dirt");
                for (int dy = 0; dy <= 2; dy++) put(cx + dx, dy, cz, log);
            }
            put(cx + 1, 2, cz, log);
            put(cx + 2, 0, cz - 1, log);
            put(cx + 2, 0, cz + 1, log);
            for (int dx = 3; dx <= 5; dx++) {
                for (int dy = 0; dy < 6; dy++) put(cx + dx, dy, cz + 1, log);
            }
            put(cx, 3, cz, "Plant_Leaves_Oak");
            put(cx, 0, cz - 1, FieldMachines.CUTTER);
        });
        test.step(armed, () -> field(cx, cz - 1).setEnergy(1_910));
        test.step(armed + 2 * rate, () -> {
            var cutter = field(cx, cz - 1);
            test.expect(cutter.getAmount() == 0 && !cutter.output().isEmpty()
                    && Blocks.type(world, x + cx + 2, y, z + cz + 1) == BlockType.EMPTY
                    && log.equals(Blocks.type(world, x + cx, y, z + cz).getId()),
                "the first paid stroke strips a leaf and nineteen logs, leaving the three-foot fork");
            cutter.output().clear();
            cutter.setEnergy(800);
        });
        test.step(armed + 4 * rate, () -> {
            var cutter = field(cx, cz - 1);
            test.expect(cutter.getAmount() == 0 && !cutter.output().isEmpty()
                    && Blocks.type(world, x + cx, y, z + cz) == BlockType.EMPTY
                    && Blocks.type(world, x + cx + 2, y, z + cz) == BlockType.EMPTY
                    && "Soil_Dirt".equals(Blocks.type(world, x + cx, y - 1, z + cz).getId()),
                "after a power interruption the cutter finishes all eight remaining logs and leaves the soil intact");
        });
    }

    private void build() {
        put(3, 0, 14, FieldMachines.BREAKER);
        put(3, -6, 15, "Rock_Stone");
        // A deep quarry can now pass through the ocean below the test yard. End this shaft explicitly.
        put(3, -7, 15, "Rock_Bedrock");
        put(3, 0, 1, FieldMachines.PLACER);
        frame(1, 5, 2, 6);
        for (int i = 2; i <= 4; i++) for (int j = 3; j <= 5; j++) put(i, -1, j, "Rock_Stone");
        put(8, 0, 1, FieldMachines.FERTILIZER);
        put(8, -2, 2, "Soil_Grass");
        put(12, 0, 1, FieldMachines.PLACER);
        put(12, -1, 2, "Rock_Stone");
        put(16, 0, 1, FieldMachines.PLACER);
        put(20, 0, 1, FieldMachines.FERTILIZER);
        put(20, -1, 2, "Soil_Dirt_Tilled");
        put(18, 0, 10, FieldMachines.FERTILIZER);
        frame(11, 25, 11, 25);
        for (int i = 13; i <= 23; i++) for (int j = 13; j <= 23; j++) put(i, -1, j, "Soil_Dirt");
        put(18, 0, 18, "Plant_Sapling_Oak");
    }

    private void frame(int left, int right, int near, int far) {
        for (int i = left; i <= right; i++) for (int j = near; j <= far; j++)
            if (i == left || i == right || j == near || j == far) put(i, 0, j, WorkArea.MARKER);
    }

    private void equip() {
        field(3, 1).cycleSize();
        field(18, 10).cycleSize();
        field(3, 14).toggleCrops();
        attach(1, 14, EAST, "Quarry_Module");
        attach(7, 1, EAST, "Speed_Module");
        attach(11, 1, EAST, "Acceptor_Module");
        attach(15, 1, EAST, "Burst_Module");
    }

    private void depthChoices(int... depths) {
        var head = field(3, 14);
        var actual = new ArrayList<Integer>();
        boolean matched = true;
        for (int depth : depths) {
            actual.add(head.digDepth());
            matched &= head.digDepth() == depth;
            head.cycleMode();
        }
        test.expect(matched && head.crops(),
            "one button press per available depth with Quarry count " + head.usedSlots() + ", got "
                + actual + " then " + (head.crops() ? "Crops" : "Dig " + head.digDepth()));
        if (!head.crops()) head.toggleCrops();
        head.cycleMode();
        test.expect(head.digDepth() == depths[0] && head.quarry(), "leaving Crops returns to Dig " + depths[0]);
    }

    private void supply() {
        depthChoices(512);
        var breaker = field(3, 14);
        test.expect(breaker.digDepth() == 512 && breaker.quarry() && breaker.usedSlots() == 3
            && breaker.speedFactor() == 8, "three quarry fittings reach 512 layers with an eightfold drive");
        breaker.setEnergy(100_000);
        var planter = field(3, 1);
        test.expect(planter.framed() && planter.plotWidth() == 3 && planter.plotDepth() == 3, "a three by three gantry");
        planter.setEnergy(40_000);
        planter.input().addItemStack(new ItemStack("Soil_Dirt", 2));
        var grass = field(8, 1);
        grass.setEnergy(8_000);
        grass.inlet().insert("MineralSlurry", 240, false);
        var saved = FieldMachine.CODEC.decode(FieldMachine.CODEC.encode(grass, new ExtraInfo()), new ExtraInfo());
        test.expect(grass.speedFactor() == 1.5 && saved.slurry() && saved.strength() == 2
            && grass.inlet().insert("Water", 1, true) == 0, "mineral slurry survives a save and resists dilution");
        var storage = field(12, 1);
        test.expect(storage.getCapacity() == 1_000_000 && storage.inputLimit() == 55_000
            && storage.insert(60_000, false) == 55_000, "an acceptor raises both field charge limits");
        storage.input().addItemStack(new ItemStack("Soil_Dirt"));
        var burst = field(16, 1);
        test.expect(burst.burstSeconds() > 0 && burst.speedFactor() == 8,
            "an idle burst motor stores seconds of accelerated work");
        for (var crop : new FieldMachine[]{field(20, 1), field(18, 10)}) {
            crop.inlet().insert("Water", 240, false);
            crop.setEnergy(10_000);
        }
    }

    private void check() {
        var breaker = field(3, 14);
        test.expect(Blocks.type(world, x+3, y-6, z+15) == BlockType.EMPTY
                && "Rock_Bedrock".equals(Blocks.type(world, x+3, y-7, z+15).getId())
                && breaker.getAmount() == 100_000 - 4 * 5240,
            "the quarry follows an air shaft and pays four times per block, got " + breaker.getAmount()
                + " E, " + breaker.status() + " at " + Blocks.type(world, x+3, y-6, z+15).getId()
                + " with " + com.hytaleinfinite.api.item.Containers.stacks(breaker.output()));
        var grass = field(8, 1);
        var tuft = Blocks.type(world, x+8, y-1, z+2);
        test.expect(tuft != null && "Plant_Grass_Lush_Tall".equals(tuft.getId()) && grass.inlet().amount() == 0
            && grass.getAmount() == 8_000 - 3_168, "a speed module grows tall grass two levels below the head");
        test.expect(field(20, 1).inlet().amount() == 0, "dry tilled soil receives water without a standing crop");
        long placement = PowerClock.whole(PowerClock.units(8, .5) + PowerClock.units(64, .25));
        test.expect(field(3, 1).input().isEmpty() && 40_000 - field(3, 1).getAmount() == 2 * placement,
            "two placements at " + world.getTps() + " TPS each cost exactly one 20 Hz job (" + placement + " E)");
    }

    private void attach(int dx, int dz, Direction support, String kind) {
        test.expect(Blocks.place(world, x+dx, y, z+dz, "Circuitry_" + kind, ModulePlacement.rotation(support)),
            "mount " + kind);
    }

    private void put(int dx, int dy, int dz, String id) { test.place(x+dx, y+dy, z+dz, id, UP); }
    private FieldMachine field(int dx, int dz) { return FieldMachines.at(world, x+dx, y, z+dz); }
    private Vector3d carriage() { return FieldGantry.position(world, BlockPos.pack(x+3, y, z+1)); }
}
