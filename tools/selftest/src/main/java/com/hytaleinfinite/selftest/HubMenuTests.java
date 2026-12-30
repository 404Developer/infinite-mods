package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.InputKey;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** A real connection handler driven by a scripted client in a disposable Creative hub. */
final class HubMenuTests {
    private static final String CHEST = "Stowage_Field_Chest";
    private final World world;
    private final PretendPlayer player = new PretendPlayer(735);
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar;
    private int pages;

    HubMenuTests(World world, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.check = check;
    }

    // The caller is the login suite's worker thread. Only world tasks may access the player.
    private void onWorld(Runnable work) {
        CompletableFuture.runAsync(work, world).orTimeout(10, TimeUnit.SECONDS).join();
    }

    private void await(BooleanSupplier test, String description) {
        for (int i = 0; i < 100; i++) {
            var later = CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS, world);
            if (CompletableFuture.supplyAsync(test::getAsBoolean, later).orTimeout(10, TimeUnit.SECONDS).join()) {
                check.accept(true, description);
                return;
            }
        }
        throw new AssertionError(description);
    }

    private void request(Runnable action) {
        onWorld(() -> {
            pages = player.pagesSent();
            action.run();
        });
        await(() -> player.pagesSent() > pages, "The hub must answer each menu input");
    }

    private void expect(int count) {
        var pack = Pack.read(bar.getItemStack((short) 0));
        var stored = pack.items().getItemStack((short) 0);
        var held = bar.getItemStack((short) 1);
        check.accept(new ItemStack(CHEST, count).equals(stored) && new ItemStack(CHEST, 8 - count).equals(held),
            "Transfer once, conserving all eight empty chests. " + player.text("Notice"));
        check.accept(player.slots("Cargo").getFirst().equals(count + " " + CHEST)
            && player.slots("Belt").get(1).equals((8 - count) + " " + CHEST), "Show the committed counts");
    }

    void verify() {
        onWorld(player::join);
        await(player::hasJoined, "Join the workshop");
        onWorld(() -> {
            player.keepUp(true);
            var ref = player.ref().getReference();
            Player.setGameMode(ref, GameMode.Creative, ref.getStore());
            var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            hotbar.setActiveSlot((byte) 0, ref, ref.getStore());
            bar = hotbar.getInventory();
            bar.clear();
            bar.setItemStackForSlot((short) 0, new ItemStack(Pack.FIELD), false);
            bar.setItemStackForSlot((short) 1, new ItemStack(CHEST, 8), false);
            check.accept(world.isTicking() && !world.isPaused(), "Start in a ticking test world");
            world.setTicking(false);
        });
        try {
            request(() -> player.open(StorePage.carried(world, player.ref())));
            onWorld(() -> {
                check.accept(player.slots("Cargo").size() == 27 && player.slots("Belt").size() == 9,
                    "Open the Field Pack in the hub");
                check.accept(player.seen().contains("#SocketsWell0") && !player.seen().contains("#SocketsWell1")
                    && player.seen().contains("#ListRow") && player.seen().contains("#ListWell8"),
                    "Draw one fitting socket and the full packing list");
                player.keepUp(false);
            });
            request(() -> player.click("Belt", 1, true));
            onWorld(() -> expect(1));
            // The second transfer is from an unacknowledged view. It gets an answer but no items.
            request(() -> player.click("Belt", 1, true));
            onWorld(() -> {
                expect(1);
                player.keepUp(true);
            });
            request(() -> player.click("Rig"));
            onWorld(() -> check.accept(player.seen().contains("#RigPanel") && !player.seen().contains("#ListRow")
                && player.seen().contains("#RigSocketsWell0") && !player.seen().contains("#RigSocketsWell1"),
                "Fittings replaces the list, including its backgrounds"));
            request(() -> player.click("RigExit"));
            onWorld(() -> check.accept(!player.seen().contains("#RigPanel") && player.seen().contains("#ListRow"),
                "Restore the list after the Fittings panel closes"));
            request(() -> player.click("Belt", 1, true));
            onWorld(() -> {
                expect(2);
                check.accept(!world.isTicking() && !world.isPaused(), "The menu never starts hub simulation");
                player.click("Close");
            });
            await(() -> !player.hasPage(), "Close the pack with the on-screen button");
            request(() -> {
                String open = PackShortcutTests.controls().get(InputKey.P);
                player.input(open, InputActionTrigger.Started);
                player.input(open, InputActionTrigger.Completed);
            });
            onWorld(() -> {
                check.accept(player.hasPage() && "Field Pack".equals(player.text("Title")),
                    "Reopen the same pack using the advertised P binding");
                expect(2);
                player.dismiss();
            });
            await(() -> !player.hasPage(), "Dismiss the reopened pack without a simulation tick");
        } finally {
            onWorld(() -> world.setTicking(true));
        }
    }
}
