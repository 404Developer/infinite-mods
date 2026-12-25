package com.hytaleinfinite.selftest;

import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.console.ConsoleSender;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.plugin.PluginState;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.Direction.*;

/**
 * Reload only Signals on a running server with circuits in loaded chunks. Everything here goes
 * through the API and saved blocks: this mod's view of the Signals classes ends with the first reload.
 */
record SignalReloadTests(SelfTest test, World world, int x, int y, int z) {
    private static final PluginIdentifier SIGNALS = new PluginIdentifier("Infinite", "Signals");
    private static final String LEVER = "Signals_Lever", WIRE = "Signals_Wire", LAMP = "Signals_Lamp";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final int STOCK = 60, CLEAR = 25;

    private void put(int i, int k, String id) { test.place(x + i, y, z + k, id, UP); }

    /** Logic points along local +Z. */
    private void aim(int i, int k, String id) {
        test.expect(Blocks.place(world, x + i, y, z + k, id, RotationTuple.NONE), "aim " + id);
    }

    private String state(int i, int k) { return Blocks.state(world, x + i, y, z + k); }
    private boolean lit(int i, int k) { return "On".equals(state(i, k)); }
    private int input(int i, int k) { return SignalInputs.level(world, x + i, y, z + k); }
    private boolean is(int i, int k, String id) {
        var type = Blocks.withoutState(Blocks.type(world, x + i, y, z + k));
        return type != null && id.equals(type.getId());
    }

    private void press(int i, int k, String when) {
        var control = MachineControls.at(Blocks.type(world, x + i, y, z + k));
        test.expect(control != null && control.press(world, x + i, y, z + k), "work the switch at " + i + " " + when);
    }

    @Nullable
    private ItemContainer slots(int dy) {
        var store = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 8, y + dy, z);
        return store == null ? null : store.getItemContainer();
    }

    private int stock(int dy) {
        var slots = slots(dy);
        if (slots == null) return -1;
        int count = 0;
        for (short slot = 0; slot < slots.getCapacity(); slot++) {
            var stack = slots.getItemStack(slot);
            if (!ItemStack.isEmpty(stack)) count += stack.getQuantity();
        }
        return count;
    }

    void run(Runnable then) {
        for (int i = -1; i <= CLEAR; i++) for (int k = -1; k <= 10; k++) {
            test.place(x + i, y - 1, z + k, "Rock_Stone", UP);
            for (int j = 0; j < 3; j++) test.place(x + i, y + j, z + k, "air", UP);
        }
        // A switched run of wire.
        put(0, 0, LEVER);
        for (int k = 1; k <= 4; k++) put(0, k, WIRE);
        put(0, 5, LAMP);
        // A circuit that is always on.
        put(2, 0, "Signals_Constant");
        aim(2, 1, "Signals_Repeater");
        put(2, 2, WIRE);
        put(2, 3, LAMP);
        // One that remembers.
        put(4, 0, LEVER);
        put(4, 1, WIRE);
        aim(4, 2, "Signals_Toggle_Gate");
        put(4, 3, LAMP);
        // Moving blocks.
        put(6, 0, LEVER);
        put(6, 1, WIRE);
        test.place(x + 6, y, z + 2, "Signals_Sticky_Piston", SOUTH);
        put(6, 3, "Rock_Stone");
        // Items on their way down.
        test.place(x + 8, y + 2, z, CHEST, UP);
        test.place(x + 8, y + 1, z, "Signals_Hopper", UP);
        test.place(x + 8, y, z, CHEST, UP);
        // A release that is still pending when the mod goes.
        put(12, 0, "Signals_Button");
        put(12, 1, WIRE);
        put(12, 2, LAMP);
        // Another mod's machine at the end of a wire, and one that needs no wire.
        put(14, 0, LEVER);
        put(14, 1, WIRE);
        test.place(x + 14, y, z + 2, "Kinetic_Clutch", EAST);
        put(16, 0, "Kinetic_Analog_Lever");
        test.place(x + 16, y, z + 1, "Kinetic_Clutch", EAST);
        Controls.configure(world, x + 16, y, z, 9);
        // Another mod's latch flips on a rising input. A reload must not look like one.
        put(20, 0, LEVER);
        put(20, 1, WIRE);
        aim(20, 2, "Kinetic_Toggle_Latch");
        test.place(x + 20, y, z + 3, "Kinetic_Clutch", EAST);
        // Wire drawn between blocks: over an edge, and a tripwire.
        put(24, 3, "Rock_Stone");
        put(24, 4, "Rock_Stone");
        test.place(x + 24, y, z + 2, WIRE, NORTH);
        test.place(x + 24, y + 1, z + 3, WIRE, UP);
        test.place(x + 24, y + 1, z + 4, "Signals_Constant", UP);
        put(22, 0, "Rock_Stone");
        put(22, 5, "Rock_Stone");
        test.expect(Blocks.place(world, x + 22, y, z + 1, "Signals_Tripwire_Hook", SignalPlacement.along(0, 1))
            && Blocks.place(world, x + 22, y, z + 4, "Signals_Tripwire_Hook", SignalPlacement.along(0, -1)), "hang two hooks");
        test.later(20, () -> {
            var player = new UUID(4, 24);
            SensorInteraction.select(world, player, BlockPos.pack(x + 22, y, z + 1));
            test.expect("armed".equals(SensorInteraction.select(world, player, BlockPos.pack(x + 22, y, z + 4))), "string a tripwire");
            press(0, 0, "before the reload");
            press(4, 0, "before the reload");
            press(6, 0, "before the reload");
            press(14, 0, "before the reload");
            press(20, 0, "before the reload");
        });
        test.later(50, () -> {
            press(4, 0, "a second time");
            running("before any reload", true);
        });
        test.later(60, () -> {
            press(12, 0, "just before the reload");
            var chest = slots(2);
            if (test.expect(chest != null, "find the upper chest")) {
                chest.setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick", STOCK));
            }
        });
        int[] seen = new int[2];
        test.later(63, () -> {
            seen[0] = Inspector.inspect(world, x, y, z + 5).size();
            seen[1] = drawn();
            test.expect(seen[1] >= 2, "a bend and a tripwire are drawn (" + seen[1] + ")");
        });
        test.later(62, () -> settings("BlockedCommands\": [\"selftestkept\"]"));
        test.later(64, () -> command("reload", () -> {
            String kept = settings(null);
            test.expect(kept.contains("selftestkept") && kept.contains("OperatorBlocks"), "a server's own settings outlive a reload, " + kept);
            test.expect(state() == PluginState.ENABLED, "the reload command brings Signals back (" + state() + ")");
            if (state() != PluginState.ENABLED) {
                then.run();
                return;
            }
            test.later(20, () -> {
                test.expect(input(20, 3) == 15, "a powered latch stays set through a reload (" + input(20, 3) + ")");
                afterwards("after a reload", seen, () -> command("reload", () -> test.later(20, () -> {
                    test.expect(input(20, 3) == 15, "and through a second one (" + input(20, 3) + ")");
                    afterwards("after a second reload", seen, () -> without(seen, then));
                })));
            });
        }));
    }

    /** The settings file as it is, or first with one setting put in as a server's owner would. */
    private String settings(@Nullable String setting) {
        var file = PluginManager.get().getPlugin(SIGNALS).getDataDirectory().resolve("Signals.json");
        try {
            if (setting != null) Files.writeString(file, "{\"" + setting + "}");
            return Files.readString(file);
        } catch (IOException failure) {
            return failure.toString();
        }
    }

    private int drawn() {
        return world.getEntityStore().getStore().getEntityCountFor(ItemComponent.getComponentType());
    }

    private PluginState state() {
        var plugin = PluginManager.get().getPlugin(SIGNALS);
        return plugin == null ? PluginState.NONE : plugin.getState();
    }

    private void command(String verb, Runnable next) {
        var told = new ArrayList<String>();
        var done = CommandManager.get().handleCommand(new CommandSender() {
            @Override public void sendMessage(Message message) { told.add(message.getMessageId() + " " + message.getAnsiMessage()); }
            @Override public String getUsername() { return ConsoleSender.INSTANCE.getUsername(); }
            @Override public UUID getUuid() { return ConsoleSender.INSTANCE.getUuid(); }
            @Override public boolean hasPermission(String node) { return true; }
            @Override public boolean hasPermission(String node, boolean otherwise) { return true; }
        }, "plugin " + verb + " " + SIGNALS);
        test.when(done::isDone, 20 * world.getTps(), () -> {
            test.expect(done.isDone() && !done.isCompletedExceptionally(), "the " + verb + " command finishes");
            test.expect(!told.isEmpty() && told.stream().noneMatch(line -> line.toLowerCase().contains("fail")), "and the game says that it worked, " + told);
            test.later(2, next);
        });
    }

    /** Every rig in the state its switches call for. */
    private void running(String when, boolean on) {
        test.expect(lit(0, 5) == on && input(0, 5) == (on ? 12 : 0),
            "a wire run is " + (on ? "live " : "dead ") + when + " (" + state(0, 5) + ", " + input(0, 5) + ")");
        test.expect(lit(2, 3), "a repeater keeps its lamp lit " + when);
        test.expect(is(6, on ? 5 : 4, "Rock_Stone") || is(6, on ? 4 : 3, "Rock_Stone"), "a piston holds its block " + when);
        test.expect(input(14, 2) == (on ? 15 : 0), "a wire reaches another mod's machine " + when + " (" + input(14, 2) + ")");
        test.expect(input(16, 1) == 9, "a machine beside a lever keeps its input " + when);
    }

    private void afterwards(String when, int[] seen, Runnable next) {
        running(when, true);
        boolean memory = lit(4, 3);
        test.expect(Inspector.inspect(world, x, y, z + 5).size() == seen[0], "the probe says everything once " + when);
        test.expect(drawn() == seen[1], "wire between blocks is drawn once " + when + " (" + drawn() + " of " + seen[1] + ")");
        int below = stock(0);
        // A second copy of a rig, built by the new instance of the mod.
        for (int k = 0; k <= 5; k++) put(18, k, "air");
        put(18, 0, LEVER);
        for (int k = 1; k <= 4; k++) put(18, k, WIRE);
        put(18, 5, LAMP);
        for (int i : new int[]{0, 4, 6, 14}) press(i, 0, when);
        test.later(30, () -> {
            running(when + " and a switch", false);
            test.expect(!lit(12, 2) && !lit(18, 5), "a button that was down lets go " + when);
            test.expect(lit(4, 3) != memory, "a memory cell still flips " + when);
            for (int i : new int[]{0, 4, 6, 14, 18}) press(i, 0, when);
        });
        test.later(60, () -> {
            running(when + " and two switches", true);
            test.expect(lit(18, 5), "new parts join in " + when);
            test.expect(stock(0) > below, "a hopper keeps passing items " + when + " (" + below + ", then " + stock(0) + ")");
            // The hopper itself holds a few more.
            test.expect(stock(0) + stock(2) <= STOCK, "no item is copied " + when + " (" + stock(2) + " above, " + stock(0) + " below)");
            next.run();
        });
    }

    /** With Signals out, other mods fall back to their own neighbours. Its blocks wait in the save. */
    private void without(int[] seen, Runnable then) {
        command("unload", () -> {
            test.expect(state() == PluginState.NONE, "Signals can be unloaded");
            var lamp = BlockType.getAssetMap().getAsset(LAMP);
            test.expect(SignalInputs.receiver(lamp) == null && MachineControls.at(BlockType.getAssetMap().getAsset(LEVER)) == null,
                "nothing of it stays behind");
            test.expect(input(14, 2) == 15, "inputs hold for a moment, in case it comes back");
            test.later(6 * world.getTps(), () -> {
                test.expect(input(14, 2) == 0, "then the dead wire lets go (" + input(14, 2) + ")");
                test.expect(SignalInputs.hasDriver() && input(16, 1) == 9, "machines read their neighbours without it (" + input(16, 1) + ")");
                Controls.configure(world, x + 16, y, z, 4);
                test.later(10, () -> {
                    test.expect(input(16, 1) == 4, "and follow a change (" + input(16, 1) + ")");
                    Controls.configure(world, x + 16, y, z, 9);
                    command("load", () -> {
                        test.expect(state() == PluginState.ENABLED, "Signals can be loaded again (" + state() + ")");
                        test.later(20, () -> afterwards("after unloading and loading", seen, then));
                    });
                });
            });
        });
    }
}
