package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.MovingFire;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** The shared move operation under a load, through permutations and facing unsafe terrain. */
record BlockMotionTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final String DIRT = "Soil_Dirt";
    private static final String PLANKS = "Wood_Hardwood_Planks";
    private static final String STAIRS = "Kinetic_Riveted_Stairs";
    private static final String ORE = "Ore_Iron_Stone";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String WIDE = "Furniture_Crude_Chest_Large";
    private static final String[] PARTS = {
        "Kinetic_Linear_Chassis", "Kinetic_Radial_Chassis", "Kinetic_Adhesive_Block",
        "Kinetic_Gantry_Carriage", "Signals_Bonding_Block", "Signals_Resin_Block"
    };
    private static final String[] MATERIALS = {
        "Soil_Grass", "Soil_Grass_Full", "Soil_Grass_Cold", "Soil_Grass_Sunny",
        "Soil_Grass_Dry", "Soil_Grass_Wet", "Soil_Grass_Deep", "Soil_Grass_Burnt",
        "Soil_Clay", "Soil_Clay_Brick", "Soil_Sand", "Soil_Gravel",
        "Rock_Stone_Cobble", "Rock_Stone_Brick", "Rock_Stone_Beam", "Rock_Basalt",
        "Rock_Basalt_Brick_Roof", "Rock_Sandstone_Brick", "Rock_Ice", "Rock_Crystal_Green_Block",
        "Ore_Iron_Stone", "Ore_Copper_Stone", "Ore_Gold_Basalt", "Ore_Cobalt_Slate",
        "Wood_Hardwood_Beam", "Wood_Softwood_Planks", "Wood_Softwood_Stairs", "Wood_Oak_Trunk_Full",
        "Wood_Softwood_Roof_Flat", "Wood_Hardwood_Planks_Half", "Cloth_Block_Wool_Blue", "Cloth_Block_Wool_Red_Half"
    };
    private static final int SIDE = 16;

    int schedule() {
        test.step(0, () -> clear(27));
        test.step(4, this::build);
        test.step(5, this::drives);
        new TravellingPlantTests(test, world, x + 3, y + 9, z + 20).schedule();
        new TravellingFurnitureTests(test, world, x + 3, y + 6, z + 26).schedule();
        new TravellingBeltTests(test, world, x + 4, y + 3, z + 24).schedule();
        new TravellingMachineTests(test, world, x + 2, y + 6, z + 22).schedule();
        // Keep the fire outside the area cleared on step 33 so both recipes can finish.
        new HearthTests(test, world, x + 21, y + 8, z + 24).schedule();
        test.step(9, this::push);
        test.step(10, this::mixed);
        test.step(12, this::obstructions);
        test.step(13, this::cargo);
        test.step(14, this::materials);
        test.step(15, this::fixtures);
        test.step(15, this::fires);
        test.step(15, this::cover);
        test.step(15, this::rejectMalformed);
        test.step(18, this::turn);
        test.step(21, this::pivots);
        test.step(22, this::loose);
        test.step(24, this::buildLoad);
        test.step(27, this::lift);
        test.step(30, this::lower);
        test.step(33, this::finish);
        new MountedControlTests(test, world, x + 2, y + 1, z + 3).schedule();
        return Math.max(91, 40 + 6 * world.getTps());
    }

    private void drives() {
        String[] parts = {"Shaft", "Cogwheel", "Large_Cogwheel", "Gearbox", "Encased_Shaft", "Encased_Cogwheel",
            "Encased_Large_Cogwheel", "Flywheel", "Clutch", "Gearshift", "Speed_Gauge", "Stress_Gauge"};
        long[] row = new long[parts.length];
        test.place(x + 2, y + 3, z + 25, "Kinetic_Creative_Motor", UP);
        for (int i = 0; i < parts.length; i++) {
            test.place(x + 2 + i, y + 4, z + 25, "Kinetic_" + parts[i], UP);
            row[i] = BlockPos.pack(x + 2 + i, y + 4, z + 25);
        }
        test.later(2, () -> {
            KineticSource.set(world, x + 2, y + 3, z + 25, 48);
            test.expect(com.hytaleinfinite.kinetic.power.EnclosedDrives.toggle(world, x + 7, y + 4, z + 25, UP),
                "adjust a gear end on the moving load");
        });
        test.later(7, () -> {
            test.expectSpeed(x + 2, y + 4, z + 25, 48, "the original shaft is connected");
            for (int i = 0; i < row.length; i++) test.expect(BlockMotion.carryable(world, row[i]), "carry " + parts[i]);
            String cap = Blocks.state(world, x + 7, y + 4, z + 25);
            test.expect(BlockMotion.carry(world, row, SOUTH) && cap.equals(Blocks.state(world, x + 7, y + 4, z + 26)),
                "move an entire drive and keep the selected gear end");
            for (int i = 0; i < parts.length; i++) {
                test.expect(BlockMotion.clear(world, row[i]) && ("Kinetic_" + parts[i]).equals(
                    Blocks.withoutState(Blocks.type(world, x + 2 + i, y + 4, z + 26)).getId()), "land " + parts[i]);
                row[i] = BlockPos.offset(row[i], SOUTH);
            }
        });
        test.later(12, () -> {
            test.expectSpeed(x + 2, y + 4, z + 26, 0, "a detached shaft loses its former drive");
            test.expect(BlockMotion.carry(world, row, NORTH), "return the drive to its source");
        });
        test.later(17, () -> {
            test.expectSpeed(x + 2, y + 4, z + 25, 48, "the returned shaft reconnects");
            for (int i = 0; i < parts.length; i++) test.place(x + 2 + i, y + 4, z + 25, "air", UP);
            test.place(x + 2, y + 3, z + 25, "air", UP);
        });
    }

    private void clear(int depth) {
        for (int dy = 14; dy >= 0; dy--) {
            for (int dx = 1; dx <= 25; dx++) {
                for (int dz = 1; dz <= depth; dz++) {
                    int bx = x + dx, by = y + dy, bz = z + dz;
                    if (Blocks.type(world, bx, by, bz) != BlockType.EMPTY) {
                        Blocks.place(world, bx, by, bz, "air", UP);
                    }
                    if (Fluids.fluid(world, bx, by, bz) != null) {
                        Fluids.set(world, bx, by, bz, null, 0);
                    }
                }
            }
        }
    }

    private long at(int dx, int dz) {
        return BlockPos.pack(x + dx, y + 1, z + dz);
    }

    private void put(int dx, int dz, String id) {
        test.place(x + dx, y + 1, z + dz, id, UP);
    }

    private boolean is(int dx, int dz, String id) {
        BlockType type = Blocks.type(world, x + dx, y + 1, z + dz);
        return type != null && type.getId().equals(id);
    }

    private void build() {
        put(3, 3, STONE);
        put(4, 3, PLANKS);
        put(5, 3, DIRT);
        put(6, 3, ORE);
        put(8, 3, "Rock_Bedrock");
        put(3, 5, "Soil_Grass");
        put(4, 5, "Soil_Leaves");
        put(5, 5, "Soil_Leaves_Full");
        put(11, 5, "Rock_Stone_Brick_Half");
        put(12, 5, "Rock_Stone_Brick_Stairs");
        put(13, 5, "Wood_Oak_Trunk");
        put(12, 3, STONE);
        test.place(x + 12, y + 2, z + 3, CHEST, UP);
        put(10, 3, STONE);
        test.place(x + 10, y + 2, z + 3, CHEST, UP);
        for (int dx = 15; dx <= 17; dx++) {
            test.place(x + dx, y, z + 3, STONE, UP);
        }
        put(16, 3, WIDE);
        put(20, 3, "Kinetic_Elevator_Pulley");
        put(23, 3, STONE);
        put(4, 7, STAIRS);
        put(5, 6, DIRT);
        put(6, 7, STONE);
        put(5, 8, PLANKS);
        put(10, 7, STONE);
        put(12, 7, STONE);
        put(14, 7, STONE);
        put(17, 7, STONE);
        test.place(x + 19, y, z + 7, STONE, UP);
        put(19, 7, "Soil_Sand");
        test.place(x + 22, y, z + 7, DIRT, UP);
        put(22, 7, "Plant_Grass_Lush");
        for (int i = 0; i < PARTS.length; i++) {
            test.place(x + 4 + i, y + 1, z + 11, PARTS[i], EAST);
        }
        for (int i = 0; i < MATERIALS.length; i++) {
            int dx = 3 + i % SIDE, dz = 15 + i / SIDE * 3;
            test.place(x + dx, y, z + dz, STONE, UP);
            test.place(x + dx, y, z + dz + 1, STONE, UP);
            put(dx, dz, MATERIALS[i]);
        }
    }

    private void cover() {
        int bx = x + 21, by = y + 3, bz = z + 17;
        long first = BlockPos.pack(bx, by, bz), torch = BlockPos.offset(first, EAST), flower = BlockPos.offset(torch, EAST);
        test.place(bx, by, bz, STONE, UP);
        test.place(bx + 1, by - 1, bz, STONE, UP);
        test.place(bx + 2, by - 1, bz, DIRT, UP);
        test.place(bx + 1, by, bz, "Furniture_Crude_Torch", UP);
        test.place(bx + 2, by, bz, "Plant_Flower_Common_White", UP);
        test.expect(BlockMotion.path(world, torch) && BlockMotion.path(world, flower)
            && !BlockMotion.carry(world, new long[]{first, BlockPos.offset(first, UP)}, EAST)
            && Blocks.type(world, bx + 1, by, bz).getId().equals("Furniture_Crude_Torch"),
            "checking a soft landing and refusing a bad assembly leaves the torch standing");
        test.expect(BlockMotion.carry(world, new long[]{first}, EAST)
            && BlockMotion.carry(world, new long[]{torch}, EAST)
            && STONE.equals(Blocks.type(world, bx + 2, by, bz).getId()), "pass through a torch and a wild flower in successive moves");
        test.later(3, () -> {
            var items = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 8);
            DroppedItems.collect(world, new Vector3d(bx - 2, by - 3, bz - 2), new Vector3d(bx + 5, by + 5, bz + 3),
                com.hytaleinfinite.api.item.ContainerPort.of(items));
            test.expect(com.hytaleinfinite.api.item.Containers.stacks(items).stream()
                .filter(s -> s.getItemId().equals("Furniture_Crude_Torch")).mapToInt(ItemStack::getQuantity).sum() == 1,
                "only the completed move returns the loose torch once");
        });
    }

    private void fires() {
        int bx = x + 21, by = y + 8, bz = z + 12;
        long support = BlockPos.pack(bx, by, bz), fire = BlockPos.offset(support, UP);
        long west = BlockPos.offset(support, WEST), brazier = BlockPos.offset(fire, WEST);
        test.place(bx, by, bz, STONE, UP);
        test.place(bx, by + 1, bz, "Furniture_Crude_Brazier", UP);
        test.expect(BlockMotion.attachedTo(world, fire, support) && !BlockMotion.carry(world, new long[]{fire}, EAST)
            && BlockMotion.carry(world, new long[]{support, fire}, WEST)
            && MovingFire.lit(Blocks.type(world, bx - 1, by + 1, bz)), "a burning brazier travels with its floor");
        test.place(bx - 1, by + 1, bz, "Furniture_Village_Brazier", UP);
        test.expect(Blocks.setState(world, bx - 1, by + 1, bz, "Off")
            && BlockMotion.carry(world, new long[]{west, brazier}, EAST)
            && "Off".equals(Blocks.state(world, bx, by + 1, bz))
            && !MovingFire.lit(Blocks.type(world, bx, by + 1, bz)), "an extinguished brazier travels without smoke");
        test.place(bx, by + 1, bz, "Deco_Campfire_Off", UP);
        test.expect(BlockMotion.carry(world, new long[]{support, fire}, WEST)
            && !MovingFire.lit(Blocks.type(world, bx - 1, by + 1, bz)), "a cold fire pit travels on its own base");
    }

    private void fixtures() {
        int bx = x + 21, by = y + 4, bz = z + 12;
        long support = BlockPos.pack(bx, by, bz);
        long top = BlockPos.offset(support, UP), side = BlockPos.offset(support, SOUTH);
        test.place(bx, by, bz, STONE, UP);
        test.place(bx, by + 1, bz, "Furniture_Crude_Torch", UP);
        test.place(bx, by, bz + 1, "Wood_Torch_Wall", UP);
        test.expect(BlockMotion.attachedTo(world, top, support) && BlockMotion.attachedTo(world, side, support)
            && !BlockMotion.attachedTo(world, side, top), "standing and wall torches select only their own backings");
        test.expect(!BlockMotion.carry(world, new long[]{top}, EAST)
            && !BlockMotion.carry(world, new long[]{support, top}, EAST),
            "a partial move cannot detach a wall or standing torch");
        test.expect(Blocks.setState(world, bx, by + 1, bz, "Off")
            && BlockMotion.carry(world, new long[]{support, top, side}, EAST)
            && "Off".equals(Blocks.state(world, bx + 1, by + 1, bz)), "a carried torch keeps its extinguished state");
        test.later(4, () -> {
            long anchor = BlockPos.offset(support, EAST);
            long moved = BlockPos.offset(side, EAST);
            test.expect(BlockMotion.attachedTo(world, moved, anchor) && BlockMotion.attachedTo(world, BlockPos.offset(top, EAST), anchor),
                "both torches survive the support update");
            Blocks.place(world, bx + 1, by + 1, bz, "air", UP);
            Blocks.place(world, bx + 1, by, bz + 1, "Furniture_Crude_Ladder", UP);
            test.expect(BlockMotion.attachedTo(world, moved, anchor)
                && BlockMotion.carry(world, new long[]{anchor, moved}, WEST), "a ladder travels with its backing wall");
        });
    }

    private void materials() {
        for (int i = 0; i < MATERIALS.length; i++) {
            int dx = 3 + i % SIDE, dz = 15 + i / SIDE * 3;
            test.expect(BlockMotion.translate(world, new long[]{at(dx, dz)}, SOUTH)
                && BlockMotion.clear(world, at(dx, dz)) && is(dx, dz + 1, MATERIALS[i])
                && BlockMotion.translate(world, new long[]{at(dx, dz + 1)}, NORTH)
                && is(dx, dz, MATERIALS[i]) && BlockMotion.clear(world, at(dx, dz + 1)),
                "push and return " + MATERIALS[i]);
        }
    }

    private void push() {
        for (int i = 11; i <= 13; i++) {
            test.expect(BlockMotion.movable(world, at(i, 5)), "building piece can travel " + Blocks.type(world, x + i, y + 1, z + 5).getId());
        }
        test.expect(BlockMotion.translate(world, new long[]{at(11, 5), at(12, 5), at(13, 5)}, EAST)
            && is(12, 5, "Rock_Stone_Brick_Half") && is(13, 5, "Rock_Stone_Brick_Stairs") && is(14, 5, "Wood_Oak_Trunk"),
            "a slab, stair and log travel together and retain their shape");
        test.expect(BlockMotion.translate(world, new long[]{at(3, 5), at(4, 5), at(5, 5)}, EAST)
            && BlockMotion.clear(world, at(3, 5)) && is(4, 5, "Soil_Grass")
            && is(5, 5, "Soil_Leaves") && is(6, 5, "Soil_Leaves_Full"),
            "grass and leaf-covered soil keep their original surfaces in a mixed push");
        long[] unordered = {at(5, 3), at(6, 3), at(3, 3), at(4, 3)};
        for (long source : unordered) {
            test.expect(BlockMotion.movable(world, source), "plain solid can move at " + BlockPos.toString(source));
        }
        test.expect(BlockMotion.clear(world, at(7, 3)) && !BlockMotion.movable(world, at(7, 3))
            && !BlockMotion.clear(world, at(3, 3)), "only empty dry cells accept independent placement");
        test.expect(BlockMotion.translate(world, unordered, EAST) && BlockMotion.clear(world, at(3, 3))
            && is(4, 3, STONE) && is(5, 3, PLANKS) && is(6, 3, DIRT) && is(7, 3, ORE),
            "overlapping destinations take the original source values in spite of traversal order");
        long[] row = {at(4, 3), at(5, 3), at(6, 3), at(7, 3)};
        test.expect(!BlockMotion.translate(world, row, EAST) && is(4, 3, STONE) && is(5, 3, PLANKS)
            && is(6, 3, DIRT) && is(7, 3, ORE) && is(8, 3, "Rock_Bedrock"),
            "a blocked last cell leaves the full row unchanged");
        test.expect(BlockMotion.translate(world, row, WEST) && is(3, 3, STONE) && is(4, 3, PLANKS)
            && is(5, 3, DIRT) && is(6, 3, ORE) && BlockMotion.clear(world, at(7, 3)),
            "pulling back restores every material, including the ore block");
    }

    private void mixed() {
        long[] load = new long[PARTS.length];
        for (int i = 0; i < PARTS.length; i++) {
            load[i] = at(4 + i, 11);
            test.expect(BlockMotion.movable(world, load[i]), PARTS[i] + " is an inert payload");
        }
        test.expect(BlockMotion.translate(world, load, SOUTH), "a mixed mechanical and signal load travels as one piece");
        for (int i = 0; i < PARTS.length; i++) {
            test.expect(is(4 + i, 12, PARTS[i]) && BlockMotion.clear(world, load[i])
                && Blocks.rotate(Blocks.rotation(world, x + 4 + i, y + 1, z + 12), 0, 1, 0).x == 1,
                PARTS[i] + " keeps its position within the load and its original axis");
        }
    }

    private float health(int dx) {
        var ref = Blocks.sectionRef(world, x + dx, y + 1, z + 3);
        var section = world.getChunkStore().getStore().getComponent(ref,
            com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthSection.getComponentType());
        int mask = com.hypixel.hytale.math.util.ChunkUtil.SIZE_MASK;
        return section == null ? 1 : section.getHealth((x + dx) & mask, (y + 1) & mask, (z + 3) & mask);
    }

    private void obstructions() {
        for (int dx : new int[]{8, 16, 20}) {
            test.expect(!BlockMotion.movable(world, at(dx, 3)), "motion refuses a protected block at " + dx);
        }
        long[] spaces = Blocks.spaces(world, x + 16, y + 1, z + 3);
        test.expect(spaces.length > 1 && Arrays.stream(spaces).noneMatch(p -> BlockMotion.movable(world, p)
            || BlockMotion.clear(world, p)), "both the large chest origin and its filler are protected");
        var chest = ItemLookup.find(world, x + 12, y + 2, z + 3, UP);
        if (test.expect(chest != null && chest.insert(new ItemStack(PLANKS, 3), false) == 3, "load the motion test chest")) {
            long support = at(12, 3);
            long container = BlockPos.offset(support, UP);
            test.expect(!BlockMotion.translate(world, new long[]{container}, EAST)
                && !BlockMotion.translate(world, new long[]{support}, EAST)
                && !BlockMotion.translate(world, new long[]{support, container}, EAST)
                && is(12, 3, STONE) && BlockMotion.clear(world, at(13, 3)),
                "neither storage nor its floor moves away");
            var saved = ItemLookup.find(world, x + 12, y + 2, z + 3, UP);
            var stack = saved == null ? null : saved.extract(10, it -> PLANKS.equals(it.getItemId()), false);
            test.expect(stack != null && stack.getQuantity() == 3 && saved.extract(1, it -> true, true) == null,
                "the same three items are recoverable exactly once");
        }
        BlockBreaking.crack(world, x + 23, y + 1, z + 3, .5f);
        long left = at(23, 3), right = at(24, 3);
        test.expect(health(23) == .5f && BlockMotion.movable(world, left) && !BlockMotion.intact(world, left)
            && BlockMotion.carry(world, new long[]{left}, EAST) && health(23) == 1 && health(24) == .5f,
            "move the cracked block and leave no damage at its old cell");
        put(23, 3, STONE);
        BlockBreaking.crack(world, x + 23, y + 1, z + 3, .25f);
        test.expect(!BlockMotion.carry(world, new long[]{left}, EAST) && health(23) == .75f && health(24) == .5f,
            "a collision leaves both health records intact");
        test.expect(BlockMotion.move(world, Map.of(left, right, right, left), 0)
            && health(23) == .5f && health(24) == .75f, "swap damage even when the two stones look identical");
        test.expect(!BlockMotion.translate(world, new long[]{at(19, 7)}, UP) && is(19, 7, "Soil_Sand"),
            "sand cannot lift into a cell supported only by its old position");
        test.place(x + 20, y, z + 7, STONE, UP);
        test.expect(BlockMotion.translate(world, new long[]{at(19, 7)}, EAST) && is(20, 7, "Soil_Sand"),
            "sand can be pushed onto a solid floor");
        test.expect(!BlockMotion.clear(world, at(22, 7)), "a passable plant still occupies its landing cell");
        int wx = x + 18, wy = y + 1, wz = z + 7;
        test.expect(Fluids.set(world, wx, wy, wz, "Water_Source", 9)
            && !BlockMotion.clear(world, at(18, 7)) && !BlockMotion.translate(world, new long[]{at(17, 7)}, EAST)
            && is(17, 7, STONE) && Fluids.level(world, wx, wy, wz) == 9, "movement leaves a fluid source untouched");
        test.expect(BlockMotion.carry(world, new long[]{at(17, 7)}, EAST) && is(18, 7, STONE)
            && Fluids.isSource(Fluids.fluid(world, wx, wy, wz)) && Fluids.level(world, wx, wy, wz) == 9,
            "a mounted load can enter a water source without collecting or draining it");
        test.later(4, () -> {
            test.expect(BlockMotion.carry(world, new long[]{at(18, 7)}, WEST) && is(17, 7, STONE)
                && Fluids.isSource(Fluids.fluid(world, wx, wy, wz)) && Fluids.level(world, wx, wy, wz) == 9,
                "a platform crossing water leaves the same source and level behind");
            Fluids.set(world, wx, wy, wz, null, 0);
        });
        put(23, 7, STONE);
        test.expect(BlockMotion.carry(world, new long[]{at(23, 7)}, WEST) && is(22, 7, STONE),
            "a mounted load can pass through a single tuft of grass");
    }

    private ItemContainerBlock storage(int dx) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + dx, y + 2, z + 3);
    }

    private void cargo() {
        long a = at(10, 3), b = at(12, 3);
        long first = BlockPos.offset(a, UP), second = BlockPos.offset(b, UP);
        var left = storage(10);
        var right = storage(12);
        if (!test.expect(left != null && right != null, "two separate one-cell cargo boxes registered")) return;
        short slot = (short) (left.getCapacity() - 1);
        var one = new ItemStack(PLANKS, 17).withMetadata("Lot", Codec.INTEGER, 92);
        var two = new ItemStack(PLANKS, 6).withMetadata("Lot", Codec.INTEGER, 48);
        left.getItemContainer().setItemStackForSlot(slot, one);
        right.getItemContainer().setItemStackForSlot((short) 0, two);
        left.setDroplist("Pending");
        test.expect(!BlockMotion.carryable(world, first), "a box with unclaimed loot stays out of an assembly");
        left.setDroplist(null);
        boolean safe = BlockMotion.carryable(world, first) && BlockMotion.carryable(world, second);
        test.expect(safe, "a closed one-cell chest can ride a build with its support");
        try {
            test.expect(!BlockMotion.carry(world, new long[]{first}, EAST)
                && !BlockMotion.carry(world, Map.of(a, a, first, first), NORTH, 1)
                && one.equals(left.getItemContainer().getItemStack(slot)),
                "a missing landing floor or a sideways tilt refuses the load before detaching anything");
            if (!safe) return;
            var exchange = Map.of(first, second, second, first);
            boolean swapped = BlockMotion.carry(world, exchange, UP, 0);
            test.expect(swapped && two.equals(storage(10).getItemContainer().getItemStack((short) 0))
                && one.equals(storage(12).getItemContainer().getItemStack(slot))
                && storage(10).getItemContainer().getItemStack(slot) == null,
                "identical chests swap their contents and empty slots even if the blocks look unchanged");
            if (!swapped) return;
            boolean moved = BlockMotion.carry(world, new long[]{b, second}, EAST);
            test.expect(moved && is(13, 3, STONE) && storage(12) == null && right.getItemContainer().isEmpty()
                && one.equals(storage(13).getItemContainer().getItemStack(slot)),
                "a moving floor carries all metadata and retires the old inventory");
            if (!moved) return;
            var pair = Map.of(at(13, 3), b, BlockPos.offset(at(13, 3), UP), second);
            test.expect(BlockMotion.carry(world, pair, UP, 1) && storage(13) == null
                && one.equals(storage(12).getItemContainer().getItemStack(slot))
                && two.equals(storage(10).getItemContainer().getItemStack((short) 0)),
                "a quarter turn preserves the two separate lots on landing");
        } finally {
            for (int dx = 10; dx <= 13; dx++) if (storage(dx) != null) storage(dx).getItemContainer().clear();
        }
    }

    private void rejectMalformed() {
        long a = at(10, 7), b = at(12, 7), c = at(11, 7);
        long far = BlockPos.offset(a, 1_000_000, 0, 0);
        test.expect(!BlockMotion.translate(world, new long[0], EAST) && !BlockMotion.move(world, Map.of(), 1)
            && !BlockMotion.translate(world, new long[]{a, a}, EAST)
            && !BlockMotion.move(world, Map.of(a, c, b, c), 0), "reject empty plans and duplicate sources or destinations");
        test.expect(!BlockMotion.clear(world, BlockPos.pack(x, -1, z))
            && !BlockMotion.translate(world, new long[]{a, far}, EAST)
            && !BlockMotion.move(world, Map.of(a, c, b, far), 0)
            && Blocks.sectionRef(world, BlockPos.x(far), BlockPos.y(far), BlockPos.z(far)) == null,
            "out-of-world and unloaded cells fail without fetching a chunk");
        test.expect(is(10, 7, STONE) && is(12, 7, STONE) && BlockMotion.clear(world, c)
            && BlockMotion.translate(world, new long[]{a}, EAST) && !BlockMotion.translate(world, new long[]{b}, WEST)
            && BlockMotion.clear(world, a) && is(11, 7, STONE) && is(12, 7, STONE),
            "a second mover observes the first commit and cannot overwrite it");
    }

    private void turn() {
        long west = at(4, 7), north = at(5, 6), east = at(6, 7), south = at(5, 8);
        var ring = new LinkedHashMap<Long, Long>();
        ring.put(west, south);
        ring.put(east, north);
        ring.put(south, east);
        ring.put(north, west);
        test.expect(BlockMotion.move(world, ring, 1) && is(5, 8, STAIRS) && is(6, 7, PLANKS)
            && is(5, 6, STONE) && is(4, 7, DIRT)
            && Blocks.rotate(Blocks.rotation(world, x + 5, y + 1, z + 8), 0, 0, 1).x == 1,
            "a positive quarter turn rotates the payload and its stair facing together");
        test.expect(BlockMotion.move(world, Map.of(south, west, west, north, north, east, east, south), -1)
            && is(4, 7, STAIRS) && is(5, 8, PLANKS) && is(6, 7, STONE) && is(5, 6, DIRT)
            && Blocks.rotate(Blocks.rotation(world, x + 4, y + 1, z + 7), 0, 0, 1).z == 1,
            "the inverse quarter turn restores every block around the pivot");
    }

    private void pivots() {
        long pivot = at(14, 7);
        var fixed = Map.of(pivot, pivot);
        boolean correct = true;
        for (RotationTuple rotation : RotationTuple.VALUES) {
            if (rotation.index() != Blocks.rotation(world, x + 14, y + 1, z + 7).index()) {
                Blocks.place(world, x + 14, y + 1, z + 7, STONE, rotation);
            }
            if (!BlockMotion.move(world, fixed, 5)) {
                correct = false;
                break;
            }
            var now = Blocks.rotation(world, x + 14, y + 1, z + 7);
            for (var face : new int[][]{{0, 0, 1}, {0, 1, 0}}) {
                var old = Blocks.rotate(rotation, face[0], face[1], face[2]);
                var next = Blocks.rotate(now, face[0], face[1], face[2]);
                correct &= next.x == old.z && next.y == old.y && next.z == -old.x;
            }
            correct &= BlockMotion.move(world, fixed, -5)
                && rotation.index() == Blocks.rotation(world, x + 14, y + 1, z + 7).index();
        }
        test.expect(correct, "every orientation turns around world Y and recovers its exact saved rotation");
    }

    private long[] layer(int dy) {
        long[] cells = new long[BlockMotion.MAX_BLOCKS];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = BlockPos.pack(x + 3 + i % SIDE, y + dy + i / (SIDE * SIDE), z + 4 + i / SIDE % SIDE);
        }
        return cells;
    }

    private void buildLoad() {
        for (long p : layer(6)) {
            test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), STONE, UP);
        }
        test.place(x + 19, y + 6, z + 4, STONE, UP);
    }

    private void lift() {
        long[] deck = layer(6);
        long[] tooMany = Arrays.copyOf(deck, deck.length + 1);
        tooMany[deck.length] = BlockPos.pack(x + 19, y + 6, z + 4);
        test.expect(deck.length == 2048 && !BlockMotion.translate(world, tooMany, UP)
            && BlockMotion.translate(world, deck, UP), "2,048 real blocks lift after 2,049 reject the entire plan");
    }

    private void lower() {
        test.expect(Arrays.stream(layer(6)).limit(SIDE * SIDE).allMatch(p -> BlockMotion.clear(world, p))
            && Arrays.stream(layer(7)).allMatch(p -> BlockMotion.movable(world, p))
            && BlockMotion.translate(world, layer(7), DOWN)
            && Arrays.stream(layer(6)).allMatch(p -> BlockMotion.movable(world, p)),
            "a full-size moved assembly survives the following ticks and returns intact");
    }

    private void loose() {
        put(22, 12, STONE);
        put(22, 13, STONE);
        put(21, 13, STONE);
        test.place(x + 23, y + 2, z + 13, STONE, UP);
        var side = DroppedItems.spawn(world, new Vector3d(x + 22.5, y + 2.04, z + 13.5), new Vector3d(), new ItemStack(DIRT, 1));
        var item = DroppedItems.spawn(world, new Vector3d(x + 22.5, y + 2.04, z + 12.5), new Vector3d(), new ItemStack(PLANKS, 1));
        test.later(5, () -> {
            if (!test.expect(item != null && item.isValid(), "a loose stack is resting on a moving floor")) return;
            var pose = item.getStore().getComponent(item, TransformComponent.getComponentType());
            test.expect(BlockMotion.carry(world, new long[]{at(22, 12)}, EAST) && pose != null
                && Math.abs(pose.getPosition().x - x - 23.5) < .15, "a loose stack travels with its floor");
            if (test.expect(side != null && side.isValid(), "a dropped item at the front of the load")) {
                var stack = side.getStore().getComponent(side, TransformComponent.getComponentType());
                test.place(x + 21, y + 2, z + 13, STONE, UP);
                test.expect(!MobileWorkshop.translate(world, new long[]{BlockPos.pack(x + 23, y + 2, z + 13)}, WEST)
                    && stack.getPosition().x > x + 22, "a pinned loose stack stops a side push");
                test.place(x + 21, y + 2, z + 13, "air", UP);
                test.expect(MobileWorkshop.translate(world, new long[]{BlockPos.pack(x + 23, y + 2, z + 13)}, WEST)
                    && stack.getPosition().x < x + 22 && stack.getPosition().x > x + 21,
                    "the leading face pushes a loose stack clear · " + stack.getPosition());
            }
            DroppedItems.collect(world, new Vector3d(x + 21, y, z + 11), new Vector3d(x + 25, y + 5, z + 14),
                com.hytaleinfinite.api.item.ContainerPort.of(
                    new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 2)));
        });
    }

    private void finish() {
        test.expect(DroppedItems.within(world, new Vector3d(x, y, z), new Vector3d(x + 24, y + 15, z + 21)).isEmpty(),
            "no moved or refused block turned into a dropped item");
        clear(21);
    }

    /** Exercise both a fresh player position and its later spatial index entry. */
    void show(PretendPlayer player, Runnable then) {
        for (int dx = 8; dx <= 11; dx++) {
            test.place(x + dx, y, z + 13, STONE, UP);
        }
        put(8, 13, STONE);
        player.stand(x + 9.5, y + 1, z + 13.5);
        long[] source = {at(8, 13)};
        test.expect(BlockMotion.occupied(world, at(9, 13)) && !BlockMotion.clear(world, at(9, 13))
            && !BlockMotion.translate(world, source, EAST), "a player arriving this tick prevents placement");
        test.later(2, () -> {
            test.expect(!BlockMotion.translate(world, source, EAST) && is(8, 13, STONE),
                "a stationary player obstructs motion without being displaced");
            var ref = player.ref().getReference();
            var pos = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            var state = com.hytaleinfinite.api.entity.Pushing.states(ref.getStore(), ref);
            if (state != null) {
                state.flying = state.falling = state.fallingFar = state.jumping = false;
                state.onGround = true;
            }
            put(10, 13, STONE);
            test.expect(!MobileWorkshop.translate(world, source, EAST) && is(8, 13, STONE)
                && pos.getPosition().distance(x + 9.5, y + 1, z + 13.5) < .01, "a wall stops the load without squeezing the player");
            test.place(x + 10, y + 1, z + 13, "air", UP);
            test.expect(new BlockMotion.Passage(world, source, EAST).landing(source[0], at(9, 13))
                && MobileWorkshop.translate(world, source, EAST) && is(9, 13, STONE)
                && !BlockMotion.occupied(world, at(9, 13)) && BlockMotion.occupied(world, at(10, 13)),
                "a clear exit lets the mounted load push the player just beyond its leading face · " + pos.getPosition());
            test.later(5, () -> {
                player.stand(x + 11.5, y + 1, z + 13.5);
                test.expect(BlockMotion.translate(world, new long[]{at(9, 13)}, WEST)
                    && BlockMotion.translate(world, source, EAST) && is(9, 13, STONE),
                    "the same movement succeeds after the player steps clear");
                descend(player, pos, () -> stepAside(player, pos, () -> upright(player, pos, () -> ride(player, then))));
            });
        });
    }

    private void descend(PretendPlayer player, TransformComponent pose, Runnable then) {
        int dx = 15, dz = 13;
        for (int i = -1; i <= 1; i++) test.place(x + dx + i, y, z + dz, STONE, UP);
        put(dx - 1, dz, STONE);
        put(dx + 1, dz, STONE);
        test.place(x + dx, y + 3, z + dz, STONE, UP);
        long from = BlockPos.offset(at(dx, dz), 0, 2, 0);
        long to = BlockPos.offset(from, DOWN);
        long[] roof = {from};
        player.stand(x + dx + .5, y + 1, z + dz + .5);
        test.later(4, () -> {
            var ref = player.ref().getReference();
            var state = com.hytaleinfinite.api.entity.Pushing.states(ref.getStore(), ref);
            if (state != null) {
                state.flying = state.falling = state.fallingFar = state.jumping = false;
                state.onGround = true;
            }
            test.expect(!new BlockMotion.Passage(world, roof, DOWN).landing(from, to)
                && !MobileWorkshop.translate(world, roof, DOWN)
                && pose.getPosition().distance(x + dx + .5, y + 1, z + dz + .5) < .01,
                "a descending load waits when both supported exits are blocked");
            test.place(x + dx + 1, y + 1, z + dz, "air", UP);
            test.expect(new BlockMotion.Passage(world, roof, DOWN).landing(from, to)
                && pose.getPosition().distance(x + dx + .5, y + 1, z + dz + .5) < .01,
                "the descent can reserve an open side without displacing the player early");
            test.expect(MobileWorkshop.translate(world, roof, DOWN) && !BlockMotion.occupied(world, to)
                && BlockMotion.occupied(world, at(dx + 1, dz))
                && Math.abs(pose.getPosition().y - y - 1) < .01,
                "a descending ceiling nudges a player onto the only clear support · " + pose.getPosition());
            test.later(6, () -> {
                for (int h = 1; h <= 3; h++) for (int i = -1; i <= 1; i++)
                    test.place(x + dx + i, y + h, z + dz, "air", UP);
                then.run();
            });
        });
    }

    private void stepAside(PretendPlayer player, TransformComponent pose, Runnable then) {
        // Only the middle of this arc touches the bystander.
        int dx = 16, dz = 13;
        long from = at(dx - 1, dz), to = at(dx + 1, dz), middle = at(dx, dz);
        put(dx - 1, dz, STONE);
        var sweep = java.util.Set.of(from, middle, to);
        var moves = Map.of(from, to);
        player.stand(x + dx + .5, y + 1, z + dz + .5);
        test.later(4, () -> {
            var ref = player.ref().getReference();
            var state = com.hytaleinfinite.api.entity.Pushing.states(ref.getStore(), ref);
            if (state != null) {
                state.flying = state.falling = state.fallingFar = state.jumping = false;
                state.onGround = true;
            }
            test.expect(BlockMotion.clearance(world, moves, UP, 1, Map.of(), sweep) == null
                && !BlockMotion.carry(world, moves, UP, 1, Map.of(), sweep) && is(dx - 1, dz, STONE),
                "a turning arm has no right to push a bystander over an edge");
            test.place(x + dx, y, z + dz - 1, STONE, UP);
            var ready = BlockMotion.clearance(world, moves, UP, 1, Map.of(), sweep);
            test.expect(ready != null && !ready.occupied(middle) && BlockMotion.occupied(world, middle),
                "checking a swept path leaves its bystander in place until commit");
            test.expect(MobileWorkshop.rotate(world, new long[]{from}, moves, UP, 1, Map.of(), sweep)
                && is(dx + 1, dz, STONE) && !BlockMotion.occupied(world, middle)
                && BlockMotion.occupied(world, at(dx, dz - 1)) && Math.abs(pose.getPosition().x - x - dx - .5) < .01,
                "the turning arm nudges the player clear of its intermediate arc · " + pose.getPosition());
            test.later(5, () -> {
                for (int i = -1; i <= 1; i++) test.place(x + dx + i, y + 1, z + dz, "air", UP);
                then.run();
            });
        });
    }

    private void upright(PretendPlayer player, TransformComponent pose, Runnable then) {
        long start = at(16, 12), end = BlockPos.offset(at(16, 13), UP);
        var arc = Map.of(start, end);
        put(16, 12, STONE);
        player.stand(x + 16.5, y + 2, z + 12.5);
        test.later(4, () -> {
            var ref = player.ref().getReference();
            var state = com.hytaleinfinite.api.entity.Pushing.states(ref.getStore(), ref);
            if (state != null) {
                state.flying = state.falling = state.fallingFar = state.jumping = false;
                state.onGround = true;
            }
            test.place(x + 16, y + 4, z + 13, STONE, UP);
            test.expect(!BlockMotion.carry(world, arc, EAST, 1) && is(16, 12, STONE),
                "a low roof holds a full-cube wall turn with a passenger");
            test.place(x + 16, y + 4, z + 13, "air", UP);
            test.expect(BlockMotion.carry(world, arc, EAST, 1)
                && pose.getPosition().distance(x + 16.5, y + 3, z + 13.5) < .01,
                "a quarter turn about the horizontal axis keeps the rider upright on the cube · " + pose.getPosition());
            test.later(6, () -> {
                test.place(x + 16, y + 2, z + 13, "air", UP);
                test.place(x + 16, y + 1, z + 12, "air", UP);
                then.run();
            });
        });
    }

    /** The hub spins in place. The visitor should track exactly one model through each stop. */
    private int wheelHub(PretendPlayer player) {
        int found = -1;
        for (int number : player.displayNumbers(Bearings.CHASSIS)) {
            var p = player.position(number);
            if (p == null || Math.abs(p.x - x - 11.5) > .001 || Math.abs(p.y - y - 2.5) > .001
                    || Math.abs(p.z - z - 14.5) > .001) continue;
            if (found >= 0) return -1;
            found = number;
        }
        return found;
    }

    private void wheelRide(PretendPlayer player, TransformComponent pose, Runnable then) {
        int h = y + 2;
        for (int i = 9; i <= 13; i++) for (int j = 10; j <= 18; j++) for (int k = h; k <= h + 6; k++) {
            if (i == 12 && j == 11 && k == h) continue;
            if (!Blocks.isClear(Blocks.type(world, x + i, k, z + j))) test.place(x + i, k, z + j, "air", UP);
        }
        test.place(x + 9, h, z + 14, "Kinetic_Creative_Motor", EAST);
        test.place(x + 10, h, z + 14, Bearings.MECHANICAL, EAST);
        test.place(x + 11, h, z + 14, Bearings.CHASSIS, EAST);
        test.place(x + 11, h, z + 13, STONE, UP);
        test.place(x + 11, h, z + 12, STONE, UP);
        test.place(x + 11, h, z + 11, Bearings.MECHANICAL, EAST);
        // The roof clears the starting and ending positions. Only a passenger, mid-swing, hits it.
        test.place(x + 12, h + 4, z + 12, STONE, UP);
        int[] hub = {-1};
        test.later(6, () -> {
            hub[0] = wheelHub(player);
            test.expect(KineticSource.set(world, x + 9, h, z + 14, 30)
                && Bearings.toggle(world, x + 11, h, z + 11)
                && "Quarter turn".equals(Bearings.cycle(world, x + 10, h, z + 14))
                && Bearings.toggle(world, x + 10, h, z + 14), "mount the passenger's platform on the wall wheel");
        });
        test.later(27, () -> {
            var rotor = Bearing.at(world, x + 10, h, z + 14);
            test.expect(rotor.state() == Bearing.State.BLOCKED && pose.getPosition().distance(x + 12.5, h + 1, z + 11.5) < .05,
                "stop before a rider hits the middle of the vertical arc · " + rotor.state());
            test.expect(hub[0] >= 0 && hub[0] == wheelHub(player),
                "the radial chassis keeps its parked model through a blocked start");
            test.place(x + 12, h + 4, z + 12, "air", UP);
        });
        test.later(78, () -> {
            test.expect(pose.getPosition().distance(x + 12.5, h + 4, z + 14.5) < .05
                && STONE.equals(Blocks.type(world, x + 12, h + 3, z + 14).getId()),
                "the standing passenger arrives on the upright floor · " + pose.getPosition()
                    + " · " + Bearing.at(world, x + 10, h, z + 14).state());
            test.expect(hub[0] >= 0 && hub[0] == wheelHub(player),
                "the radial chassis keeps that model through the swing and release");
            new ToolContactTests(test, world, x + 8, y + 1, z + 13).use(player, then);
        });
    }

    private void ride(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var state = com.hytaleinfinite.api.entity.Pushing.states(store, ref);
        if (state != null) {
            state.flying = state.falling = state.fallingFar = state.jumping = false;
            state.onGround = true;
        }
        long[] deck = {at(9, 13)};
        player.stand(x + 9.5, y + 2, z + 13.5);
        test.place(x + 10, y + 3, z + 13, STONE, UP);
        test.expect(!BlockMotion.carry(world, deck, EAST) && is(9, 13, STONE)
            && pose.getPosition().distance(x + 9.5, y + 2, z + 13.5) < .01,
            "a low roof holds back both passenger and moving platform");
        test.place(x + 10, y + 3, z + 13, "air", UP);
        boolean carried = BlockMotion.carry(world, deck, EAST);
        test.expect(carried && pose.getPosition().distance(x + 10.5, y + 2, z + 13.5) < .01,
            "a full floor carries its standing passenger one block east");
        test.later(6, () -> {
            boolean lifted = BlockMotion.carry(world, new long[]{at(10, 13)}, UP);
            test.expect(lifted && pose.getPosition().distance(x + 10.5, y + 3, z + 13.5) < .01,
                "a lift reserves headroom and admits its own rider to the rising cell");
            test.later(6, () -> {
                long here = BlockPos.offset(at(10, 13), UP), there = BlockPos.offset(at(12, 11), UP);
                var arc = Map.of(here, there);
                test.place(x + 12, y + 4, z + 12, STONE, UP);
                test.expect(!BlockMotion.carry(world, arc, UP, 1)
                    && pose.getPosition().distance(x + 10.5, y + 3, z + 13.5) < .01,
                    "a beam across only the middle of a passenger arc stops the bearing");
                test.place(x + 12, y + 4, z + 12, "air", UP);
                test.expect(BlockMotion.carry(world, arc, UP, 1)
                    && pose.getPosition().distance(x + 12.5, y + 3, z + 11.5) < .01,
                    "a quarter turn carries a standing passenger to the rotated floor");
                test.later(6, () -> {
                    test.expect(pose.getPosition().distance(x + 12.5, y + 3, z + 11.5) < .05,
                        "the passenger remains aboard through the server position acknowledgement");
                    new MovingSeatTests(test, world, x + 20, y + 3, z + 22).use(player, () -> {
                        player.stand(x + 12.5, y + 3, z + 11.5);
                        test.later(4, () -> new MaskUpdateTests(test, world, x + 6, y + 2, z + 12)
                            .use(player, () -> wheelRide(player, pose, then)));
                    });
                });
            });
        });
    }
}
