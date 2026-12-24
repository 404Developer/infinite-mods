package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.MovementRules;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hytaleinfinite.kinetic.rail.PackedCart;
import com.hytaleinfinite.kinetic.instruments.ItemPlacard;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import org.joml.Vector3i;
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.gadgets.WorkshopDoor;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.RailWorkshopCargo;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.ControllerRail;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Two routes exercise automatic arrival, power changes and safe exchange without a rider. */
final class AssemblyProgramTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final ItemStack paid = new ItemStack("Rail_Kart").withMetadata("Lot", Codec.INTEGER, 71);
    private boolean boosted, detected, carried;

    AssemblyProgramTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private Rail rail(int i) { return Rail.at(world, x + i, y, z); }
    private long floor(int i) { return BlockPos.pack(x + i, y + 1, z); }

    private void clean() {
        for (int i = 0; i <= 30; i++) for (int k = 0; k < 2; k++) for (int h = 3; h >= -1; h--) {
            if (Blocks.type(world, x + i, y + h, z + k) != BlockType.EMPTY)
                Blocks.place(world, x + i, y + h, z + k, "air", RotationTuple.NONE);
        }
    }

    private ItemStack use(int i, ItemStack stack, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (stack != null) hand.setItemStackForSlot((short) 0, stack);
        var result = RailOrders.use(world, x + i, y, z, hand, (short) 0, crouch);
        test.expect(result == expected, "clamp " + i + " expected " + expected + " got " + result);
        return hand.getItemStack((short) 0);
    }

    private void fitCasings() {
        var kit = new ItemStack(CartWorks.CASING, 2);
        for (int gauge = Rail.COMPACT; gauge <= Rail.WIDE; gauge++) {
            var rails = java.util.List.of(Railways.TRACK, Railways.STANDARD_TRACK, Railways.WIDE_TRACK).get(gauge);
            int pivot = 4 + 10 * gauge;
            for (int kind : new int[]{Rail.STRAIGHT, Rail.STOP, Rail.ASSEMBLER}) {
                test.expect(Blocks.place(world, x + pivot, y, z, rails.get(kind), RotationTuple.NONE), "lay the casing test rail");
                if (kind == Rail.STRAIGHT) {
                    test.expect(kit.equals(use(pivot, kit, false, NEED_STOP)), "ordinary track preserves the case");
                } else {
                    var fitted = new ItemStack(CartWorks.bogie(gauge));
                    test.expect(kit.withQuantity(1).equals(use(pivot, kit, false, PARKED)) && rail(pivot).parked()
                        && fitted.equals(rail(pivot).frame()), "one kit fits a short bogie in gauge " + gauge);
                    test.expect(kit.equals(use(pivot, kit, false, BUSY)) && rail(pivot).cargo() == null,
                        "an occupied work site cannot spend a second case");
                    test.expect(fitted.equals(use(pivot, null, true, RECOVERED)), "recover the fitted bogie once");
                }
                Blocks.place(world, x + pivot, y, z, "air", RotationTuple.NONE);
            }
        }
    }

    private void build() {
        var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST).findFirst().orElseThrow();
        boolean ok = true;
        for (int i = 0; i <= 30; i++) {
            if (i == 20) continue;
            ok &= Blocks.place(world, x + i, y - 1, z, "Rock_Stone", RotationTuple.NONE);
            int kind = (i % 4 == 2) ? Rail.ASSEMBLER : Rail.STRAIGHT;
            ok &= Blocks.place(world, x + i, y, z, Railways.TRACK.get(kind), east);
        }
        test.expect(ok, "lay compact tracks for five clamp programs");
        for (int i : new int[] {2, 22, 26}) {
            test.place(x + i, y - 1, z + 1, "Rock_Stone", Direction.UP);
            test.place(x + i, y, z + 1, "Signals_Lever", Direction.UP);
        }
    }

    private void select(int i, int n) {
        var choices = new RailOrders.Result[] {WORKS_BOOST, WORKS_EXCHANGE, WORKS_RELEASE, WORKS_SPEED, CLAMPED};
        var paper = new ItemStack("Kinetic_Paper");
        for (int step = 0; step < n; step++)
            test.expect(paper.equals(use(i, paper, true, choices[step])), "keep the program sheet");
        var copy = Rail.CODEC.decode(Rail.CODEC.encode(rail(i), new ExtraInfo()), new ExtraInfo());
        test.expect(copy.program().ordinal() == n % 5 && rail(i).clone().program() == copy.program(),
            "reload clamp " + i + " program " + n % 5);
    }

    private void prepare() {
        select(2, 1);
        select(6, 2);
        select(10, 0);
        select(14, 3);
        select(18, 5);
        select(22, 4);
        select(26, 3);
        use(2, paid, true, PARKED);
        use(22, new ItemStack(CartWorks.CART), true, PARKED);
        for (int i : new int[] {6, 22}) {
            test.place(x + i, y + 1, z, "Wood_Hardwood_Planks", Direction.UP);
            test.place(x + i, y + 2, z, "Rock_Stone_Brick", Direction.UP);
            test.expect(Bonds.join(world, floor(i), BlockPos.offset(floor(i), Direction.UP)) == 1, "prepare deck above clamp " + i);
        }
        test.expect(LeverInteraction.use(world, x + 26, y, z + 1), "power the receiving activator");
    }

    private void observe() {
        var sensor = SignalOutputs.source(Blocks.type(world, x + 6, y, z));
        if (rail(6).occupied() && sensor != null && sensor.sample(world, x + 6, y, z).level() == 15) detected = true;
        for (int i = 2; i <= 5; i++) if (rail(i).speed() >= 5) boosted = true;
        for (int i = 7; i <= 9; i++) if (rail(i).body() != null) carried = true;
    }

    private void furniture() {
        int i = 21;
        test.place(x + i, y, z, Railways.TRACK.get(Rail.STRAIGHT), Direction.UP);
        var base = BlockPos.offset(floor(i), Direction.DOWN);
        var top = BlockPos.offset(floor(i), Direction.UP);
        use(i, new ItemStack(Railways.WAGON), true, PARKED);
        for (int dx = -1; dx <= 1; dx++) {
            test.place(x + i + dx, y + 1, z, "Wood_Hardwood_Planks", Direction.UP);
            test.place(x + i + dx, y + 1, z + 1, "Wood_Hardwood_Planks", Direction.UP);
        }
        for (var material : new String[]{"Furniture_Crude_Bed", "Furniture_Crude_Table", "Bench_WorkBench",
                "Furniture_Crude_Wardrobe", "Furniture_Human_Ruins_Desk", "Furniture_Village_Statue",
                "Bench_Campfire", "Bench_Furnace", "Bench_Salvage", "Bench_Tannery",
                "Furniture_Village_Chair", "Furniture_Crude_Stool", "Furniture_Crude_Window", "Kinetic_Riveted_Pane",
                "Wood_Softwood_Fence", "Wood_Softwood_Fence#T", "Wood_Hardwood_Fence#Corner",
                "Rock_Stone_Brick_Stairs#Corner_Right", "Wood_Hardwood_Stairs#Inverted_Corner_Left",
                "Rock_Stone_Brick_Half#Block"}) {
            var pieces = material.split("#");
            var id = pieces[0];
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != -1) Bonds.join(world, floor(i + dx - 1), floor(i + dx));
                Bonds.join(world, floor(i + dx), BlockPos.offset(floor(i + dx), Direction.SOUTH));
            }
            if (!test.expect(Blocks.place(world, x + i, y + 2, z, id, RotationTuple.NONE)
                && Bonds.join(world, floor(i), top) == 1, "glue the origin of " + id)) return;
            if (pieces.length == 2 && !test.expect(Blocks.setState(world, x + i, y + 2, z, pieces[1]),
                "set the construction shape " + material)) return;
            boolean craft = id.equals("Bench_WorkBench"), processing = id.startsWith("Bench_") && !craft;
            var upgrade = new ItemStack("Ingredient_Bar_Iron", 8);
            var meal = new ItemStack("Food_Wildmeat_Cooked", 4);
            if (craft) {
                var table = BlockEntities.get(BenchBlock.getComponentType(), world, x + i, y + 2, z);
                table.setTierLevel(2);
                table.setUpgradeItems(new ItemStack[]{upgrade});
                test.expect(Blocks.setState(world, x + i, y + 2, z, "Tier2"), "prepare an upgraded workbench");
            }
            if (processing) {
                var work = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x + i, y + 2, z);
                if (!test.expect(work != null && work.getItemContainer() != null, "ready the processor " + id)) return;
                work.getOutputContainer().setItemStackForSlot((short) 0, meal, false);
            }
            String model = Blocks.type(world, x + i, y + 2, z).getId();
            var occupied = Blocks.spaces(world, x + i, y + 2, z);
            if (id.endsWith("_Bed")) {
                var bed = com.hytaleinfinite.api.world.BlockEntities.get(
                    com.hypixel.hytale.server.core.universe.world.meta.state.RespawnBlock.getComponentType(),
                    world, x + i, y + 2, z);
                if (!test.expect(bed != null, "new bed has a respawn component")) return;
                var owner = java.util.UUID.randomUUID();
                bed.setOwnerUUID(owner);
                test.expect(WagonBody.attach(world, base, false) < 0 && owner.equals(bed.getOwnerUUID()),
                    "a claimed bed and its respawn binding stay in the world");
                bed.setOwnerUUID(null);
            }
            int n = WagonBody.attach(world, base, false);
            if (!test.expect(n == 7 && java.util.Arrays.stream(occupied).allMatch(p -> Blocks.type(world,
                BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)) == BlockType.EMPTY),
                "lift every cell of " + model + " as one paid item · " + n + " " + rail(i).bodyStatus())) return;
            var data = Rail.CODEC.encode(rail(i), new ExtraInfo());
            var copy = Rail.CODEC.decode(data, new ExtraInfo());
            int paidCount = material.endsWith("#Block") ? 2 : 1;
            test.expect(copy.body().parts().stream().filter(p -> p.id().equals(model)
                && new ItemStack(id, paidCount).equals(p.item())).count() == 1
                && data.equals(Rail.CODEC.encode(copy.clone(), new ExtraInfo())), "save paid material for " + material);
            if (craft || processing) {
                test.expect(java.util.Collections.frequency(copy.contents(), craft ? upgrade : meal) == 1,
                    "recover the exact contents once from " + material);
            }
            if (pieces.length == 2 || processing || craft) {
                var pocket = new SimpleItemContainer((short) 1);
                if (!test.expect(PackedCart.pickup(world, base, pocket) == PACKED
                    && RailOrders.use(world, x + i, y, z, pocket, (short) 0, true) == PARKED
                    && ItemStack.isEmpty(pocket.getItemStack((short) 0)), "pack and replace " + material)) return;
            }
            if (occupied.length > 1) {
                long edge = occupied[occupied.length - 1];
                test.place(BlockPos.x(edge), BlockPos.y(edge), BlockPos.z(edge), "Rock_Stone", Direction.UP);
                test.expect(WagonBody.attach(world, base, true) < 0 && rail(i).body() != null
                    && "Rock_Stone".equals(Blocks.type(world, BlockPos.x(edge), BlockPos.y(edge), BlockPos.z(edge)).getId()),
                    "a blocked edge of " + id + " stops the entire set-down");
                test.place(BlockPos.x(edge), BlockPos.y(edge), BlockPos.z(edge), "air", Direction.UP);
            }
            int lowered = WagonBody.attach(world, base, true);
            if (!test.expect(lowered == 7 && model.equals(Blocks.type(world, x + i, y + 2, z).getId())
                && Bonds.linked(world, floor(i), top)
                && java.util.Arrays.stream(occupied).allMatch(p -> Blocks.origin(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)) == top),
                "restore all cells and glue for " + id + " · " + lowered + " " + rail(i).bodyStatus())) return;
            if (processing) {
                var work = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x + i, y + 2, z);
                test.expect(work != null && meal.equals(work.getOutputContainer().getItemStack((short) 0)),
                    "lower the loaded processor " + material);
                if (work != null) work.getItemContainer().clear();
            } else if (craft) {
                var table = BlockEntities.get(BenchBlock.getComponentType(), world, x + i, y + 2, z);
                test.expect(table.getTierLevel() == 2 && java.util.Arrays.equals(table.getUpgradeItems(), new ItemStack[]{upgrade}),
                    "restore paid workbench upgrades");
                table.setUpgradeItems(new ItemStack[0]);
            }
            Bonds.release(world, top);
            test.place(x + i, y + 2, z, "air", Direction.UP);
        }
        Bonds.release(world, floor(i));
        use(i, null, true, RECOVERED);
    }

    private void fittings() {
        int i = 11;
        test.place(x + i, y, z, Railways.TRACK.get(Rail.STRAIGHT), Direction.UP);
        test.place(x + i, y + 1, z, "Wood_Hardwood_Planks", Direction.UP);
        var base = BlockPos.offset(floor(i), Direction.DOWN);
        var fitting = BlockPos.offset(floor(i), Direction.UP);
        use(i, new ItemStack(Railways.WAGON), true, PARKED);
        for (var id : new String[]{"Furniture_Crude_Brazier", "Furniture_Crude_Torch", "Furniture_Village_Brazier"}) {
            test.place(x + i, y + 2, z, id, Direction.UP);
            if (!id.equals("Furniture_Crude_Brazier")) test.expect(Blocks.setState(world, x + i, y + 2, z, "Off"),
                "extinguish " + id + " before boarding");
            var type = Blocks.type(world, x + i, y + 2, z);
            int joined = Bonds.join(world, floor(i), fitting);
            int n = WagonBody.attach(world, base, false);
            if (!test.expect(joined == 1 && n == 2 && Blocks.type(world, x + i, y + 2, z) == BlockType.EMPTY,
                "lift " + id + " with its support · " + n + " " + rail(i).bodyStatus())) return;
            var data = Rail.CODEC.encode(rail(i), new ExtraInfo());
            var copy = Rail.CODEC.decode(data, new ExtraInfo());
            var part = copy.body().parts().get(1);
            test.expect(part.id().equals(type.getId()) && part.item().getItemId().equals(id)
                && data.equals(Rail.CODEC.encode(copy.clone(), new ExtraInfo())), "save state and recoverable base item for " + id);
            int placed = WagonBody.attach(world, base, true);
            if (!test.expect(placed == 2 && type == Blocks.type(world, x + i, y + 2, z)
                && Bonds.linked(world, floor(i), fitting), "restore exact state and support for " + id + " · "
                + placed + " " + rail(i).bodyStatus())) return;
            Bonds.release(world, floor(i));
        }
        test.place(x + i, y + 2, z, "air", Direction.UP);
        test.place(x + i - 1, y + 1, z, "Wood_Hardwood_Planks", Direction.UP);
        test.expect(Bonds.join(world, floor(i - 1), floor(i)) == 1, "join just the two floor planks");
        var ladder = BlockPos.offset(floor(i), Direction.SOUTH);
        test.place(x + i, y + 1, z + 1, "Furniture_Crude_Ladder", Direction.UP);
        for (var id : new String[]{"Furniture_Crude_Torch", "Wood_Softwood_Fence_Gate",
                "Furniture_Crude_Trapdoor", "Rail"}) {
            test.place(x + i, y + 2, z, id, Direction.UP);
            if (id.endsWith("_Torch")) {
                test.place(x + i - 1, y + 2, z, "Rock_Stone", Direction.UP);
                test.expect(Bonds.join(world, fitting, BlockPos.offset(fitting, Direction.WEST)) == 1
                    && WagonBody.attach(world, base, false) < 0 && rail(i).body() == null,
                    "a fixture belonging to another glued group cannot be torn away");
                Bonds.release(world, fitting);
                test.place(x + i - 1, y + 2, z, "air", Direction.UP);
            }
            int taken = WagonBody.attach(world, base, false);
            if (!test.expect(taken == 4 && Blocks.type(world, x + i, y + 2, z) == BlockType.EMPTY
                && Blocks.type(world, x + i, y + 1, z + 1) == BlockType.EMPTY,
                "the backing collects the ladder and loose " + id + " · " + taken + " " + rail(i).bodyStatus())) return;
            var data = Rail.CODEC.encode(rail(i), new ExtraInfo());
            var copy = Rail.CODEC.decode(data, new ExtraInfo());
            test.expect(copy.body().parts().size() == 4 && data.equals(Rail.CODEC.encode(copy.clone(), new ExtraInfo())),
                "save supported fittings without extra bonds");
            if (id.endsWith("_Torch")) {
                test.place(x + i - 1, y, z, "Soil_Grass", Direction.UP);
                test.place(x + i - 1, y + 1, z, "Plant_Flower_Common_White", Direction.UP);
                test.place(x + i, y + 2, z, "Rock_Stone", Direction.UP);
                test.expect(WagonBody.attach(world, base, true) < 0 && rail(i).body() != null
                    && "Plant_Flower_Common_White".equals(Blocks.type(world, x + i - 1, y + 1, z).getId()),
                    "leave cover and cargo in place if another cell blocks the return");
                test.place(x + i, y + 2, z, "air", Direction.UP);
                test.place(x + i, y + 1, z + 1, "Soil_Snow_Half", Direction.UP);
            }
            int set = WagonBody.attach(world, base, true);
            if (id.endsWith("_Torch")) test.expect(set == 4
                && "Wood_Hardwood_Planks".equals(Blocks.type(world, x + i - 1, y + 1, z).getId())
                && "Furniture_Crude_Ladder".equals(Blocks.type(world, x + i, y + 1, z + 1).getId()),
                "lower across a flower and shallow snow after clearing the obstruction");
            if (!test.expect(set == 4 && Bonds.linked(world, floor(i - 1), floor(i))
                && !Bonds.linked(world, floor(i), ladder) && !Bonds.linked(world, floor(i), fitting)
                && id.equals(Blocks.withoutState(Blocks.type(world, x + i, y + 2, z)).getId()),
                "restore the original glue only under " + id + " · " + set + " " + rail(i).bodyStatus())) return;
            test.place(x + i, y + 2, z, "air", Direction.UP);
        }
        test.place(x + i, y + 1, z + 1, "air", Direction.UP);
        String sign = "Furniture_Crude_Sign", banner = "Furniture_Outlander_Banner";
        for (String east : new String[]{sign, banner, "Furniture_Crude_Shelf"}) {
            if (!test.expect(Blocks.place(world, x + i - 2, y + 1, z, sign, RotationTuple.NONE)
                && Blocks.place(world, x + i + 1, y + 1, z, east, RotationTuple.NONE)
                && Blocks.place(world, x + i, y + 1, z + 1, "Furniture_Ancient_Painting", RotationTuple.NONE),
                "line the sides of the deck · " + east)) return;
            var previousRules = MovementRules.current();
            try {
                MovementRules.install(new MovementRules("#Type=Furniture"));
                test.expect(WagonBody.attach(world, base, false) < 0 && rail(i).body() == null
                    && rail(i).bodyStatus().contains("Server settings") && !BlockMotion.carryable(world, floor(i - 2)),
                    "server fixed-block settings include unglued decorations");
            } finally {
                MovementRules.install(previousRules);
            }
            int size = WagonBody.attach(world, base, false);
            if (!test.expect(size == 5, "collect fittings on both end faces and the wall · " + east + " " + size
                + " " + rail(i).bodyStatus())) return;
            var data = Rail.CODEC.encode(rail(i), new ExtraInfo());
            var saved = Rail.CODEC.decode(data, new ExtraInfo());
            int lowered;
            try {
                MovementRules.install(new MovementRules("Wood_Hardwood_Planks", "#Type=Furniture"));
                lowered = WagonBody.attach(world, base, true);
            } finally {
                MovementRules.install(previousRules);
            }
            if (!test.expect(saved.body().parts().size() == 5 && lowered == 5
                && sign.equals(Blocks.type(world, x + i - 2, y + 1, z).getId())
                && east.equals(Blocks.type(world, x + i + 1, y + 1, z).getId()),
                "lower and restore the two end fittings · " + east)) return;
            test.place(x + i - 2, y + 1, z, "air", Direction.UP);
            test.place(x + i + 1, y + 1, z, "air", Direction.UP);
            test.place(x + i, y + 1, z + 1, "air", Direction.UP);
        }
        Bonds.release(world, floor(i));
        use(i, null, true, RECOVERED);
    }

    private void door() {
        test.place(x + 4, y, z, Railways.TRACK.get(Rail.STRAIGHT), Direction.UP);
        test.place(x + 4, y + 1, z, "Wood_Hardwood_Planks", Direction.UP);
        test.place(x + 4, y + 2, z, Gadgets.DOOR, Direction.UP);
        var base = BlockPos.offset(floor(4), Direction.DOWN);
        var panel = BlockPos.offset(floor(4), Direction.UP);
        use(4, new ItemStack(Railways.WAGON), true, PARKED);
        test.expect(Bonds.join(world, floor(4), panel) == 1 && WorkshopDoor.cycle(world, x + 4, y + 2, z) != null
            && WorkshopDoor.toggle(world, x + 4, y + 3, z) && WagonBody.attach(world, base, false) < 0,
            "an unlatched door is required for travel");
        test.expect(WorkshopDoor.toggle(world, x + 4, y + 2, z), "close the timed panel");
        int n = WagonBody.attach(world, base, false);
        if (!test.expect(n == 2 && Blocks.type(world, x + 4, y + 3, z) == BlockType.EMPTY,
                "mount both halves of the workshop door as one paid part · " + n + " " + rail(4).bodyStatus())) return;
        var data = Rail.CODEC.encode(rail(4), new ExtraInfo());
        var copy = Rail.CODEC.decode(data, new ExtraInfo());
        test.expect(copy.body().parts().size() == 2 && data.equals(Rail.CODEC.encode(copy.clone(), new ExtraInfo())),
            "a door and its deck survive save and clone");
        test.place(x + 4, y + 3, z, "Rock_Stone", Direction.UP);
        test.expect(WagonBody.attach(world, base, true) < 0 && rail(4).body() != null
            && "Rock_Stone".equals(Blocks.type(world, x + 4, y + 3, z).getId()),
            "an obstruction at the upper handle prevents the entire return");
        test.place(x + 4, y + 3, z, "air", Direction.UP);
        int lowered = WagonBody.attach(world, base, true);
        var restored = WorkshopDoor.at(world, x + 4, y + 3, z);
        test.expect(lowered == 2 && restored != null && restored.mode() == 1 && !restored.latched()
            && Blocks.origin(world, x + 4, y + 3, z) == panel && Bonds.linked(world, floor(4), panel),
            "restore the upper handle, spring and glue · " + lowered + " " + rail(4).bodyStatus());
        Bonds.release(world, floor(4));
        if (lowered == 2) use(4, null, true, RECOVERED);
    }

    private void station() {
        var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST).findFirst().orElseThrow();
        for (int i = 7; i <= 13; i++) {
            int kind = i == 7 || i == 13 ? Rail.STOP : Rail.STRAIGHT;
            test.expect(Blocks.place(world, x + i, y, z, Railways.TRACK.get(kind), east), "lay the door shuttle line");
        }
        use(7, new ItemStack(Railways.WAGON), true, PARKED);
        var deck = floor(7);
        test.place(x + 7, y + 1, z, "Wood_Hardwood_Planks", Direction.UP);
        for (Direction side : new Direction[]{Direction.NORTH, Direction.SOUTH}) {
            long step = BlockPos.offset(deck, side);
            test.place(x + 7, y + 1, z + side.dz, "Wood_Hardwood_Planks", Direction.UP);
            test.place(x + 7, y + 2, z + side.dz, Gadgets.DOOR, Direction.UP);
            test.expect(Bonds.join(world, deck, step) == 1 && Bonds.join(world, step, BlockPos.offset(step, Direction.UP)) == 1,
                "glue the " + side + " sliding panel");
        }
        test.place(x + 7, y + 2, z, "Kinetic_Burner", Direction.UP);
        test.expect(Burners.use(world, x + 7, y + 2, z, new ItemStack("Ingredient_Fire_Essence")) == 1
            && Burners.decorate(world, x + 7, y + 2, z, new ItemStack(RailDispatch.TIMETABLE))
            && Bonds.join(world, deck, BlockPos.offset(deck, Direction.UP)) == 1,
            "fit a fueled ember finch with a conductor cap and glue it to the deck");
        var facing = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
            && Direction.of(Blocks.rotate(r, 0, 0, 1)) == Direction.EAST).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x + 8, y + 2, z, "Kinetic_Train_Controls", facing)
            && Bonds.join(world, BlockPos.offset(deck, Direction.UP), BlockPos.offset(floor(8), Direction.UP)) == 1,
            "the finch sits directly behind the east-facing controls");
        var tool = new ItemStack(Gadgets.DOOR);
        test.expect(tool.equals(use(7, tool, true, DOORS_LEFT)), "keep the door used to set the platform side");
        var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(7).clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.doorSide() == 1, "the platform side survives reload");
        test.expect(WagonBody.attach(world, BlockPos.offset(deck, Direction.DOWN), false) == 7,
            "assemble two sliding doors, a burner and a short deck · " + rail(7).bodyStatus());
        var train = Rail.CODEC.decode(Rail.CODEC.encode(rail(7).clone(), new ExtraInfo()), new ExtraInfo());
        var cargo = RailWorkshopCargo.aboard(train);
        var finch = cargo == null ? null : train.body().parts().stream().map(cargo::burner)
            .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        test.expect(finch != null && "Cap".equals(finch.headwear()) && finch.left() == 160,
            "the fuel and cap survive the train codec");
        for (int dz : new int[]{-2, 2}) test.place(x + 7, y + 2, z + dz, Gadgets.DOOR, Direction.UP);
    }

    private boolean panelSolid(int dx, int dz) {
        for (var ref : RailPlatforms.entities(world, x + dx, y, z)) {
            var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
            if (at.distanceSquared(x + dx + .5, y + 2, z + dz + .5) < .01) return true;
        }
        return false;
    }

    private boolean platform(int dz, String phase) {
        return Blocks.state(world, x + 7, y + 2, z + dz).endsWith(phase);
    }

    private void clearStation() {
        for (int dz : new int[]{-2, 2}) test.place(x + 7, y + 2, z + dz, "air", Direction.UP);
        if (rail(13).parked()) {
            test.expect(WagonBody.attach(world, BlockPos.offset(floor(13), Direction.DOWN), true) == 7,
                "lower the doors at the destination");
            var bird = Burners.at(world, x + 13, y + 2, z);
            test.expect(bird != null && "Cap".equals(bird.headwear()) && bird.left() > 150 && bird.left() < 156,
                "the returned burner keeps its cap and spends fuel in transit · " + (bird == null ? "" : bird.left()));
            Bonds.release(world, floor(13));
            use(13, null, true, RECOVERED);
        }
        clean();
        for (int i : new int[]{7, 13}) for (int dy = 3; dy > 0; dy--)
            if (Blocks.type(world, x + i, y + dy, z - 1) != BlockType.EMPTY)
                test.place(x + i, y + dy, z - 1, "air", Direction.UP);
    }

    private double previous, peak, firstSpeed, finalSpeed;
    private boolean overspeed, eased;

    private void express() {
        var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST).findFirst().orElseThrow();
        for (int i = 2; i <= 26; i++) {
            int kind = i == 2 || i == 26 ? Rail.STOP : Rail.STRAIGHT;
            test.expect(Blocks.place(world, x + i, y, z, Railways.TRACK.get(kind), east), "lay a timed express run");
        }
        use(2, new ItemStack(Railways.WAGON), true, PARKED);
        test.place(x + 2, y + 1, z, "Wood_Hardwood_Planks", Direction.UP);
        test.place(x + 2, y + 2, z, "Wood_Hardwood_Planks", Direction.UP);
        test.expect(Bonds.join(world, floor(2), BlockPos.offset(floor(2), Direction.UP)) == 1
            && WagonBody.attach(world, BlockPos.offset(floor(2), Direction.DOWN), false) == 2, "assemble an express with a high roof");
        test.place(x + 12, y + 2, z, "Rock_Stone", Direction.UP);
        test.place(x + 26, y + 2, z, "Rock_Stone", Direction.UP);
        var trip = new RailSchedule(java.util.List.of(new RailSchedule.Visit("Haven", RailSchedule.Action.VISIT, 0)), false);
        test.expect(RailDispatch.name(world, BlockPos.offset(floor(26), Direction.DOWN), "Haven")
            && RailDispatch.program(world, BlockPos.offset(floor(2), Direction.DOWN), trip), "set a 24-block express trip");
        use(2, null, false, RELEASED);
    }

    private void measureDrive() {
        for (int i = 2; i <= 26; i++) {
            var rail = rail(i);
            if (!rail.occupied()) continue;
            double speed = rail.speed();
            if (!rail.parked() && speed > 0) {
                if (firstSpeed == 0) firstSpeed = speed;
                if (speed > previous + 3.0 / world.getTps() + .00001) overspeed = true;
                if (i >= 20 && speed < previous - .01) eased = true;
                peak = Math.max(peak, speed);
                finalSpeed = speed;
            }
            previous = speed;
            return;
        }
    }

    private ProcessingBenchBlock kitchenBench(int i) {
        return BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x + i, y + 2, z);
    }

    private boolean light(int i, String id, int n) {
        var work = kitchenBench(i);
        var table = BlockEntities.get(BenchBlock.getComponentType(), world, x + i, y + 2, z);
        var info = BlockEntities.get(BlockModule.BlockStateInfo.getComponentType(), world, x + i, y + 2, z);
        return work != null && table != null && info != null
            && ItemStack.isEmpty(work.getInputContainer().addItemStack(new ItemStack(id, n)).getRemainder())
            && ItemStack.isEmpty(work.getFuelContainer().addItemStack(new ItemStack("Ingredient_Charcoal", 3)).getRemainder())
            && work.setActive(true, table, info) && work.isActive()
            && work.getOutputContainer().isEmpty()
            && new ItemStack(id, n).equals(work.getInputContainer().getItemStack((short) 0));
    }

    private static int amount(List<ItemStack> items, String id) {
        return items.stream().filter(item -> id.equals(item.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private static boolean blocked(List<ItemStack> items) {
        return items.contains(new ItemStack("Food_Wildmeat_Raw", 3))
            && Collections.frequency(items, new ItemStack("Ingredient_Stick")) == 4
            && amount(items, "Ingredient_Stick") == 4;
    }

    private Rail betweenStations() {
        for (int i = 4; i < 21; i++) {
            var track = rail(i);
            if (track != null && track.body() != null) return track;
        }
        return null;
    }

    private void checkMeal(ItemStack sample) {
        var rolling = betweenStations();
        if (!test.expect(rolling != null && !rolling.parked() && rolling.speed() > 0, "check the stove between stations")) return;
        var data = Rail.CODEC.encode(rolling, new ExtraInfo());
        var copy = Rail.CODEC.decode(data, new ExtraInfo());
        var items = copy.contents();
        test.expect(Collections.frequency(items, sample) == 1, "a saved train owns one placard sample");
        test.expect(items.equals(rolling.contents()) && blocked(items)
            && items.contains(new ItemStack("Food_Wildmeat_Cooked")) && amount(items, "Food_Wildmeat_Cooked") == 1
            && items.contains(new ItemStack("Food_Wildmeat_Raw")) && amount(items, "Food_Wildmeat_Raw") == 4
            && items.contains(new ItemStack("Ore_Copper")) && amount(items, "Ore_Copper") == 1
            && amount(items, "Ingredient_Bar_Copper") == 0,
            "a meal cooks in transit while a slower job retains its ingredients · " + items);
    }

    private void kitchen() {
        var sample = new ItemStack("Ingredient_Bar_Iron").withMetadata("Lot", Codec.INTEGER, 23);
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, sample);
        var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST).findFirst().orElseThrow();
        test.step(1, () -> {
            clean();
            for (int i = 1; i <= 26; i++) {
                test.place(x + i, y - 1, z, "Rock_Stone", Direction.UP);
                test.expect(Blocks.place(world, x + i, y, z, Railways.TRACK.get(i == 21 ? Rail.POWERED : Rail.STRAIGHT), east),
                    "lay a kitchen track " + i);
            }
        });
        test.step(6, () -> {
            use(3, new ItemStack(Railways.WAGON), true, PARKED);
            for (int i = 3; i <= 7; i++) test.place(x + i, y + 1, z, "Wood_Hardwood_Planks", Direction.UP);
            test.place(x + 7, y + 2, z, Instruments.PLACARD, Direction.UP);
            test.expect(Blocks.place(world, x + 3, y + 2, z, "Bench_Campfire", RotationTuple.NONE)
                && Blocks.place(world, x + 5, y + 2, z, "Bench_Furnace", RotationTuple.NONE)
                && Blocks.place(world, x + 6, y + 2, z, "Bench_Campfire", RotationTuple.NONE), "place the galley and furnace");
        });
        test.step(22, () -> {
            test.expect(ItemPlacard.use(world, new Vector3i(x + 7, y + 2, z), false, hand, (short) 0) == ItemPlacard.Action.MOUNTED
                && hand.isEmpty(), "mount a paid sample aboard the kitchen");
            // Native benches advance by elapsed game time. Light, obstruct and lift in one
            // world callback so no native job can cook into the tray we are about to fill.
            if (!test.expect(light(3, "Food_Wildmeat_Raw", 2) && light(5, "Ore_Copper", 1)
                    && light(6, "Food_Wildmeat_Raw", 3), "light the kitchen and furnace before lifting")) return;
            var third = kitchenBench(6);
            if (!test.expect(third != null && third.isActive() && third.getOutputContainer().isEmpty(),
                    "begin a third job before filling the tray")) return;
            var tray = third.getOutputContainer();
            for (short slot = 0; slot < tray.getCapacity(); slot++)
                tray.setItemStackForSlot(slot, new ItemStack("Ingredient_Stick"), false);
            if (!test.expect(third.isActive() && Bonds.join(world, floor(3), floor(7)) == 4
                && Bonds.join(world, floor(7), BlockPos.offset(floor(7), Direction.UP)) == 1
                && Bonds.join(world, floor(5), BlockPos.offset(floor(5), Direction.UP)) == 1
                && WagonBody.attach(world, BlockPos.offset(floor(3), Direction.DOWN), false) == 9,
                "lift three processors with ingredients · " + rail(3).bodyStatus())) return;
            var start = rail(3).contents();
            if (!test.expect(blocked(start) && start.contains(new ItemStack("Food_Wildmeat_Raw", 2))
                    && amount(start, "Food_Wildmeat_Raw") == 5 && amount(start, "Food_Wildmeat_Cooked") == 0
                    && start.contains(new ItemStack("Ore_Copper")) && amount(start, "Ore_Copper") == 1
                    && amount(start, "Ingredient_Bar_Copper") == 0 && amount(start, "Ingredient_Charcoal") == 9,
                    "all five raw meals, copper and fuel leave with the blocked tray intact · " + start)) return;
            use(3, null, false, RELEASED);
            // Observe the first cooked meal during travel. Arrival without that
            // intermediate state must fail even when both meals finish.
            int tps = Math.max(1, world.getTps());
            test.when(() -> {
                var train = betweenStations();
                var end = rail(21);
                return train != null && amount(train.contents(), "Food_Wildmeat_Cooked") > 0
                    || end != null && end.body() != null;
            }, 8 * tps, () -> checkMeal(sample));
            test.when(() -> {
                var end = rail(21);
                return end != null && end.body() != null && end.phase() == 0
                    && end.contents().contains(new ItemStack("Ingredient_Bar_Copper"));
            }, 12 * tps, () -> unloadKitchen(sample, hand));
        });
    }

    private void unloadKitchen(ItemStack sample, SimpleItemContainer hand) {
        var end = rail(21);
        var cargo = end == null ? List.<ItemStack>of() : end.contents();
        if (!test.expect(end != null && end.body() != null && end.phase() == 0 && Collections.frequency(cargo, sample) == 1
            && cargo.contains(new ItemStack("Food_Wildmeat_Cooked", 2))
            && cargo.contains(new ItemStack("Ingredient_Bar_Copper")) && amount(cargo, "Ingredient_Bar_Copper") == 1
            && amount(cargo, "Ore_Copper") == 0 && amount(cargo, "Food_Wildmeat_Cooked") == 2,
            "a parked carriage completes its furnace job · " + cargo)) return;
        // The working campfire and blocked one have each started one charcoal. The
        // furnace has started two. A never-started third job must not pass as blocked.
        test.expect(blocked(cargo) && amount(cargo, "Food_Wildmeat_Raw") == 3
                && amount(cargo, "Ingredient_Charcoal") == 5,
            "a full tray holds the next job without consuming or discarding ingredients");
        use(21, null, false, POWER);
        use(21, null, false, PARKED);
        test.expect(WagonBody.attach(world, BlockPos.offset(floor(21), Direction.DOWN), true) == 9,
            "return the finished jobs to native benches · " + end.bodyStatus());
        test.later(Math.max(1, world.getTps() * 3 / 10), () -> {
            test.expect(ItemPlacard.use(world, new Vector3i(x + 25, y + 2, z), true, hand, (short) 0) == ItemPlacard.Action.TAKEN
                && sample.equals(hand.getItemStack((short) 0)), "collect the marked sample from the returned placard");
            var fire = kitchenBench(21);
            var smelter = kitchenBench(23);
            test.expect(fire != null && smelter != null && fire.getInputContainer().isEmpty() && smelter.getInputContainer().isEmpty()
                && new ItemStack("Food_Wildmeat_Cooked", 2).equals(fire.getOutputContainer().getItemStack((short) 0))
                && new ItemStack("Ingredient_Bar_Copper").equals(smelter.getOutputContainer().getItemStack((short) 0))
                && new ItemStack("Ingredient_Charcoal", 2).equals(fire.getFuelContainer().getItemStack((short) 0))
                && new ItemStack("Ingredient_Charcoal").equals(smelter.getFuelContainer().getItemStack((short) 0))
                && fire.getFuelTime() > 1 && smelter.getFuelTime() > 1,
                "restore both trays with exact fuel debits and unused heat");
            if (fire != null) fire.getItemContainer().clear();
            if (smelter != null) smelter.getItemContainer().clear();
            var third = kitchenBench(24);
            test.expect(third != null && new ItemStack("Food_Wildmeat_Raw", 3).equals(third.getInputContainer().getItemStack((short) 0))
                && Collections.frequency(Containers.stacks(third.getOutputContainer()),
                    new ItemStack("Ingredient_Stick")) == 4, "restore all three blocked ingredients and four occupied slots");
            if (third != null) third.getItemContainer().clear();
            clean();
        });
    }

    int schedule() {
        new AssemblyProgramTests(test, world, x, y + 5, z).kitchen();
        test.step(1, this::clean);
        test.step(6, this::build);
        test.step(16, this::prepare);
        test.step(28, () -> {
            test.expect(LeverInteraction.use(world, x + 2, y, z + 1), "launch with a boost pulse");
            use(22, null, false, FITTED);
        });
        test.step(49, () -> {
            test.expect(rail(22).body() != null && rail(22).phase() == 0 && ControllerRail.level(world, BlockPos.pack(x + 22, y, z)) == 0,
                "controller holds the assembled cart at zero input");
            test.expect(LeverInteraction.use(world, x + 22, y, z + 1), "apply controller power");
        });
        test.step(58, () -> {
            var source = SignalOutputs.source(Blocks.type(world, x + 22, y, z));
            var result = source == null ? null : source.sample(world, x + 22, y, z);
            test.expect(result != null && result.level() == 0 && result.comparator() == 15,
                "the controller clamp exposes its speed setting to a comparator without emitting a wire signal");
        });
        for (int tick = 29; tick <= 265; tick++) test.step(tick, this::observe);
        test.step(278, () -> {
            test.expect(boosted && detected && carried, "boosted arrival, detector output and live load · " + boosted + "/" + detected + "/" + carried);
            test.expect(rail(18).parked() && paid.equals(rail(18).frame()) && rail(18).body() == null
                && BlockType.EMPTY == Blocks.type(world, x + 6, y + 1, z)
                && Bonds.linked(world, floor(10), BlockPos.offset(floor(10), Direction.UP)),
                "a receiving clamp delivers the load and the empty kart continues past an unpowered activator");
            test.expect(!rail(26).occupied() && rail(30).parked() && rail(30).body() == null
                && Bonds.linked(world, floor(26), BlockPos.offset(floor(26), Direction.UP)),
                "powered unloading leaves the build behind and releases the cart into the next clamp");
            if (rail(18).parked()) test.expect(paid.equals(use(18, null, true, RECOVERED)), "native kart returns intact");
            if (rail(30).parked()) use(30, null, true, RECOVERED);
        });
        test.step(302, this::clean);
        test.step(316, this::fitCasings);
        test.step(321, this::door);
        test.step(322, this::fittings);
        test.step(323, this::furniture);
        test.step(325, this::clean);
        test.step(330, this::station);
        test.step(355, () -> {
            test.expect(rail(7).openDoors() == 1 && platform(-2, "Open") && !platform(2, "Open"),
                "left doors open in step with the left platform and leave the right side shut");
            test.expect(!panelSolid(7, -1) && panelSolid(7, 1), "the left panel releases its hard contact and the right keeps one");
            use(7, new ItemStack(Gadgets.DOOR), true, DOORS_RIGHT);
        });
        test.step(380, () -> {
            test.expect(rail(7).openDoors() == 1 && !platform(-2, "Open") && platform(2, "Open"),
                "change the platform side on a parked carriage");
            test.expect(panelSolid(7, -1) && !panelSolid(7, 1), "the live collision aperture follows the platform selection");
            long first = BlockPos.offset(floor(7), Direction.DOWN), last = BlockPos.offset(floor(13), Direction.DOWN);
            var trip = new RailSchedule(java.util.List.of(new RailSchedule.Visit("Pier", RailSchedule.Action.VISIT, 0)), false, "Day shift", true);
            test.expect(RailDispatch.name(world, last, "Pier") && RailDispatch.program(world, first, trip),
                "order the door shuttle to the pier");
            test.expect(com.hytaleinfinite.api.inspect.Inspector.inspect(world, x + 7, y, z).contains("Conductor aboard"),
                "a capped burner behind Train Controls supplies a conductor");
            use(7, null, false, RELEASED);
        });
        test.step(386, () -> test.expect(rail(7).phase() == 0 && rail(7).occupied() && !rail(7).parked(),
            "the train waits for the sliding panels before moving"));
        test.step(410, () -> test.expect(!platform(2, "Open") && !platform(-2, "Open") && rail(7).occupied()
            && rail(7).openDoors() == 0, "the platform and doors close before the shuttle leaves its rail"));
        test.step(424, () -> test.expect(!rail(7).occupied(), "the closed shuttle leaves the platform"));
        test.step(520, () -> test.expect(rail(13).parked() && rail(13).openDoors() == 2,
            "both sides open at the destination by default"));
        test.step(525, this::clearStation);
        test.step(530, this::express);
        for (int tick = 531; tick <= 735; tick++) test.step(tick, this::measureDrive);
        test.step(736, () -> {
            test.expect(!overspeed && firstSpeed > 0 && firstSpeed <= 3.0 / world.getTps() + .00001 && peak > 7 && peak < 9,
                "timetable accelerates by three blocks per second squared · first " + firstSpeed + " peak " + peak);
            test.expect(eased && finalSpeed < 1 && rail(26).parked() && rail(26).phase() == 0 && rail(26).speed() == 0,
                "ease into the final centre and apply the brake · last speed " + finalSpeed);
            if (rail(26).parked()) {
                long base = BlockPos.offset(floor(26), Direction.DOWN);
                test.expect(rail(26).body() != null && "Rock_Stone".equals(Blocks.type(world, x + 12, y + 2, z).getId())
                    && WagonBody.attach(world, base, true) < 0 && "Rock_Stone".equals(Blocks.type(world, x + 26, y + 2, z).getId()),
                    "the moving carriage can pass a low arch but lowering never overwrites it");
                test.place(x + 26, y + 2, z, "air", Direction.UP);
                test.expect(WagonBody.attach(world, base, true) == 2 && Bonds.release(world, floor(26)) == 1,
                    "return the entire roof once the destination is clear");
                use(26, null, true, RECOVERED);
            }
        });
        var marked = new ItemStack("Rock_Stone", 6);
        test.step(741, () -> {
            use(4, new ItemStack(Railways.WAGON), true, PARKED);
            use(4, marked, false, LOADED);
            use(4, null, false, RELEASED);
        });
        test.step(751, () -> test.place(x + 7, y, z, "air", Direction.UP));
        test.step(790, () -> {
            test.expect(rail(6).derailed() && rail(6).parked() && rail(6).phase() == 0 && marked.equals(rail(6).cargo()),
                "a moving train derails at a fresh gap without losing the load");
            var east = Blocks.rotation(world, x + 6, y, z);
            test.expect(Blocks.place(world, x + 7, y, z, Railways.TRACK.get(Rail.STRAIGHT), east)
                && Blocks.place(world, x + 8, y, z, Railways.TRACK.get(Rail.POWERED), east),
                "replace the missing piece and set a brake beyond it");
        });
        test.step(795, () -> {
            test.expect(RailOrders.wrench(world, x + 6, y, z, false) == RERAILED && rail(6).parked(),
                "a repaired track still needs a wrench to release the derailment lock");
            use(6, null, false, RELEASED);
        });
        test.step(841, () -> {
            test.expect(rail(8).occupied() && !rail(8).derailed() && marked.equals(rail(8).cargo()),
                "the recovered train crosses the repaired joint");
            use(8, null, true, COLLECTED);
            use(8, null, true, RECOVERED);
        });
        test.step(846, this::clean);
        return 847;
    }
}
