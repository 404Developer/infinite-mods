package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.CancellableEcsEvent;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Arrays;
import java.util.HashSet;
import java.util.function.Function;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The Command Relay and the Prefab Relay. Only operators can place, open or break them, and a server setting turns them on. */
final class OperatorBlocks {
    static final String COMMAND = "Signals_Command_Relay", PREFAB = "Signals_Prefab_Relay";
    static final String PERMISSION = "infinite.signals.operator";

    private OperatorBlocks() {}

    static void setup(SignalsPlugin plugin) {
        SignalOperator.type = plugin.getChunkStoreRegistry().registerComponent(SignalOperator.class, SignalOperator.ID, SignalOperator.CODEC);
        PermissionsModule.registerPermission(PERMISSION);
        for (String id : new String[] {COMMAND, PREFAB}) {
            SignalInputs.register(id, OperatorBlocks::input);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var op = kind == SignalReadings.Kind.ACTIVITY ? SignalOperator.at(world, x, y, z) : null;
                return op == null ? null : new SignalReadings.Reading(kind, op.worked ? 1 : 0, 1, op.worked ? 1 : 0);
            });
        }
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, OperatorPage.class, "Signals_Operator", OperatorPage::placed);
        // Never what it runs: anyone can look at a block.
        Inspector.register((world, x, y, z, lines) -> {
            String id = id(world, x, y, z);
            if (!COMMAND.equals(id) && !PREFAB.equals(id)) return;
            var op = SignalOperator.at(world, x, y, z);
            if (op == null) return;
            lines.add(COMMAND.equals(id) ? "Runs a command on each pulse" : op.load ? "Loads a build on each pulse" : "Saves a build on each pulse");
            lines.add(!SignalSettings.operatorBlocks() ? "Turned off on this server" : op.worked ? "Last run worked" : "Last run didn't work");
        });
        // The game keeps one system of each class.
        plugin.getEntityStoreRegistry().registerSystem(new Guard<>(PlaceBlockEvent.class, event -> {
            var item = event.getItemInHand();
            return ItemStack.isEmpty(item) ? null : item.getBlockKey();
        }) {});
        plugin.getEntityStoreRegistry().registerSystem(new Guard<>(BreakBlockEvent.class, event -> base(event.getBlockType())) {});
        plugin.getEntityStoreRegistry().registerSystem(new Guard<>(DamageBlockEvent.class, event -> base(event.getBlockType())) {});
    }

    private static String base(@Nullable BlockType type) {
        var plain = Blocks.withoutState(type);
        return plain == null ? null : plain.getId();
    }

    static String id(World world, int x, int y, int z) { return base(Blocks.type(world, x, y, z)); }

    static boolean allowed(@Nullable PlayerRef player) { return player != null && player.hasPermission(PERMISSION, false); }

    private static class Guard<E extends CancellableEcsEvent> extends EntityEventSystem<EntityStore, E> {
        private final Function<E, String> block;

        Guard(Class<E> event, Function<E, String> block) {
            super(event);
            this.block = block;
        }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull E event) {
            String id = event.isCancelled() ? null : block.apply(event);
            if (!COMMAND.equals(id) && !PREFAB.equals(id)) return;
            var player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (allowed(player)) return;
            event.setCancelled(true);
            if (player != null) player.sendMessage(Message.translation("signals.operatorsOnly"));
        }
    }

    /** Ties what an operator saves to this block, in this world. */
    static String place(World world, long pos) { return world.getName() + " " + x(pos) + " " + y(pos) + " " + z(pos); }

    private static void input(World world, int x, int y, int z, int previous, int level) {
        var op = SignalOperator.at(world, x, y, z);
        if (op == null || !op.input(level > 0)) return;
        BlockEntities.markChanged(world, x, y, z);
        Blocks.setState(world, x, y, z, level > 0 ? "On" : Blocks.DEFAULT_STATE);
        if (level > 0) run(world, pack(x, y, z));
    }

    static void run(World world, long pos) {
        var op = SignalOperator.at(world, x(pos), y(pos), z(pos));
        if (op == null || op.busy) return;
        int run = ++op.run;
        CommandRun.Done done = (worked, answer) -> {
            op.busy = false;
            // It may have been broken, replaced or run again since.
            if (SignalOperator.at(world, x(pos), y(pos), z(pos)) != op || op.run != run) return;
            op.worked = worked;
            op.answer = answer;
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
            SignalNetwork.of(world).changed(pos);
        };
        if (!SignalSettings.operatorBlocks()) {
            done.done(false, "Turned off in the server's settings");
        } else if (!place(world, pos).equals(op.place)) {
            done.done(false, "An operator has to set this up first");
        } else {
            boolean command = COMMAND.equals(id(world, x(pos), y(pos), z(pos)));
            String text = op.text, saver = op.saver;
            var rights = new HashSet<>(Arrays.asList(op.rights));
            op.busy = !command;
            // Not in the middle of a signal step: it may change the very circuit that asked for it.
            world.execute(() -> {
                if (command) CommandRun.start(world, pos, text, saver, rights, done);
                else PrefabRun.start(world, pos, op, done);
            });
        }
    }
}
