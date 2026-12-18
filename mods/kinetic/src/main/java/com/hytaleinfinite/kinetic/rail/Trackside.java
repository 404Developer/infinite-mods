package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One player, one world, one selected piece. A denied or redirected placement never changes the line. */
public final class Trackside {
    private record Choice(long track, WeakReference<Rail> target, int role, long deadline) {}
    private record Attempt(PlaceBlockEvent event, long post, Choice choice, long deadline) {}
    private final Map<UUID, Choice> choices = new HashMap<>();
    private final Map<UUID, Attempt> attempts = new HashMap<>();

    public static boolean select(World world, PlayerRef viewer, long pos, boolean clear) {
        var ref = viewer.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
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
            registry.choices.put(id, new Choice(pos, new WeakReference<>(rail), role, world.getTick() + 60L * world.getTps()));
        }
        viewer.sendMessage(Message.translation("kinetic.rail.post." + text));
        return true;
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
            if (pick == null || pick.role != role || pick.deadline < world.getTick()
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
