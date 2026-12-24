package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Recover only the continuous fitted section of a line. Straight approaches and the roadbed stay put. */
public final class CurveRecovery extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    private static final ThreadLocal<BreakBlockEvent> APPROVING = new ThreadLocal<>();

    CurveRecovery() { super(BreakBlockEvent.class); }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
        if (event == APPROVING.get() || event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
        var at = event.getTargetBlock();
        if (at == null) return;
        var world = store.getExternalData().getWorld();
        long pos = pack(at.x, at.y, at.z);
        var rail = Railways.at(world, pos);
        if (rail == null || rail.wreck()) return;
        if (rail.occupied()) {
            var actor = chunk.getReferenceTo(index);
            event.setCancelled(true);
            // A permission check can observe a new arrival. Veto the cut without
            // scheduling a manual derailment or paying the player for an untouched rail.
            if (!BlockBreaks.consulting(event)) brokenTrack(world, actor, pos, rail);
            return;
        }
        if (rail.flex() == null || rail.post != 0 || rail.flex().crossing()) return;
        var flex = rail.flex();
        if (connected(world, pos, flex, flex.in()) && connected(world, pos, flex, flex.out())) return;
        var player = chunk.getComponent(index, PlayerRef.getComponentType());
        if (player == null) return;
        // Reissue one cancellable event per part on the world thread, including this first end.
        event.setCancelled(true);
        if (!BlockBreaks.consulting(event)) request(world, player.getReference(), pos, rail);
    }

    private static boolean near(Ref<EntityStore> actor, World world, long pos, Rail selected) {
        if (actor == null || !actor.isValid() || actor.getStore() != world.getEntityStore().getStore()
            || selected != Railways.at(world, pos)) return false;
        var body = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5) <= 144;
    }

    /** A player breaking a rail keeps the paid train at the site. Recheck protection after
     * dispatch, before moving the wagon out of the component which normally drops its contents. */
    private static void brokenTrack(World world, Ref<EntityStore> actor, long pos, Rail selected) {
        if (!near(actor, world, pos, selected)) return;
        var store = actor.getStore();
        var held = InventoryComponent.getItemInHand(store, actor);
        var expected = selected.car;
        world.execute(() -> {
            if (!near(actor, world, pos, selected) || selected.car != expected
                || !Objects.equals(held, InventoryComponent.getItemInHand(store, actor))) return;
            var player = store.getComponent(actor, PlayerRef.getComponentType());
            var body = store.getComponent(actor, Player.getComponentType());
            var bag = InventoryComponent.getCombined(store, actor, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            var type = Blocks.type(world, x(pos), y(pos), z(pos));
            if (player == null || body == null || bag == null || type == null || !actor.equals(player.getReference())) return;
            var at = new Vector3i(x(pos), y(pos), z(pos));
            var permit = new BreakBlockEvent(world.getChunkStore(), held, new Vector3i(at), type);
            approve(permit, event -> store.invoke(actor, event));
            if (permit.isCancelled() || permit.getBlockType() != type || !at.equals(permit.getTargetBlock())
                || !Objects.equals(held, permit.getItemInHand()) || !near(actor, world, pos, selected)
                || !Objects.equals(held, InventoryComponent.getItemInHand(store, actor)) || selected.car != expected
                || Blocks.type(world, at.x, at.y, at.z) != type || !actor.equals(player.getReference())) return;
            var train = Train.find(world, pos, selected);
            if (train == null || CouplerTakeup.active(train)) {
                RailUse.report(player, selected, RailOrders.Result.BUSY);
                return;
            }
            train.derail();
            String item = Railways.track(selected.gauge()).get(selected.shape());
            if (!FallenFrame.remove(world, pos, selected)) {
                RailUse.report(player, selected, RailOrders.Result.DERAILED);
                return;
            }
            if (body.getGameMode() != GameMode.Creative) TrackLaying.refund(world, bag, item, 1, pos);
            player.sendMessage(Message.translation("kinetic.rail.broken_track"));
        });
    }

    private static void approve(BreakBlockEvent event, Consumer<BreakBlockEvent> permit) {
        var previous = APPROVING.get();
        APPROVING.set(event);
        try {
            permit.accept(event);
        } finally {
            if (previous == null) APPROVING.remove();
            else APPROVING.set(previous);
        }
    }

    static void request(World world, Ref<EntityStore> actor, long pos, Rail selected) {
        if (!near(actor, world, pos, selected)) return;
        var store = actor.getStore();
        var held = InventoryComponent.getItemInHand(store, actor);
        world.execute(() -> {
            if (!near(actor, world, pos, selected) || !Objects.equals(held, InventoryComponent.getItemInHand(store, actor))) return;
            var body = store.getComponent(actor, Player.getComponentType());
            var player = store.getComponent(actor, PlayerRef.getComponentType());
            if (body == null || player == null || !actor.equals(player.getReference())) return;
            var mode = body.getGameMode();
            var bag = InventoryComponent.getCombined(store, actor, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            if (bag == null) return;
            int count = remove(world, pos, held, mode == GameMode.Creative ? null : bag, event -> {
                store.invoke(actor, event);
                if (!near(actor, world, pos, selected) || body.getGameMode() != mode
                    || !Objects.equals(held, InventoryComponent.getItemInHand(store, actor))) event.setCancelled(true);
            });
            player.sendMessage(Message.translation(count > 0 ? "kinetic.track.recovered" : "kinetic.track.keepCurve")
                .param("count", count));
        });
    }

    private static boolean connected(World world, long pos, FlexSpan current, Direction exit) {
        long next = RailGrade.step(world, pos, exit);
        var other = Railways.at(world, next);
        if (other == null || other.flex() == null || other.post != 0 || current.crossing() || other.flex().crossing()
                || !RailGrade.joins(world, pos, exit, next)) return false;
        var entry = exit.opposite();
        return (other.flex().in() == entry || other.flex().out() == entry)
            && current.point(0, exit).equals(other.flex().point(0, entry), 1e-6);
    }

    private record Part(long pos, Rail source, BlockType type, RotationTuple rotation, FlexSpan span) {
        Vector3i target() { return new Vector3i(x(pos), y(pos), z(pos)); }

        boolean safe(World world) {
            var rules = world.getGameplayConfig().getWorldConfig();
            return source == Railways.at(world, pos) && !source.occupied() && source.post == 0 && span.equals(source.flex())
                && type == Blocks.type(world, x(pos), y(pos), z(pos))
                && rotation.equals(Blocks.rotation(world, x(pos), y(pos), z(pos)))
                && rules.isBlockGatheringAllowed() && rules.isBlockBreakingAllowed(type)
                && !RailSections.claimed(world, pos, null) && !TrackPath.reserved(world, pos, pos);
        }

        boolean restore(World world) {
            if (Blocks.type(world, x(pos), y(pos), z(pos)) != BlockType.EMPTY) return false;
            if (!Blocks.place(world, x(pos), y(pos), z(pos), type.getId(), rotation)) return false;
            var owner = Railways.at(world, pos);
            return owner != null && owner.setFlex(world, pos, span);
        }
    }

    /** A cancelled event, changed owner, unloaded neighbour or live reservation vetoes the entire edit. */
    public static int remove(World world, long start, @Nullable ItemStack tool, @Nullable ItemContainer refund,
                             Consumer<BreakBlockEvent> permit) {
        if (!world.isInThread()) return 0;
        var pending = new ArrayDeque<Long>();
        var seen = new LongOpenHashSet();
        var parts = new ArrayList<Part>();
        pending.add(start);
        while (!pending.isEmpty()) {
            long pos = pending.removeFirst();
            if (!seen.add(pos)) continue;
            var owner = Railways.at(world, pos);
            if (owner == null || owner.flex() == null || seen.size() > TrackRoute.LIMIT) return 0;
            var part = new Part(pos, owner, Blocks.type(world, x(pos), y(pos), z(pos)),
                Blocks.rotation(world, x(pos), y(pos), z(pos)), owner.flex());
            if (!part.safe(world)) return 0;
            parts.add(part);
            for (var exit : List.of(part.span.in(), part.span.out())) {
                if (RailGrade.pending(world, pos, exit)) return 0;
                if (connected(world, pos, part.span, exit)) pending.addLast(RailGrade.step(world, pos, exit));
            }
        }
        if (Railways.intersects(world, LongSet.of(), seen)) return 0;
        for (var part : parts) {
            var event = new BreakBlockEvent(world.getChunkStore(), tool, part.target(), part.type);
            approve(event, permit);
            if (event.isCancelled() || event.getBlockType() != part.type || !part.target().equals(event.getTargetBlock())
                || !Objects.equals(tool, event.getItemInHand())) return 0;
        }
        for (var part : parts) if (!part.safe(world)) return 0;
        if (Railways.intersects(world, LongSet.of(), seen)) return 0;
        var first = parts.getFirst();
        if (first.source.layered()) {
            int gauge = first.source.secondGauge();
            if (!first.source.undoLayer(world, start, first.span, first.span.original())) return 0;
            if (refund != null) TrackLaying.refund(world, refund, Railways.track(gauge).get(Rail.STRAIGHT), 1, start);
            return 1;
        }
        var removed = new ArrayList<Part>();
        boolean complete = false;
        try {
            for (var part : parts) {
                long pos = part.pos;
                if (!part.safe(world) || !Blocks.place(world, x(pos), y(pos), z(pos), "air", RotationTuple.NONE)) break;
                removed.add(part);
                RailBends.changed(world, pos);
            }
            complete = removed.size() == parts.size();
        } finally {
            if (!complete) for (var part : removed.reversed()) part.restore(world);
            int paid = 0;
            for (var part : removed) {
                long pos = part.pos;
                if (Blocks.type(world, x(pos), y(pos), z(pos)) == BlockType.EMPTY) paid++;
            }
            if (paid > 0 && refund != null) TrackLaying.refund(world, refund,
                Railways.track(first.source.gauge()).get(first.source.shape() == Rail.CROSSING ? Rail.CROSSING : Rail.STRAIGHT),
                paid, start);
        }
        return complete ? removed.size() : 0;
    }
}
