package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Two deliberate clicks. Only station selections can connect across two live worlds. */
public final class LinkTool extends BlockInteraction {
    public static final String ID = "CircuitryLink";
    public static final BuilderCodec<LinkTool> CODEC = BuilderCodec
        .builder(LinkTool.class, LinkTool::new, SimpleBlockInteraction.CODEC)
        .documentation("Connect sockets or landing pads, or select a mining laser and a target.").build();

    public enum Result {
        SELECTED, CANCELLED, LINKED, UNLINKED, CLEARED, MISSING, INCOMPLETE, INCOMPATIBLE, RANGE, OCCUPIED,
        LENS, AIMED, RESET, BLOCKED;

        public boolean changed() {
            return this == LINKED || this == UNLINKED || this == CLEARED || this == AIMED || this == RESET;
        }
    }

    private record Choice(long position, long hit, WeakReference<?> endpoint, long expires, WeakReference<World> world, boolean pad) {}
    private static final Map<UUID, Choice> SELECTIONS = new ConcurrentHashMap<>();

    static void expire(World world) {
        if (world.getTick() % 20 == 0) SELECTIONS.values().removeIf(choice ->
            choice.world.get() == null || choice.endpoint.get() == null || choice.world.get() == world && choice.expires <= world.getTick());
    }

    @Override
    public boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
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
        long hit = BlockPos.pack(block.x, block.y, block.z);
        long pos = base(world, hit);
        UUID id = player.getUuid();
        var prior = SELECTIONS.get(id);
        var machine = MiningMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (machine != null && machine.kind() == MiningMachine.Kind.LASER
                || prior != null && prior.world.get() == world && prior.endpoint.get() instanceof MiningMachine) {
            // Native Use hooks run after the interaction's command buffer closes. Keep the exact hand
            // and installation observed at this click, including through the final policy callback.
            var bar = entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
            var observed = LaserLink.read(world, hit);
            if (bar == null || slot != bar.getActiveSlot() || hand != bar.getInventory() || observed == null) return false;
            BooleanSupplier valid = () -> entity.equals(ChargeStations.live(world, player))
                && bar == entity.getStore().getComponent(entity, InventoryComponent.Hotbar.getComponentType())
                && slot == bar.getActiveSlot() && hand == bar.getInventory() && held.equals(hand.getItemStack(slot))
                && LinkMarks.near(world, id, hit) && observed.equals(LaserLink.read(world, hit));
            world.execute(() -> {
                if (SELECTIONS.get(id) != prior || !valid.getAsBoolean()) return;
                var result = use(world, id, hit, clear, valid);
                if (ChargeStations.live(world, player) != null) report(world, pos, player, result);
            });
        } else {
            report(world, pos, player, use(world, id, hit, clear));
        }
        return true;
    }

    private static void report(World world, long pos, PlayerRef player, Result result) {
        var message = Message.translation("circuitry.link." + result.name().toLowerCase(Locale.ROOT));
        player.sendMessage(result == Result.SELECTED ? message.param("position", BlockPos.toString(pos)) : message);
        if (result.changed() || result == Result.SELECTED || result == Result.LENS) {
            sound(world, pos, "Transmission_Link");
        }
    }

    /** Called after the held stack and local reach have been checked. */
    public static Result use(World world, UUID player, long hit, boolean clear) {
        return use(world, player, hit, clear, () -> LinkMarks.near(world, player, hit));
    }

    private static Result use(World world, UUID player, long hit, boolean clear, BooleanSupplier valid) {
        long pos = base(world, hit);
        var first = SELECTIONS.remove(player);
        if (first != null && first.world.get() != world) {
            var foreign = first.world.get();
            var local = station(world, pos);
            if (!clear && foreign != null && first.pad && local != null) {
                if (!ready(world, pos)) return Result.INCOMPLETE;
                if (!permitted(world, hit, pos, player)) return Result.BLOCKED;
                return DroneExchange.connect(world, pos, local, foreign, first.position, first.hit, first.expires, first.endpoint, player);
            }
            first = null;
        }
        if (first != null && first.expires <= world.getTick()) first = null;
        if (!clear && first != null && first.endpoint.get() instanceof MiningMachine laser) {
            if (first.position == pos) return Result.CANCELLED;
            // A lens must strike the exposed receiver cell. Aiming through a forge ring at its
            // controller would put the very frame the player selected in the line of sight.
            return LaserLink.allowed(world, player, laser, first.hit, first.position, hit, pos, valid)
                && QuarryWork.aim(world, player, laser, first.position, hit) ? Result.AIMED : Result.BLOCKED;
        }
        var machine = MiningMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (machine != null && machine.kind() == MiningMachine.Kind.LASER) {
            if (!machine.permits(player) || machine.running() || machine.locked()) return Result.BLOCKED;
            if (!ready(world, pos)) return Result.INCOMPLETE;
            if (!LaserLink.allowed(world, player, machine, hit, pos, hit, pos, valid)) return Result.BLOCKED;
            if (clear) return QuarryWork.aim(world, player, machine, pos, pos) ? Result.RESET : Result.BLOCKED;
            SELECTIONS.put(player, new Choice(pos, hit, new WeakReference<>(machine), world.getTick() + 300L * world.getTps(),
                new WeakReference<>(world), false));
            return Result.LENS;
        }
        var here = socket(world, pos);
        if (here == null) {
            return Result.MISSING;
        }
        if (!permitted(world, hit, pos, player) || socket(world, pos) != here || base(world, hit) != pos) {
            return Result.BLOCKED;
        }
        if (clear) {
            var local = station(world, pos);
            if (local != null) {
                while (!local.remotes.isEmpty()) DroneExchange.remove(world, pos, local, local.remotes.getFirst(), true);
            }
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
        if (first == null) {
            SELECTIONS.put(player, new Choice(pos, hit, new WeakReference<>(here), world.getTick() + 300L * world.getTps(),
                new WeakReference<>(world), station(world, pos) != null));
            return Result.SELECTED;
        }
        if (first.position == pos) {
            return Result.CANCELLED;
        }
        // A saved address may have been torn down, replaced, or unloaded between clicks.
        var original = first.endpoint.get();
        if (original == null || original != socket(world, first.position)) {
            return Result.MISSING;
        }
        // The claim callback can replace either socket or detach a clicked frame.
        if (!permitted(world, first.hit, first.position, player)
                || socket(world, first.position) != original || base(world, first.hit) != first.position
                || socket(world, pos) != here || base(world, hit) != pos) return Result.BLOCKED;
        return connect(world, first.position, pos);
    }

    /** Check both the actual frame clicked and its controller, including the earlier selection. */
    static boolean permitted(World world, long hit, long pos, UUID player) {
        var tower = pole(world, pos);
        String product = tower == null ? STATION : tower.terminal() ? TERMINAL : POLE;
        return base(world, hit) == pos && LinkMarks.permitted(world, hit, pos, player, product);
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
        if (pole(world, from) != null && distance(from, to) > RANGE) {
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
        if (!a.join(from, b, to)) {
            return Result.OCCUPIED;
        }
        if (source != null) {
            if (!source.carrying()) source.route(from);
            if (!destination.carrying()) destination.route(to);
            DroneRoutes.refresh(world, from, source);
            DroneRoutes.refresh(world, to, destination);
        }
        changed(world, from);
        changed(world, to);
        return Result.LINKED;
    }

    private static void forget(World world, long pos, Links links, long other) {
        long key = links.keyTo(other);
        links.forget(other);
        var pad = station(world, pos);
        if (pad != null) {
            if (!pad.carrying() || pad.active == key) pad.cancel();
            DroneRoutes.refresh(world, pos, pad);
        }
        changed(world, pos);
    }
}
