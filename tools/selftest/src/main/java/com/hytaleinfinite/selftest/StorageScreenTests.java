package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.ui.StoragePage;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Both banks of a real placed case, including the last tray and a second view. */
record StorageScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private static final String STICK = "Ingredient_Stick";

    private Vector3i pos() {
        return new Vector3i(x + 8, y, z + 8);
    }

    int schedule() {
        var at = pos();
        test.step(0, () -> {
            if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) {
                test.place(at.x, at.y, at.z, "air", Direction.UP);
            }
        });
        test.step(5, () -> test.place(at.x, at.y, at.z, StoragePage.ID, Direction.UP));
        test.step(25, () -> {
            var page = StoragePage.open(InstrumentSnapshot.viewer(), world, at);
            var box = CarryCase.at(world, at.x, at.y, at.z);
            if (!test.expect(box != null && page != null, "the portable case has a storage page")) {
                return;
            }
            screens.checkFeed("a carry case", page, true);
            var view = InstrumentSnapshot.read(page);
            test.expect(view.header(true) && view.controls().containsAll(Set.of("#Storage", "#Hotbar", "#Close"))
                    && view.controls().stream().filter(s -> s.startsWith("#Tray")).count() == 18
                    && "0 / 18".equals(view.labels().get("#Used")) && "0".equals(view.labels().get("#Total")),
                "the open case binds both inventory grids and all eighteen trays");
            box.items().setItemStackForSlot((short) 17, new ItemStack(STICK, 4));
        });
        return 26;
    }

    void use(PretendPlayer player, Runnable then) {
        var at = pos();
        var box = CarryCase.at(world, at.x, at.y, at.z);
        var visit = new Visit(player, then);
        if (!test.expect(box != null && visit.open(world, StoragePage.ID, at), "F opens the registered case page")) {
            visit.finish();
            return;
        }
        visit.give(1, new ItemStack(StoragePage.ID));
        visit.give(2, new ItemStack(STICK, 5));
        test.later(3, () -> {
            test.expect(player.slots("Tray18").equals(List.of("4 " + STICK)) && player.text("Used").equals("1 / 18"),
                "the second tray bank opens with its existing stock");
            player.click("Storage", 1, false);
            player.click("Storage", 2, true);
        });
        test.later(6, () -> {
            test.expect(visit.count(StoragePage.ID) == 1 && visit.count(STICK) == 4
                    && box.used() == 2 && "5".equals(player.text("Total")),
                "the case rejects another case and accepts just one item on right click");
            var other = StoragePage.open(InstrumentSnapshot.viewer(), world, at);
            test.expect(other != null && InstrumentSnapshot.read(other).labels().get("#Total").equals("5"),
                "a second case viewer sees the transfer once");
            player.click("Tray18", 0, true);
        });
        test.later(9, () -> {
            test.expect(player.slots("Tray18").equals(List.of("3 " + STICK)) && visit.count(STICK) == 5,
                "one right click on the far tray gives the visitor one item");
            player.click("Tray1", 0, false);
            player.click("Tray18", 0, false);
        });
        int close = world.getTps() + 10;
        test.later(close, () -> {
            test.expect(box.used() == 0 && visit.count(STICK) == 9 && "0".equals(player.text("Total"))
                    && "Open".equals(Blocks.state(world, at.x, at.y, at.z)),
                "emptying both trays preserves the stock and leaves the case open for its viewer");
            player.click(BlockScreen.CLOSE);
        });
        test.later(close + world.getTps() + 5, () -> {
            test.expect(!player.hasPage() && Blocks.DEFAULT_STATE.equals(Blocks.state(world, at.x, at.y, at.z)),
                "after the last viewer leaves the lid returns to rest");
            visit.finish();
        });
    }

    /** The menu tours borrow the visitor's hands only for the duration of each visit. */
    static final class Visit {
        private final PretendPlayer player;
        private final Runnable then;
        private final Vector3d origin;
        private final ItemContainer storage;
        private final ItemContainer hotbar;
        private final ItemContainer saved;
        private final ItemContainer savedBar;

        Visit(PretendPlayer player, Runnable then) {
            this.player = player;
            this.then = then;
            var ref = player.ref().getReference();
            var store = ref.getStore();
            origin = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
            hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
            saved = stash(storage);
            savedBar = stash(hotbar);
            player.keepUp(true);
        }

        private static ItemContainer stash(ItemContainer items) {
            var copy = new SimpleItemContainer(items.getCapacity());
            Containers.copy(items, copy);
            items.clear();
            return copy;
        }

        boolean open(World world, String id, Vector3i pos) {
            var ref = player.ref().getReference();
            player.stand(pos.x + .5, pos.y + 2, pos.z + .5);
            return BlockScreen.open(id, ref, ref.getStore(), world, pos);
        }

        void give(int i, ItemStack stack) {
            storage.setItemStackForSlot((short) i, stack);
        }

        int count(String id) {
            return List.of(storage, hotbar).stream().flatMap(items -> Containers.stacks(items).stream())
                .filter(stack -> id.equals(stack.getItemId())).mapToInt(ItemStack::getQuantity).sum();
        }

        boolean deposit(String id) {
            return deposit(id, false);
        }

        boolean deposit(String id, boolean single) {
            for (var items : List.of(storage, hotbar)) {
                for (short i = 0; i < items.getCapacity(); i++) {
                    var stack = items.getItemStack(i);
                    if (!ItemStack.isEmpty(stack) && id.equals(stack.getItemId())) {
                        player.click(items == storage ? "Storage" : "Hotbar", i, single);
                        return true;
                    }
                }
            }
            return false;
        }

        void finish() {
            storage.clear();
            hotbar.clear();
            Containers.copy(saved, storage);
            Containers.copy(savedBar, hotbar);
            player.stand(origin.x, origin.y, origin.z);
            then.run();
        }
    }
}
