package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractWorldCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.PassengerMount;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** Each traveller brings a way home. No blocks or inventory are written into the destination. */
public final class RiftTransit implements Component<EntityStore> {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static ComponentType<EntityStore, RiftTransit> type;
    private static final class Route {
        static final BuilderCodec<Route> CODEC = BuilderCodec.builder(Route.class, Route::new)
            .append(new KeyedCodec<>("World", Codec.UUID_STRING), (r, v) -> r.home = v, r -> r.home).add()
            .append(new KeyedCodec<>("Name", Codec.STRING), (r, v) -> r.name = v, r -> r.name).add()
            .append(new KeyedCodec<>("Gate", Codec.LONG), (r, v) -> r.gate = v, r -> r.gate).add()
            .append(new KeyedCodec<>("Arrival", Codec.LONG), (r, v) -> r.arrival = v, r -> r.arrival).add()
            .build();
        UUID home;
        String name;
        long gate, arrival;
        // One-use handshake. A restored return marker cannot authorize a replacement gate.
        @Nullable UUID ticket;

        private Route() {}
        Route(World source, long gate, Vector3d at) {
            home = source.getWorldConfig().getUuid();
            name = source.getName();
            this.gate = gate;
            arrival = BlockPos.pack((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
        }
    }

    public static final BuilderCodec<RiftTransit> CODEC = BuilderCodec.builder(RiftTransit.class, RiftTransit::new)
        .append(new KeyedCodec<>("Thermal", Route.CODEC), (r, v) -> r.thermal = v, r -> r.thermal).add()
        .append(new KeyedCodec<>("Astral", Route.CODEC), (r, v) -> r.astral = v, r -> r.astral).add()
        .build();

    private Route thermal, astral;
    private Route armed;
    private long ready;

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerComponent(RiftTransit.class, "CircuitryRiftTrail", CODEC);
        plugin.getCommandRegistry().registerCommand(new Locate());
    }

    @Nullable public static RiftTransit of(Ref<EntityStore> ref) {
        return ref.getStore().getComponent(ref, type);
    }

    @Nullable public Long marker(World world) {
        var route = route(world);
        return route == null ? null : route.arrival;
    }

    @Nullable private Route route(World world) {
        var realm = RiftRealm.here(world);
        var route = realm == null ? null : realm == RiftRealm.ASTRAL ? astral : thermal;
        return route == null || route.home == null || route.name == null ? null : route;
    }

    @Override public RiftTransit clone() {
        var copy = new RiftTransit();
        copy.thermal = thermal;
        copy.astral = astral;
        return copy;
    }

    /** Players always take priority over unattended cargo. */
    static boolean contact(World world, long pos, FieldRift gate) {
        if (world.getPlayerRefs().isEmpty()) return false;
        boolean occupied = false;
        for (var ref : FieldRift.touching(world, pos)) {
            var player = ref.getStore().getComponent(ref, PlayerRef.getComponentType());
            if (player == null) continue;
            occupied = true;
            if (!ref.equals(ChargeStations.live(world, player)) || !available(ref)) continue;
            var trail = ref.getStore().ensureAndGetComponent(ref, type);
            var realm = RiftRealm.destination(gate.astral());
            var current = trail.route(world);
            boolean back = realm == RiftRealm.here(world) || current != null && realm.id.equals(current.home);
            if (back && current == null) continue;
            trail.cross(world, player, ref, pos, gate, back ? current : null, realm);
        }
        return occupied;
    }

    /** Confirm on the departure thread only after a real, successful arrival and a clear marker. */
    private static void confirm(World world, UUID traveller, Route route) {
        var ticket = route.ticket;
        var home = Universe.get().getWorld(route.home);
        if (ticket == null || home == null || !home.isAlive()) return;
        var destination = world.getWorldConfig().getUuid();
        long pos = route.gate, marker = route.arrival;
        home.execute(() -> {
            var gate = Accelerators.rift(home, pos);
            if (gate != null) gate.confirm(home, pos, traveller, ticket, destination, marker);
        });
    }

    static void returns(World world) {
        if (world.getTick() % 4 != 0 || RiftRealm.here(world) == null) return;
        for (var player : world.getPlayerRefs()) {
            var ref = ChargeStations.live(world, player);
            var trail = ref == null ? null : of(ref);
            if (trail == null || !available(ref)) continue;
            var route = trail.route(world);
            if (route == null) continue;
            var feet = FieldImpact.centre(route.arrival).sub(0, .5, 0);
            double distance = position(ref).distanceSquared(feet);
            if (distance >= 4 && trail.armed != route) {
                trail.armed = route;
                if (route.ticket != null) confirm(world, player.getUuid(), route);
            }
            if (distance < 64 * 64 && world.getTick() % 8 == 0) {
                var matrix = new Matrix4f().translation((float) feet.x, (float) feet.y + 1, (float) feet.z)
                    .scale(1.25f, 2f, .25f).get(new float[16]);
                player.getPacketHandler().writeNoCache(new DisplayDebug(DebugShape.Cube, matrix,
                    new Vector3f(.35f, .85f, 1), 10f / world.getTps(), (byte) DebugUtils.FLAG_NO_SOLID, null, 1f, null));
            }
            if (distance <= .85 * .85 && trail.armed == route) {
                trail.cross(world, player, ref, route.arrival, null, route, RiftRealm.here(world));
            }
        }
    }

    private static Vector3d position(Ref<EntityStore> ref) {
        return ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
    }

    public static boolean available(Ref<EntityStore> ref) {
        return available(ref, null);
    }

    /** A personal control page can keep its own window open while rechecking movement and world state. */
    public static boolean available(Ref<EntityStore> ref, @Nullable CustomUIPage allowed) {
        var store = ref.getStore();
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        var states = Pushing.states(store, ref);
        var player = store.getComponent(ref, Player.getComponentType());
        return body != null && !body.isSectionLoadPending() && body.getPosition().isFinite()
            && player != null && player.getMountEntityId() <= 0
            && (player.getPageManager().getCustomPage() == null || player.getPageManager().getCustomPage() == allowed)
            && player.getWindowManager().getWindows().isEmpty()
            && (states == null || !(states.mounting || states.passenger || states.sleeping || states.sitting
                || states.climbing || states.mantling || states.gliding))
            && (MountPlugin.getInstance() == null || MountedComponent.getComponentType() == null
                || store.getComponent(ref, MountedComponent.getComponentType()) == null)
            && !PassengerMount.interrupted(ref);
    }

    private record Landing(World target, Vector3d at) {}

    private void cross(World source, PlayerRef player, Ref<EntityStore> ref, long pos, @Nullable FieldRift gate,
                       @Nullable Route back, RiftRealm realm) {
        if (ready != 0 && System.nanoTime() - ready < 0) return;
        long ticket = ready = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
        var shape = RiftLanding.traveller(ref);
        var id = player.getUuid();
        var access = new RiftLanding.Access(id);
        if (!access.use(source, pos) || !ref.equals(ChargeStations.live(source, player)) || !available(ref)
                || gate != null && (!gate.enabled(source, pos) || gate.local())) {
            ready = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            return;
        }
        var world = back == null ? realm.enter(source.getWorldConfig().getSeed()) : RiftRealm.home(back.home, back.name);
        if (!world.isDone()) player.sendMessage(Message.raw("Opening " + (back == null ? realm.title : back.name) + ". Stay in the rift."));
        world.thenCompose(target -> {
            if (target == null || target == source || !target.isAlive()) return CompletableFuture.<Landing>completedFuture(null);
            return CompletableFuture.completedFuture(target).thenComposeAsync(w -> back == null
                ? shape.arrive(w, pos, realm) : shape.home(w, back.gate, id), target)
                .thenApplyAsync(at -> at == null || !shape.approve(target, at, access)
                    ? null : new Landing(target, at), target);
        }).whenCompleteAsync((landing, error) -> {
            if (ready != ticket) return;
            ready = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            if (!ref.equals(ChargeStations.live(source, player)) || of(ref) != this || !available(ref)
                    || !shape.equals(RiftLanding.traveller(ref)) || back != null && route(source) != back
                    || !access.permitted(source, pos) || gate != null && (!gate.enabled(source, pos) || gate.local())
                    || position(ref).distanceSquared(FieldImpact.centre(pos)) > (gate == null ? 9 : 2)) return;
            if (error != null || landing == null || !landing.at.isFinite() || !landing.target.isAlive()
                    || Universe.get().getWorld(landing.target.getWorldConfig().getUuid()) != landing.target) {
                if (error != null) LOGGER.atWarning().withCause(error).log("Could not open field rift at %s", BlockPos.toString(pos));
                player.sendMessage(Message.raw("The rift has no safe landing. Check the far side and its signal."));
                ready = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                return;
            }
            if (back == null) {
                var route = new Route(source, pos, landing.at);
                if (gate != null) route.ticket = gate.depart(id);
                if (realm == RiftRealm.ASTRAL) astral = route;
                else thermal = route;
                player.sendMessage(Message.raw(realm.title + " · Step away two blocks and re-enter the blue marker to return. "
                    + "Use /fieldrift to find it at " + BlockPos.toString(route.arrival) + "."
                    + (route.ticket == null ? "" : " Stepping clear also enables cargo while both ends are loaded.")));
            }
            armed = null;
            var store = ref.getStore();
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(landing.target, landing.at, body.getRotation()));
        }, source);
    }

    private static final class Locate extends AbstractWorldCommand {
        Locate() {
            super("fieldrift", "Find your return marker, or use it from within three blocks.");
            requireNoPermission();
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            if (!context.isPlayer()) return;
            var ref = context.senderAsPlayerRef();
            world.execute(() -> {
                if (ref == null || !ref.isValid() || ref.getStore() != store) return;
                var player = store.getComponent(ref, PlayerRef.getComponentType());
                if (player == null || !ref.equals(ChargeStations.live(world, player))) return;
                var trail = of(ref);
                var route = trail == null ? null : trail.route(world);
                if (route == null) player.sendMessage(Message.raw("You have no return marker here."));
                else if (available(ref) && position(ref).distanceSquared(FieldImpact.centre(route.arrival)) <= 9) {
                    trail.cross(world, player, ref, route.arrival, null, route, RiftRealm.here(world));
                } else player.sendMessage(Message.raw("Return marker · " + BlockPos.toString(route.arrival)));
            });
        }
    }
}
