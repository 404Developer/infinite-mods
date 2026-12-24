package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One player, one world, one selected piece. A denied or redirected placement never changes the line. */
public final class Trackside {
    record Choice(long track, WeakReference<Rail> target, int role, long deadline,
                  WeakReference<PlayerRef> viewer, WeakReference<Ref<EntityStore>> actor) {
        boolean current(PlayerRef player) {
            var ref = actor.get();
            return viewer.get() == player && ref != null && ref == player.getReference() && ref.isValid()
                && ref.getStore().getComponent(ref, DeathComponent.getComponentType()) == null;
        }
    }
    private record Attempt(PlaceBlockEvent event, long post, Choice choice, long deadline) {}
    private final Map<UUID, Choice> choices = new HashMap<>();
    private final Map<UUID, Attempt> attempts = new HashMap<>();

    static boolean selected(World world, long pos) {
        var registry = RailRiders.of(world).trackside;
        for (var choice : registry.choices.values()) {
            if (choice.track == pos && world.getTick() <= choice.deadline && choice.target.get() != null
                    && choice.target.get() == Railways.at(world, pos)) return true;
        }
        return false;
    }

    /** A hand placement looks like a fresh, loose post until the next trackside tick. */
    static boolean pending(World world, long here) {
        for (var attempt : RailRiders.of(world).trackside.attempts.values()) if (attempt.post == here) return true;
        return false;
    }

    /** Only the live session that chose this exact track can authorize an attended machine.
     * Never consume or invalidate another player's choice, even when both selected the same rail. */
    @Nullable static Choice choice(@Nullable World expected, UUID builder, int role) {
        var player = Universe.get().getPlayer(builder);
        var ref = player == null ? null : player.getReference();
        if (ref == null || !ref.isValid()) return null;
        var world = ref.getStore().getExternalData().getWorld();
        if (world == null || !world.isInThread() || expected != null && world != expected
                || !world.getPlayerRefs().contains(player)) return null;
        var registry = RailRiders.of(world).trackside;
        var pick = registry.choices.get(builder);
        if (pick == null || !pick.current(player) || pick.role != role || pick.deadline < world.getTick()
                || registry.attempts.containsKey(builder)) return null;
        var target = pick.target.get();
        if (!RailPost.available(target) || Railways.at(world, pick.track) != target
                || !PostStock.owned(world, pick.track, builder)) return null;
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (pose == null || !(pose.getPosition().distanceSquared(x(pick.track) + .5, y(pick.track) + .5, z(pick.track) + .5) <= 144))
            return null;
        for (var other : registry.choices.values()) {
            if (other != pick && other.track == pick.track && other.deadline >= world.getTick()
                    && other.target.get() == target) return null;
        }
        for (var attempt : registry.attempts.values()) if (attempt.choice.track == pick.track) return null;
        return pick;
    }

    static boolean attach(World world, UUID builder, Choice pick, long pos, RailPost post) {
        if (choice(world, builder, post.role()) != pick || pending(world, pos)) return false;
        var target = pick.target.get();
        if (target == null || !RailPost.attach(world, pick.track, pos, target, post)) return false;
        RailRiders.of(world).trackside.choices.remove(builder, pick);
        return true;
    }

    public static boolean select(World world, PlayerRef viewer, long pos, boolean clear) {
        var ref = viewer.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
                || ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null) return false;
        var stack = InventoryComponent.getItemInHand(ref.getStore(), ref);
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        int role = ItemStack.isEmpty(stack) ? -1 : RailPost.role(stack.getItemId());
        if (role < 0 || pose == null || pose.getPosition().distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5) > 144) return false;
        var registry = RailRiders.of(world).trackside;
        var id = viewer.getUuid();
        registry.attempts.remove(id);
        registry.choices.remove(id);
        var rail = Railways.at(world, pos);
        String text = clear ? "clear" : "unavailable";
        if (!clear && RailPost.available(rail)) {
            text = "selected";
            registry.choices.put(id, new Choice(pos, new WeakReference<>(rail), role, world.getTick() + 60L * world.getTps(),
                new WeakReference<>(viewer), new WeakReference<>(ref)));
        }
        viewer.sendMessage(Message.translation("kinetic.rail.post." + text));
        return true;
    }

    /** Respawning can retain both the session and its actor. Never revive an earlier F selection. */
    static final class Deaths extends DeathSystems.OnDeathSystem {
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                                               @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            var player = store.getComponent(ref, PlayerRef.getComponentType());
            if (player == null) return;
            var registry = RailRiders.of(store.getExternalData().getWorld()).trackside;
            var pick = registry.choices.get(player.getUuid());
            if (pick != null && pick.viewer.get() == player && pick.actor.get() == ref)
                registry.choices.remove(player.getUuid());
        }
    }

    static final class Placing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placing() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var stack = event.getItemInHand();
            if (event.isCancelled() || ItemStack.isEmpty(stack) || !event.getChunkGrid().isMainChunkGrid()
                || KineticPlacement.planned(event)) return;
            int role = RailPost.role(stack.getItemId());
            if (role < 0) return;
            var player = chunk.getComponent(index, PlayerRef.getComponentType());
            var at = event.getTargetBlock();
            if (player == null || at == null) return;
            var world = store.getExternalData().getWorld();
            var registry = RailRiders.of(world).trackside;
            var id = player.getUuid();
            var pick = registry.choices.get(id);
            long pos = pack(at.x, at.y, at.z);
            if (pick == null || !pick.current(player) || pick.role != role || pick.deadline < world.getTick()
                || !RailPost.close(pick.track, pos) || !RailPost.available(pick.target.get())
                || Railways.at(world, pick.track) != pick.target.get() || RailPost.at(world, pos) != null
                || !Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) {
                event.setCancelled(true);
                Blocks.resend(world, at.x, at.y, at.z);
                player.sendMessage(Message.translation("kinetic.rail.post.choose"));
                return;
            }
            registry.attempts.put(id, new Attempt(event, pos, pick, world.getTick() + 2));
        }
    }

    void tick(World world) {
        long tick = world.getTick();
        if (tick % 60 == 0 && !choices.isEmpty()) choices.values().removeIf(choice -> choice.deadline < tick);
        if (attempts.isEmpty()) return;
        var it = attempts.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var pending = entry.getValue();
            var target = pending.event.getTargetBlock();
            var pick = pending.choice;
            if (pending.event.isCancelled() || target == null || tick > pending.deadline
                || pack(target.x, target.y, target.z) != pending.post || choices.get(entry.getKey()) != pick) {
                it.remove();
                continue;
            }
            var post = RailPost.at(world, pending.post);
            if (post == null) continue;
            var rail = pick.target.get();
            if (rail != null && post.role() == pick.role && RailPost.attach(world, pick.track, pending.post, rail, post)) {
                choices.remove(entry.getKey());
            }
            it.remove();
        }
    }
}
