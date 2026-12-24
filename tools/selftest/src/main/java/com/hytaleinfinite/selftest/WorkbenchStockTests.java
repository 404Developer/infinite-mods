package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.RecipeBoard;
import com.hytaleinfinite.kinetic.crafting.CraftingGrid;
import com.hytaleinfinite.kinetic.crafting.CraftingParcels;
import com.hytaleinfinite.kinetic.crafting.WallCrafts;
import com.hytaleinfinite.kinetic.freight.CraftOrder;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe;
import com.hytaleinfinite.kinetic.tutorial.RecipeIndex;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.bson.BsonDocument;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.recipe.MachineRecipes.Heat.NONE;

/** A plain bench bill must never spend the live contents of its ingredients. */
final class WorkbenchStockTests {
    private WorkbenchStockTests() {}

    private static final String PREFIX = "Circuitry_Route_";
    private static final String SAMPLE = PREFIX + "Splicer";

    private record Bill(CraftingRecipe recipe, ItemStack occupied) {
        Bill(String name, ItemStack held) { this(CraftingRecipe.getAssetMap().getAsset(PREFIX + name), held); }
        String id() { return recipe.getId(); }
        String product() { return recipe.getPrimaryOutput().getItemId(); }
        ItemStack plain() { return new ItemStack(occupied.getItemId()); }

        List<ItemStack> ingredients(boolean live) {
            var goods = new ArrayList<ItemStack>();
            for (var part : recipe().getInput()) {
                String id = part.getItemId();
                if (id == null && "Circuitry_Casing".equals(part.getResourceTypeId())) id = "Circuitry_Enamel_Casing";
                if (id == null && WorkshopBatchTests.STEEL.equals(part.getResourceTypeId())) id = WorkshopBatchTests.BARS.getLast();
                if (occupied.getItemId().equals(id) && live) {
                    goods.add(occupied);
                    if (part.getQuantity() > 1) goods.add(new ItemStack(id, part.getQuantity() - 1));
                } else goods.add(new ItemStack(id, part.getQuantity()));
            }
            if (live && !goods.contains(occupied)) {
                throw new IllegalStateException(id() + " does not consume " + occupied.getItemId());
            }
            return goods;
        }

        List<ItemStack> cells(boolean live) {
            var result = new ArrayList<ItemStack>();
            for (var stack : ingredients(live)) result.addAll(Collections.nCopies(stack.getQuantity(), stack.withQuantity(1)));
            return result;
        }
    }

    private static List<Bill> bills() {
        // The two solar recipes share a product. The load order of Workbench recipes can vary.
        var solar = MachineRecipes.crafted("Workbench").stream().filter(r -> r.getPrimaryOutput() != null
            && "Circuitry_Solar_Panel".equals(r.getPrimaryOutput().getItemId())
            && Arrays.stream(r.getInput()).anyMatch(part -> "Circuitry_Battery".equals(part.getItemId()))).findFirst().orElseThrow();
        return List.of(new Bill("Carrier_Core", new MobContainer.Imprint("Cow", 2, 2, 3).item()),
            new Bill(solar, ItemEnergy.with(new ItemStack("Circuitry_Battery"), 613, 100_000)),
            new Bill("Solar", ItemEnergy.with(new ItemStack("Circuitry_Fuel_Generator"), 613, 100_000)),
            new Bill("Solar", new ItemStack("Circuitry_Power_Pack").withMetadata("Label", Codec.STRING, "reserved")),
            new Bill("Railgun", ItemEnergy.with(new ItemStack("Circuitry_Mining_Laser"), 713, 50_000)),
            new Bill("Breaker", ItemEnergy.with(new ItemStack("Circuitry_Pulverizer"), 1024, 100_000)),
            new Bill("Lava", ItemEnergy.with(new ItemStack("Circuitry_Fuel_Generator"), 512, 100_000)),
            new Bill("Breaker", new ItemStack("Circuitry_Enamel_Casing").withMetadata("Label", Codec.STRING, "reserved")));
    }

    static void wall(SelfTest test, World world, long outlet) {
        for (var bill : bills()) {
            String product = bill.product();
            var plain = bill.cells(false);
            var live = bill.cells(true);
            test.expect(WallCrafts.find(plain, product) != null && WallCrafts.layout(plain, plain.size(), product) != null,
                "a wall accepts clean supplies for " + bill.id());
            test.expect(WallCrafts.find(live, product) == null && WallCrafts.layout(live, live.size(), product) == null,
                "a wall refuses " + bill.occupied.getItemId() + " with contents for " + bill.id());
            if (live.size() == 9) {
                test.expect(!CraftingGrid.pattern(product, bill.ingredients(false)).isEmpty()
                    && CraftingGrid.pattern(product, bill.ingredients(true)).isEmpty(),
                    "a parcel never advertises a usable grid for occupied ingredients in " + bill.id());
                test.expect(CraftingParcels.load(world, outlet, bill.ingredients(false), product, true)
                    && !CraftingParcels.load(world, outlet, bill.ingredients(true), product, true)
                    && !CraftingParcels.load(world, outlet, bill.ingredients(true), product, false),
                    "a parcel quote and live delivery protect the actual supplied stacks for " + bill.id());
            }
        }
        test.expect(CraftingRecipe.getAssetMap().getAsset(SAMPLE) != null
            && WallCrafts.recipes().stream().noneMatch(r -> SAMPLE.equals(r.getId())),
            "a wall never imports a labelled sample bill by bare item ID");
        for (String liquid : List.of("StrangeMatter", "SiliconWash")) {
            var splicer = new ArrayList<>(Collections.nCopies(6, new ItemStack(MobContainer.ITEM)));
            splicer.addAll(Collections.nCopies(2, new ItemStack("Circuitry_Ultimate_Cable")));
            splicer.add(FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), liquid));
            test.expect(WallCrafts.find(splicer, "Circuitry_Module_Splicer") == null
                && !CraftingParcels.load(world, outlet, splicer, "Circuitry_Module_Splicer", true),
                "metadata-specific bills cannot be quoted by a wall with " + liquid);
        }
    }

    static void mixer(SelfTest test) {
        guide(test);
        var standard = Mixes.of(new Mixer());
        var borrowed = Mixes.of(Mixer.CODEC.decode(BsonDocument.parse("{Borrows:['Workbench']}"), new ExtraInfo()));
        for (var recipes : List.of(standard, borrowed)) {
            String method = recipes == standard ? "automatic" : "borrowed";
            test.expect(recipes.stream().noneMatch(m -> SAMPLE.equals(m.recipe().getId())),
                "a labelled sample stays out of the " + method + " basin catalog");
            var resin = recipes.stream().filter(m -> (PREFIX + "Resin_Soil_Sand").equals(m.recipe().getId()))
                .findFirst().orElse(null);
            if (test.expect(resin != null, "the " + method + " mixer accepts the Naphtha bill")) {
                var basin = new Basin();
                var shell = new ItemStack(FluidContainers.EMPTY);
                var sand = new ItemStack("Soil_Sand_Ashen", 3);
                var solvent = FluidContainers.fill(shell, "Naphtha");
                var marked = new Basin();
                var labelled = solvent.withMetadata("Label", Codec.STRING, "reserved");
                test.expect(marked.insert(sand, false) == 3 && marked.insert(labelled, false) == 1
                    && !Mixes.make(resin, marked, NONE) && marked.contents().equals(List.of(sand, labelled)),
                    "an individually labelled Naphtha canister stays intact in the " + method + " mixer");
                test.expect(basin.insert(sand, false) == 3 && basin.insert(solvent, false) == 1
                    && Mixes.find(List.of(resin), basin, NONE) == resin && Mixes.make(resin, basin, NONE)
                    && !Mixes.make(resin, basin, NONE)
                    && basin.contents().equals(List.of(new ItemStack("Circuitry_Plant_Resin"), shell)),
                    "the " + method + " mixer returns exactly one empty canister with the resin");
            }
            for (var bill : bills()) {
                var mix = recipes.stream().filter(m -> bill.id().equals(m.recipe().getId())).findFirst().orElse(null);
                String which = method + " " + bill.id() + " using " + bill.occupied.getItemId();
                if (!test.expect(mix != null, "a mixer imports " + which)) continue;
                var kitchen = List.of(mix);
                var basin = new Basin();
                for (var item : bill.ingredients(true)) {
                    test.expect(basin.insert(item, false) == item.getQuantity(), "supply " + item.getItemId() + " for " + which);
                }
                var before = basin.contents();
                test.expect(Mixes.find(kitchen, basin, NONE) == null
                    && "Nothing to mix".equals(Mixes.status(kitchen, basin, NONE, false)) && before.equals(basin.contents()),
                    "occupied stock cannot start or preview " + which);
                var saved = Basin.CODEC.decode(Basin.CODEC.encode(basin, new ExtraInfo()), new ExtraInfo());
                test.expect(!Mixes.make(mix, saved, NONE) && before.equals(saved.contents()),
                    "a previously selected mix cannot consume occupied stock after reload for " + which);
                test.expect(basin.insert(bill.plain(), false) == 1 && Mixes.find(kitchen, basin, NONE) == mix
                    && Mixes.make(mix, basin, NONE) && basin.contents().size() == 2
                    && basin.contents().contains(bill.occupied) && basin.contents().contains(new ItemStack(bill.product())),
                    "the charged or labelled item remains intact when a clean alternative is present for " + which);
            }
        }
    }

    private static void guide(SelfTest test) {
        var entries = RecipeIndex.read("en-US").entries().stream().filter(r -> SAMPLE.equals(r.id())).toList();
        if (!test.expect(entries.size() == 1 && entries.getFirst().group() == BookRecipe.Group.BENCH,
                "the labelled Splicer bill is shown only as a Workbench recipe")) return;
        var page = entries.getFirst();
        test.expect(page.inputs().stream().anyMatch(p -> FluidContainers.SAMPLE.equals(p.icon())
                && p.name().equals("Strange Matter Canister") && p.quantity() == 1)
            && page.outputs().stream().anyMatch(p -> FluidContainers.EMPTY.equals(p.key()) && p.quantity() == 1),
            "the Workbench page names the required liquid and the returned canister");
        var shell = new ItemStack(FluidContainers.EMPTY);
        var correct = FluidContainers.fill(shell, "StrangeMatter");
        var other = FluidContainers.fill(shell, "SiliconWash");
        var bar = new SimpleItemContainer((short) 9);
        bar.setItemStackForSlot((short) 0, other, false);
        var draft = CraftOrder.draft(page, bar);
        var list = draft == null ? null : draft.write(new ItemStack(ShoppingListUse.ITEM), false);
        var lines = ShoppingListUse.read(list);
        if (!test.expect(lines != null && lines.equals(List.of(new ItemStack(MobContainer.ITEM, 6),
                new ItemStack("Circuitry_Ultimate_Cable", 2), correct)),
                "a written Workbench order keeps the exact sample beside six carriers and two cables")) return;
        var saved = ItemStack.CODEC.encode(list, new ExtraInfo());
        var label = list.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        test.expect(label != null && label.getDescription().getRawText().contains("Strange Matter Canister"),
            "the written list identifies the required sample");
        var order = CraftOrder.read(ItemStack.CODEC.decode(saved, new ExtraInfo()));
        if (test.expect(order != null, "the sample order reloads from a Shopping List")) {
            var stock = new ArrayList<Freight.Offer>();
            stock.add(new Freight.Offer(new ItemStack(MobContainer.ITEM), 12));
            stock.add(new Freight.Offer(new ItemStack("Circuitry_Ultimate_Cable"), 4));
            stock.add(new Freight.Offer(new ItemStack(FluidContainers.SAMPLE), 3));
            stock.add(new Freight.Offer(other, 3));
            test.expect(order.stocked(stock).available(stock) == 0, "a bare or wrong sample is never quoted");
            stock.add(new Freight.Offer(correct, 2));
            test.expect(order.stocked(stock).available(stock) == 2
                && order.times(2).lines().contains(correct.withQuantity(2)), "order counts retain the sample label");
        }
    }

    static void board(SelfTest test, World world, Vector3i at, BlueprintStation printer, PretendPlayer player, ItemContainer bag) {
        test.expect(RecipeBoard.catalog().stream().noneMatch(p -> switch (p.product().getItemId()) {
            case "Circuitry_Module_Splicer" -> p.cost().stream().anyMatch(item -> FluidContainers.SAMPLE.equals(item.getItemId()));
            case "Circuitry_Plant_Resin" -> p.cost().stream().anyMatch(item -> "Infinite_Canister_Naphtha".equals(item.getItemId()));
            default -> false;
        }),
            "a board does not advertise a labelled sample or silently omit a canister return");
        for (var bill : bills()) {
            var plan = RecipeBoard.find(bill.product() + "@" + bill.id());
            if (plan == null) plan = RecipeBoard.find(bill.product());
            if (!test.expect(plan != null && plan.pin(world, at, printer, player.ref(), 2, printer.bookmark(2)),
                    "bookmark a real Workbench bill for " + bill.id())) continue;
            bag.clear();
            for (var item : bill.ingredients(true)) bag.addItemStack(item);
            var before = Containers.stacks(bag);
            var quote = plan.materials(world, at, player.ref(), printer);
            var message = plan.craft(world, at, printer, player.ref(), 2, true);
            test.expect(quote.stream().anyMatch(r -> r.available() < r.needed()) && message.contains("Missing")
                && before.equals(Containers.stacks(bag)), "the board cannot quote or spend occupied stock for " + bill.id());
            bag.addItemStack(bill.plain());
            test.expect(plan.materials(world, at, player.ref(), printer).stream().allMatch(r -> r.available() >= r.needed())
                && Containers.stacks(bag).contains(bill.occupied), "a clean spare completes the exact board bill for " + bill.id());
        }
        bag.clear();
    }
}
