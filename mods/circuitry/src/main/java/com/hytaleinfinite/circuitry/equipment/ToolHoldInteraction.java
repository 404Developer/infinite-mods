package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.meta.MetaKey;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.ChargingInteraction;
import com.hypixel.hytale.server.core.modules.interaction.system.InteractionSystems;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.Set;
import javax.annotation.Nonnull;

/** Native charging owns one continuous animation and sound until release or cancellation. */
public final class ToolHoldInteraction extends ChargingInteraction {
    public static final BuilderCodec<ToolHoldInteraction> CODEC = BuilderCodec
        .builder(ToolHoldInteraction.class, ToolHoldInteraction::new, ChargingInteraction.CODEC)
        .documentation("Run a powered tool for as long as the paid primary interaction remains held.").build();
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final MetaKey<Press> PRESS = CONTEXT_META_REGISTRY.registerMetaObject();

    private static final class Press {
        final ToolHold hold;
        final int gate;
        final int section;
        boolean started;

        Press(InteractionContext context, ToolHold hold) {
            this.hold = hold;
            gate = context.getEntry().getIndex();
            section = context.getHeldItemSectionId();
        }
    }

    static void attach(InteractionContext context, ToolHold hold) {
        context.getMetaStore().putMetaObject(PRESS, new Press(context, hold));
    }

    /** Sample the live chains after the engine has consumed this tick's releases and item changes. */
    static final class Driver extends EntityTickingSystem<EntityStore> {
        @Override
        @Nonnull
        public Query<EntityStore> getQuery() {
            return Query.and(PlayerRef.getComponentType(), InteractionModule.get().getInteractionManagerComponent());
        }

        @Override
        @Nonnull
        public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER, InteractionSystems.TickInteractionManagerSystem.class));
        }

        @Override
        public boolean isParallel(int archetypeChunkSize, int taskCount) {
            return false;
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                         @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {
            var manager = chunk.getComponent(index, InteractionModule.get().getInteractionManagerComponent());
            if (manager == null || manager.getChains().isEmpty()) {
                return;
            }
            var player = chunk.getComponent(index, PlayerRef.getComponentType());
            for (var chain : manager.getChains().values()) {
                if (chain.getType() != InteractionType.Primary) {
                    continue;
                }
                var context = chain.getContext();
                var press = context.getMetaStore().getIfPresentMetaObject(PRESS);
                if (press == null) {
                    continue;
                }
                try {
                    var phase = phase(chain, press.gate);
                    if (phase == Phase.RELEASED) {
                        press.hold.release();
                        context.getMetaStore().removeMetaObject(PRESS);
                        continue;
                    }
                    if (player != null && press.section == context.getHeldItemSectionId()) {
                        var world = store.getExternalData().getWorld();
                        if (phase == Phase.STARTING && !press.started && press.hold.ready(world, player, commands, context)) {
                            continue;
                        }
                        if (phase == Phase.HELD && press.hold.update(world, player, commands, context)) {
                            press.started = true;
                            continue;
                        }
                    }
                } catch (RuntimeException | LinkageError error) {
                    LOGGER.atSevere().withCause(error).log("Powered tool hold failed");
                }
                press.hold.release();
                context.getMetaStore().removeMetaObject(PRESS);
                // Stop only this press. Do not clear unrelated interactions or touch a replacement chain.
                if (manager.getChains().get(chain.getChainId()) == chain) {
                    chain.setServerState(InteractionState.Failed);
                    manager.sendCancelPacket(chain.getChainId(), chain.getForkedChainId());
                }
            }
        }
    }

    public enum Phase { STARTING, HELD, RELEASED, CANCEL }

    /** A completed gate is a transition, not a release. Only the charging instruction can drive work. */
    public static Phase phase(InteractionChain chain, int gate) {
        if (chain.isDesynced()) {
            return Phase.CANCEL;
        }
        if (chain.getClientState() != InteractionState.NotFinished
                || chain.getServerState() != InteractionState.NotFinished) {
            return Phase.RELEASED;
        }
        int index = chain.getOperationIndex();
        if (index == gate) {
            return Phase.STARTING;
        }
        var root = chain.getRootInteraction();
        int counter = chain.getOperationCounter();
        if (root == null || counter < 0 || counter >= root.getOperationMax()) {
            return Phase.CANCEL;
        }
        var operation = root.getOperation(counter).getInnerOperation();
        if (operation instanceof EquipmentInteraction || operation instanceof FieldTools) {
            return Phase.STARTING;
        }
        if (!(operation instanceof ToolHoldInteraction)) {
            return Phase.RELEASED;
        }
        var entry = chain.getInteraction(index);
        if (entry == null || entry.getIndex() == gate) {
            return Phase.STARTING;
        }
        // A charge may await client release with no intermediate client sample.
        var client = entry.getClientState();
        return (client == null || client.state == InteractionState.NotFinished)
            && entry.getServerState().state == InteractionState.NotFinished ? Phase.HELD : Phase.RELEASED;
    }
}
