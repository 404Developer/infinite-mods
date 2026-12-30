package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Finish;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.Direction.*;

/** Real Adventure crafting with a native bench and the player's actual inventory. */
final class StowageWorkbenchTests {
    private static final int X = 2051, Y = 217, Z = 2074;
    private static final int PER_TICK = 5;
    private final CraftingManager manager = new CraftingManager();
    private final World world;
    private final PretendPlayer crafter;
    private final BiConsumer<Boolean,String> check;
    private final List<CraftingRecipe> bills;
    private ItemContainer bag;
    private ItemStack packed;
    private boolean triedEcho;

    StowageWorkbenchTests(World world,PretendPlayer crafter,BiConsumer<Boolean,String> check) {
        this.world = world;
        this.crafter = crafter;
        this.check = check;
        bills = MachineRecipes.crafted("Workbench").stream()
            .filter(r -> r.getPrimaryOutput()!=null && r.getPrimaryOutput().getItemId()!=null
                && r.getPrimaryOutput().getItemId().startsWith("Stowage_"))
            .sorted(Comparator.comparing(CraftingRecipe::getId)).toList();
    }

    int end() { return 46 + Math.ceilDiv(bills.size(),PER_TICK); }
    String title() { return "Native Workbench / " + bills.size() + " recipes"; }
    private void test(boolean ok, String text) { check.accept(ok,"I01 / " + text); }

    private void setup() {
        var ref = crafter.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref,GameMode.Adventure,store);
        store.getComponent(ref,InventoryComponent.Hotbar.getComponentType()).setActiveSlot((byte)0,ref,store);
        bag = InventoryComponent.getCombined(store,ref,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        bag.clear();
        crafter.stand(X+4.5,Y,Z+2.5);
        for (int dx=-2; dx<=4; dx++) for (int dz=-1; dz<=1; dz++)
            test(Blocks.place(world,X+dx,Y-1,Z+dz,"Rock_Stone",UP),"Workbench floor");
        test(Blocks.place(world,X,Y,Z,"Bench_WorkBench",UP) && Blocks.place(world,X+4,Y,Z,Cabinet.DRAWER,UP),
            "Prepare bench and packing trial");
        var expected = new HashSet<String>();
        try (var index = StowageTests.class.getResourceAsStream("/stowage-workbench.txt")) {
            if (index==null) throw new AssertionError("Missing Workbench index");
            new String(index.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().forEach(expected::add);
        } catch (java.io.IOException failure) { throw new AssertionError(failure); }
        for (var bill : bills) expected.remove(bill.getPrimaryOutput().getItemId());
        test(expected.isEmpty() && !bills.isEmpty(),"Recipes present on actual Workbench / " + expected);
    }

    private void pack() {
        var ref = crafter.ref().getReference();
        var belt = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
        belt.setItemStackForSlot((short)0,new ItemStack(Packed.TAPE),false);
        test(ItemLookup.find(world,X+4,Y,Z,SOUTH).insert(new ItemStack("Ore_Copper",7),false)==7,"Seed loaded input");
        var page = StorePage.open(crafter.ref(),BlockModule.getBlockEntity(world,X+4,Y,Z));
        test(page!=null,"Open loaded input drawer");
        crafter.open(page);
    }

    private void begin() {
        var slots = Containers.stacks(bag);
        test(slots.size()==1 && Packed.read(slots.getFirst())!=null && Packed.read(slots.getFirst()).count(0)==7,
            "Tape one drawer with seven copper / " + slots);
        packed = slots.getFirst();
        crafter.stand(X+.5,Y,Z+2.5);
        manager.setBench(world.getChunkStore(),X,Y,Z,Blocks.type(world,X,Y,Z));
        test(manager.hasBenchSet(),"Native Workbench");
    }

    private void craft(CraftingRecipe bill) {
        var ref = crafter.ref().getReference();
        var store = ref.getStore();
        var materials = new ArrayList<ItemStack>();
        for (var part : MachineRecipes.ingredients(bill)) {
            String id = part.getItemId();
            if (id==null && "Wood_Planks".equals(part.getResourceTypeId())) id = Finish.Timber.Lightwood.plank();
            if (id==null) throw new AssertionError("Unknown ingredient in " + bill.getId());
            var sample = new ItemStack(id);
            int left = part.getQuantity();
            while (left>0) {
                int n = Math.min(left,sample.getItem().getMaxStack());
                if (n<=0) throw new AssertionError("Invalid material " + id);
                materials.add(sample.withQuantity(n));
                left -= n;
            }
        }
        String id = bill.getPrimaryOutput().getItemId();
        if (id.equals(StoreKind.ECHO)) {
            bag.clear();
            for (var material : materials)
                bag.addItemStack(material.getItemId().equals(Cabinet.DRAWER) ? packed : material);
            var protectedInputs = Containers.stacks(bag);
            test(!manager.craftItem(ref,store,bill,1,bag) && protectedInputs.equals(Containers.stacks(bag))
                && protectedInputs.contains(packed),"Workbench cannot consume a full taped drawer");
            triedEcho = true;
        }
        bag.clear();
        var last = materials.removeLast();
        for (var material : materials) bag.addItemStack(material);
        if (last.getQuantity()>1) bag.addItemStack(last.withQuantity(last.getQuantity()-1));
        var before = Containers.stacks(bag);
        test(!manager.craftItem(ref,store,bill,1,bag) && before.equals(Containers.stacks(bag)),
            "One short pays nothing for " + id);
        bag.addItemStack(last.withQuantity(1));
        var expected = CraftingManager.getOutputItemStacks(bill);
        boolean made = manager.craftItem(ref,store,bill,1,bag);
        var after = Containers.stacks(bag);
        test(made && !expected.isEmpty() && expected.equals(after),"Paid output " + id + " / " + after);
        bag.clear();
    }

    void play(int tick) {
        switch (tick) {
            case 0 -> setup();
            case 5 -> pack();
            case 10 -> crafter.click("Controls");
            case 15 -> crafter.click("PackStore");
            case 22 -> crafter.dismiss();
            case 28 -> begin();
            default -> {
                if (tick>=32 && tick<end()) {
                    int index = (tick-32)*PER_TICK;
                    for (int i=index; i<Math.min(index+PER_TICK,bills.size()); i++) craft(bills.get(i));
                } else if (tick==end()) {
                    var ref = crafter.ref().getReference();
                    test(triedEcho && bag.isEmpty(),"Every bill settled, including the protected input");
                    manager.clearBench(ref,ref.getStore());
                }
            }
        }
    }
}
