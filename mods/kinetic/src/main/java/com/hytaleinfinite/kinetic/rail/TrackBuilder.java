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
import com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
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
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** One temporary starting rail per player. A second click is rechecked outside the placement event. */
public final class TrackBuilder implements Resource<EntityStore> {
    private static final String OUTLINE = "Kinetic_Blueprint_Outline";
    private static final String BLOCKED = "Infinite_Outline_In_The_Way";
    private static final String STRAND = "Kinetic_Glue_Select_Z";
    private static final int REACH = 12;
    private static ResourceType<EntityStore, TrackBuilder> type;
    private final Map<PlayerRef, StationAssembly> works = new HashMap<>();

    static boolean markStation(World world, PlayerRef player, long pos, Rail rail) {
        var state = world.getEntityStore().getStore().getResource(type);
        var before = state.works.remove(player);
        if (before != null && before.includes(world, player, pos)) return false;
        var mark = new StationAssembly(world, pos, rail);
        if (!mark.tick(world, player)) return false;
        state.works.put(player, mark);
        return true;
    }

    static void rememberBogie(World world, PlayerRef player, long pos, Rail rail) {
        var mark = world.getEntityStore().getStore().getResource(type).works.get(player);
        if (mark != null) mark.remember(world, player, pos, rail);
    }

    static List<Train.Car> project(World world, PlayerRef player, long pos) {
        var mark = world.getEntityStore().getStore().getResource(type).works.get(player);
        return mark == null ? List.of() : mark.project(world, player, pos);
    }

    static boolean marked(World world, PlayerRef player, long pos) {
        var mark = world.getEntityStore().getStore().getResource(type).works.get(player);
        return mark != null && mark.includes(world, player, pos);
    }

    static boolean selected(World world, long pos) {
        var state = world.getEntityStore().getStore().getResource(type);
        for (var entry : state.works.entrySet()) {
            if (entry.getValue().includes(world, entry.getKey(), pos)) return true;
        }
        for (var sample : state.materials.values()) if (sample.pos == pos && world.getTick() < sample.until) return true;
        for (var angle : state.diagonals.values()) if (angle.pos == pos && world.getTick() < angle.until) return true;
        for (var choice : state.choices.values()) {
            if ((choice.start == pos || choice.pending != null && choice.pending.pos == pos)
                    && world.getTick() < choice.expires && choice.anchored(world)) return true;
        }
        return false;
    }

    private final Map<PlayerRef, Selection> choices = new HashMap<>();
    private record Sample(long pos, String id, long until) {}
    private final Map<PlayerRef, Sample> materials = new HashMap<>();
    private record Diagonal(long pos, long until) {}
    private final Map<PlayerRef, Diagonal> diagonals = new HashMap<>();

    @Nullable
    private static String utility(Ref<EntityStore> ref) {
        var hand = ref.getStore().getComponent(ref, InventoryComponent.Utility.getComponentType());
        if (hand == null || hand.getActiveSlot() < 0 || hand.getActiveSlot() >= hand.getInventory().getCapacity()) return null;
        return TrackPaving.material(hand.getInventory().getItemStack(hand.getActiveSlot()));
    }

    @SuppressWarnings("unchecked")
    private static com.hypixel.hytale.server.core.inventory.container.ItemContainer supplies(Ref<EntityStore> ref) {
        return InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.Storage.getComponentType(),
            InventoryComponent.Hotbar.getComponentType(), InventoryComponent.Backpack.getComponentType(),
            InventoryComponent.Utility.getComponentType());
    }

    public static void start(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(TrackBuilder.class, TrackBuilder::new);
        plugin.getEntityStoreRegistry().registerSystem(new Placement());
        plugin.getEntityStoreRegistry().registerSystem(new CurveRecovery());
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
    public static boolean use(World world, PlayerRef player, long pos, @Nullable ItemStack actual, boolean crouch) {
        int gauge = heldGauge(actual);
        if (!world.isInThread()) return false;
        var state = world.getEntityStore().getStore().getResource(type);
        if (gauge < 0) {
            var rail = at(world, pos);
            if (crouch && rail != null && rail.kind() == Rail.CROSSING
                    && !ItemStack.isEmpty(actual) && "Kinetic_Paper".equals(actual.getItemId())) {
                int layout = RailOrders.alignCrossing(world, pos);
                if (layout >= 0) state.forget(player);
                tell(player, layout < 0 ? "crossBusy" : "cross" + layout, pos, 0);
                return true;
            }
            if (!crouch || rail == null || rail.occupied() || rail.kind() != Rail.STRAIGHT
                    || rail.flex() != null && !AngledTrack.angled(rail)) return false;
            if (!ItemStack.isEmpty(actual) && "Kinetic_Paper".equals(actual.getItemId())) {
                var old = state.diagonals.remove(player);
                boolean clear = old != null && old.pos == pos;
                if (!clear) state.diagonals.put(player, new Diagonal(pos, world.getTick() + 90L * world.getTps()));
                state.forget(player);
                tell(player, clear ? "normal" : "angle", pos, 0);
                return true;
            }
            var sample = TrackPaving.material(actual);
            if (sample == null) return false;
            var old = state.materials.remove(player);
            boolean remove = old != null && old.pos == pos && old.id.equals(sample);
            if (!remove) state.materials.put(player, new Sample(pos, sample, world.getTick() + 90L * world.getTps()));
            state.forget(player);
            tell(player, remove ? "bare" : "bed", pos, 0);
            return true;
        }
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
        } else if (rail.flex() != null && !AngledTrack.angled(rail)) {
            tell(player, "align", pos, 0);
        } else if (selected == null) {
            var sample = state.materials.get(player);
            String road = sample != null && sample.pos == pos && world.getTick() < sample.until ? sample.id : utility(ref);
            var angle = state.diagonals.get(player);
            boolean diagonal = angle != null && angle.pos == pos && world.getTick() < angle.until;
            var first = new Selection(world, ref, pos, rail, road, diagonal);
            if (!first.present(world, player) || !first.near(pos) || !first.holding()) return true;
            state.materials.remove(player);
            state.diagonals.remove(player);
            state.choices.put(player, first);
            tell(player, AngledTrack.angled(rail) ? "extendAngle" : diagonal ? "angled" : "first", pos, 0);
        } else if (selected.pending == null) {
            selected.pending = new Target(pos, rail, selected.sprinting());
        }
        return true;
    }

    private record Target(long pos, @Nullable Rail rail, boolean sweeping) {}

    /** Check ordinary placements too. A bed can reach well past its owning block. */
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
            var item = event.getItemInHand();
            // Generated permission events describe the routing blocks. Their real, curved beds
            // are checked together by TrackLaying before dispatch and again before writing.
            if (dest == null || ItemStack.isEmpty(item) || NativeRail.fitting(event)
                    || selected != null && selected.approving == event) return;
            var world = store.getExternalData().getWorld();
            long pos = pack(dest.x, dest.y, dest.z);
            if (!TrackBeds.isTrack(item.getItemId())) return;
            boolean valid = dest.y >= 0 && x(pos) == dest.x && y(pos) == dest.y && z(pos) == dest.z;
            int gauge = heldGauge(item);
            var ref = chunk.getReferenceTo(index);
            // A permission probe must never extend a real player's selected line or fit a
            // clamp on their behalf. Still check the requested bed and its rotation below.
            boolean direct = !LiveMirror.generating(store) && !KineticPlacement.planned(event);
            boolean manual = gauge >= 0 && direct;
            boolean extend = manual && selected != null && !selected.building && selected.ref.equals(ref)
                && selected.gauge == gauge && selected.holding();

            // Right-clicking a rail top normally requests a block in the air above it.
            // Select the actual rail instead. Keep building deferred to the same tick path as F.
            var motion = chunk.getComponent(index, MovementStatesComponent.getComponentType());
            boolean crouch = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
            if (valid && crouch && direct && NativeRail.assembler(item.getItemId()) >= 0
                && NativeRail.request(world, ref, player, pos, item)) {
                event.setCancelled(true);
                Blocks.resend(world, dest.x, dest.y, dest.z);
                return;
            }
            if (valid && manual && !crouch && dest.y > 0 && (selected == null || extend)) {
                long below = offset(pos, Direction.DOWN);
                if (at(world, below) != null && gauge == heldGauge(InventoryComponent.getItemInHand(store, ref))) {
                    event.setCancelled(true);
                    Blocks.resend(world, dest.x, dest.y, dest.z);
                    if (selected == null || selected.start != below) use(world, player, below, item, false);
                    return;
                }
            }
            if (valid && !extend && TrackBeds.canPlace(world, pos, item.getItemId(), event.getRotation())) return;
            event.setCancelled(true);
            if (!valid) return;
            Blocks.resend(world, dest.x, dest.y, dest.z);
            if (!extend) {
                tell(player, "blocked", pos, 0);
                return;
            }
            if (crouch) {
                state.forget(player);
                tell(player, "cancel", selected.start, 0);
                return;
            }
            if (selected.pending == null) selected.pending = new Target(pos, null, selected.sprinting());
        }
    }

    private void forget(PlayerRef player) {
        Selection selected = choices.remove(player);
        if (selected != null) selected.hide(player);
    }

    private void tick(World world) {
        if (!works.isEmpty()) works.entrySet().removeIf(entry -> !entry.getValue().tick(world, entry.getKey()));
        if (!diagonals.isEmpty()) diagonals.entrySet().removeIf(entry ->
            !entry.getKey().isValid() || world.getTick() >= entry.getValue().until);
        if (!materials.isEmpty()) materials.entrySet().removeIf(entry ->
            !entry.getKey().isValid() || world.getTick() >= entry.getValue().until);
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
                    selected.drawing = null;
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
        @Nullable final FlexSpan selectedSpan;
        final int rotation;
        final int gauge;
        @Nullable final String road;
        final boolean diagonal;

        TrackLaying.Shape shape(boolean sprint) {
            return diagonal ? TrackLaying.Shape.DIAGONAL : TrackLaying.Shape.turn(sprint);
        }
        int lastPaving = -1;
        final long expires;
        @Nullable Target pending;
        @Nullable PlaceBlockEvent approving;
        boolean building, visible, extending, sweeping;

        boolean sprinting() {
            var movement = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
            return movement != null && movement.getMovementStates() != null && movement.getMovementStates().sprinting;
        }
        long nextAim, refresh, last;
        @Nullable TrackLaying.Drawing drawing;
        long nextPrice;
        int lastCost;
        String lastHint = "";

        Selection(World world, Ref<EntityStore> ref, long start, Rail origin, @Nullable String road, boolean diagonal) {
            this.diagonal = diagonal;
            this.road = road;
            this.ref = ref;
            this.start = start;
            this.origin = origin;
            this.selectedSpan = origin.flex();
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
            return at(world, start) == origin && origin.gauge() == gauge && origin.flex() == selectedSpan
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
            var stock = supplies(ref);
            if (stock == null || slot < 0) return new TrackLaying.Report("changed", 0, target.pos);
            return TrackLaying.lay(world, start, target.pos, target.rail == null, gauge,
                mode == GameMode.Creative ? null : stock, shape(target.sweeping), road,
                sweeping == target.sweeping && last == target.pos && extending == (target.rail == null) ? drawing : null, event -> {
                    var at = event.getTargetBlock();
                    var old = Blocks.type(world, at.x, at.y, at.z);
                    if (old != BlockType.EMPTY) {
                        var tool = InventoryComponent.getItemInHand(store, ref);
                        var clear = new BreakBlockEvent(world.getChunkStore(), tool, new Vector3i(at), old);
                        store.invoke(ref, clear);
                        if (clear.isCancelled() || !at.equals(clear.getTargetBlock()) || old != clear.getBlockType()
                            || !present(world, player) || !holding()) {
                            event.setCancelled(true);
                            return;
                        }
                    }
                    approving = event;
                    try {
                        LiveMirror.generated(ref, event);
                    } finally {
                        approving = null;
                    }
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
            boolean sprint = sprinting();
            if (visible && last == end && extending == extend && sprint == sweeping && world.getTick() < refresh) {
                showPrice(world, viewer);
                return;
            }
            if (last != end || extending != extend || sprint != sweeping) hide(viewer);
            sweeping = sprint;
            last = end;
            extending = extend;
            visible = true;
            refresh = world.getTick() + world.getTps();
            drawing = null;
            mark(start, true);
            if (end == start) return;

            var body = store.getComponent(ref, Player.getComponentType());
            var stock = body == null || body.getGameMode() == GameMode.Creative ? null
                : supplies(ref);
            drawing = TrackLaying.draw(world, start, end, extend, gauge, stock, shape(sweeping), road);
            var plan = drawing.route();
            var quote = drawing.quote();
            boolean blocked = quote.count() == 0 && !quote.status().equals("joined");
            if (blocked) mark(quote.point(), false);
            if (plan.problem() != null) return;
            if (!blocked || quote.point() != end) mark(end, true);

            // Keep both running heads on the actual curve. Only fixed track uses cell outlines.
            int stride = Math.max(1, Math.ceilDiv(plan.cells().size(), 24));
            for (int i = 0; i < plan.cells().size(); i++) {
                var cell = plan.cells().get(i);
                if (blocked && cell.pos() == quote.point()) continue;
                var span = plan.spans().get(cell.pos());
                if (span != null) {
                    if (eye.distanceSquared(x(cell.pos()) + .5, y(cell.pos()) + .5, z(cell.pos()) + .5) < 40 * 40) {
                        draw(viewer, span);
                    }
                } else if (cell.pos() != end && (i % stride == 0 || cell.curve())) {
                    mark(cell.pos(), true);
                }
            }
        }

        /** Wait for a steady aim. A changing price updates privately without filling the chat. */
        private void showPrice(World world, PlayerRef viewer) {
            if (drawing == null || drawing.quote().count() == 0 || world.getTick() < nextPrice) return;
            var quote = drawing.quote();
            var body = ref.getStore().getComponent(ref, Player.getComponentType());
            if (body == null) return;
            String hint = body.getGameMode() == GameMode.Creative ? "free"
                : quote.status().equals("stock") ? "short" : "ready";
            if ("paving".equals(quote.status())) hint = "shortBed";
            int paving = drawing.bed().cost();
            if (quote.count() == lastCost && hint.equals(lastHint) && lastPaving == paving) return;
            lastPaving = paving;
            lastCost = quote.count();
            lastHint = hint;
            nextPrice = world.getTick() + world.getTps();
            var title = Message.translation(road == null ? "kinetic.track.preview" : "kinetic.track.previewBed")
                .param("count", lastCost).param("paving", paving);
            var detail = Message.translation("kinetic.track." + hint);
            var rail = new ItemStack(track(gauge).get(Rail.STRAIGHT), 1);
            NotificationUtil.sendNotification(viewer.getPacketHandler(), title, detail, rail.toPacket());
        }

        private void draw(PlayerRef viewer, FlexSpan span) {
            double offset = TrackLaying.halfGauge(gauge);
            WagonPose a = span.sample(0), b = span.sample(.5), c = span.sample(1);
            // The cross-tie makes the track bed width visible before the player commits.
            double tie = TrackFootprint.halfWidth(gauge);
            line(viewer, head(b, -tie), head(b, tie));
            for (int side = -1; side <= 1; side += 2) {
                Vector3d middle = head(b, side * offset);
                line(viewer, head(a, side * offset), middle);
                line(viewer, middle, head(c, side * offset));
            }
        }

        private static Vector3d head(WagonPose pose, double offset) {
            return pose.center(offset, 4 / 32.0 - .5, 0, Direction.NORTH);
        }

        private static void line(PlayerRef viewer, Vector3d a, Vector3d b) {
            double dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
            var turn = new com.hypixel.hytale.protocol.Direction();
            turn.yaw = (float) Math.atan2(-dx, -dz);
            turn.pitch = (float) Math.atan2(dy, Math.hypot(dx, dz));
            var at = new Position(a.x + dx * .5, a.y + dy * .5, a.z + dz * .5);
            viewer.getPacketHandler().writeNoCache(new SpawnParticleSystem(
                STRAND, null, at, turn, (float) a.distance(b), null, 1.25f));
        }

        private void mark(long pos, boolean clear) {
            var at = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5);
            ParticleUtil.spawnParticleEffect(clear ? OUTLINE : BLOCKED, at, List.of(ref), ref.getStore());
        }

        void hide(PlayerRef viewer) {
            if (!visible) return;
            visible = false;
            // A return can reach well beyond the rectangle between the selected ends.
            int x0 = Math.min(x(start), x(last)), x1 = Math.max(x(start), x(last));
            int z0 = Math.min(z(start), z(last)), z1 = Math.max(z(start), z(last));
            if (drawing != null) {
                for (var cell : drawing.route().cells()) {
                    x0 = Math.min(x0, x(cell.pos()));
                    x1 = Math.max(x1, x(cell.pos()));
                    z0 = Math.min(z0, z(cell.pos()));
                    z1 = Math.max(z1, z(cell.pos()));
                }
            }
            viewer.getPacketHandler().writeNoCache(new CancelParticleSystems(
                new Position(x0 - 2, Math.min(y(start), y(last)) - 1, z0 - 2),
                new Position(x1 + 3, Math.max(y(start), y(last)) + 2, z1 + 3),
                new String[]{OUTLINE, BLOCKED, STRAND}, true));
        }
    }
}
