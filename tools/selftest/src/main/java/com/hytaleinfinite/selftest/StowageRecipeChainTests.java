package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Compaction;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import java.util.function.BiConsumer;

/** Real reciprocal Farmingbench recipes. No Stowage conversion is registered for this material. */
final class StowageRecipeChainTests {
    private static final String BASE = "Ingredient_Life_Essence", HIGH = BASE + "_Concentrated";
    private static final int X = 2064, Y = 233, Z = 2071;
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer pockets;

    StowageRecipeChainTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private Cabinet drawer() { return Cabinet.at(world, BlockPos.pack(X,Y,Z)); }
    private ItemPort port() { return ItemLookup.find(world, X,Y,Z,Direction.EAST); }

    void play(int step) {
        switch (step) {
            case 0 -> {
                var ref = user.ref().getReference();
                var store = ref.getStore();
                var hot = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
                hot.setActiveSlot((byte)0, ref, store);
                hot.getInventory().clear();
                pockets = store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
                pockets.clear();
                check.accept(Blocks.place(world,X,Y-1,Z,"Rock_Stone",Direction.UP)
                    && Blocks.place(world,X,Y-1,Z+2,"Rock_Stone",Direction.UP)
                    && Blocks.place(world,X,Y,Z,"Stowage_Compacting_Drawer_2",Direction.UP),
                    "Place drawer for the native reciprocal recipe");
                user.stand(X+.5,Y,Z+2.5);
            }
            case 6 -> {
                int left = 101;
                int size = new ItemStack(BASE).getItem().getMaxStack();
                while (left > 0 && size > 0) {
                    int batch = Math.min(size, left);
                    if (port().insert(new ItemStack(BASE,batch),false) != batch) break;
                    left -= batch;
                }
                // The decompression recipe uses a different display item from its actual product.
                check.accept(left == 0 && drawer().count(0) == 101 && drawer().count(1) == 1
                    && HIGH.equals(drawer().sample(1).getItemId()), "Discover 100 to 1 Life Essence without a hard-coded price");
                var claim = new Compaction.Recipe("Trial:Essence",List.of(BASE,HIGH),List.of(2));
                try (var ignored = Compaction.register(claim)) {
                    check.accept(port().insert(new ItemStack(HIGH),false) == 0 && drawer().count(0) == 101
                        && drawer().count(1) == 0, "An explicit override cannot redeem the saved price");
                }
                check.accept(drawer().count(1) == 1 && port().insert(new ItemStack(HIGH),true) == 1
                    && drawer().count(0) == 101, "Restoring a derived pair resumes its price without paying a quote");
                user.open(StorePage.open(user.ref(), BlockModule.getBlockEntity(world,X,Y,Z)));
            }
            case 10 -> user.click("Front1");
            case 14 -> user.click("Cargo",0,false);
            case 18 -> {
                var item = pockets.getItemStack((short)0);
                check.accept(!ItemStack.isEmpty(item) && HIGH.equals(item.getItemId()) && item.getQuantity() == 1
                    && drawer().count(0) == 1 && drawer().count(1) == 0, "Spend exactly 100 units on a concentrated item");
                user.dismiss();
            }
            case 22 -> {
                pockets.clear();
                check.accept(port().insert(new ItemStack(HIGH),false) == 1 && drawer().count(0) == 101,
                    "A higher form contributes its entire native cost");
            }
        }
    }

    void verify() {
        check.accept(drawer().count(0) == 101 && drawer().count(1) == 1
            && HIGH.equals(drawer().sample(1).getItemId()), "Derived native recipe and exact remainder survive restart");
    }
}
