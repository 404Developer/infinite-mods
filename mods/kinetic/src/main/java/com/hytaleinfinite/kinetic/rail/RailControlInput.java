package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interaction.SyncInteractionChains;
import com.hypixel.hytale.protocol.packets.player.ClientMovement;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerInput;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Keep a short crouch tap associated with the Use that began during it, even if the
 * movement queue has already advanced to the release by the time the interaction runs. */
final class RailControlInput {
    private static final Map<PlayerRef, RailControlInput> INPUTS = new WeakHashMap<>();
    private static PacketFilter listener;
    private static final long FRESH_NANOS = 500_000_000L;

    private boolean crouching;
    private long updated;
    private record Press(int chain, long time, boolean crouching) {}
    private final Press[] recent = new Press[4];
    private int next;

    static void start() {
        if (listener == null) listener = PacketAdapters.registerInbound((PlayerPacketWatcher) RailControlInput::hear);
    }

    static void stop() {
        if (listener != null) {
            PacketAdapters.deregisterInbound(listener);
            listener = null;
        }
        synchronized (INPUTS) { INPUTS.clear(); }
    }

    // Read only the rider's posture and the initial Use ID. All action, permission,
    // aim and reach decisions remain in the normal interaction on the world thread.
    private static void hear(PlayerRef player, Packet packet) {
        if (packet instanceof ClientMovement move) {
            var states = posture(move);
            if (states == null) return;
            synchronized (INPUTS) {
                var input = INPUTS.computeIfAbsent(player, p -> new RailControlInput());
                input.update(states, System.nanoTime());
            }
        } else if (packet instanceof SyncInteractionChains chains && chains.updates != null) {
            for (var use : chains.updates) {
                if (use == null || !use.initial || use.interactionType != InteractionType.Use) continue;
                synchronized (INPUTS) {
                    var input = INPUTS.get(player);
                    if (input != null) input.press(use.chainId, System.nanoTime());
                }
            }
        }
    }

    @Nullable
    static MovementStates posture(ClientMovement move) {
        if (move.mountedTo > 0) return move.riderMovementStates;
        return move.movementStates != null ? move.movementStates : move.riderMovementStates;
    }

    void update(MovementStates states, long now) {
        crouching = down(states);
        updated = now;
    }

    void press(int chain, long now) {
        if (now - updated <= FRESH_NANOS) {
            recent[next] = new Press(chain, now, crouching);
            next = (next + 1) % recent.length;
        }
    }

    @Nullable
    private static Boolean pressed(PlayerRef player, InteractionContext context) {
        synchronized (INPUTS) {
            var input = INPUTS.get(player);
            if (input == null) return null;
            var chain = context.getChain();
            return chain == null ? null : input.take(chain.getChainId(), System.nanoTime());
        }
    }

    @Nullable
    Boolean take(int chain, long now) {
        for (int i = 1; i <= recent.length; i++) {
            int index = (next + recent.length - i) % recent.length;
            var press = recent[index];
            if (press == null || press.chain != chain) continue;
            recent[index] = null;
            if (now - press.time <= FRESH_NANOS) return press.crouching;
        }
        return null;
    }

    record Action(Vector3d eye, double pressOffset, boolean fast) {}

    @Nullable
    static Action read(CommandBuffer<EntityStore> entities, Ref<EntityStore> actor,
                       PlayerRef player, InteractionContext context) {
        var atPress = pressed(player, context);
        var movement = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        var live = movement == null ? null : movement.getMovementStates();
        var input = entities.getComponent(actor, PlayerInput.getComponentType());
        boolean riding = input != null && input.getMountId() > 0
            || entities.getComponent(actor, MountedComponent.getComponentType()) != null;
        var queued = input == null ? null : pending(input, riding);
        boolean fast = fast(live, queued, atPress, movement == null ? null : movement.getSentMovementStates());
        var component = entities.getComponent(actor, ModelComponent.getComponentType());
        var model = component == null ? null : component.getModel();
        if (model == null) {
            var eye = BlockHit.eye(entities, actor);
            return eye == null ? null : new Action(eye, 0, fast);
        }
        var transform = entities.getComponent(actor, TransformComponent.getComponentType());
        if (transform == null) return null;
        double height = model.getEyeHeight(actor, entities);
        var eye = new Vector3d(transform.getPosition()).add(0, height, 0);
        // Only an exact Use sample can place the reticle at an earlier eye height.
        // Pending movement alone has not yet changed the camera on the server.
        double offset = 0;
        if (atPress != null && !riding && live != null && !live.sitting && !live.sleeping
            && !live.swimming && fast != down(live)) {
            double then = model.getEyeHeight() - (fast ? Math.abs(model.getCrouchOffset()) : 0);
            offset = then - height;
        }
        return new Action(eye, offset, fast);
    }

    static boolean fast(@Nullable MovementStates live, @Nullable MovementStates queued,
                        @Nullable Boolean atPress, @Nullable MovementStates sent) {
        if (atPress != null) return atPress || live != null && live.forcedCrouching;
        if (queued != null) return down(queued);
        return down(live == null ? sent : live);
    }

    @Nullable
    static MovementStates pending(PlayerInput input, boolean riding) {
        var queue = input.getMovementUpdateQueue();
        if (queue == null) return null;
        for (int i = queue.size() - 1; i >= 0; i--) {
            var update = queue.get(i);
            if (riding && update instanceof PlayerInput.SetRiderMovementStates rider && rider.movementStates() != null) {
                return rider.movementStates();
            }
            if (!riding && update instanceof PlayerInput.SetMovementStates walk && walk.movementStates() != null) {
                return walk.movementStates();
            }
        }
        return null;
    }

    static boolean down(@Nullable MovementStates states) {
        return states != null && (states.crouching || states.forcedCrouching);
    }
}
