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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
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

    // The client keeps the layout's default until it receives a visibility command.
    // Checking just the commands misses blank buttons on a fresh page.
    private void checkLayout() {
        try (var input = StorePage.class.getResourceAsStream("/Common/UI/Custom/Pages/Infinite/Stowage.ui")) {
            if (input == null) throw new AssertionError("Missing Stowage layout");
            String page = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            for (String key : List.of("Back", "Next", "Earlier", "Later", "Send", "Confirm", "Amounts",
                    "Wilds", "WildRecover", "WildRetire", "RigPrev", "RigNext", "RigEmpty", "RigPause",
                    "RigOrder", "RigConfig", "RigName", "RigSave", "RigDye", "RigApply", "RigOption0",
                    "RigOption1", "RigOption2", "RigOption3", "RigOption4", "ReelNext", "ReelShuffle",
                    "SupplyOne", "SupplyStack", "SupplyReturn", "ServiceMinus", "ServicePlus", "ServiceField",
                    "ServicePrompt", "ServiceHelp", "ServiceAuto")) {
                int start = page.indexOf(" #" + key + " {");
                int end = page.indexOf('}', start);
                int child = page.indexOf('{', page.indexOf('{', start) + 1);
                if (child > start && child < end) end = child;
                check.accept(start >= 0 && end > start && page.substring(start, end).contains("Visible: false;"),
                    key + " starts hidden before the first state update");
            }
        } catch (IOException failure) {
            throw new AssertionError("Read the packaged Stowage layout", failure);
        }
    }

    private void shortcut(String action) {
        player.input(action, InputActionTrigger.Started);
        player.input(action, InputActionTrigger.Completed);
    }

    void verify() {
        checkLayout();
        var bindings = PackShortcutTests.controls();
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
            bar.setItemStackForSlot((short) 2, new ItemStack(Pack.PICKUP), false);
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
                check.accept(!player.seen().contains("#Back") && !player.seen().contains("#Next")
                    && !player.seen().contains("#Amounts"), "Hide single-page arrows and unselected target controls");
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
            onWorld(() -> check.accept(player.seen().contains("#RigEmpty") && "Empty socket".equals(player.text("Modules"))
                && !player.seen().contains("#RigPause") && !player.seen().contains("#RigOrder")
                && !player.seen().contains("#RigPrev") && !player.seen().contains("#RigNext")
                && !player.seen().contains("#RigConfig") && player.seen().contains("#RigSave"),
                "An empty socket explains installation and keeps pack naming available"));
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
            onWorld(() -> shortcut(bindings.get(InputKey.L)));
            await(() -> player.messages().stream().anyMatch(m -> m.contains("first socket")), "L explains the empty first socket");
            onWorld(() -> shortcut(bindings.get(InputKey.Y)));
            await(() -> player.messages().stream().anyMatch(m -> m.contains("Tool Selector")), "Y explains the missing selector");
            request(() -> shortcut(bindings.get(InputKey.I)));
            onWorld(() -> {
                check.accept(player.hasPage() && "Field Pack".equals(player.text("Title")),
                    "Reopen the same pack using the advertised I binding");
                expect(2);
            });
            request(() -> player.click("Rig"));
            request(() -> player.click("Belt", 2, false));
            onWorld(() -> check.accept(!player.seen().contains("#RigEmpty") && player.seen().contains("#RigPause")
                && "Pause".equals(player.text("RigPauseText")) && !player.seen().contains("#RigNext")
                && ItemStack.isEmpty(bar.getItemStack((short) 2)), "The installation hint leads to usable fitting controls"));
            request(() -> player.click("RigExit"));
            request(() -> player.click("Sockets", 0, false));
            request(() -> player.click("Rig"));
            onWorld(() -> {
                check.accept(player.seen().contains("#RigEmpty") && !player.seen().contains("#RigPause"),
                    "Removing the fitting hides its controls again");
                expect(2);
                player.dismiss();
            });
            await(() -> !player.hasPage(), "Dismiss the reopened pack without a simulation tick");
        } finally {
            onWorld(() -> world.setTicking(true));
        }
    }
}
