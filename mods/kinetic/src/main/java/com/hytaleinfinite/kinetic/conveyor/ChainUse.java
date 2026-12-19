package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.Hands;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.conveyor.ChainConveyors.*;

/** The first click is a short-lived selection. Only the second click can buy a connection. */
public final class ChainUse extends BlockInteraction {
    private static final BuilderCodec<ChainUse> CODEC = BuilderCodec
        .builder(ChainUse.class, ChainUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Connect chain wheels, set tray addresses or hand a load to a hook.").build();
    private record Selection(long pos, WeakReference<?> source, long until) {}
    private static final Map<World, Map<UUID, Selection>> MARKS = Collections.synchronizedMap(new WeakHashMap<>());

    static void register(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticChainUse", ChainUse.class, CODEC);
    }

    @Nullable
    private static PlayerRef nearby(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        if (entity == null) return null;
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 144
            ? entities.getComponent(entity, PlayerRef.getComponentType()) : null;
    }

    private static boolean crouching(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity) {
        var motion = entities.getComponent(entity, MovementStatesComponent.getComponentType());
        return motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i block) {
        var at = site(world, BlockPos.pack(block.x, block.y, block.z));
        if (at == null) return false;
        var player = nearby(entities, entity, block);
        if (player == null) return false;
        boolean crouch = crouching(entities, entity);
        String result;
        if (!at.node().station() && crouch) {
            var hit = BlockHit.of(world, entities, entity, block);
            if (hit == null) return false;
            int side = at.node().closest(hit.x(), hit.y(), hit.z());
            result = side < 0 ? "No chains attached" : unlink(world, at.pos(), side);
        } else {
            result = adjust(world, at.pos(), crouch);
        }
        player.sendMessage(Message.raw(result));
        return true;
    }

    public static String adjust(World world, long pos, boolean crouch) {
        Site at = site(world, pos);
        if (at == null) return "Wheel or tray unavailable";
        var c = at.node();
        if (c.station()) {
            if (c.loadCount() > 0) return "Empty the tray before adjusting it";
            if (crouch) {
                if (c.atTrain()) return "Use a spool while crouching to disconnect the train stop first";
                c.loose = !c.loose;
                c.both = false;
            } else if (c.both) {
                c.both = false;
            } else if (c.sending && !c.loose) {
                c.both = true;
                c.sending = false;
            } else {
                c.sending = !c.sending;
            }
            c.stroke = c.sendStroke = 0;
        } else if (c.kind == ChainNode.JUNCTION) {
            int next = c.branch + 1;
            while (next < 4 && c.links[next] == 0) next++;
            c.branch = next == 4 ? -1 : next;
        } else {
            return setting(c) + " · Crouch + wrench near a chain to release it";
        }
        at.save();
        return setting(c);
    }

    public static boolean address(World world, long pos, String address) {
        if (!world.isInThread()) return false;
        var at = site(world, pos);
        if (at == null || !at.node().station() || !Parcel.clean(address).equals(address) || address.isEmpty()) return false;
        var c = at.node();
        if (c.loadCount() > 0 || c.sending && !c.loose) return false;
        c.address(address);
        at.save();
        return true;
    }

    public static String tune(World world, long pos, @Nullable ItemStack tag) {
        var at = site(world, pos);
        if (at == null || !at.node().station()) return "Use a tag on a station";
        var c = at.node();
        if (c.loadCount() > 0) return "Empty the tray before changing address";
        if (c.sending && !c.loose) return "Each parcel follows its own label";
        String address = ItemStack.isEmpty(tag) ? Integer.toString(c.address() % 16 + 1) : Parcel.destination(tag);
        if (address.isEmpty()) return "Use a valid address tag";
        return address(world, pos, address) ? setting(c) : "Use a valid address tag";
    }

    public static String selectStop(World world, long point, UUID player, boolean cancel) {
        var marks = MARKS.computeIfAbsent(world, w -> new HashMap<>());
        marks.remove(player);
        if (cancel) return "Chain selection cleared";
        var rail = ChainPlatform.stop(world, point);
        if (rail == null) return "Select a train stop";
        marks.put(player, new Selection(point, new WeakReference<>(rail), world.getTick() + 60L * world.getTps()));
        return "Train stop selected · Use the spool on a Chain Station within five blocks";
    }

    private static String spool(Site at, UUID player, boolean cancel, ItemContainer hand, short slot) {
        var world = at.world();
        var marks = MARKS.computeIfAbsent(world, w -> new HashMap<>());
        long now = world.getTick();
        marks.values().removeIf(s -> s.until < now || s.source.get() == null);
        var mark = marks.remove(player);
        if (cancel && at.node().station() && at.node().anchored()) {
            at.node().train = false;
            at.node().mount = null;
            at.node().mountToken = 0;
            at.save();
            return "Station reset to the wheel above";
        }
        if (cancel || mark != null && mark.pos == at.pos()) return "Chain selection cleared";
        if (at.node().station() && mark == null) return "Select a wheel or train stop first, then the station";
        if (mark == null) {
            marks.put(player, new Selection(at.pos(), new WeakReference<>(at.node()), now + 60L * world.getTps()));
            return "Wheel selected · Choose another wheel or a station within 5 blocks of the line";
        }
        if (mark.source.get() instanceof com.hytaleinfinite.kinetic.rail.Rail rail) {
            if (ChainPlatform.stop(world, mark.pos) != rail) return "Train stop changed · Select again";
            return ChainPlatform.bind(mark.pos, at);
        }
        var first = site(world, mark.pos);
        if (first == null || first.node() != mark.source.get()) return "Starting wheel changed · Select again";
        if (at.node().station()) return anchor(world, mark.pos, at.pos());
        return link(world, mark.pos, at.pos(), hand, slot);
    }

    /** Take the specific real stack, even from a creative hand, before transferring ownership. */
    public static String load(World world, long pos, ItemContainer hand, short slot) {
        Site at = site(world, pos);
        if (at == null || hand == null || slot < 0 || slot >= hand.getCapacity()) return "Hand unavailable";
        var c = at.node();
        var item = hand.getItemStack(slot);
        if (at.paused()) return "Paused by signal";
        if (!c.room()) return c.station() ? "Tray full" : "Hooks full · " + c.loadCount() + "/" + c.capacity();
        if (c.station() && !c.sending()) return "This tray receives · Wrench to send";
        if (c.both && Parcel.box(item) && !c.canForward(item)) return "This parcel is already addressed here";
        if (!ChainNode.accepts(item, c.station() && c.loose))
            return c.station() && c.loose ? "This tray takes ordinary items" : "Hold a sealed, addressed parcel";
        if (!hand.removeItemStackFromSlot(slot, item, item.getQuantity()).succeeded()) return "Check the held item";
        if (c.station()) c.outbox.add(item);
        else c.hooks.add(new ChainHook(item, Parcel.destination(item)));
        at.save();
        at.sound();
        return "Loaded for address " + c.destination(item);
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        var player = nearby(entities, entity, block);
        var at = site(world, BlockPos.pack(block.x, block.y, block.z));
        if (player == null || at == null) return false;
        var c = at.node();
        boolean crouch = crouching(entities, entity);
        String result;
        if (!ItemStack.isEmpty(held)) {
            var hand = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            if (hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) return false;
            if (c.station() && decorate(world, at.pos(), held)) {
                result = c.goggles() ? "Goggles fitted" : "Goggles removed";
            } else if (SPOOL.equals(held.getItemId())) {
                result = spool(at, player.getUuid(), crouch, hand, slot);
            } else if (Parcel.TAG.equals(held.getItemId())) {
                result = tune(world, at.pos(), held);
            } else {
                result = load(world, at.pos(), hand, slot);
            }
            context.setHeldItem(hand.getItemStack(slot));
        } else if (c.cargo() != null && (crouch || c.station())) {
            var stack = c.take();
            c.stroke = c.sendStroke = 0;
            at.save();
            Hands.swap(entities, context, entity, null, 0, List.of(stack), block);
            at.sound();
            result = "Recovered load";
        } else if (c.station() && !crouch) {
            result = tune(world, at.pos(), null);
        } else {
            result = setting(c) + " · " + c.status + (c.cargo() == null ? "" : " · " + c.loadCount() + " loaded · Crouch + F to recover");
        }
        player.sendMessage(Message.raw(result));
        return true;
    }
}
