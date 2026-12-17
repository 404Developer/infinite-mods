package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.side.WrenchRay;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.PassengerMount;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Short-lived native passengers on overhead chains. No mount state is saved with the wheel. */
public final class ChainRiders implements Resource<EntityStore> {
    private static ResourceType<EntityStore, ChainRiders> type;
    private final Map<Ref<EntityStore>, Ride> riders = new HashMap<>();
    private final Map<Ref<EntityStore>, Long> clicks = new HashMap<>();

    private static final class Ride {
        final PassengerMount mount;
        final ChainTarget on;
        double along;
        boolean leave;

        Ride(PassengerMount mount, ChainTarget on) {
            this.mount = mount;
            this.on = on;
            along = on.along();
        }

        boolean follow(World world, Ref<EntityStore> rider) {
            if (leave || !mount.valid() || mount.crouched() || !holding(rider.getStore(), rider)) return false;
            var at = connected(world, on);
            if (at == null) return false;
            var actor = rider.getStore().getComponent(rider, TransformComponent.getComponentType());
            var span = at.node().spans[on.side()];
            double delta = Math.copySign(ChainDisplays.step(world, at.node().rpm), at.node().rpm) * on.strand();
            double next = Math.clamp(along + delta, ChainTarget.END, span.length() - ChainTarget.END);
            var feet = on.feet(at, next, rider);
            if (!ChainTarget.passage(world, actor.getPosition(), feet, rider)) return false;
            mount.follow(feet, span.yaw());
            along = next;
            return next > ChainTarget.END && next < span.length() - ChainTarget.END;
        }
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(ChainRiders.class, ChainRiders::new);
        WrenchRay.register(ChainRiders::hit);
    }

    @Override
    public ChainRiders clone() { return new ChainRiders(); }

    private static ChainRiders of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    public static boolean riding(World world, Ref<EntityStore> rider) {
        return world.isInThread() && of(world).riders.containsKey(rider);
    }

    static void tick(World world) {
        var state = of(world);
        if (!state.clicks.isEmpty()) state.clicks.values().removeIf(tick -> tick < world.getTick());
        if (state.riders.isEmpty()) return;
        for (var it = state.riders.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var ride = entry.getValue();
            if (ride.follow(world, entry.getKey())) continue;
            it.remove();
            ride.mount.release(true);
        }
    }

    private static boolean holding(ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor) {
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        short slot = bar == null ? -1 : bar.getActiveSlot();
        if (slot < 0 || slot >= bar.getInventory().getCapacity()) return false;
        var held = bar.getInventory().getItemStack(slot);
        return !ItemStack.isEmpty(held) && WrenchInteraction.ID.equals(held.getItemId());
    }

    @Nullable
    private static Site connected(World world, ChainTarget on) {
        var a = ChainConveyors.site(world, on.owner());
        if (a == null || a.node().links[on.side()] != on.token()) return null;
        var b = ChainConveyors.site(world, a.node().other(on.owner(), on.side()));
        if (b == null) return null;
        int back = b.node().paired(on.token());
        return back >= 0 && b.node().other(b.pos(), back) == on.owner() ? a : null;
    }

    @Nullable
    private static ChainTarget aimed(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor) {
        var head = entities.getComponent(actor, HeadRotation.getComponentType());
        var eye = BlockHit.eye(entities, actor);
        if (head == null || eye == null || !eye.isFinite()) return null;
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite()) return null;
        ChainTarget best = null;
        for (long pos : ChainConveyors.positionsIn(world)) {
            if (eye.distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5) > 40 * 40) continue;
            var at = ChainConveyors.site(world, pos);
            if (at == null || at.node().station()) continue;
            for (int side = 0; side < 4; side++) {
                if (at.node().links[side] <= 0) continue;
                for (int strand = -1; strand <= 1; strand += 2) {
                    var hit = ChainTarget.hit(at, side, strand, eye, look, best == null ? Double.MAX_VALUE : best.distance());
                    if (hit != null && connected(world, hit) != null) best = hit;
                }
            }
        }
        return best;
    }

    private static boolean allowed(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor, long pos) {
        var manager = entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (manager == null || block == null || block.isUnknown()) return false;
        var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, entities);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), block);
        entities.invoke(actor, event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && block == Blocks.type(world, at.x, at.y, at.z);
    }

    private static boolean hit(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor) {
        if (!world.isInThread()) return false;
        var state = of(world);
        if (state.clicks.getOrDefault(actor, Long.MIN_VALUE) == world.getTick()) return true;
        var ride = state.riders.get(actor);
        if (ride != null) {
            ride.leave = true;
            return true;
        }
        var motion = entities.getComponent(actor, MovementStatesComponent.getComponentType());
        if (motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching) return false;
        var target = aimed(world, entities, actor);
        if (target == null) return false;
        state.clicks.put(actor, world.getTick());
        var at = connected(world, target);
        if (at == null) return true;
        long far = at.node().other(target.owner(), target.side());
        if (!allowed(world, entities, actor, target.owner()) || !allowed(world, entities, actor, far)) return true;
        // The ECS may still be iterating the player. Attach only after the interaction has flushed.
        world.execute(() -> board(world, actor, target));
        return true;
    }

    private static void board(World world, Ref<EntityStore> actor, ChainTarget expected) {
        if (!PassengerMount.available(world, actor) || !holding(actor.getStore(), actor)) return;
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !player.isValid() || !actor.equals(player.getReference())) return;
        var current = aimed(world, actor.getStore(), actor);
        if (current == null || current.owner() != expected.owner() || current.token() != expected.token()
                || current.strand() != expected.strand() || Math.abs(current.along() - expected.along()) > .5) return;
        var at = connected(world, current);
        if (at == null || at.node().rpm == 0) {
            player.sendMessage(Message.raw("Start the chain before boarding"));
            return;
        }
        var feet = current.feet(at, current.along(), actor);
        var transform = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        if (transform == null || !ChainTarget.passage(world, transform.getPosition(), feet, actor)) {
            player.sendMessage(Message.raw("Clear a path underneath the chain"));
            return;
        }
        var mount = PassengerMount.attach(world, actor, feet, at.node().spans[current.side()].yaw());
        if (mount == null) return;
        of(world).riders.put(actor, new Ride(mount, current));
        player.sendMessage(Message.raw("Riding the chain · Crouch or put away the wrench to let go"));
    }
}
