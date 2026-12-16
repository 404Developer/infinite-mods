package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.CancelParticleSystems;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** One temporary starting rail per player. A second click is rechecked outside the placement event. */
public final class TrackBuilder implements Resource<EntityStore> {
    private static final String OUTLINE = "Kinetic_Blueprint_Outline";
    private static final String BLOCKED = "Infinite_Outline_In_The_Way";
    private static final int REACH = 12;
    private static ResourceType<EntityStore, TrackBuilder> type;
    private final Map<PlayerRef, Selection> choices = new HashMap<>();

    public static void start(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(TrackBuilder.class, TrackBuilder::new);
        plugin.getEntityStoreRegistry().registerSystem(new Placement());
        WorldTicks.register(world -> world.getEntityStore().getStore().getResource(type).tick(world));
    }

    @Override public TrackBuilder clone() { return new TrackBuilder(); }

    /** Only a straight rail can start a line. Fittings and curved track keep their normal use. */
    static int heldGauge(@Nullable ItemStack stack) {
        if (!ItemStack.isEmpty(stack)) {
            for (int gauge = 0; gauge < TRACKS.size(); gauge++) {
                if (track(gauge).get(Rail.STRAIGHT).equals(stack.getItemId())) return gauge;
            }
        }
        return -1;
    }

    private static void tell(PlayerRef player, String key, long pos, int count) {
        player.sendMessage(Message.translation("kinetic.track." + key)
            .param("pos", BlockPos.toString(pos)).param("count", count));
    }

    /** F on a track, after RailUse has checked the player's reach and actual hand. */
    static boolean use(World world, PlayerRef player, long pos, @Nullable ItemStack actual, boolean crouch) {
        int gauge = heldGauge(actual);
        if (gauge < 0) return false;
        var state = world.getEntityStore().getStore().getResource(type);
        Selection selected = state.choices.get(player);
        if (crouch || selected != null && selected.start == pos) {
            state.forget(player);
            tell(player, "cancel", pos, 0);
            return true;
        }
        var ref = player.getReference();
        Rail rail = at(world, pos);
        if (ref == null || !ref.isValid() || rail == null) return true;
        if (rail.gauge() != gauge || selected != null && selected.gauge != gauge) {
            tell(player, "gauge", pos, 0);
        } else if (selected == null) {
            var first = new Selection(world, ref, pos, rail);
            state.choices.put(player, first);
            tell(player, "first", pos, 0);
        } else if (selected.pending == null) {
            selected.pending = new Target(pos, rail);
        }
        return true;
    }

    private record Target(long pos, @Nullable Rail rail) {}

    /** Only intercept an ordinary placement after this player has deliberately selected an anchor. */
    private static final class Placement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placement() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
            var player = chunk.getComponent(index, PlayerRef.getComponentType());
            var state = store.getResource(type);
            var selected = state.choices.get(player);
            var dest = event.getTargetBlock();
            if (selected == null || selected.building || dest == null || !selected.ref.equals(chunk.getReferenceTo(index))
                    || selected.gauge != heldGauge(event.getItemInHand()) || !selected.holding()) return;
            var motion = chunk.getComponent(index, MovementStatesComponent.getComponentType());
            if (motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching) {
                state.forget(player);
                tell(player, "cancel", selected.start, 0);
                return;
            }
            var world = store.getExternalData().getWorld();
            event.setCancelled(true);
            long pos = pack(dest.x, dest.y, dest.z);
            if (dest.y < 0 || x(pos) != dest.x || y(pos) != dest.y || z(pos) != dest.z) return;
            Blocks.resend(world, dest.x, dest.y, dest.z);
            if (selected.pending == null) selected.pending = new Target(pos, null);
        }
    }

    private void forget(PlayerRef player) {
        Selection selected = choices.remove(player);
        if (selected != null) selected.hide(player);
    }

    private void tick(World world) {
        if (choices.isEmpty()) return;
        for (var player : List.copyOf(choices.keySet())) {
            var selected = choices.get(player);
            if (selected == null) continue;
            if (!selected.present(world, player)) {
                choices.remove(player);
            } else if (world.getTick() >= selected.expires || !selected.anchored(world)) {
                forget(player);
                tell(player, "expired", selected.start, 0);
            } else if (!selected.holding()) {
                forget(player);
            } else if (selected.pending != null) {
                selected.hide(player);
                var target = selected.pending;
                selected.pending = null;
                selected.building = true;
                try {
                    var result = selected.build(world, player, target);
                    tell(player, result.status(), result.point(), result.count());
                    if (result.status().equals("built") || result.status().equals("joined")) {
                        forget(player);
                        sound(world, target.pos, "Switch");
                    }
                } finally {
                    selected.building = false;
                }
            } else if (world.getTick() >= selected.nextAim) {
                selected.nextAim = world.getTick() + Math.max(1, world.getTps() / 4);
                selected.show(world, player);
            }
        }
    }

    private static final class Selection {
        final Ref<EntityStore> ref;
        final long start;
        final Rail origin;
        final int rotation;
        final int gauge;
        final long expires;
        @Nullable Target pending;
        boolean building, visible;
        long nextAim, refresh, last;

        Selection(World world, Ref<EntityStore> ref, long start, Rail origin) {
            this.ref = ref;
            this.start = start;
            this.origin = origin;
            this.rotation = Blocks.rotation(world, x(start), y(start), z(start)).index();
            this.gauge = origin.gauge();
            this.expires = world.getTick() + 90L * world.getTps();
        }

        boolean present(World world, PlayerRef player) {
            var store = world.getEntityStore().getStore();
            return ref.isValid() && ref.equals(player.getReference()) && ref.getStore() == store
                && store.getComponent(ref, PlayerRef.getComponentType()) == player
                && store.getComponent(ref, DeathComponent.getComponentType()) == null;
        }

        boolean holding() {
            return gauge == heldGauge(InventoryComponent.getItemInHand(ref.getStore(), ref));
        }

        boolean anchored(World world) {
            return at(world, start) == origin && origin.gauge() == gauge
                && rotation == Blocks.rotation(world, x(start), y(start), z(start)).index();
        }

        boolean near(long pos) {
            var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            return transform != null && transform.getPosition().distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5)
                <= REACH * REACH;
        }

        TrackLaying.Report build(World world, PlayerRef player, Target target) {
            var store = ref.getStore();
            var body = store.getComponent(ref, Player.getComponentType());
            var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            if (body == null || hotbar == null || !near(target.pos) || at(world, target.pos) != target.rail) {
                return new TrackLaying.Report("changed", 0, target.pos);
            }
            var mode = body.getGameMode();
            var slot = hotbar.getActiveSlot();
            var stock = InventoryComponent.getCombined(store, ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            if (stock == null || slot < 0) return new TrackLaying.Report("changed", 0, target.pos);
            return TrackLaying.lay(world, start, target.pos, target.rail == null, gauge,
                mode == GameMode.Creative ? null : stock, event -> {
                    LiveMirror.generated(ref, event);
                    if (!present(world, player) || !holding()) event.setCancelled(true);
                }, () -> present(world, player) && anchored(world) && near(target.pos)
                    && store.getResource(type).choices.get(player) == this
                    && (target.rail == null || at(world, target.pos) == target.rail)
                    && store.getComponent(ref, Player.getComponentType()) == body && body.getGameMode() == mode
                    && store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == hotbar
                    && hotbar.getActiveSlot() == slot);
        }

        void show(World world, PlayerRef viewer) {
            var store = ref.getStore();
            var head = store.getComponent(ref, HeadRotation.getComponentType());
            var eye = BlockHit.eye(store, ref);
            var hit = head == null || eye == null ? null
                : WorkshopAim.trace(world, eye, new Vector3d(head.getDirection()), WorkshopAim.REACH);
            long end = hit == null ? start : Blocks.origin(world, hit.x, hit.y, hit.z);
            boolean extend = hit != null && at(world, end) == null;
            if (extend) end = offset(pack(hit.x, hit.y, hit.z), BlockHit.of(world, store, ref, hit).face());
            if (visible && last == end && world.getTick() < refresh) return;
            if (last != end) hide(viewer);
            last = end;
            visible = true;
            refresh = world.getTick() + world.getTps();
            mark(start, true);
            if (end == start) return;
            var plan = TrackLaying.route(world, start, end, extend, gauge);
            if (plan.problem() != null) {
                mark(end, false);
                return;
            }
            if (!extend) mark(end, true);
            int size = plan.cells().size();
            int stride = Math.max(1, Math.ceilDiv(size, 24));
            for (int i = 0; i < size; i++) {
                var cell = plan.cells().get(i);
                // Always show a mismatched rail, even between the sampled markers on a long line.
                if (!TrackLaying.available(world, cell)) {
                    mark(cell.pos(), false);
                    break;
                }
                Rail rail = at(world, cell.pos());
                if (rail != null && rail.gauge() != gauge) {
                    mark(cell.pos(), false);
                    break;
                }
                if (i % stride != 0 && !cell.curve() && i != size - 1) continue;
                boolean clear = rail != null ? TrackLaying.matches(world, cell, rail)
                    : TrackLaying.clear(world, cell.pos(), cell.uphill() != null);
                mark(cell.pos(), clear);
            }
        }

        private void mark(long pos, boolean clear) {
            var at = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5);
            ParticleUtil.spawnParticleEffect(clear ? OUTLINE : BLOCKED, at, List.of(ref), ref.getStore());
        }

        void hide(PlayerRef viewer) {
            if (!visible) return;
            visible = false;
            // A return bend can reach two cells beyond the selected rectangle.
            viewer.getPacketHandler().writeNoCache(new CancelParticleSystems(
                new Position(Math.min(x(start), x(last)) - 2, Math.min(y(start), y(last)), Math.min(z(start), z(last)) - 2),
                new Position(Math.max(x(start), x(last)) + 3, Math.max(y(start), y(last)) + 2, Math.max(z(start), z(last)) + 3),
                new String[]{OUTLINE, BLOCKED}, true));
        }
    }
}
