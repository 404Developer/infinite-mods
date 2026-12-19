package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryActiveSlotRequestEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A verified press on a physical brake enables an optional, single-driver keyboard session. */
final class CabKeys {
    private static final String PREFIX = "Kinetic_Drive_";
    private static final int STEPS = 18;
    private enum Key { Toggle, Ahead, Reverse, Raise, Reduce, Horn, Left, Right, Dock, Pass }
    private final Map<Ref<EntityStore>, Driver> people = new HashMap<>();
    private final Map<Wagon, Driver> owners = new IdentityHashMap<>();

    static void setup(JavaPlugin plugin) {
        var events = plugin.getEventRegistry();
        events.registerGlobal(PlayerInputActionEvent.Started.class, CabKeys::input);
        events.registerGlobal(PlayerInputActionEvent.Completed.class, CabKeys::input);
        events.registerGlobal(PlayerInputActionEvent.Canceled.class, CabKeys::input);
        plugin.getEntityStoreRegistry().registerSystem(new Wheel());
    }

    private static void input(PlayerInputActionEvent event) {
        var action = event.getActionId();
        if (action == null || !action.startsWith(PREFIX)) return;
        var ref = event.getPlayerRef();
        if (ref == null || !ref.isValid()) return;
        var world = ref.getStore().getExternalData().getWorld();
        var trigger = event.getTrigger();
        for (var key : Key.values()) {
            if (!(PREFIX + key).equals(action)) continue;
            Runnable apply = () -> {
                if (!ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return;
                var driver = RailRiders.of(world).keys.people.get(ref);
                if (driver != null) driver.key(key, trigger);
            };
            if (world.isInThread()) apply.run();
            else world.execute(apply);
            return;
        }
    }

    /** The client reports wheel ticks as adjacent hotbar requests, including wraparound. */
    private static final class Wheel extends EntityEventSystem<EntityStore, InventoryActiveSlotRequestEvent> {
        Wheel() { super(InventoryActiveSlotRequestEvent.class); }
        @Override public Query<EntityStore> getQuery() { return InventoryComponent.Hotbar.getComponentType(); }
        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InventoryActiveSlotRequestEvent event) {
            if (event.isCancelled() || !event.isClientRequest()
                || event.getInventorySectionId() != InventoryComponent.HOTBAR_SECTION_ID) return;
            var driver = RailRiders.of(store.getExternalData().getWorld()).keys.people.get(chunk.getReferenceTo(index));
            if (driver == null || !driver.active || driver.quit) return;
            var bar = chunk.getComponent(index, InventoryComponent.Hotbar.getComponentType());
            int before = event.getPreviousSlot(), after = event.getNewSlot(), size = bar.getInventory().getCapacity();
            if (before < 0 || before >= size || after < 0 || after >= size || before != bar.getActiveSlot()) return;
            int delta = Math.floorMod(after - before, size);
            if (delta != 1 && delta != size - 1) return;
            event.setCancelled(true);
            driver.adjust(delta == 1 ? -1 : 1);
        }
    }

    void brake(World world, @Nullable Ref<EntityStore> actor, Train train, Wagon wagon, RailSeat board) {
        var previous = owners.get(wagon);
        if (previous != null) previous.leave();
        if (actor == null) return;
        var own = people.get(actor);
        if (own != null && own != previous) own.leave();
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        if (player != null) {
            people.put(actor, new Driver(world, actor, player, train, wagon, board));
            player.sendMessage(Message.translation("kinetic.rail.keysReady"));
        }
    }

    boolean pass(Wagon wagon) {
        var driver = owners.get(wagon);
        return driver != null && driver.held(Key.Pass);
    }

    int steer(Wagon wagon) {
        var driver = owners.get(wagon);
        return driver == null ? 0 : driver.steer();
    }

    boolean stopping(Wagon wagon, long pos) {
        var driver = owners.get(wagon);
        return driver != null && driver.dock && (driver.departed || driver.origin != pos);
    }

    /** Reaching a station consumes the order, even when the operator is still holding Ahead. */
    boolean dock(Train train) {
        var head = train.head();
        if (!stopping(head.wagon(), head.pos())) return false;
        var driver = owners.get(head.wagon());
        driver.dock = false;
        driver.direction = 0;
        driver.down &= ~(1 << Key.Ahead.ordinal() | 1 << Key.Reverse.ordinal());
        RailRiders.of(train.world()).drive(train, driver.wagon, driver.board, 0);
        Railways.sound(train.world(), head.pos(), "Brake");
        return true;
    }

    boolean busy(Wagon wagon) { return owners.containsKey(wagon); }
    int throttle(Wagon wagon) {
        var driver = owners.get(wagon);
        return driver == null ? 0 : driver.step;
    }

    void tick() {
        if (people.isEmpty()) return;
        for (var driver : List.copyOf(people.values())) {
            if (!driver.tick()) driver.leave();
        }
    }

    private final class Driver {
        final World world;
        final Ref<EntityStore> actor;
        final PlayerRef player;
        final Wagon wagon;
        final RailSeat board;
        final List<Wagon> cars;
        final long deadline;
        long refresh;
        final RailRide ride;
        int down, direction, step = STEPS / 2;
        boolean active, quit, horn, toggle, dock, departed;
        long origin;

        int steer() { return (held(Key.Right) ? 1 : 0) - (held(Key.Left) ? 1 : 0); }

        String controls() {
            String turn = steer() < 0 ? "Left" : steer() > 0 ? "Right" : "";
            if (dock) turn = turn.isEmpty() ? "Docking" : turn + " · Docking";
            if (held(Key.Pass)) turn = turn.isEmpty() ? "Pass" : turn + " · Pass";
            return turn;
        }

        Driver(World world, Ref<EntityStore> actor, PlayerRef player, Train train, Wagon wagon, RailSeat board) {
            this.world = world;
            this.actor = actor;
            this.player = player;
            this.wagon = wagon;
            this.board = board;
            cars = train.cars().stream().map(Train.Car::wagon).toList();
            deadline = world.getTick() + 15L * world.getTps();
            ride = RailRiders.of(world).riding(actor);
        }

        boolean held(Key key) { return (down & 1 << key.ordinal()) != 0; }
        void adjust(int delta) { step = Math.clamp(step + delta, 1, STEPS); }

        void key(Key key, InputActionTrigger trigger) {
            int mask = 1 << key.ordinal();
            if (trigger != InputActionTrigger.Started) {
                down &= ~mask;
                return;
            }
            if (held(key) || quit || !active && key != Key.Toggle) return;
            down |= mask;
            switch (key) {
                case Toggle -> { if (active) quit = true; else toggle = true; }
                case Raise -> adjust(1);
                case Reduce -> adjust(-1);
                case Horn -> horn = true;
                case Dock -> {
                    if (dock) dock = false;
                    else if (direction != 0) {
                        var train = current();
                        if (train != null) {
                            dock = true;
                            origin = train.head().pos();
                            departed = train.head().wagon().phase < 0;
                        }
                    }
                }
                default -> {}
            }
        }

        @Nullable Train current() {
            var rail = Railways.at(world, wagon.displayPos);
            if (rail == null || rail.car != wagon) return null;
            var train = Train.find(world, wagon.displayPos, rail);
            if (train == null || train.cars().size() != cars.size()) return null;
            for (var car : train.cars()) if (!cars.contains(car.wagon())) return null;
            return train;
        }

        boolean tick() {
            if (quit || wagon.derailed || !active && world.getTick() >= deadline || !actor.isValid() || !player.isValid()
                || actor.getStore() != world.getEntityStore().getStore() || !actor.equals(player.getReference())
                || RailRide.interrupted(actor) || !RailRiders.installed(wagon, board)) return false;
            var body = actor.getStore().getComponent(actor, Player.getComponentType());
            if (body == null || body.getPageManager().getCustomPage() != null) return false;
            var riders = RailRiders.of(world);
            if (riders.riding(actor) != ride || ride != null && (ride.leaving || !cars.contains(ride.wagon))) return false;
            if (!active && !toggle) return wagon.parked;
            var train = current();
            if (train == null || !RailRiders.reachable(actor, board.at(world, wagon.displayPos, wagon).center(), false)) return false;
            if (!active) {
                if (!wagon.parked || busy(wagon) || CouplerTakeup.active(train)) return false;
                active = true;
                for (var car : cars) owners.put(car, this);
                player.sendMessage(Message.translation("kinetic.rail.keysOn"));
            }
            if (horn) {
                RailRiders.press(world, actor, wagon.displayPos, wagon, board, RailRiders.HORN);
                horn = false;
            }
            int request = (held(Key.Ahead) ? 1 : 0) - (held(Key.Reverse) ? 1 : 0);
            if (dock) {
                departed |= train.head().pos() != origin;
                if (request == -direction || held(Key.Ahead) && held(Key.Reverse)) dock = false;
                else request = direction;
            }
            if (direction != 0 && !wagon.manual) return false;
            if (direction != request) {
                if (!riders.drive(train, wagon, board, request)) return false;
                direction = request;
            }
            if (world.getTick() >= refresh) {
                refresh = world.getTick() + Math.max(1, world.getTps() / 6);
                CabHud.display(body, player, train, step, direction, controls());
            }
            return true;
        }

        void leave() {
            people.remove(actor, this);
            if (!active) return;
            active = false;
            for (var car : cars) owners.remove(car, this);
            var train = current();
            if (train != null && wagon.manual) RailRiders.of(world).drive(train, wagon, board, 0);
            if (actor.isValid() && actor.getStore() == world.getEntityStore().getStore() && player.isValid()) {
                var body = actor.getStore().getComponent(actor, Player.getComponentType());
                if (body != null) CabHud.clear(body, player);
                player.sendMessage(Message.translation("kinetic.rail.keysOff"));
            }
        }
    }
}
