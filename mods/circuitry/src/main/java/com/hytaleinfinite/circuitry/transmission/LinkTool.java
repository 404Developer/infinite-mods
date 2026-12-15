package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Two deliberate clicks. A pending choice belongs to one player in one live world. */
public final class LinkTool extends BlockInteraction {
    public static final String ID = "CircuitryLink";
    public static final BuilderCodec<LinkTool> CODEC = BuilderCodec
        .builder(LinkTool.class, LinkTool::new, SimpleBlockInteraction.CODEC)
        .documentation("Connect two power sockets or two landing pads. Crouch to clear a socket.").build();

    public enum Result {
        SELECTED, CANCELLED, LINKED, UNLINKED, CLEARED, MISSING, INCOMPLETE, INCOMPATIBLE, RANGE, OCCUPIED;

        public boolean changed() {
            return this == LINKED || this == UNLINKED || this == CLEARED;
        }
    }

    private record Choice(long position, WeakReference<Links> socket, long expires) {}
    private static final Map<World, Map<UUID, Choice>> SELECTIONS = Collections.synchronizedMap(new WeakHashMap<>());

    static void expire(World world) {
        var selections = SELECTIONS.get(world);
        if (selections != null && !selections.isEmpty()) {
            selections.values().removeIf(choice -> choice.expires <= world.getTick() || choice.socket.get() == null);
        }
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (entity == null || hand == null || slot < 0 || slot >= hand.getCapacity() || ItemStack.isEmpty(held)
            || !TOOL.equals(held.getItemId()) || !held.equals(hand.getItemStack(slot))) {
            return false;
        }
        PlayerRef player = entities.getComponent(entity, PlayerRef.getComponentType());
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (player == null || transform == null
            || transform.getPosition().distanceSquared(block.x + .5, block.y + .5, block.z + .5) > 144) {
            return false;
        }
        var movement = entities.getComponent(entity, MovementStatesComponent.getComponentType());
        boolean clear = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
        long pos = base(world, BlockPos.pack(block.x, block.y, block.z));
        Result result = use(world, player.getUuid(), pos, clear);
        var message = Message.translation("circuitry.link." + result.name().toLowerCase(Locale.ROOT));
        player.sendMessage(result == Result.SELECTED ? message.param("position", BlockPos.toString(pos)) : message);
        if (result.changed() || result == Result.SELECTED) {
            sound(world, pos, "Transmission_Link");
        }
        return true;
    }

    /** Called after the held stack and local reach have been checked. */
    public static Result use(World world, UUID player, long hit, boolean clear) {
        long pos = base(world, hit);
        var selections = SELECTIONS.computeIfAbsent(world, ignored -> new HashMap<>());
        var first = selections.remove(player);
        var here = socket(world, pos);
        if (here == null) {
            return Result.MISSING;
        }
        if (clear) {
            while (here.count() > 0) {
                long remote = here.position(0);
                var other = socket(world, remote);
                if (other != null && other.keyTo(pos) == here.key(0)) {
                    forget(world, remote, other, pos);
                }
                forget(world, pos, here, remote);
            }
            return Result.CLEARED;
        }
        if (!ready(world, pos)) {
            return Result.INCOMPLETE;
        }
        if (first == null || first.expires <= world.getTick()) {
            selections.put(player, new Choice(pos, new WeakReference<>(here), world.getTick() + 300L * world.getTps()));
            return Result.SELECTED;
        }
        if (first.position == pos) {
            return Result.CANCELLED;
        }
        // A saved address may have been torn down, replaced, or unloaded between clicks.
        var original = first.socket.get();
        if (original == null || original != socket(world, first.position)) {
            return Result.MISSING;
        }
        return connect(world, first.position, pos);
    }

    @Nullable
    private static Links socket(World world, long pos) {
        var pad = station(world, pos);
        if (pad != null) {
            return pad.links;
        }
        var tower = pole(world, pos);
        return tower == null ? null : tower.links;
    }

    static Result connect(World world, long from, long to) {
        if (from == to) {
            return Result.CANCELLED;
        }
        if (distance(from, to) > RANGE) {
            return Result.RANGE;
        }
        var a = socket(world, from);
        var b = socket(world, to);
        if (a == null || b == null) {
            return Result.MISSING;
        }
        if (a.keyTo(to) != 0 && a.keyTo(to) == b.keyTo(from)) {
            forget(world, from, a, to);
            forget(world, to, b, from);
            return Result.UNLINKED;
        }
        if (!ready(world, from) || !ready(world, to)) {
            return Result.INCOMPLETE;
        }
        var left = pole(world, from);
        var right = pole(world, to);
        if ((left == null) != (right == null) || left != null && left.terminal() && right.terminal()) {
            return Result.INCOMPATIBLE;
        }
        if (left != null && (left.terminal() && left.links() > 0 || right.terminal() && right.links() > 0)) {
            return Result.OCCUPIED;
        }
        var source = left == null ? station(world, from) : null;
        var destination = right == null ? station(world, to) : null;
        if (left == null && (source == null || destination == null)) {
            return Result.MISSING;
        }
        // A cancelled load must return to its sender before that socket can be reassigned.
        if (source != null && (source.carrying() || destination.carrying())) {
            return Result.OCCUPIED;
        }
        if (!a.join(from, b, to)) {
            return Result.OCCUPIED;
        }
        if (source != null) {
            source.route(from);
            destination.route(to);
            DroneRoutes.refresh(world, from, source);
            DroneRoutes.refresh(world, to, destination);
        }
        changed(world, from);
        changed(world, to);
        return Result.LINKED;
    }

    private static void forget(World world, long pos, Links links, long other) {
        links.forget(other);
        var pad = station(world, pos);
        if (pad != null) {
            pad.cancel();
            DroneRoutes.refresh(world, pos, pad);
        }
        changed(world, pos);
    }
}
