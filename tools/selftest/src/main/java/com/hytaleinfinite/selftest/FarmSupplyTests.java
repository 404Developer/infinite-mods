package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.recipe.MachineRecipes.Heat;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.CarriedHand;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.farm.FarmUse;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.farm.FarmSupplies.DRESSING;
import static com.hytaleinfinite.kinetic.farm.FarmSupplies.WHEEL;

/** Exercise a real mill, bakery and growing bed alongside independent callers competing for a crop. */
record FarmSupplyTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String BED = "Soil_Dirt_Tilled";
    private static final String CROP = "Plant_Crop_Wheat_Block";
    private static final String SEEDS = "Plant_Seeds_Wheat";
    private static final String RAW = "Kinetic_Raw_Roll";
    private static final String ROLL = "Kinetic_Grain_Roll";
    private static final String TART = "Kinetic_Orchard_Tart";
    private static final String STEW = "Kinetic_Root_Stew";
    private static final String BOX = "Kinetic_Harvest_Box";
    private static final String MEAL = "Kinetic_Seed_Meal";
    private static final String ZINC = "Kinetic_Zinc_Bar";
    private static final String BILLET = "Kinetic_Brass_Billet";

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::build);
        test.step(10, this::feed);
        test.step(17, this::second);
        test.step(24, this::third);
        test.step(31, this::compete);
        test.step(67, this::milled);
        test.step(165, this::bake);
        test.step(480, this::cooked);
        return 481;
    }

    private void clear() {
        for (int dx = 1; dx <= 22; dx++) {
            for (int dz = 1; dz <= 16; dz++) {
                if (dz > 7 && (dx < 9 || dx > 15)) continue;
                for (int dy = 4; dy >= -1; dy--) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private void build() {
        data();
        put(2, 0, 3, MOTOR);
        put(2, 1, 3, "Kinetic_Millstone");
        put(6, 0, 3, "Kinetic_Basin");
        put(6, 2, 3, "Kinetic_Mixer");
        test.place(x + 6, y + 3, z + 3, MOTOR, Direction.DOWN);
        test.place(x + 11, y, z + 1, MOTOR, Direction.SOUTH);
        test.place(x + 11, y, z + 2, "Kinetic_Fan", Direction.SOUTH);
        put(11, 0, 3, "Kinetic_Ember_Screen");
        put(11, 0, 4, "Kinetic_Depot");
        put(11, 0, 6, "Rock_Stone");
        put(16, 0, 3, BED);
        put(16, 1, 3, CROP);
        put(18, 0, 3, BED);
        put(18, 1, 3, CROP + "_Eternal");
        put(20, 0, 3, BED);
        put(20, 1, 3, "Rock_Stone");
        put(16, 0, 6, BED);
        put(16, 2, 6, Deployer.BLOCK);
        test.place(x + 16, y + 3, z + 6, MOTOR, Direction.DOWN);
        put(18, 0, 6, BED);
        put(20, 0, 6, "Rock_Stone_Brick");
    }

    private boolean makes(String machine, String item, String product, int count) {
        var recipe = MachineRecipes.find(machine, new ItemStack(item, 1));
        if (recipe == null || recipe.getInput()[0].getQuantity() != 1 || recipe.getOutputs().length != 1) return false;
        var made = recipe.getOutputs()[0];
        return product.equals(made.getItemId()) && count == made.getQuantity();
    }

    private void data() {
        test.expect(makes("Kinetic_Millstone", "Rubble_Calcite", "Kinetic_Zinc_Grit", 1)
            && makes("Furnace", "Kinetic_Zinc_Grit", ZINC, 1)
            && makes("Kinetic_Press", BILLET, "Kinetic_Plate_Brass", 1)
            && makes("Kinetic_Press", "Kinetic_Plate_Brass", "Kinetic_Brass_Ferrule", 4),
            "calcite yields zinc and both press steps yield usable brass fittings");
        test.expect(makes("Kinetic_Smoking", "Kinetic_Filled_Tart", TART, 1)
            && makes("Kinetic_Smoking", RAW, ROLL, 1), "both pastries bake in the ember stream");
        var farm = MachineRecipes.crafted("Farmingbench");
        test.expect(farm.stream().filter(job -> job.getId().startsWith("Kinetic_Provisions_Save_")).count() == 14
            && farm.stream().anyMatch(job -> job.getPrimaryOutput() != null && WHEEL.equals(job.getPrimaryOutput().getItemId()))
            && farm.stream().anyMatch(job -> job.getPrimaryOutput() != null && DRESSING.equals(job.getPrimaryOutput().getItemId())),
            "the farmer can recover seed for fourteen crops and craft both implements");
        for (String id : List.of(ROLL, TART, STEW, BOX)) {
            var food = Item.getAssetMap().getAsset(id);
            test.expect(food != null && food.isConsumable() && food.getInteractions().containsKey(InteractionType.Secondary)
                && food.getInteractionVars().containsKey("Effect")
                && MachineRecipes.crafted("Cookingbench").stream().anyMatch(job ->
                    job.getPrimaryOutput() != null && id.equals(job.getPrimaryOutput().getItemId())),
                "cooked food has an eating action, effects and a stove recipe for " + id);
        }

        batch(BILLET, 2, Heat.HEATED, 0, new ItemStack(ZINC), new ItemStack("Ingredient_Bar_Copper"));
        batch(DRESSING, 4, Heat.NONE, 500, new ItemStack(MEAL), new ItemStack("Ingredient_Fibre"), new ItemStack("Soil_Dirt"));
        batch(STEW, 2, Heat.HEATED, 0, new ItemStack("Plant_Crop_Carrot_Item", 2), new ItemStack("Plant_Crop_Turnip_Item"),
            new ItemStack("Plant_Crop_Potato_Item"), new ItemStack("Ingredient_Salt"));
        batch(BOX, 2, Heat.NONE, 0, new ItemStack(TART), new ItemStack(ROLL), new ItemStack(STEW));
    }

    private void batch(String output, int count, Heat heat, int water, ItemStack... inputs) {
        var basin = new Basin();
        for (var input : inputs) basin.insert(input, false);
        var recipes = Mixes.of(new Mixer());
        if (water > 0) {
            basin.fluidPort(Direction.WEST).insert("Water", water - 1, false);
            test.expect(Mixes.find(recipes, basin, heat) == null, "one mB short leaves every ingredient untouched");
            basin.fluidPort(Direction.WEST).insert("Water", 1, false);
        }
        var saved = Basin.CODEC.decode(Basin.CODEC.encode(basin, new ExtraInfo()), new ExtraInfo());
        if (!test.expect(saved != null, "the basin keeps the ingredients of " + output)) return;
        var recipe = Mixes.find(recipes, saved, heat);
        test.expect(recipe != null && recipe.heat() == heat && (heat == Heat.NONE || !Mixes.make(recipe, saved, Heat.NONE))
            && Mixes.make(recipe, saved, heat) && !Mixes.make(recipe, saved, heat)
            && saved.fluidPort(Direction.WEST).amount() == 0 && amount(saved.contents(), output) == count,
            "a reloaded batch for " + output + " spends exact ingredients once at the proper heat");
    }

    private void handTools() {
        var spreader = Deployer.at(world, x + 16, y + 2, z + 6);
        test.expect(spreader != null && spreader.insert(new ItemStack("Tool_Fertilizer"), false) == 1,
            "a stationary mechanical hand accepts the game's ordinary fertilizer");
        KineticSource.set(world, x + 16, y + 3, z + 6, 256);
        var cargo = ContainerPort.of(new SimpleItemContainer((short) 2));
        var hand = new Deployer();
        var hammer = new ItemStack("Tool_Hammer_Crude");
        cargo.insert(hammer, false);
        long pos = BlockPos.pack(x + 20, y, z + 6);
        var action = CarriedHand.mounted(world, pos, Direction.DOWN, hand, cargo, p -> true, () -> true);
        test.expect(action != null && action.run().getAsBoolean() && hand.hand() != null
                && hand.hand().getDurability() == hammer.getDurability() - 1
                && "Rock_Stone_Brick_Decorative".equals(Blocks.type(world, x + 20, y, z + 6).getId()),
            "a travelling hammer follows its target's block group and wears once · " + MachineUse.operation(hammer));
        var crystal = new ItemStack("Tool_Fertilizer_Crystal");
        cargo.insert(crystal, false);
        long bed = BlockPos.pack(x + 18, y, z + 6);
        var change = CarriedHand.mounted(world, bed, Direction.DOWN, new Deployer(), cargo, p -> true, () -> true);
        test.expect(change != null && change.run().getAsBoolean()
                && ItemStack.isEmpty(cargo.extract(1, s -> true, true))
                && "Soil_Dirt_Crystal".equals(Blocks.type(world, x + 18, y, z + 6).getId()),
            "a native block-change action pays the quantity in the item's interaction · " + MachineUse.operation(crystal));
        var stone = new ItemStack("Rock_Stone");
        cargo.insert(stone, false);
        cargo.insert(hammer, false);
        var tool = new MobileTool();
        var borrowed = CarriedHand.use(world, pos, Direction.DOWN, tool, null, cargo, true, () -> true);
        test.expect(borrowed != null && borrowed.run().getAsBoolean()
                && "Rock_Stone_Brick_Ornate".equals(Blocks.type(world, x + 20, y, z + 6).getId())
                && stone.equals(cargo.extract(1, stone::equals, true))
                && hammer.withDurability(hammer.getDurability() - 1).equals(cargo.extract(1, s -> s.getItemId().equals(hammer.getItemId()), true)),
            "an unfiltered mobile head skips unrelated cargo and returns the worn hammer to the same storage");
    }

    private void feed() {
        handTools();
        KineticSource.set(world, x + 2, y, z + 3, 256);
        KineticSource.set(world, x + 6, y + 3, z + 3, 128);
        KineticSource.set(world, x + 11, y, z + 1, 64);
        test.expect(Millstones.use(world, x + 2, y + 1, z + 3, new ItemStack("Ingredient_Hay"), new ArrayList<>()) == 1,
            "the mill takes hay for seed meal");
        for (String id : List.of("Kinetic_Grain_Mix", "Ingredient_Dough")) {
            test.expect(Basins.use(world, x + 6, y, z + 3, new ItemStack(id), new ArrayList<>()) == 1, "mix in " + id);
        }
        test.expect(!FarmSupplies.fertilize(world, x + 16, y, z + 3)
            && !FarmSupplies.fertilize(world, x + 20, y + 1, z + 3)
            && !FarmSupplies.canFertilize(world, x + 16, y - 4095, z + 3)
            && !FarmSupplies.canFertilize(world, x + 16 + (1 << 26), y + 1, z + 3),
            "soil, obstructions and wrapped coordinates cannot spend a dressing");
        test.expect(FarmSupplies.canFertilize(world, x + 16, y + 1, z + 3)
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 16, y + 1, z + 3))
            && advance(16, "Stage1"), "a dry wheat bed advances one stage on first feeding");
        test.expect(Blocks.setState(world, x + 18, y + 1, z + 3, "Stage1"), "prepare perennial regrowth");
    }

    private boolean advance(int column, String state) {
        return FarmSupplies.fertilize(world, x + column, y + 1, z + 3)
            && state.equals(Blocks.state(world, x + column, y + 1, z + 3));
    }

    private void second() {
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x + 16, y, z + 3);
        test.expect(soil != null && soil.getWateredUntil() != null && advance(16, "Stage2"),
            "feeding waters the dry bed and natural ticking keeps the new stage");
        var crop = BlockEntities.get(FarmingBlock.getComponentType(), world, x + 18, y + 1, z + 3);
        if (test.expect(crop != null, "perennial wheat has a farming component")) {
            crop.setCurrentStageSet("Harvested");
            crop.setGrowthProgress(0);
            BlockEntities.markChanged(world, x + 18, y + 1, z + 3);
            test.expect(advance(18, "Stage2"), "regrowth uses the harvested stage sequence");
        }
    }

    private void third() {
        test.expect(advance(16, "Stage3"), "the second-to-last wheat stage remains available");
        var crop = BlockEntities.get(FarmingBlock.getComponentType(), world, x + 18, y + 1, z + 3);
        if (crop == null) {
            test.expect(false, "regrown wheat survives a farming tick");
            return;
        }
        var saved = FarmingBlock.CODEC.decode(FarmingBlock.CODEC.encode(crop, new ExtraInfo()), new ExtraInfo());
        test.expect(saved != null && "Harvested".equals(saved.getCurrentStageSet())
            && saved.getGrowthProgress() >= 1 && saved.getGrowthProgress() < 2,
            "regrowth resumes at the shorter sequence's second step after saving");
    }

    private void compete() {
        test.expect(Inspector.inspect(world, x + 16, y + 1, z + 3).contains("One Field Dressing to ripen"),
            "the probe identifies the last feeding before harvest");
        boolean left = FarmSupplies.canFertilize(world, x + 16, y + 1, z + 3);
        boolean right = FarmSupplies.canFertilize(world, x + 16, y + 1, z + 3);
        test.expect(left && right && advance(16, "StageFinal")
            && !FarmSupplies.fertilize(world, x + 16, y + 1, z + 3)
            && !FarmSupplies.canFertilize(world, x + 16, y + 1, z + 3),
            "two users previewing the final step cannot both spend their supply");
        test.expect(Inspector.inspect(world, x + 16, y + 1, z + 3).contains("Ready to harvest"),
            "a ripe stalk invites harvest instead of another feeding");
    }

    private static int amount(List<ItemStack> stacks, String id) {
        return stacks.stream().filter(s -> !ItemStack.isEmpty(s) && id.equals(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private void milled() {
        var spreader = Deployer.at(world, x + 16, y + 2, z + 6);
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x + 16, y, z + 6);
        test.expect(soil != null && soil.isFertilized() && spreader != null && spreader.hand() != null
                && spreader.hand().getDurability() == new ItemStack("Tool_Fertilizer").getDurability() - 1,
            "the soil accepts one dose and stops charging a running hand · " + Inspector.inspect(world, x + 16, y + 2, z + 6));
        var result = new ArrayList<ItemStack>();
        Millstones.use(world, x + 2, y + 1, z + 3, null, result);
        KineticSource.set(world, x + 2, y, z + 3, 0);
        test.expect(result.size() == 1 && amount(result, MEAL) == 4, "one bale mills to four seed meals");
    }

    private void bake() {
        var result = new ArrayList<ItemStack>();
        Basins.use(world, x + 6, y, z + 3, null, result);
        KineticSource.set(world, x + 6, y + 3, z + 3, 0);
        test.expect(result.size() == 1 && amount(result, RAW) == 2
            && Depots.use(world, x + 11, y, z + 4, result.getFirst(), new ArrayList<>()) == 2,
            "the unheated mixer shapes two rolls and the depot accepts both");
    }

    private void cooked() {
        var depot = Depots.at(world, x + 11, y, z + 4);
        test.expect(depot != null && amount(depot.contents(), ROLL) == 2 && amount(depot.contents(), RAW) == 0,
            "smoky air cooks both rolls on their depot");
        KineticSource.set(world, x + 11, y, z + 1, 0);
    }

    private static void restore(ItemContainer items, short slot, ItemStack before) {
        if (ItemStack.isEmpty(before)) items.removeItemStackFromSlot(slot, false);
        else items.setItemStackForSlot(slot, before, false);
    }

    /** A second user's independent supply reaches the plot during the visitor's payment event. */
    private void interrupted(PretendPlayer visitor, ItemContainer items, short hand, Vector3i crop) {
        short slot = 0;
        var other = new SimpleItemContainer((short) 1);
        other.setItemStackForSlot(slot, new ItemStack(DRESSING));
        var listener = items.registerChangeEvent(event -> {
            if (!ItemStack.isEmpty(other.getItemStack(slot)) && FarmSupplies.fertilize(world, crop.x, crop.y, crop.z)) {
                other.removeItemStackFromSlot(slot);
            }
        });
        try {
            boolean accepted = FarmUse.use(world, visitor.ref(), crop);
            test.expect(!accepted && ItemStack.isEmpty(other.getItemStack(slot))
                && new ItemStack(DRESSING).equals(items.getItemStack(hand))
                && "Stage1".equals(Blocks.state(world, crop.x, crop.y, crop.z)),
                "a competing grower spends one dressing and the interrupted hand gets its own back");
        } finally {
            listener.unregister();
        }
    }

    /** The live player's actual hand. The next slot wraps across the end of the hotbar. */
    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var oldMode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var items = bar.getInventory();
        byte active = bar.getActiveSlot();
        short last = (short) (items.getCapacity() - 1);
        short first = 0;
        var oldHand = items.getItemStack(last);
        var oldSeeds = items.getItemStack(first);
        var bed = new Vector3i(x + 12, y, z + 12);
        var crop = new Vector3i(bed).add(0, 1, 0);
        Runnable restore = () -> {
            restore(items, last, oldHand);
            restore(items, first, oldSeeds);
            bar.setActiveSlot(active, ref, store);
            if (oldMode != GameMode.Adventure) Player.setGameMode(ref, oldMode, store);
            visitor.stand(before.x, before.y, before.z);
            then.run();
        };
        for (int i = 9; i <= 15; i++) {
            put(i, 0, 12, BED);
            put(i, 0, 15, "Rock_Stone");
        }
        if (oldMode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        bar.setActiveSlot((byte) last, ref, store);
        visitor.stand(x + 12.5, y + 1, z + 15.5);
        test.later(3, () -> {
            items.setItemStackForSlot(last, new ItemStack(WHEEL), false);
            items.setItemStackForSlot(first, new ItemStack(MEAL), false);
            test.expect(!FarmUse.use(world, visitor.ref(), bed) && items.getItemStack(first).getQuantity() == 1,
                "a non-seed in the adjacent slot stays there");
            items.setItemStackForSlot(first, new ItemStack(SEEDS, 7), false);
            test.expect(FarmUse.use(world, visitor.ref(), bed) && items.getItemStack(first).getQuantity() == 2
                && WHEEL.equals(items.getItemStack(last).getItemId()), "one pass takes exactly five seeds and leaves the wheel");
            boolean planted = true;
            for (int i = 9; i <= 15; i++) {
                var block = Blocks.withoutState(Blocks.type(world, x + i, y + 1, z + 12));
                planted &= (i == 9 || i == 15) ? block == BlockType.EMPTY : block != null && CROP.equals(block.getId());
            }
            test.expect(planted, "a seven-bed plot has precisely the central five planted");
            items.setItemStackForSlot(first, new ItemStack("Plant_Seeds_Carrot", 3), false);
            test.expect(!FarmUse.use(world, visitor.ref(), bed) && items.getItemStack(first).getQuantity() == 3,
                "a second pass cannot replace another planting or consume its seeds");
            test.later(4, () -> {
                try {
                    items.setItemStackForSlot(last, new ItemStack(DRESSING, 2), false);
                    test.expect(FarmUse.use(world, visitor.ref(), crop) && items.getItemStack(last).getQuantity() == 1
                        && "Stage1".equals(Blocks.state(world, crop.x, crop.y, crop.z)),
                        "one hand dressing advances exactly one wheat stage");
                    interrupted(visitor, items, last, new Vector3i(crop).add(-1, 0, 0));
                    visitor.stand(x + 12.5, y + 1, z + 24.5);
                    test.expect(!FarmUse.use(world, visitor.ref(), crop) && new ItemStack(DRESSING).equals(items.getItemStack(last)),
                        "a stale distant request cannot spend a second dressing");
                } finally {
                    restore.run();
                }
            });
        });
    }
}
