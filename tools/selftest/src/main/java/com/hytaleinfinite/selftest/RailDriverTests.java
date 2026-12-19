package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hytaleinfinite.api.entity.Creatures;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.protocol.packets.player.ClientTeleport;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerInput;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafters;
import com.hytaleinfinite.kinetic.power.ShiftInteraction;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.steam.SteamPart;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.RailWait;
import com.hytaleinfinite.kinetic.rail.RailSeatTargets;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.RailWorkshopCargo;
import com.hytaleinfinite.api.signal.SignalFittings;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Standing controls on compact and wide trains and a Standard passenger shuttle. */
final class RailDriverTests {
    private static final String SEAT = "Kinetic_Seat";
    private static final String SHUTTLE_CHAIR = "Kinetic_Seat_Purple";
    private static final String CAB = "Kinetic_Train_Controls";
    private static final int WIDE = 6;
    private static final int LINE = 14;
    private static final int SHUTTLE = 23;
    private static final short SLOT = 0;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Ref<EntityStore> pivot;
    private int stopped;
    private double releasedAt;

    RailDriverTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 1;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::prepare);
        test.step(4, this::build);
        test.step(9, this::dispatch);
        test.step(18, this::assemble);
        test.step(22, () -> {
            var car = at(6, 4);
            test.expect(car.occupied() && car.phase() == 0, "the fitted chair will not pass through a lintel");
            put(7, 1, 4, "air");
        });
        test.step(121, () -> {
            var car = at(10, 7);
            test.expect(car.occupied() && car.phase() == 0 && car.heading() == SOUTH
                && new ItemStack(SHUTTLE_CHAIR, 1).equals(car.fitting()), "upholstered seat travels round a bend and obeys a brake rail");
            if (car.occupied()) saved(car, false);
        });
        return 122;
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private void prepare() {
        // This yard may be underground. Leave room above the highest passenger and beside the bends.
        clear(3, 3, 11, 10);
        clear(14, WIDE - 2, 29, WIDE + 3);
        clear(1, LINE - 2, 22, LINE + 2);
        clear(1, 17, 6, 22);
        clear(11, SHUTTLE - 3, 21, SHUTTLE + 3);
    }

    private void clear(int west, int north, int east, int south) {
        for (int i = x + west; i <= x + east; i++) for (int j = z + north; j <= z + south; j++) {
            for (int h = y - 1; h <= y + 4; h++) {
                if (Blocks.type(world, i, h, j) != BlockType.EMPTY) {
                    Blocks.place(world, i, h, j, "air", RotationTuple.NONE);
                }
                if (Fluids.fluid(world, i, h, j) != null) Fluids.set(world, i, h, j, null, 0);
            }
        }
    }

    private void rail(int dx, int dz, int kind, Direction front) {
        rail(dx, dz, Railways.TRACK.get(kind), front);
    }

    private void rail(int dx, int dz, String id, Direction front) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == front).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x + dx, y, z + dz, id, turn),
            "driver track at " + dx + ", " + dz);
    }

    private Rail at(int dx, int dz) { return Rail.at(world, x + dx, y, z + dz); }

    private static SimpleItemContainer hand(String id, int count) {
        var hand = new SimpleItemContainer((short) 1);
        if (count > 0) hand.setItemStackForSlot(SLOT, new ItemStack(id, count));
        return hand;
    }

    private RailOrders.Result use(int dx, int dz, String item, boolean crouch) {
        var hand = hand(item, item.isEmpty() ? 0 : 1);
        return RailOrders.use(world, x + dx, y, z + dz, hand, SLOT, crouch);
    }

    private boolean fit(int dx, int dz, SimpleItemContainer hand) {
        return RailRiders.fitting(world, x + dx, y, z + dz, hand, SLOT);
    }

    private String space(int dx, int dz) {
        var text = new StringBuilder();
        for (int h = y + 1; h <= y + 2; h++) {
            int i = x + dx, j = z + dz;
            var type = Blocks.type(world, i, h, j);
            text.append(" · ").append(type == null ? "unloaded" : type.getId())
                .append(" fluid ").append(Fluids.level(world, i, h, j))
                .append(" clear ").append(BlockMotion.clear(world, BlockPos.pack(i, h, j)));
        }
        return text.toString();
    }

    private void build() {
        for (int i = 15; i <= 28; i++) {
            for (int j = WIDE - 2; j <= WIDE + 2; j++) put(i, -1, j, "Rock_Stone");
            put(i, 0, WIDE + 3, "Rock_Stone");
            rail(i, WIDE, Railways.WIDE_TRACK.get(Rail.STRAIGHT), WEST);
        }
        for (int i = 2; i <= 21; i++) {
            for (int j = LINE - 1; j <= LINE + 1; j++) put(i, -1, j, "Rock_Stone");
            put(i, 0, LINE + 2, "Rock_Stone");
            rail(i, LINE, i == 5 ? Rail.POWERED : i == 14 ? Rail.SIGNAL : Rail.STRAIGHT, EAST);
        }
        for (int i = 4; i < 10; i++) rail(i, 4, Rail.STRAIGHT, EAST);
        rail(10, 4, Rail.CURVE, SOUTH);
        for (int j = 5; j < 10; j++) rail(10, j, j == 7 ? Rail.POWERED : Rail.STRAIGHT, SOUTH);
        for (int i = 2; i <= 5; i++) for (int j = 18; j <= 21; j++) put(i, -1, j, "Rock_Stone");
        put(3, 0, 19, SEAT);
        put(3, 0, 18, Instruments.LINK);
        put(7, 1, 4, "Rock_Stone");
        put(11, 1, LINE, "Rock_Stone");
        for (int i = 12; i <= 20; i++) {
            for (int j = SHUTTLE - 1; j <= SHUTTLE + 1; j++) put(i, -1, j, "Rock_Stone");
            put(i, 1, SHUTTLE - 3, "Rock_Stone");
            rail(i, SHUTTLE, Railways.STANDARD_TRACK.get(i == 14 || i == 18 ? Rail.STOP : Rail.STRAIGHT), EAST);
        }
        for (int j = -1; j <= 1; j++) put(14, 1, SHUTTLE + j, "Wood_Hardwood_Planks");
        put(14, 2, SHUTTLE, CAB);
        put(14, 2, SHUTTLE + 1, SEAT);
    }

    private long stop(int i) { return BlockPos.pack(x + i, y, z + SHUTTLE); }

    private void assemble() {
        var first = stop(14);
        var top = BlockPos.offset(first, UP);
        var bench = BlockPos.offset(top, SOUTH);
        test.expect(RailDispatch.name(world, first, "Orchard") && RailDispatch.name(world, stop(18), "Harbour"),
            "name the passenger platforms");
        test.expect(use(14, SHUTTLE, CartWorks.bogie(Rail.STANDARD, true), true) == PARKED
            && Bonds.join(world, top, bench) == 1 && Bonds.join(world, top, BlockPos.offset(top, NORTH)) == 1
            && Bonds.join(world, top, BlockPos.offset(top, UP)) == 1
            && Bonds.join(world, bench, BlockPos.offset(bench, UP)) == 1
            && WagonBody.attach(world, first, false) == 5 && at(14, SHUTTLE).gauge() == Rail.STANDARD,
            "lift the Standard walkway, standing controls and separate passenger seat");
        var route = new RailSchedule(List.of(new RailSchedule.Visit("Orchard", RailSchedule.Action.VISIT, 1),
            new RailSchedule.Visit("Harbour", RailSchedule.Action.VISIT, 0)), false);
        test.expect(RailDispatch.program(world, first, route), "scheduled passenger journey ready");
    }

    private void dispatch() {
        for (String cue : List.of("Brake", "Whistle")) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Rail_" + cue, -1) >= 0,
                "control sound " + cue);
        }
        test.expect(use(6, 4, Railways.WAGON, true) == PARKED, "park the seat shuttle");
        var seats = hand(SHUTTLE_CHAIR, 2);
        var empty = hand("", 0);
        test.expect(fit(6, 4, seats) && new ItemStack(SHUTTLE_CHAIR, 1).equals(seats.getItemStack(SLOT))
            && !fit(6, 4, seats) && new ItemStack(SHUTTLE_CHAIR, 1).equals(seats.getItemStack(SLOT)),
            "one fitted seat debited and a second refused");
        test.expect(use(6, 4, "", true) == BODY && fit(6, 4, empty)
            && new ItemStack(SHUTTLE_CHAIR, 1).equals(empty.getItemStack(SLOT)), "return the seat before collecting its car");
        test.expect(fit(6, 4, empty) && ItemStack.isEmpty(empty.getItemStack(SLOT))
            && use(6, 4, "", false) == RELEASED && !fit(6, 4, empty),
            "a released shuttle cannot be stripped");
        test.expect(use(14, LINE, "", false) == HOLD, "close the signal on the driving line");
        test.expect(use(10, LINE, CartWorks.bogie(Rail.COMPACT), true) == PARKED
            && use(10, LINE, Railways.WAGON, false) == COUPLED, "couple a passenger coach to a parked bogie");
        boolean front = fit(10, LINE, hand(CAB, 1)), rear = fit(9, LINE, hand(SEAT, 1));
        test.expect(front && rear, "independent driving stand and rear passenger seat"
            + (front ? "" : " · front" + space(10, LINE)) + (rear ? "" : " · rear" + space(9, LINE)));
        var lead = at(10, LINE);
        test.expect(lead.contents().equals(List.of(new ItemStack(CartWorks.bogie(Rail.COMPACT)), new ItemStack(CAB))),
            "breaking a fitted car accounts for its exact two paid items");
        saved(lead, true);
        String shortWide = CartWorks.bogie(Rail.WIDE);
        test.expect(use(21, WIDE, shortWide, true) == PARKED
            && use(21, WIDE, shortWide, false) == COUPLED
            && use(22, WIDE, Railways.WAGON, false) == COUPLED,
            "assemble two short Wide bogies and a wagon facing west");
        var middle = at(22, WIDE);
        test.expect(middle.wide() && middle.index() == 1 && middle.length() == 3
            && new ItemStack(shortWide).equals(at(21, WIDE).frame()) && new ItemStack(shortWide).equals(middle.frame())
            && fit(22, WIDE, hand(CAB, 1)) && fit(23, WIDE, hand(SEAT, 1))
            && at(21, WIDE).fitting() == null && new ItemStack(CAB, 1).equals(middle.fitting())
            && new ItemStack(SEAT, 1).equals(at(23, WIDE).fitting()),
            "fit the exact middle car without consuming the rear passenger place");
        saved(middle, true);
    }

    private void saved(Rail car, boolean parked) {
        var data = Rail.CODEC.encode(car, new ExtraInfo());
        var restored = Rail.CODEC.decode(data, new ExtraInfo());
        test.expect(data.equals(Rail.CODEC.encode(car.clone(), new ExtraInfo())) && restored.parked() == parked
            && restored.phase() == car.phase() && restored.contents().equals(car.contents())
            && restored.coupled() == car.coupled() && restored.index() == car.index()
            && restored.length() == car.length() && restored.heading() == car.heading()
            && restored.gauge() == car.gauge() && restored.reversed() == car.reversed(),
            "reload preserves paid fittings, gauge, direction, phase and a safe brake state");
    }

    private int cab() { return cab(LINE); }

    private int cab(int row) {
        int first = row == LINE ? 2 : row == SHUTTLE ? 12 : 15;
        int end = row == LINE ? 21 : row == SHUTTLE ? 20 : 28;
        for (int i = first; i <= end; i++) {
            var rail = at(i, row);
            if (rail == null) continue;
            if (row == SHUTTLE ? rail.body() != null
                : rail.fitting() != null && CAB.equals(rail.fitting().getItemId())) return i;
        }
        return -1;
    }

    private double cabPosition(int row) {
        int column = cab(row);
        if (column < 0) return Double.NaN;
        var rail = at(column, row);
        return column + .5 + rail.heading().dx * rail.phase() / 12.0;
    }

    private static void crouch(Ref<EntityStore> actor, boolean down) {
        var movement = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType());
        var state = new MovementStates(movement.getMovementStates());
        state.crouching = down;
        movement.setMovementStates(state);
    }

    /** The test plugin listens only during the visitor's synchronous interaction. */
    static final class ControlAccess extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        private static final ThreadLocal<Attempt> CURRENT = new ThreadLocal<>();

        ControlAccess() { super(UseBlockEvent.Pre.class); }

        @Override public Query<EntityStore> getQuery() { return Query.any(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var attempt = CURRENT.get();
            if (attempt == null || !attempt.actor.equals(chunk.getReferenceTo(index))) return;
            var p = event.getTargetBlock();
            attempt.events++;
            attempt.target = BlockPos.pack(p.x, p.y, p.z);
            if (attempt.deny) event.setCancelled(true);
        }
    }

    private static final class Attempt {
        final Ref<EntityStore> actor;
        final boolean deny;
        boolean used;
        int events, props;
        long target;
        Attempt(Ref<EntityStore> actor, boolean deny) {
            this.actor = actor;
            this.deny = deny;
        }
    }

    private int command(int row) {
        int i = cab(row);
        return i < 0 ? Integer.MIN_VALUE : RailRiders.command(world, x + i, y, z + row);
    }

    private static boolean standing(PretendPlayer player) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        return !player.hasPage() && !RailRiders.riding(store.getExternalData().getWorld(), actor)
            && store.getComponent(actor, MountedComponent.getComponentType()) == null;
    }

    private enum Stance { STANDING, CROUCH, FORCED, QUEUED_FORCED, QUEUED_RELEASE }

    private Attempt aim(Ref<EntityStore> actor, int row, int key, boolean deny, Stance stance) {
        var store = actor.getStore();
        var movement = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var original = movement.getMovementStates();
        var state = new MovementStates(original);
        state.crouching = stance == Stance.CROUCH || stance == Stance.QUEUED_RELEASE;
        state.forcedCrouching = stance == Stance.FORCED;
        if (stance == Stance.FORCED) state.walking = true;
        movement.setMovementStates(state);
        // Caps are specified in model pixels. Native entities face -Z, with the pivot at half height.
        var cap = key == 3 ? new Vector3d(0, 16, -9) : new Vector3d(Integer.signum(key) * 10, 13, 3);
        try {
            if (stance != Stance.QUEUED_FORCED && stance != Stance.QUEUED_RELEASE) {
                return hit(actor, row, CAB, cap, deny);
            }
            // F can precede application of the latest movement. Reading it must leave input intact.
            var input = store.getComponent(actor, PlayerInput.getComponentType());
            if (!test.expect(input != null, "the operator has a movement queue")) return new Attempt(actor, deny);
            var pending = new MovementStates(state);
            pending.crouching = false;
            pending.forcedCrouching = stance == Stance.QUEUED_FORCED;
            var older = new PlayerInput.SetMovementStates(new MovementStates(state));
            var newer = new PlayerInput.SetMovementStates(pending);
            input.queue(older);
            input.queue(newer);
            try {
                var result = hit(actor, row, CAB, cap, deny);
                var queue = input.getMovementUpdateQueue();
                test.expect(queue.size() >= 2 && queue.get(queue.size() - 2) == older && queue.getLast() == newer,
                    "reading the latest " + stance + " leaves both movement updates in order");
                return result;
            } finally {
                input.getMovementUpdateQueue().removeIf(update -> update == older || update == newer);
            }
        } finally {
            movement.setMovementStates(original);
        }
    }

    /** Native Use supplies a prop. Aim from the applied pose even when the next input is pending. */
    private Attempt hit(Ref<EntityStore> actor, int row, String id, Vector3d point, boolean deny) {
        // The compact passenger chair is one car west of the panel, even after changing ends.
        return hit(actor, row, id, point, deny, cabPosition(row) - (SEAT.equals(id) ? 1 : 0));
    }

    private Attempt hit(Ref<EntityStore> actor, int row, String id, Vector3d point, boolean deny, double column) {
        var attempt = new Attempt(actor, deny);
        if (!Double.isFinite(column)) return attempt;
        var store = actor.getStore();
        var model = store.getComponent(actor, ModelComponent.getComponentType());
        var eye = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        eye.y += model == null || model.getModel() == null ? 1.6 : model.getModel().getEyeHeight(actor, store);
        double height = y + ("Kinetic_Gearshift".equals(id) ? 3.5
            : row == SHUTTLE || id.startsWith("Furniture_") || CarriedProduction.MILL.equals(id) || "Kinetic_Clutch".equals(id)
            || MobileWorkshop.CHEST.equals(id)
            || id.endsWith("_Fence_Gate") || id.equals("Signals_Lever") || id.equals("Signals_Button") || id.equals("Kinetic_Riveted_Floor_Hatch") ? 2.5 : 1.5);
        var fitting = BlockType.getAssetMap().getAsset(id);
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        store.forEachChunk(BlockEntity.getComponentType(), (chunk, entities) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var block = entities.getComponent(ref, BlockEntity.getComponentType());
                var at = entities.getComponent(ref, TransformComponent.getComponentType());
                if (at == null || at.getPosition().distanceSquared(column == -1 ? at.getPosition().x : x + column, height, z + row + .5) > .0001) continue;
                var type = BlockType.getAssetMap().getAsset(block.getBlockTypeKey());
                if (Blocks.withoutState(type) != fitting || ++attempt.props != 1) continue;
                var target = at.getRotation().transform(point.div(32)).add(at.getPosition());
                head.setRotation(Rotation3f.lookAt(eye, target));
                var manager = entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, entities);
                context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, ref);
                ControlAccess.CURRENT.set(attempt);
                try {
                    attempt.used = RailSeatTargets.use(entities, context);
                } finally {
                    ControlAccess.CURRENT.remove();
                }
            }
        });
        return attempt;
    }

    private void press(PretendPlayer player, int row, int key) {
        press(player, row, key, Math.abs(key) == 2 ? Stance.CROUCH : Stance.STANDING);
    }

    private void press(PretendPlayer player, int row, int key, Stance stance) {
        int before = command(row);
        long expected = BlockPos.pack(x + cab(row), y, z + row);
        var hit = aim(player.ref().getReference(), row, key, false, stance);
        test.expect(hit.props == 1 && hit.used && hit.events == 1 && hit.target == expected && standing(player)
            && command(row) == (key == 3 ? before : key), "physical F on " + BlockPos.toString(expected)
            + " key " + key + " " + stance + " · panels " + hit.props + " · uses " + hit.events
            + " · command " + command(row));
    }

    private boolean lit(int row, String state) {
        double column = cabPosition(row);
        double height = y + (row == SHUTTLE ? 2.5 : 1.5);
        var variant = BlockType.getAssetMap().getAsset(CAB).getBlockForState(state);
        if (!Double.isFinite(column) || variant == null) return false;
        int[] found = {0};
        world.getEntityStore().getStore().forEachChunk(BlockEntity.getComponentType(), (chunk, entities) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var model = entities.getComponent(ref, BlockEntity.getComponentType());
                if (!variant.getId().equals(model.getBlockTypeKey())) continue;
                var at = entities.getComponent(ref, TransformComponent.getComponentType());
                if (at != null && at.getPosition().distanceSquared(x + column, height, z + row + .5) < .0001) found[0]++;
            }
        });
        return found[0] == 1;
    }

    private boolean mounted(Ref<EntityStore> actor) {
        var store = actor.getStore();
        var mount = store.getComponent(actor, MountedComponent.getComponentType());
        if (mount == null || !RailRiders.riding(world, actor)) return false;
        var current = mount.getMountedToEntity();
        if (pivot == null) pivot = current;
        if (pivot == null || !pivot.equals(current) || !pivot.isValid()) return false;
        var seated = store.getComponent(pivot, MountedByComponent.getComponentType());
        var offset = mount.getAttachmentOffset();
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        var anchor = store.getComponent(pivot, TransformComponent.getComponentType()).getPosition();
        return seated != null && seated.getPassengers().equals(List.of(actor))
            && mount.isPassenger() && offset != null && offset.lengthSquared() == 0 && feet.equals(anchor, .0001);
    }

    private double position(Ref<EntityStore> actor) {
        return actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition().x - x;
    }

    private static void look(Ref<EntityStore> actor, Direction toward) {
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        head.setRotation(new Rotation3f(.1f, (float) Math.atan2(-toward.dx, -toward.dz), 0));
    }

    private static boolean facing(Ref<EntityStore> actor, Direction toward) {
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        var v = head.getDirection();
        return v.x * toward.dx + v.z * toward.dz > .99;
    }

    private boolean aligned(Ref<EntityStore> actor, Direction toward) {
        if (!mounted(actor) || !facing(actor, toward)) return false;
        for (var ref : List.of(actor, pivot)) {
            var rotation = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getRotation();
            if (-Math.sin(rotation.yaw()) * toward.dx - Math.cos(rotation.yaw()) * toward.dz < .999) return false;
        }
        return true;
    }

    /** Check the rendered, occupied chair. A correct head angle alone can still face the backrest. */
    private boolean chair(Ref<EntityStore> actor, Direction toward, int dy) {
        if (!mounted(actor)) return false;
        var store = actor.getStore();
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        if (Math.abs(feet.y - (y + dy)) > .001) return false;
        var chair = BlockType.getAssetMap().getAsset(SEAT).getBlockForState("Occupied");
        if (chair == null) return false;
        int[] matches = {0};
        store.forEachChunk(BlockEntity.getComponentType(), (chunk, entities) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var model = entities.getComponent(ref, BlockEntity.getComponentType());
                if (!chair.getId().equals(model.getBlockTypeKey())) continue;
                var at = entities.getComponent(ref, TransformComponent.getComponentType());
                if (at == null || at.getPosition().distanceSquared(feet.x, feet.y + .5, feet.z) > .0001) continue;
                double yaw = at.getRotation().yaw();
                if (-Math.sin(yaw) * toward.dx - Math.cos(yaw) * toward.dz > .999) {
                    matches[0]++;
                }
            }
        });
        return matches[0] == 1;
    }

    /** Only the underframe remains solid beneath a directly mounted chair. */
    private boolean clearDeck(Ref<EntityStore> actor, int dx, int dz) {
        var surfaces = RailPlatforms.entities(world, x + dx, y, z + dz);
        if (surfaces.size() != 1) return false;
        var surface = surfaces.getFirst();
        var store = actor.getStore();
        var contact = store.getComponent(surface, BoundingBox.getComponentType());
        var anchor = store.getComponent(surface, TransformComponent.getComponentType());
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        return contact != null && anchor != null && anchor.getPosition().y + contact.getBoundingBox().max.y
            <= feet.y - .125;
    }

    private boolean clear(Ref<EntityStore> actor) {
        boolean released = !RailRiders.riding(world, actor) && pivot != null && !pivot.isValid()
            && actor.getStore().getComponent(actor, MountedComponent.getComponentType()) == null;
        pivot = null;
        return released;
    }

    void use(PretendPlayer player, Runnable then) {
        TrainWorkshopTests.recoveredSection(test, world, player, x + 2, y + 4, z + 20);
        var actor = player.ref().getReference();
        player.keepUp(true);
        crouch(actor, false);
        platform(player, LINE, 3.5);
        test.later(3, () -> {
            var remote = aim(actor, LINE, 1, false, Stance.STANDING);
            test.expect(remote.props == 1 && !remote.used && command(LINE) == 0 && at(10, LINE).parked(),
                "a real prop supplied from beyond reach cannot start a train");
            platform(player, LINE, 9.5);
        });
        test.later(6, () -> {
            test.expect(standing(player) && !RailRiders.board(world, actor, x + 10, y, z + LINE)
                && lit(LINE, "Brake"), "the parked panel shows Brake and has no passenger place");
            var refused = aim(actor, LINE, 2, true, Stance.CROUCH);
            test.expect(!refused.used && refused.events == 1 && refused.target == BlockPos.pack(x + 10, y, z + LINE)
                && command(LINE) == 0 && at(10, LINE).parked() && at(9, LINE).parked(),
                "cancelling Use at the actual rail prevents fast departure of both cars");
        });
        test.later(9, () -> drive(player, actor, then));
    }

    private void platform(PretendPlayer player, int row, double column) {
        player.stand(x + column, y + 1, z + row + (row == WIDE ? 3.5 : 2.5));
    }

    private void travel(double start, int key, int ticks, String reason) {
        double distance = cabPosition(LINE) - start;
        double expected = key * ticks / 12.0;
        test.expect(Math.abs(distance - expected) < .001 && command(LINE) == key,
            reason + " · " + ticks + " ticks, expected " + expected + " blocks, moved " + distance);
    }

    private void drive(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        var teleports = new AtomicInteger();
        var cameras = new AtomicInteger();
        var horns = new AtomicInteger();
        var rolls = new AtomicInteger();
        int clack = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Rail_Roll", -1);
        player.forgetParticles();
        int whistle = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Rail_Whistle", -1);
        var uuid = player.ref().getUuid();
        int pages = player.pagesSent();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (!uuid.equals(who.getUuid())) return;
            if (packet instanceof ClientTeleport) teleports.incrementAndGet();
            if (packet instanceof SetServerCamera view && view.isLocked) cameras.incrementAndGet();
            if (packet instanceof PlaySoundEvent3D sound && sound.soundEventIndex == whistle) horns.incrementAndGet();
            if (packet instanceof PlaySoundEvent3D sound && sound.soundEventIndex == clack
                && sound.pitchModifier > 0 && sound.volumeModifier > 0) rolls.incrementAndGet();
        });
        press(player, LINE, 2);
        test.later(6, () -> {
            test.expect(cab() == 10 && at(10, LINE).phase() == 0 && !at(10, LINE).parked()
                && lit(LINE, "Ahead") && command(LINE) == 2,
                "the standing panel cannot travel through a block at panel height");
            put(11, 1, LINE, "air");
        });
        test.later(12, () -> travel(10.5, 2, 6, "crouched Ahead starts at full speed as the way clears"));
        test.later(15, () -> {
            travel(10.5, 2, 9, "the fast setting persists after releasing crouch");
            int i = cab();
            if (i > 10) {
                saved(at(i, LINE), true);
                saved(at(i - 1, LINE), true);
            }
            press(player, LINE, 3);
        });
        test.later(16, () -> press(player, LINE, 3));
        test.later(18, () -> {
            test.expect(lit(LINE, "Horn") && command(LINE) == 2, "the horn lights while full speed remains selected");
            travel(10.5, 2, 12, "two consecutive horn presses keep the same speed");
        });
        test.later(25, () -> {
            test.expect(lit(LINE, "Ahead"), "the horn springs back before the next use");
            press(player, LINE, 3);
        });
        test.later(28, () -> {
            test.expect(lit(LINE, "Horn") && command(LINE) == 2, "a new press lights the horn again immediately");
            look(actor, SOUTH);
        });
        test.later(36, () -> {
            PacketAdapters.deregisterOutbound(watcher);
            test.expect(clack >= 0 && rolls.get() >= 2 && rolls.get() <= 5,
                "one rolling beat for the leading car at each joint · " + rolls.get());
            test.expect(player.particles().stream().anyMatch(p -> p.startsWith("Kinetic_Rail_Sparks ")),
                "the red signal brings the wheels to a stop with a brake spark");
            test.expect(whistle >= 0 && horns.get() == 3,
                "each distinct horn press plays one whistle for the nearby operator · heard " + horns.get());
            test.expect(standing(player) && facing(actor, SOUTH) && Math.abs(position(actor) - 9.5) < .001
                && player.pagesSent() == pages && teleports.get() == 0 && cameras.get() == 0,
                "the walking operator keeps their position and free view without a page, teleport or locked camera");
            test.expect(cab() == 14 && at(14, LINE).phase() == 0 && at(14, LINE).mode() && lit(LINE, "Ahead")
                && command(LINE) == 2, "the horn releases and the red signal holds a train still set to Ahead");
            platform(player, LINE, 13.5);
        });
        test.later(39, () -> press(player, LINE, -2));
        test.later(46, () -> platform(player, LINE, 11.5));
        test.later(49, () -> {
            int i = cab();
            test.expect(i > 8 && i < 14 && at(i, LINE).heading() == WEST && at(i, LINE).index() == 1
                && at(i - 1, LINE).index() == 0 && lit(LINE, "Reverse"),
                "Reverse changes the leading car and keeps the same physical panel");
            press(player, LINE, 0);
        });
        test.later(64, () -> {
            stopped = cab();
            test.expect(stopped > 8 && stopped < 14 && parked(stopped, LINE) && parked(stopped - 1, LINE)
                && lit(LINE, "Brake"), "Brake centres the coupled cars and stays lit");
            press(player, LINE, -1);
        });
        test.later(74, () -> {
            travel(stopped + .5, -1, 10, "ordinary Reverse starts at one twelfth per tick");
            releasedAt = cabPosition(LINE);
            press(player, LINE, -2, Stance.FORCED);
        });
        test.later(78, () -> platform(player, LINE, 9.5));
        test.later(80, () -> {
            travel(releasedAt, -2, 6, "forced crouch doubles speed on a moving train");
            releasedAt = cabPosition(LINE);
            press(player, LINE, -1, Stance.QUEUED_RELEASE);
        });
        test.later(86, () -> {
            travel(releasedAt, -1, 6, "a queued release overrides the previous crouch and halves speed");
            releasedAt = cabPosition(LINE);
            press(player, LINE, -2, Stance.QUEUED_FORCED);
        });
        test.later(89, () -> platform(player, LINE, 8.5));
        test.later(92, () -> {
            travel(releasedAt, -2, 6, "a queued crouch restores full speed before the next rail centre");
            press(player, LINE, 0);
        });
        test.later(94, () -> {
            int i = cab();
            test.expect(i > 6 && at(i, LINE).parked() && at(i, LINE).phase() != 0,
                "the train is still settling under Brake when the operator changes their mind");
            releasedAt = cabPosition(LINE);
            press(player, LINE, -2);
        });
        test.later(100, () -> travel(releasedAt, -2, 6, "crouched Reverse resumes full speed while braking"));
        test.later(119, () -> {
            test.expect(cab() == 6 && command(LINE) == -2 && at(5, LINE).index() == 0
                && at(5, LINE).phase() == 0 && !at(5, LINE).mode(),
                "the leading passenger coach respects the unpowered brake rail");
            platform(player, LINE, 5.5);
        });
        test.later(122, () -> press(player, LINE, 0));
        test.later(126, () -> {
            test.expect(parked(6, LINE) && parked(5, LINE)
                && RailRiders.board(world, actor, x + 5, y, z + LINE) && aligned(actor, EAST),
                "only the independent passenger seat takes the waiting rider and keeps its physical nose");
        });
        test.later(130, () -> {
            test.expect(chair(actor, EAST, 1) && clearDeck(actor, 5, LINE) && !player.hasPage() && command(LINE) == 0,
                "the passenger waits on a separate occupied chair with the brakes set");
            test.expect(!RailRiders.board(world, actor, x + 6, y, z + LINE)
                && use(6, LINE, "", false) == BUSY && !fit(5, LINE, hand("", 0))
                && RailOrders.wrench(world, x + 6, y, z + LINE, true) == BUSY
                && !RailDispatch.program(world, BlockPos.pack(x + 6, y, z + LINE), null),
                "an occupied train refuses a second mount, external rail use, stripping, splitting and reprogramming");
            test.expect(RailRiders.operate(world, x + 6, y, z + LINE, -1),
                "the independent controls still accept a command with a passenger aboard");
        });
        test.later(133, () -> {
            test.expect(mounted(actor) && cab() == 6 && at(5, LINE).phase() == 0
                && RailRiders.command(world, x + 5, y, z + LINE) == -1
                && RailRiders.operate(world, x + 6, y, z + LINE, 0),
                "both cars share one command and the occupied car still obeys the brake rail");
            RailRiders.leave(world, actor);
        });
        test.later(136, () -> {
            test.expect(clear(actor), "passenger exits independently and releases the pivot");
            platform(player, LINE, 5.5);
        });
        test.later(139, () -> press(player, LINE, 1));
        test.later(151, () -> {
            releasedAt = cabPosition(LINE);
            test.expect(releasedAt > 7.2 && command(LINE) == 1 && standing(player),
                "Ahead follows the original console after changing ends");
            test.expect(Instruments.configure(world, x + 3, y, z + 18, 16, Instrument.Port.FRONT, Instrument.Mode.SEATED, 0, "", ""),
                "attach a passenger list to the fixed chair");
            player.stand(x + 3.5, y, z + 20.5);
        });
        test.later(154, () -> {
            test.expect(RailRiders.board(world, actor, x + 3, y, z + 19)
                && mounted(actor) && "Occupied".equals(Blocks.state(world, x + 3, y, z + 19)),
                "the operator can walk away and occupy an ordinary chair");
            test.expect(aligned(actor, SOUTH) && !player.hasPage(), "placed chair faces its front");
            look(actor, WEST);
        });
        test.later(160, () -> {
            test.expect(facing(actor, WEST) && mounted(actor), "a seated passenger can look sideways");
            var seats = Instrument.at(world, x + 3, y, z + 18);
            var names = RailRiders.seatedNames(world, BlockPos.pack(x + 3, y, z + 19));
            test.expect(names.equals(List.of(player.ref().getUsername())) && seats.value() == 1
                && !seats.text().isEmpty() && !"EMPTY".equals(seats.text()), "the display reports the rider · " + seats.text());
            put(3, 0, 19, "air");
        });
        test.later(163, () -> {
            double distance = cabPosition(LINE) - releasedAt;
            test.expect(distance >= 1 - .001 && distance <= 1.34 && command(LINE) == 1,
                "after walking away, Ahead covers at least one block before braking to yard speed · " + distance);
        });
        test.later(166, () -> {
            test.expect(clear(actor), "removing the chair releases the rider and deletes the pivot");
            test.expect(Instrument.at(world, x + 3, y, z + 18).text().isEmpty(),
                "removing a chair also clears its passenger report");
            // Wait until a mount three ticks later will be one step from the joint.
            test.when(() -> cab() > 6 && at(cab(), LINE).phase() == 2, 16, () -> {
                platform(player, LINE, cab() - .5);
                movingPassenger(player, actor, then);
            });
        });
    }

    private void useMovingChair(Ref<EntityStore> actor, boolean deny) {
        int coach = cab() - 1;
        var hit = hit(actor, LINE, SEAT, new Vector3d(0, -4, 0), deny);
        test.expect(coach > 5 && at(coach, LINE).phase() != 0 && hit.props == 1 && hit.events == 1
            && hit.target == BlockPos.pack(x + coach, y, z + LINE) && hit.used != deny && command(LINE) == 1,
            "F on the moving chair checks its own rail exactly once · cancelled " + deny
            + " · coach " + coach + " · uses " + hit.events + " · accepted " + hit.used);
    }

    private int landing;

    private boolean besideLine(Ref<EntityStore> actor) {
        var feet = actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition();
        int i = (int) Math.floor(feet.x), j = (int) Math.floor(feet.z);
        var movement = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType());
        return !movement.getMovementStates().passenger && feet.distanceSquared(x + landing + .5, y, z + LINE + 1.5) < .0001
            && Blocks.type(world, i, y - 1, j) == BlockType.getAssetMap().getAsset("Rock_Stone")
            && Blocks.type(world, i, y, j) == BlockType.EMPTY && Blocks.type(world, i, y + 1, j) == BlockType.EMPTY;
    }

    private void movingPassenger(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        test.later(1, () -> useMovingChair(actor, true));
        test.later(3, () -> {
            test.expect(standing(player), "denying a moving chair leaves no deferred mount");
            // The next train step transfers both cars to new rails while the mount is pending.
            useMovingChair(actor, false);
        });
        test.later(8, () -> {
            test.expect(chair(actor, EAST, 1) && clearDeck(actor, cab() - 1, LINE) && !player.hasPage()
                && Math.abs(position(actor) - (cabPosition(LINE) - 1)) < .001 && command(LINE) == 1,
                "the occupied pivot follows the selected moving coach across the joint");
            look(actor, NORTH);
            releasedAt = position(actor);
        });
        test.later(20, () -> {
            test.expect(chair(actor, EAST, 1) && facing(actor, NORTH) && Math.abs(position(actor) - releasedAt - 1) < .001,
                "the moving passenger keeps free look and the same pivot for a full block");
            // Remove both platforms under the coach. The first safe landing is a column ahead on the south side.
            landing = cab();
            put(landing - 1, -1, LINE - 1, "air");
            put(landing - 1, -1, LINE + 1, "air");
            put(landing, -1, LINE - 1, "air");
            releasedAt = cabPosition(LINE);
            crouch(actor, true);
        });
        test.later(23, () -> {
            crouch(actor, false);
            test.expect(mounted(actor) && facing(actor, NORTH) && !player.hasPage(),
                "the moving passenger stays on the same pivot over a gap in both platforms");
        });
        test.later(31, () -> {
            test.expect(clear(actor) && standing(player) && besideLine(actor) && facing(actor, NORTH),
                "the pending dismount keeps the passenger's view and finds solid ground with headroom");
            travel(releasedAt, 1, 11, "the moving coach keeps going during the dismount");
        });
        test.later(37, () -> {
            test.expect(standing(player) && besideLine(actor) && command(LINE) == 1,
                "the rider stays on the platform as the coach rolls away");
            travel(releasedAt, 1, 17, "the train does not stop or pull the dismounted rider along");
            player.stand(x + 14.5, y + 2, z + SHUTTLE - 2.5);
            passenger(player, actor, then);
        });
    }

    private boolean parked(int i, int row) {
        var rail = at(i, row);
        return rail != null && rail.occupied() && rail.parked() && rail.phase() == 0;
    }

    private void passenger(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        test.expect(use(14, SHUTTLE, "", false) == RELEASED, "start the Standard passenger clock");
        test.later(4, () -> {
            var refused = aim(actor, SHUTTLE, -1, false, Stance.STANDING);
            var order = RailDispatch.order(world, stop(14));
            test.expect(refused.props == 1 && refused.events == 1 && !refused.used && command(SHUTTLE) == 0
                && order != null && order.remaining() > 0 && !at(14, SHUTTLE).parked(),
                "a direction switch cannot steal an active timetable during station dwell");
        });
        test.later(7, () -> {
            look(actor, NORTH);
            test.expect(RailRiders.board(world, actor, x + 14, y, z + SHUTTLE) && aligned(actor, SOUTH)
                && !player.hasPage(), "the passenger boards the separate glued chair during station dwell");
        });
        test.later(11, () -> {
            test.expect(chair(actor, SOUTH, 2), "only the separate chair shows an occupied seat");
            look(actor, WEST);
        });
        int arrival = world.getTps() + 86;
        test.later(world.getTps() + 35, () -> {
            double progress = position(actor) - 14.5;
            test.expect(progress > 1.4 && progress < 2.6 && chair(actor, SOUTH, 2) && facing(actor, WEST)
                && command(SHUTTLE) == 0, "the scheduled coach carries a passenger looking sideways · " + progress);
        });
        test.later(arrival, () -> {
            test.expect(parked(18, SHUTTLE) && at(18, SHUTTLE).body() != null && mounted(actor)
                && new ItemStack(CartWorks.bogie(Rail.STANDARD, true)).equals(at(18, SHUTTLE).frame())
                && WagonBody.attach(world, stop(18), true) < 0, "a passenger prevents dismantling the parked body");
            RailRiders.leave(world, actor);
        });
        test.later(arrival + 6, () -> {
            test.expect(clear(actor), "the passenger can step off independently of the standing controls");
            test.expect(cab() == 14 && at(14, LINE).phase() == 0 && !at(14, LINE).parked()
                && at(14, LINE).mode() && at(13, LINE).occupied() && command(LINE) == 1,
                "while the operator rode another train, both cars respected the held signal");
            player.stand(x + 18.5, y + 2, z + SHUTTLE - .5);
        });
        test.later(arrival + 10, () -> {
            press(player, SHUTTLE, -1);
            test.expect(command(LINE) == 1, "taking control of the Standard shuttle leaves the compact train alone");
        });
        // The visitor walks west along the moving deck, then steps back onto the station.
        for (int tick = 1; tick <= 5; tick++) {
            double dx = tick * .11;
            test.later(arrival + 10 + tick, () -> player.stand(x + 18.5 - dx, y + 2, z + SHUTTLE - .5));
        }
        test.later(arrival + 16, () -> {
            test.expect(standing(player) && cabPosition(SHUTTLE) < 18.4 && lit(SHUTTLE, "Reverse")
                && Math.abs(position(actor) - 17.95) < .01, "the walker and side-facing panel move without a mount");
            releasedAt = cabPosition(SHUTTLE);
            player.stand(x + 18.5, y + 2, z + SHUTTLE - 2.5);
        });
        test.later(arrival + 24, () -> {
            test.expect(releasedAt - cabPosition(SHUTTLE) > .5 && command(SHUTTLE) == -1,
                "the shuttle keeps reversing after its operator steps ashore");
            press(player, SHUTTLE, 0);
        });
        test.later(arrival + 39, () -> {
            int i = cab(SHUTTLE);
            var route = i < 0 ? null : RailDispatch.order(world, stop(i));
            test.expect(i >= 15 && i < 18 && parked(i, SHUTTLE) && command(SHUTTLE) == 0
                && route != null && route.visits().stream().map(RailSchedule.Visit::station).toList()
                    .equals(List.of("Orchard", "Harbour")),
                "manual driving on a parked shuttle suspends the timetable and preserves both calls");
            if (i >= 12) {
                saved(at(i, SHUTTLE), true);
                test.expect(WagonBody.attach(world, stop(i), true) == 5
                    && CAB.equals(Blocks.type(world, x + i, y + 2, z + SHUTTLE).getId())
                    && SEAT.equals(Blocks.type(world, x + i, y + 2, z + SHUTTLE + 1).getId())
                    && Bonds.release(world, BlockPos.offset(stop(i), UP)) == 4,
                    "the empty passenger bench, panel and three deck blocks return together");
            }
            platform(player, LINE, 13.5);
            recover(player, actor, then);
        });
    }

    private void recover(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        test.later(3, () -> press(player, LINE, 0));
        test.later(7, () -> {
            test.expect(parked(14, LINE) && parked(13, LINE) && at(14, LINE).mode(),
                "the platform operator stops both cars without changing the red signal");
            press(player, LINE, -1);
        });
        test.later(16, () -> {
            test.expect(cabPosition(LINE) < 14.2 && at(14, LINE).mode(), "back away from the red signal");
            press(player, LINE, 0);
        });
        test.later(30, () -> {
            int i = cab();
            test.expect(i > 6 && i < 14 && parked(i, LINE) && parked(i - 1, LINE)
                && command(LINE) == 0, "the coupled cars finish braking at track centres");
            middle(player, actor, then);
        });
    }

    private void middle(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        platform(player, WIDE, 23.5);
        test.later(4, () -> test.expect(RailRiders.board(world, actor, x + 23, y, z + WIDE)
            && mounted(actor) && !player.hasPage(), "rear passenger boards the wide train"));
        test.later(9, () -> {
            test.expect(allParked() && chair(actor, WEST, 1) && clearDeck(actor, 23, WIDE)
                && !fit(21, WIDE, hand(SEAT, 1)) && !fit(23, WIDE, hand("", 0)),
                "a separate passenger keeps all three wide frames protected from fitting changes");
            RailRiders.leave(world, actor);
        });
        test.later(15, () -> {
            test.expect(clear(actor), "release the wide passenger before approaching the controls");
            platform(player, WIDE, 23.5);
        });
        test.later(19, () -> {
            test.expect(!RailRiders.board(world, actor, x + 22, y, z + WIDE) && lit(WIDE, "Brake"),
                "the middle car has an independent panel and no chair");
            press(player, WIDE, 2);
        });
        // A correct final distance can hide alternating corrections across rail joints.
        double[] lastX = {Double.NaN};
        for (int tick = 21; tick < 33; tick++) {
            test.later(tick, () -> {
                double now = cabPosition(WIDE);
                if (Double.isFinite(lastX[0])) {
                    double step = lastX[0] - now;
                    test.expect(standing(player) && Math.abs(step - 1.0 / 6) < .001 && lit(WIDE, "Ahead"),
                        "the wide panel crosses a joint at an even full-speed step · " + step);
                }
                lastX[0] = now;
            });
        }
        test.later(33, () -> {
            int i = cab(WIDE);
            test.expect(i > 15 && at(i, WIDE).heading() == WEST && at(i, WIDE).index() == 1
                && at(i, WIDE).phase() != 0, "request a reversal while the middle car is between centres");
            platform(player, WIDE, 21.5);
            press(player, WIDE, -2);
        });
        test.later(51, () -> {
            int i = cab(WIDE);
            test.expect(i > 15 && at(i, WIDE).heading() == EAST && at(i, WIDE).index() == 1
                && new ItemStack(CartWorks.bogie(Rail.WIDE)).equals(at(i, WIDE).frame())
                && at(i + 1, WIDE).index() == 0 && lit(WIDE, "Reverse"),
                "the wide train changes ends without moving the controls to a different car");
            if (i > 15) for (int j = i - 1; j <= i + 1; j++) saved(at(j, WIDE), true);
            releasedAt = cabPosition(WIDE);
            platform(player, WIDE, 24.5);
            look(actor, SOUTH);
        });
        test.later(57, () -> {
            test.expect(standing(player) && facing(actor, SOUTH) && command(WIDE) == -2
                && Math.abs(cabPosition(WIDE) - releasedAt - 1) < .001,
                "Reverse Fast stays selected for one block in six ticks while looking away");
            press(player, WIDE, 0);
        });
        test.later(72, () -> {
            test.expect(allParked() && command(WIDE) == 0 && lit(WIDE, "Brake") && standing(player),
                "braking the moving middle panel parks all three frames without seating the operator");
            keyboard(player, actor, then);
        });
    }

    private void key(PretendPlayer visitor, String name, boolean pressed) {
        visitor.input("Kinetic_Drive_" + name, pressed ? InputActionTrigger.Started : InputActionTrigger.Completed);
    }

    private void tap(PretendPlayer visitor, String name) {
        key(visitor, name, true);
        key(visitor, name, false);
    }

    private int throttle(int row) { return RailRiders.throttle(world, x + cab(row), y, z + row); }

    private void keyboard(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        byte before = bar.getActiveSlot();
        if (before < 0) bar.setActiveSlot((byte) 0, actor, actor.getStore());
        byte active = bar.getActiveSlot();
        int count = bar.getInventory().getCapacity();
        platform(player, WIDE, cabPosition(WIDE));
        double start = cabPosition(WIDE);
        test.later(4, () -> {
            key(player, "Ahead", true);
            test.expect(throttle(WIDE) == 0, "a brake press alone does not capture hotbar changes");
        });
        test.later(8, () -> {
            test.expect(allParked(), "W by itself does not start the train");
            key(player, "Ahead", false);
            press(player, WIDE, 0);
            tap(player, "Toggle");
        });
        test.later(13, () -> {
            test.expect(throttle(WIDE) == 9, "opt into keyboard drive at half throttle");
            test.expect(player.requestHotbar(active, Math.floorMod(active - 1, count)), "cab handles the adjacent hotbar request");
        });
        test.later(18, () -> {
            test.expect(throttle(WIDE) == 10 && bar.getActiveSlot() == active, "wheel wraps without changing the held item · "
                + throttle(WIDE) + " · " + bar.getActiveSlot() + " vs " + active);
            key(player, "Raise", true);
            key(player, "Raise", true);
        });
        test.later(22, () -> {
            test.expect(throttle(WIDE) == 11, "duplicate key-down changes throttle only once");
            key(player, "Raise", false);
            for (int i = 0; i < 10; i++) tap(player, "Raise");
        });
        test.later(27, () -> {
            test.expect(throttle(WIDE) == 18, "cap throttle at the eighteenth step");
            key(player, "Ahead", true);
        });
        test.later(40, () -> {
            test.expect(command(WIDE) == 1 && cabPosition(WIDE) < start - 1 && standing(player),
                "holding W runs the train while the operator stands beside the cab");
            test.expect("Throttle  18 / 18".equals(player.cab.get("Throttle")) && "Ahead".equals(player.cab.get("Order"))
                && player.cab.getOrDefault("Speed", "").contains("blocks/s") && !player.hasPage(),
                "the driving HUD reports current speed, order and throttle · " + player.cab);
            key(player, "Ahead", false);
        });
        test.later(57, () -> {
            test.expect(allParked() && command(WIDE) == 0 && throttle(WIDE) == 18, "key release parks at the next rail centre");
            key(player, "Reverse", true);
        });
        test.later(66, () -> {
            test.expect(command(WIDE) == -1, "S reverses a stopped consist");
            platform(player, WIDE, 4.5);
        });
        test.later(84, () -> {
            test.expect(allParked() && throttle(WIDE) == 0, "leaving control range ends keyboard drive and parks the train");
            test.expect(player.cab.isEmpty(), "leaving the cab clears its HUD");
            key(player, "Reverse", false);
            bar.setActiveSlot(before, actor, actor.getStore());
            tidy();
            Runnable cross = () -> junction(player, false, true,
                () -> junction(player, true, true, () -> departure(player, then)));
            test.later(4, () -> junction(player, false, false, () -> junction(player, true, false, cross)));
        });
    }

    private String mapId;

    private void departure(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        for (int i = 4; i <= 15; i++) {
            for (int j = -2; j <= 2; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, i == 5 || i == 13 ? Rail.STOP : Rail.STRAIGHT, EAST);
        }
        player.stand(x + 5.5, y, z + LINE + 2.5);
        long first = BlockPos.pack(x + 5, y, z + LINE), last = BlockPos.pack(x + 13, y, z + LINE);
        test.later(5, () -> {
            var passenger = new RailWait(RailWait.Kind.PLAYERS, RailWait.Comparison.GREATER, 0, "", false);
            var vacancy = new RailWait(RailWait.Kind.UNWATCHED, RailWait.Comparison.EXACT, 0, "", false);
            var order = new RailSchedule(List.of(
                new RailSchedule.Visit("Mill", RailSchedule.Action.VISIT, 0, 100, List.of(passenger)).delayTicks(17),
                new RailSchedule.Visit("Hill", RailSchedule.Action.VISIT, 0, 5, List.of(vacancy))), false);
            test.expect(RailDispatch.name(world, first, "Mill") && RailDispatch.name(world, last, "Hill")
                && use(5, LINE, Railways.WAGON, true) == PARKED && fit(5, LINE, hand(SEAT, 1))
                && RailDispatch.automatic(world, first, order) && RailDispatch.order(world, first) == null
                && use(5, LINE, "", false) == RELEASED,
                "start a slow passenger trip with an out-of-view final stop");
        });
        test.later(26, () -> {
            var order = RailDispatch.order(world, first);
            test.expect(at(5, LINE).phase() == 0 && order != null && order.remaining() < 0,
                "the platform waits when the player count equals a strict lower bound");
            mapId = RailMapTests.station(test, world, player, x, z + LINE);
            test.expect(RailRiders.board(world, actor, x + 5, y, z + LINE), "one live passenger boards the waiting train");
        });
        test.later(39, () -> {
            var order = RailDispatch.order(world, first);
            test.expect(order != null && order.remaining() > 0 && order.remaining() < 17, "boarding starts the seventeen-tick timer");
            var station = at(5, LINE);
            var saved = Rail.CODEC.decode(Rail.CODEC.encode(station, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.stationRoute() != null && saved.stationRoute().remaining() < 0
                && saved.stationRoute().next().ticks() == 17 && station.clone().stationRoute().index() == 0,
                "the station template survives reload independently of progress on its train");
        });
        test.later(118, () -> {
            RailMapTests.moving(test, world, player, x, z + LINE, mapId);
            double peak = 0;
            for (int i = 5; i <= 13; i++) peak = Math.max(peak, at(i, LINE).speed());
            test.expect(mounted(actor) && Math.abs(peak - 1.4) < .0001,
                "5% of 28 blocks per second caps the live passenger service at 1.4 · " + peak);
            put(10, 2, LINE, "Rock_Stone");
        });
        test.later(169, () -> {
            test.expect(at(9, LINE).occupied() && at(9, LINE).phase() == 0 && mounted(actor),
                "a low beam in the seated passenger's path still holds the train · " + (position(actor) - .5));
            put(10, 2, LINE, "air");
        });
        test.later(312, () -> {
            test.expect(at(13, LINE).occupied() && !at(13, LINE).parked() && at(13, LINE).phase() == 0
                && mounted(actor), "the passenger's own station view holds the service");
            RailRiders.leave(world, actor);
        });
        test.later(320, () -> {
            test.expect(!at(13, LINE).parked(), "a dismounted passenger still watches the station");
            player.stand(x - 320 + 5.5, y, z + LINE + 2.5);
        });
        test.later(401, () -> {
            test.expect(at(13, LINE).parked(), "when the station leaves all player views, the train completes its route");
            if (at(13, LINE).parked()) {
                fit(13, LINE, hand("", 0));
                use(13, LINE, "", true);
            }
            prepare();
            put(6, 0, LINE + 2, "Rock_Stone");
            platform(player, LINE, 6.5);
            rail(6, LINE, Rail.STOP, EAST);
            for (int i = 5; i <= 7; i++) put(i, 1, LINE, "Wood_Hardwood_Planks");
            put(6, 2, LINE, CAB);
            put(5, 2, LINE, Instruments.BELL);
            put(7, 2, LINE, SteamPower.WHISTLE);
            put(7, 1, LINE - 1, "Wood_Hardwood_Planks");
            put(7, 2, LINE - 1, "Signals_Note_Block");
            put(5, 1, LINE - 1, "Rock_Stone");
            put(5, 2, LINE - 1, "Signals_Bell");
            test.later(6, () -> whistles(player, then));
        });
    }

    private void whistles(PretendPlayer player, Runnable then) {
        var base = BlockPos.pack(x + 6, y, z + LINE);
        var top = BlockPos.offset(base, UP);
        var east = BlockPos.offset(top, EAST);
        var west = BlockPos.offset(top, WEST);
        var note = "SFX_Kinetic_Whistle_High_2";
        var notes = BlockPos.offset(east, Direction.NORTH);
        var chime = BlockPos.offset(west, Direction.NORTH);
        test.expect(Blocks.setState(world, x + 7, y + 2, z + LINE - 1, "Pitch7"), "set the onboard note to pitch seven");
        SteamPower.adjust(world, x + 7, y + 2, z + LINE, false);
        SteamPower.changeRegister(world, x + 7, y + 2, z + LINE, false);
        test.expect(use(6, LINE, Railways.WAGON, true) == PARKED
            && Bonds.join(world, top, east) == 1 && Bonds.join(world, top, west) == 1
            && Bonds.join(world, top, BlockPos.offset(top, UP)) == 1
            && Bonds.join(world, east, BlockPos.offset(east, UP)) == 1
            && Bonds.join(world, west, BlockPos.offset(west, UP)) == 1
            && Bonds.join(world, east, notes) == 1 && Bonds.join(world, west, chime) == 1
            && Bonds.join(world, notes, BlockPos.offset(notes, UP)) == 1
            && Bonds.join(world, chime, BlockPos.offset(chime, UP)) == 1
            && WagonBody.attach(world, base, false) == 10, "lift a tuned whistle, two bells and a note block beside the cab");
        saved(at(6, LINE), true);
        var sounds = new AtomicInteger();
        int tuned = SoundEvent.getAssetMap().getIndexOrDefault(note, -1);
        int bell = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Chime", -1);
        int stock = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Rail_Whistle", -1);
        int bass = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Signals_Bass_7", -1);
        int ring = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Signals_Bell", -1);
        var played = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        var uuid = player.ref().getUuid();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (uuid.equals(who.getUuid()) && packet instanceof PlaySoundEvent3D sound) {
                if (sound.soundEventIndex == tuned || sound.soundEventIndex == bell
                        || sound.soundEventIndex == bass || sound.soundEventIndex == ring) played.add(sound.soundEventIndex);
                if (sound.soundEventIndex == tuned) sounds.getAndUpdate(n -> n | 1);
                if (sound.soundEventIndex == bell) sounds.getAndUpdate(n -> n | 2);
                if (sound.soundEventIndex == stock) sounds.getAndUpdate(n -> n | 4);
            }
        });
        test.expect(RailRiders.operate(world, x + 6, y, z + LINE, 3), "play the mounted instruments from the cab");
        test.later(5, () -> {
            test.expect(tuned >= 0 && bell >= 0 && sounds.get() == 3, "the tuned note and bell replace the stock train horn · " + sounds.get());
            played.clear();
            var score = new RailSchedule(List.of(new RailSchedule.Visit("Overture", RailSchedule.Action.VISIT, 0)), false);
            test.expect(RailDispatch.name(world, base, "Overture") && RailDispatch.program(world, base, score)
                && use(6, LINE, "", false) == RELEASED, "release the musical service for its platform call");
        });
        test.later(30, () -> {
            PacketAdapters.deregisterOutbound(watcher);
            test.expect(bass >= 0 && ring >= 0 && played.size() == 4 && played.subList(0, 2).containsAll(List.of(bass, tuned))
                    && played.subList(2, 4).containsAll(List.of(bell, ring)),
                "arrival plays the forward whistle and tuned wooden-deck note, then both rear bells once · " + played);
            test.expect(WagonBody.attach(world, base, true) == 10
                && Blocks.state(world, x + 7, y + 2, z + LINE - 1).equals("Pitch7")
                && SteamPower.at(world, x + 7, y + 2, z + LINE) instanceof SteamPart.Whistle whistle
                && note.equals(whistle.tone()) && whistle.detached(), "lower a dry whistle with the same high note");
            Bonds.release(world, top);
            use(6, LINE, "", true);
            prepare();
            sections(player, then);
        });
    }

    private void sections(PretendPlayer player, Runnable then) {
        for (int i = 4; i <= 8; i++) rail(i, LINE, i == 6 ? Rail.SIGNAL : Rail.STRAIGHT, EAST);
        rail(5, LINE - 1, Railways.WIDE_TRACK.get(Rail.STRAIGHT), EAST);
        var actor = player.ref().getReference();
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        if (active < 0) bar.setActiveSlot((byte) 0, actor, actor.getStore());
        short slot = bar.getActiveSlot();
        var before = bar.getInventory().getItemStack(slot);
        var uuid = player.ref().getUuid();
        var marks = new java.util.concurrent.ConcurrentHashMap<Integer, Integer>();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (uuid.equals(who.getUuid()) && packet instanceof SpawnParticleSystem effect
                && "Kinetic_Rail_Section".equals(effect.particleSystemId) && effect.color != null) {
                var point = effect.position;
                var key = (int) Math.floor(point.x) - x + 100 * ((int) Math.floor(point.z) - z - LINE);
                var c = effect.color;
                marks.put(key, (c.red & 255) << 16 | (c.green & 255) << 8 | c.blue & 255);
            }
        });
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(Railways.TRACK.get(Rail.SIGNAL)));
        test.later(16, () -> {
            RailMapTests.signal(test, world, player, x, z + LINE, true);
            Integer a = marks.get(4), b = marks.get(8);
            test.expect(a != null && b != null && a.equals(marks.get(5)) && b.equals(marks.get(7)) && !a.equals(b),
                "a held signal colours both sides according to their section · " + marks);
            test.expect(Integer.valueOf(0xffffff).equals(marks.get(6)) && !marks.containsKey(-95),
                "a white boundary separates the sections and the other gauge stays hidden");
            bar.getInventory().setItemStackForSlot(slot, before);
            if (active < 0) bar.setActiveSlot(active, actor, actor.getStore());
            marks.clear();
            test.later(12, () -> {
                PacketAdapters.deregisterOutbound(watcher);
                RailMapTests.signal(test, world, player, x, z + LINE, false);
                test.expect(marks.isEmpty(), "putting the signal away ends the private track view");
                prepare();
                crossing(player, then);
            });
        });
    }

    private void crossing(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var stats = ref.getStore().getComponent(ref, EntityStatMap.getComponentType());
        int health = DefaultEntityStatTypes.getHealth();
        boolean creative = Creatures.isCreative(ref.getStore(), ref);
        stats.maximizeStatValue(health);
        float before = stats.get(health).get();
        int siding = LINE + 2;
        for (int i = 2; i <= 22; i++) {
            put(i, -1, siding, "Rock_Stone");
            rail(i, siding, i == 2 || i == 22 ? Rail.STOP : Rail.STRAIGHT, EAST);
            put(i, -1, LINE, "Rock_Stone");
            rail(i, LINE, i == 2 || i == 22 ? Rail.STOP : Rail.STRAIGHT, EAST);
        }
        player.stand(x + 4.5, y, z + LINE + .5);
        player.forgetPushes();
        test.later(5, () -> {
            var route = new RailSchedule(List.of(new RailSchedule.Visit("Reach", RailSchedule.Action.VISIT, 0)), false);
            test.expect(use(2, LINE, Railways.WAGON, true) == PARKED
                && RailDispatch.name(world, BlockPos.pack(x + 22, y, z + LINE), "Reach")
                && RailDispatch.program(world, BlockPos.pack(x + 2, y, z + LINE), route)
                && use(2, LINE, "", false) == RELEASED, "start a train toward a level crossing");
        });
        test.later(53, () -> {
            test.expect(at(3, LINE).occupied() && stats.get(health).get() == before && player.pushes().isEmpty(),
                "a train at yard speed waits for someone to step off the track");
            var details = com.hytaleinfinite.api.inspect.Inspector.inspect(world, x + 3, y, z + LINE);
            test.expect(details.stream().anyMatch(line -> line.contains("Player or animal on the track"))
                    && details.stream().noneMatch(line -> line.contains("Wagon body blocked")),
                "the crossing warning distinguishes a person from a carriage obstruction · " + details);
            player.stand(x + 11.5, y, z + LINE + .5);
        });
        test.later(112, () -> {
            var route = new RailSchedule(List.of(new RailSchedule.Visit("Siding", RailSchedule.Action.VISIT, 0)), false);
            test.expect(use(2, siding, CartWorks.CART, true) == PARKED
                && RailDispatch.name(world, BlockPos.pack(x + 22, y, z + siding), "Siding")
                && RailDispatch.program(world, BlockPos.pack(x + 2, y, z + siding), route)
                && use(2, siding, "", false) == RELEASED, "run a workshop cart down the parallel crossing");
        });
        boolean[] fast = {false};
        for (int t = 153; t <= 208; t++) test.later(t, () -> {
            for (int i = 4; i <= 10; i++) if (at(i, siding).speed() > 5) fast[0] = true;
        });
        test.later(152, () -> {
            float loss = before - stats.get(health).get();
            long kicks = player.pushes().stream().filter(v -> v.x > 1 && v.y > 1).count();
            test.expect(creative ? loss == 0 && kicks == 0 : loss > 5 && loss <= 16 && kicks == 1,
                "a passing train deals one speed-based hit and a forward lift, exempting creative · "
                    + loss + " / " + player.pushes());
            stats.maximizeStatValue(health);
            player.forgetPushes();
            player.stand(x + 11.5, y, z + siding + .5);
        });
        test.later(233, () -> {
            test.expect(fast[0] && at(10, siding).occupied() && stats.get(health).get() == before && player.pushes().isEmpty(),
                "a fast cart waits without hitting a pedestrian · fast " + fast[0] + " · " + player.pushes());
            clear(2, siding, 22, siding);
            test.expect(at(22, LINE).parked() && use(22, LINE, "", true) == RECOVERED,
                "the express clears a person on the line and completes its trip");
            headOn(player, then);
        });
    }

    private void headOn(PretendPlayer player, Runnable then) {
        platform(player, LINE, 11.5);
        player.forgetParticles();
        test.expect(use(5, LINE, Railways.WAGON, true) == PARKED && use(18, LINE, Railways.WAGON, true) == PARKED
            && RailOrders.wrench(world, x + 18, y, z + LINE, false) == REVERSED
            && use(5, LINE, "Ingredient_Charcoal", true) == FUELED && use(18, LINE, "Ingredient_Charcoal", true) == FUELED
            && use(5, LINE, "Rock_Stone", false) == LOADED && use(18, LINE, "Wood_Hardwood_Planks", false) == LOADED
            && use(5, LINE, "", false) == RELEASED && use(18, LINE, "", false) == RELEASED,
            "send two loaded trains toward one another on unprotected straight track");
        test.later(105, () -> {
            int count = 0;
            for (int i = 2; i <= 22; i++) {
                var rail = at(i, LINE);
                if (!rail.occupied()) continue;
                count++;
                var item = rail.heading() == EAST ? "Rock_Stone" : "Wood_Hardwood_Planks";
                var persisted = Rail.CODEC.decode(Rail.CODEC.encode(rail, new ExtraInfo()), new ExtraInfo());
                test.expect(rail.derailed() && rail.parked() && rail.phase() == 0 && persisted.derailed()
                    && persisted.clone().derailed() && new ItemStack(item).equals(persisted.cargo())
                    && use(i, LINE, "", false) == DERAILED, "a crashed train keeps its freight and brake across reload · " + i);
                test.expect(RailOrders.wrench(world, x + i, y, z + LINE, false) == RERAILED
                    && !rail.derailed() && rail.parked() && use(i, LINE, "", true) == COLLECTED
                    && use(i, LINE, "", true) == RECOVERED, "wrench recovery leaves a parked, unloadable train");
            }
            test.expect(count == 2 && player.particles().stream().anyMatch(p -> p.startsWith("Kinetic_Splash_Ember "))
                && player.particles().stream().filter(p -> p.startsWith("Kinetic_Fan_Smoke ")).count() > 6,
                "one collision flash and lingering smoke with both trains accounted for · " + count);
            prepare();
            bareCart(player, () -> visitors(player, then));
        });
    }

    private void bareCart(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        pivot = null;
        platform(player, LINE, 5.5);
        for (int i = 3; i <= 10; i++) {
            for (int j = -1; j <= 1; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, i == 8 ? Rail.POWERED : Rail.STRAIGHT, EAST);
        }
        test.later(5, () -> {
            test.expect(use(5, LINE, CartWorks.CART, true) == PARKED, "set down a workshop cart with no chair");
            put(5, 2, LINE, "Rock_Stone");
            test.expect(!RailRiders.board(world, actor, x + 5, y, z + LINE), "a bare cart still checks passenger headroom");
            put(5, 2, LINE, "air");
            test.expect(RailRiders.board(world, actor, x + 5, y, z + LINE) && mounted(actor),
                "board an empty workshop cart without spending a chair");
        });
        test.later(29, () -> test.expect(mounted(actor) && position(actor) > 6.5,
            "the cart carries its seated passenger across joints"));
        test.later(59, () -> {
            test.expect(mounted(actor) && at(8, LINE).occupied() && at(8, LINE).phase() == 0
                && at(8, LINE).contents().equals(List.of(new ItemStack(CartWorks.CART))),
                "the brake stops one occupied cart with no extra paid items");
            RailRiders.leave(world, actor);
        });
        test.later(67, () -> {
            test.expect(clear(actor) && use(8, LINE, "", false) == POWER && use(8, LINE, "", false) == PARKED
                && use(8, LINE, "", true) == RECOVERED, "dismount and recover just the original workshop cart");
            prepare();
            then.run();
        });
    }

    private void visitors(PretendPlayer player, Runnable then) {
        platform(player, LINE, 5.5);
        for (int i = 3; i <= 13; i++) {
            for (int j = -1; j <= 1; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, i == 10 ? Rail.POWERED : Rail.STRAIGHT, EAST);
        }
        put(4, -1, 19, "Rock_Stone");
        put(4, 0, 19, SEAT);
        test.later(5, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED && fit(5, LINE, hand(SEAT, 1)),
                "park a wagon with a free chair");
            var store = world.getEntityStore().getStore();
            var a = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + 5.5, y + .32, z + LINE + .5), new Rotation3f());
            var b = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + 4.5, y + .39, z + 19.5), new Rotation3f());
            if (!test.expect(a != null && b != null, "spawn two native visitors")) {
                then.run();
                return;
            }
            var bird = a.first();
            var fixed = b.first();
            test.expect(!RailRiders.board(world, bird, x + 4, y, z + 19), "an animal cannot board from a distance");
            test.later(11, () -> {
                pivot = null;
                var names = RailRiders.seatedNames(world, BlockPos.pack(x + 5, y, z + LINE));
                test.expect(at(5, LINE).parked() && mounted(bird) && List.of("Chicken").equals(names),
                    "an animal walking onto a parked cart rides without releasing the brake · " + names);
                test.expect(RailRiders.riding(world, fixed) && "Occupied".equals(Blocks.state(world, x + 4, y, z + 19)),
                    "a small animal walking over a fixed chair is seated");
                put(4, 0, 19, "air");
                test.expect(!fit(5, LINE, hand("", 0)) && use(5, LINE, "", false) == RELEASED,
                    "a seated creature prevents stripping its chair but can take the train");
            });
            test.later(43, () -> {
                test.expect(!RailRiders.riding(world, fixed) && fixed.isValid()
                    && store.getComponent(fixed, MountedComponent.getComponentType()) == null, "removing the chair frees its visitor");
                if (fixed.isValid()) store.removeEntity(fixed, RemoveReason.REMOVE);
                test.expect(bird.isValid() && position(bird) > 6 && mounted(bird), "the passenger follows its wagon in transit · " + (bird.isValid() ? position(bird) : "lost"));
                platform(player, LINE, 10.5);
            });
            test.later(95, () -> {
                test.expect(at(10, LINE).occupied() && mounted(bird), "the creature stays mounted through braking · " + (bird.isValid() ? position(bird) : "lost"));
                var result = hit(player.ref().getReference(), LINE, SEAT, new Vector3d(0, -4, 0), false, 10.5);
                test.expect(result.used, "aim at the occupied chair and press F to release the animal");
            });
            test.later(102, () -> {
                test.expect(bird.isValid() && clear(bird) && !RailRiders.board(world, bird, x + 10, y, z + LINE),
                    "the bird is free and cannot be recaptured immediately");
                if (bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
                prepare();
                leadPassenger(player, () -> coachChair(player, () -> coachMill(player, () -> coachCargo(player,
                    () -> coachSwitches(player, () -> coachDoors(player, () -> conductor(player, then)))))));
            });
        });
    }

    private void leadPassenger(PretendPlayer player, Runnable then) {
        platform(player, LINE, 5.5);
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        if (active < 0) bar.setActiveSlot((byte) 0, actor, store);
        short slot = bar.getActiveSlot();
        var before = bar.getInventory().getItemStack(slot);
        var rope = new ItemStack("Deco_Rope");
        bar.getInventory().setItemStackForSlot(slot, rope, false);
        for (int i = 3; i <= 7; i++) {
            for (int j = -2; j <= 1; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, Rail.STRAIGHT, EAST);
        }
        put(5, 0, LINE - 1, "Rock_Stone");
        put(5, 1, LINE - 1, "Rock_Stone");
        Runnable finish = () -> {
            bar.getInventory().setItemStackForSlot(slot, before, false);
            if (active < 0) bar.setActiveSlot(active, actor, store);
            prepare();
            then.run();
        };
        test.later(5, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED && fit(5, LINE, hand(SEAT, 1)),
                "park a second chair for an animal on the platform");
            var origin = new Vector3d(x + 5.5, y + .01, z + LINE - 1.5);
            var spawned = NPCPlugin.get().spawnNPC(store, "Chicken", null, origin, new Rotation3f());
            if (!test.expect(spawned != null, "a small passenger two blocks from the chair")) {
                finish.run();
                return;
            }
            var bird = spawned.first();
            test.later(5, () -> {
                test.expect(hit(actor, LINE, SEAT, new Vector3d(0, -4, 0), false, 5.5).used,
                    "use the rope on a stopped seat");
            });
            test.later(9, () -> {
                test.expect(!RailRiders.riding(world, bird) && !RailRiders.riding(world, actor),
                    "a wall stops the rope without seating the handler");
                put(5, 0, LINE - 1, "air");
                put(5, 1, LINE - 1, "air");
                store.getComponent(bird, TransformComponent.getComponentType()).teleportPosition(origin);
                test.expect(hit(actor, LINE, SEAT, new Vector3d(0, -4, 0), false, 5.5).used, "guide a bird to the same seat");
            });
            test.later(14, () -> {
                pivot = null;
                test.expect(mounted(bird) && at(5, LINE).parked() && !RailRiders.riding(world, actor)
                    && rope.equals(bar.getInventory().getItemStack(slot)),
                    "a clear rope route seats only the bird and keeps the rope and brake");
                test.expect(hit(actor, LINE, SEAT, new Vector3d(0, -4, 0), false, 5.5).used,
                    "the occupied seat still lets its passenger off");
            });
            test.later(25, () -> {
                test.expect(clear(bird), "the roped passenger can walk again");
                if (bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
                finish.run();
            });
        });
    }

    private void coachChair(PretendPlayer player, Runnable then) {
        platform(player, LINE, 5.5);
        var actor = player.ref().getReference();
        String chair = "Furniture_Village_Chair";
        for (int i = 3; i <= 13; i++) {
            for (int j = -1; j <= 1; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, i == 10 ? Rail.POWERED : Rail.STRAIGHT, EAST);
        }
        put(10, 1, LINE + 1, "Rock_Stone");
        var stop = BlockPos.pack(x + 5, y, z + LINE);
        var deck = BlockPos.offset(stop, UP);
        test.later(4, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED, "park a coach for an ordinary chair");
            put(5, 1, LINE, "Wood_Hardwood_Planks");
            put(5, 2, LINE, chair);
            test.expect(Bonds.join(world, deck, BlockPos.offset(deck, UP)) == 1
                && WagonBody.attach(world, stop, false) == 2, "mount the chair with its back and floor");
        });
        test.later(10, () -> {
            var result = hit(actor, LINE, chair, new Vector3d(0, -4, 0), false, 5.5);
            test.expect(result.used, "aim at the ordinary carriage chair and press F");
        });
        test.later(16, () -> test.expect(mounted(actor) && position(actor) > 5.5,
            "boarding the free chair releases a coach without driving controls"));
        test.later(93, () -> {
            test.expect(at(10, LINE).occupied() && mounted(actor) && Math.abs(position(actor) - 10.5) < .25,
                "the native passenger chair keeps the player aboard through braking · " + position(actor));
            test.expect(RailRiders.leave(world, actor), "request a safe exit at the braking stop");
        });
        // A coach without its parking brake set retries an obstructed exit for up to a rail cell.
        test.later(108, () -> {
            test.expect(clear(actor), "the passenger has dismounted before the rail switches");
            platform(player, LINE, 10.5);
            var power = use(10, LINE, "", false);
            var park = use(10, LINE, "", false);
            test.expect(power == POWER && park == PARKED,
                "switch on the brake track and park the empty coach · " + power + " / " + park);
        });
        test.later(111, () -> {
            test.expect(!RailRiders.riding(world, actor) && WagonBody.attach(world, BlockPos.pack(x + 10, y, z + LINE), true) == 2
                && chair.equals(Blocks.type(world, x + 10, y + 2, z + LINE).getId()),
                "return an ordinary chair after the passenger steps off · " + at(10, LINE).bodyStatus());
            prepare();
            then.run();
        });
    }

    private static boolean switched(Rail rail, String id) {
        var cargo = RailWorkshopCargo.aboard(rail);
        return cargo != null && rail.body() != null && rail.body().parts().stream()
            .anyMatch(part -> part.id().equals(id) && cargo.active(part));
    }

    private void coachDoors(PretendPlayer player, Runnable then) {
        String door = "Furniture_Crude_Door", gate = "Wood_Softwood_Fence_Gate";
        platform(player, LINE, 5.5);
        var actor = player.ref().getReference();
        long car = BlockPos.pack(x + 5, y, z + LINE);
        long floor = BlockPos.offset(car, UP), next = BlockPos.offset(floor, EAST);
        for (int i = 3; i <= 13; i++) {
            for (int j = -1; j <= 1; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, i == 10 ? Rail.POWERED : Rail.STRAIGHT, EAST);
        }
        test.later(4, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED, "park a wagon with a gate and door");
            for (int i = 5; i <= 6; i++) put(i, 1, LINE, "Wood_Hardwood_Planks");
            test.expect(Blocks.place(world, x + 5, y + 2, z + LINE, door, RotationTuple.NONE)
                && Blocks.place(world, x + 6, y + 2, z + LINE, gate, RotationTuple.NONE), "stand both panels upright");
        });
        test.later(9, () -> {
            test.expect(Bonds.join(world, floor, next) == 1 && Bonds.join(world, floor, BlockPos.offset(floor, UP)) == 1
                && WagonBody.attach(world, car, false) == 4 && Blocks.type(world, x + 5, y + 3, z + LINE) == BlockType.EMPTY,
                "lift the complete door and an unglued gate · " + at(5, LINE).bodyStatus());
            put(5, 3, LINE - 1, "Rock_Stone");
        });
        test.later(16, () -> {
            var result = hit(actor, LINE, door, new Vector3d(0, 9, 0), false, 5.5);
            test.expect(!result.used && result.events == 1 && !switched(at(5, LINE), door),
                "a block across the upper swing prevents opening · " + result.props + " props");
            put(5, 3, LINE - 1, "air");
        });
        test.later(22, () -> {
            var result = hit(actor, LINE, door, new Vector3d(0, 9, 0), false, 5.5);
            test.expect(result.used && switched(at(5, LINE), door) && WagonBody.attach(world, car, true) < 0
                && at(5, LINE).bodyStatus().contains("Close"), "open the door and protect the projecting panel · " + result.events
                + " events · " + at(5, LINE).bodyStatus());
            platform(player, LINE, 6.5);
        });
        test.later(28, () -> {
            var result = hit(actor, LINE, gate, new Vector3d(), false, 6.5);
            test.expect(result.used && switched(at(5, LINE), gate), "swing out the gate · " + result.events + " events");
            put(7, 2, LINE - 1, "Rock_Stone");
            test.expect(use(5, LINE, "", false) == RELEASED, "start with a gate beside a wall");
        });
        test.later(48, () -> {
            test.expect(switched(at(5, LINE), gate) && switched(at(5, LINE), door), "hold the train for an open gate");
            put(7, 2, LINE - 1, "air");
            platform(player, LINE, 8.5);
        });
        test.later(75, () -> {
            var result = hit(actor, LINE, gate, new Vector3d(12, 0, 5), false, -1);
            test.expect(result.used, "close the moving gate by its open panel · " + result.props + " props · " + result.events + " events");
            platform(player, LINE, 10.5);
        });
        test.later(148, () -> {
            test.expect(switched(at(10, LINE), door) && !switched(at(10, LINE), gate)
                && use(10, LINE, "", false) == POWER && use(10, LINE, "", false) == PARKED,
                "bring both hinges to the stop");
            var result = hit(actor, LINE, door, new Vector3d(14, 6, 4), false, 10.5);
            test.expect(result.used && !switched(at(10, LINE), door), "close the door by its open edge · " + result.props
                + " props · " + result.events + " events");
        });
        test.later(154, () -> {
            test.expect(WagonBody.attach(world, BlockPos.pack(x + 10, y, z + LINE), true) == 4
                && Blocks.origin(world, x + 10, y + 3, z + LINE) == BlockPos.pack(x + 10, y + 2, z + LINE)
                && gate.equals(Blocks.withoutState(Blocks.type(world, x + 11, y + 2, z + LINE)).getId()),
                "restore a closed door with both halves and the gate · " + at(10, LINE).bodyStatus());
            prepare();
            then.run();
        });
    }

    private void coachSwitches(PretendPlayer player, Runnable then) {
        String lever = "Signals_Lever", button = "Signals_Button", light = "Kinetic_Riveted_Strip_Light";
        String hatch = "Kinetic_Riveted_Floor_Hatch";
        platform(player, LINE, 5.5);
        var actor = player.ref().getReference();
        long car = BlockPos.pack(x + 5, y, z + LINE);
        long floor = BlockPos.offset(car, UP);
        for (int i = 3; i <= 13; i++) {
            for (int j = -1; j <= 1; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, i == 10 ? Rail.POWERED : Rail.STRAIGHT, EAST);
        }
        test.later(4, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED, "park a wagon with a light circuit");
            for (int i = 5; i <= 8; i++) put(i, 1, LINE, "Wood_Hardwood_Planks");
            put(5, 2, LINE, lever);
            put(6, 2, LINE, light);
            put(7, 2, LINE, button);
            put(8, 2, LINE, hatch);
        });
        test.later(9, () -> {
            long lamp = BlockPos.offset(floor, EAST), lid = BlockPos.offset(floor, 3, 0, 0);
            test.expect(Bonds.join(world, floor, lid) == 3 && Bonds.join(world, lamp, BlockPos.offset(lamp, UP)) == 1
                && Bonds.join(world, lid, BlockPos.offset(lid, UP)) == 1 && WagonBody.attach(world, car, false) == 8
                && !switched(at(5, LINE), light), "lift the deck with both switches · " + at(5, LINE).bodyStatus());
        });
        test.later(15, () -> {
            var result = hit(actor, LINE, lever, new Vector3d(0, -10, 0), true, 5.5);
            test.expect(!result.used && result.events == 1 && !switched(at(5, LINE), lever),
                "check permission before switching · " + result.props + " props");
        });
        test.later(19, () -> {
            var result = hit(actor, LINE, lever, new Vector3d(0, -10, 0), false, 5.5);
            var saved = Rail.CODEC.decode(Rail.CODEC.encode(at(5, LINE), new ExtraInfo()), new ExtraInfo());
            test.expect(result.used && switched(at(5, LINE), lever) && switched(saved, light),
                "a lever lights an adjacent strip across a save · " + result.events + " events");
        });
        test.later(25, () -> {
            var result = hit(actor, LINE, lever, new Vector3d(0, -10, 0), false, 5.5);
            test.expect(result.used && !switched(at(5, LINE), light), "switch off the carriage lamp");
            platform(player, LINE, 7.5);
        });
        test.later(31, () -> {
            var result = hit(actor, LINE, button, new Vector3d(0, -14, 0), false, 7.5);
            test.expect(result.used && switched(at(5, LINE), button) && switched(at(5, LINE), light),
                "pulse a carriage light with F · " + result.props + " props");
        });
        test.later(40, () -> {
            var result = hit(actor, LINE, hatch, new Vector3d(0, 12, 0), false, 8.5);
            test.expect(result.used && switched(at(5, LINE), hatch), "open the carriage hatch · " + result.props + " props");
            platform(player, LINE, 6.5);
        });
        test.later(71, () -> {
            test.expect(!switched(at(5, LINE), button) && !switched(at(5, LINE), light), "release the button while parked");
            test.expect(use(5, LINE, "", false) == RELEASED, "release the carriage with working switches");
        });
        test.later(93, () -> {
            var result = hit(actor, LINE, lever, new Vector3d(0, -10, 0), false, -1);
            test.expect(result.used, "operate a moving lever · " + result.props + " props · " + result.events + " events");
        });
        test.later(168, () -> {
            test.expect(switched(at(10, LINE), light) && switched(at(10, LINE), hatch)
                && use(10, LINE, "", false) == POWER && use(10, LINE, "", false) == PARKED
                && WagonBody.attach(world, BlockPos.pack(x + 10, y, z + LINE), true) == 8,
                "land the lit carriage and open hatch");
        });
        test.later(173, () -> {
            test.expect(SignalFittings.control(lever).read(world, BlockPos.pack(x + 10, y + 2, z + LINE)) > 0
                && Blocks.state(world, x + 13, y + 2, z + LINE).equals("Manual"), "return the operated controls");
            prepare();
            then.run();
        });
    }

    private void measure(Ref<EntityStore> actor, double column, String id, String input, String output, boolean deny) {
        handle(actor, column, id, new ItemStack(input), new ItemStack(output), deny);
    }

    private void handle(Ref<EntityStore> actor, double column, String id, ItemStack input, ItemStack output, boolean deny) {
        var store = actor.getStore();
        var hotbar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var contents = hotbar.getInventory();
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var old = contents.getItemStack(slot);
        try {
            if (active < 0) hotbar.setActiveSlot((byte) slot, actor, store);
            contents.setItemStackForSlot(slot, input, false);
            var result = hit(actor, LINE, id, new Vector3d(), deny, column);
            var after = contents.getItemStack(slot);
            test.expect(result.used == !deny && result.events == 1
                    && (output == null ? ItemStack.isEmpty(after) : output.equals(after)),
                "exchange the held stack on " + id + (deny ? " · denied" : " · allowed")
                    + " · " + result.props + " props, " + result.events + " events, " + after);
        } finally {
            if (ItemStack.isEmpty(old)) contents.removeItemStackFromSlot(slot, false);
            else contents.setItemStackForSlot(slot, old, false);
            if (active < 0) hotbar.setActiveSlot(active, actor, store);
        }
    }

    private void coachMill(PretendPlayer player, Runnable then) {
        platform(player, LINE, 5.5);
        var actor = player.ref().getReference();
        var stats = actor.getStore().getComponent(actor, EntityStatMap.getComponentType());
        int stamina = DefaultEntityStatTypes.getStamina();
        long car = BlockPos.pack(x + 5, y, z + LINE);
        long drive = BlockPos.offset(car, UP);
        var wheat = new ItemStack("Plant_Crop_Wheat_Item", 10);
        for (int i = 4; i <= 6; i++) {
            put(i, -1, LINE, "Rock_Stone");
            rail(i, LINE, Rail.STRAIGHT, EAST);
        }
        test.later(4, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED, "park the grain wagon");
            test.place(x + 5, y + 1, z + LINE, CarriedProduction.CRANK, Direction.DOWN);
            put(5, 2, LINE, CarriedProduction.MILL);
            put(4, 1, LINE, CarriedProduction.BASIN);
            test.expect(Blocks.place(world, x + 6, y + 1, z + LINE, CarriedProduction.CRAFTER, RotationTuple.NONE),
                "fit one crafting face alongside the mill");
        });
        test.later(9, () -> {
            var mill = Millstones.at(world, x + 5, y + 2, z + LINE);
            test.expect(mill != null && mill.port(null).insert(wheat.withQuantity(5), false) == 5
                    && Bonds.join(world, drive, BlockPos.offset(drive, UP)) == 1
                    && Bonds.join(world, drive, BlockPos.offset(drive, Direction.WEST)) == 1
                    && Bonds.join(world, drive, BlockPos.offset(drive, Direction.EAST)) == 1
                    && WagonBody.attach(world, car, false) == 4,
                "mount a hand crank, millstone, crafting face and basin · " + at(5, LINE).bodyStatus());
        });
        var feed = wheat.withQuantity(5);
        var bars = new ItemStack("Ingredient_Bar_Iron", 3);
        boolean creative = Creatures.isCreative(actor.getStore(), actor);
        test.later(11, () -> handle(actor, 5.5, CarriedProduction.MILL, feed, creative ? feed : null, false));
        test.later(12, () -> handle(actor, 4.5, CarriedProduction.BASIN, bars, bars, true));
        test.later(13, () -> handle(actor, 4.5, CarriedProduction.BASIN, bars, creative ? bars : null, false));
        test.later(14, () -> {
            stats.maximizeStatValue(stamina);
            float start = stats.get(stamina).get();
            var blocked = hit(actor, LINE, CarriedProduction.CRANK, new Vector3d(), true, 5.5);
            test.expect(!blocked.used && blocked.events == 1 && stats.get(stamina).get() == start,
                "a protected crank spends no stamina · " + blocked.props + " props, " + blocked.events + " events");
        });
        var oneBar = bars.withQuantity(1);
        test.later(17, () -> handle(actor, 6.5, CarriedProduction.CRAFTER, bars, bars, true));
        test.later(18, () -> handle(actor, 6.5, CarriedProduction.CRAFTER, bars, creative ? bars : bars.withQuantity(2), false));
        // At 32 RPM one recipe takes 75 ticks. Releasing the handle must stop before the second.
        for (int t = 16; t <= 88; t += 8) test.later(t, () -> {
            float start = stats.get(stamina).get();
            var turned = hit(actor, LINE, CarriedProduction.CRANK, new Vector3d(), false, 5.5);
            test.expect(turned.used && turned.events == 1
                    && (Creatures.isCreative(actor.getStore(), actor) || stats.get(stamina).get() < start),
                "turn the mounted crank with the usual stamina cost · " + turned.props + " props, " + turned.events + " events");
        });
        test.later(190, () -> {
            test.expect(WagonBody.attach(world, car, true) == 4, "land the grain wagon");
            test.expect(oneBar.equals(MechanicalCrafters.take(world, x + 6, y + 1, z + LINE))
                    && MechanicalCrafters.take(world, x + 6, y + 1, z + LINE) == null,
                "the unpowered crafting face keeps just the one paid ingredient");
            var basin = Basins.at(world, x + 4, y + 1, z + LINE);
            test.expect(basin != null && basin.contents().equals(List.of(bars)), "the basin takes only the authorized stack");
            if (basin != null) Basins.use(world, x + 4, y + 1, z + LINE, null, new java.util.ArrayList<>());
            var mill = Millstones.at(world, x + 5, y + 2, z + LINE);
            var stock = mill == null ? List.of() : mill.contents();
            test.expect(stock.size() == 2 && stock.contains(wheat.withQuantity(5))
                    && stock.contains(new ItemStack("Ingredient_Flour")),
                "one batch ground aboard and the other stays in the mill after release · " + stock);
            if (mill != null) Millstones.use(world, x + 5, y + 2, z + LINE, null, new java.util.ArrayList<>());
            Bonds.release(world, drive);
        });
        test.later(195, () -> {
            prepare();
            coachTransmission(player, then);
        });
    }

    private void coachTransmission(PretendPlayer player, Runnable then) {
        String clutch = "Kinetic_Clutch", gear = "Kinetic_Gearshift", lever = "Signals_Lever";
        platform(player, LINE, 5.5);
        var actor = player.ref().getReference();
        var grain = new ItemStack("Plant_Crop_Wheat_Item", 10);
        long car = BlockPos.pack(x + 5, y, z + LINE);
        long base = BlockPos.offset(car, UP), post = BlockPos.offset(base, WEST);
        int dx = x + 5, dz = z + LINE;
        for (int i = 4; i <= 6; i++) {
            put(i, -1, LINE, "Rock_Stone");
            rail(i, LINE, Rail.STRAIGHT, EAST);
        }
        test.later(4, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED, "park a wagon with a controllable drive");
            put(4, 1, LINE, "Wood_Hardwood_Planks");
            put(4, 2, LINE, lever);
            put(5, 1, LINE, CarriedProduction.MOTOR);
            put(5, 2, LINE, clutch);
            put(5, 3, LINE, gear);
            put(5, 4, LINE, CarriedProduction.MILL);
        });
        test.later(9, () -> {
            var mill = Millstones.at(world, dx, y + 4, dz);
            test.expect(mill != null && ShiftInteraction.use(world, dx, y + 2, dz)
                    && KineticSource.set(world, dx, y + 1, dz, 128) && mill.port(null).insert(grain, false) == 10
                    && Bonds.join(world, base, BlockPos.offset(base, 0, 3, 0)) == 3
                    && Bonds.join(world, base, post) == 1 && Bonds.join(world, post, BlockPos.offset(post, UP)) == 1
                    && WagonBody.attach(world, car, false) == 6 && switched(at(5, LINE), clutch),
                "carry the whole drive with the clutch disconnected · " + at(5, LINE).bodyStatus());
        });
        test.later(14, () -> {
            var result = hit(actor, LINE, clutch, new Vector3d(), true, 5.5);
            test.expect(!result.used && result.events == 1 && switched(at(5, LINE), clutch),
                "a blocked use leaves the clutch open · " + result.props + " props");
        });
        test.later(20, () -> {
            var result = hit(actor, LINE, gear, new Vector3d(), false, 5.5);
            test.expect(result.used && switched(at(5, LINE), gear), "reverse the mounted gearbox from the platform");
        });
        test.later(26, () -> {
            var result = hit(actor, LINE, lever, new Vector3d(0, -10, 0), false, 4.5);
            var saved = Rail.CODEC.decode(Rail.CODEC.encode(at(5, LINE), new ExtraInfo()), new ExtraInfo());
            test.expect(result.used && switched(saved, lever) && switched(saved, clutch) && switched(saved, gear),
                "the lever takes control of the clutch independently of a reversed gearshift across a save");
        });
        test.later(35, () -> {
            var result = hit(actor, LINE, clutch, new Vector3d(), false, 5.5);
            test.expect(!result.used && switched(at(5, LINE), clutch), "a live control blocks manual clutch changes");
        });
        test.later(70, () -> {
            var result = hit(actor, LINE, lever, new Vector3d(0, -10, 0), false, 4.5);
            test.expect(result.used && !switched(at(5, LINE), clutch), "a falling signal restores the drive");
        });
        test.later(98, () -> {
            var result = hit(actor, LINE, clutch, new Vector3d(), false, 5.5);
            test.expect(result.used && switched(at(5, LINE), clutch), "disconnect the mill by hand after one batch");
        });
        test.later(145, () -> {
            test.expect(WagonBody.attach(world, car, true) == 6
                    && KineticNetworks.isShifted(Blocks.type(world, dx, y + 2, dz))
                    && KineticNetworks.isShifted(Blocks.type(world, dx, y + 3, dz)), "land both handle positions");
            var mill = Millstones.at(world, dx, y + 4, dz);
            var stock = mill == null ? List.of() : mill.contents();
            test.expect(stock.size() == 2 && stock.contains(grain.withQuantity(5)) && stock.contains(new ItemStack("Ingredient_Flour")),
                "only the powered interval grinds aboard through the gearshift · " + stock);
            if (mill != null) Millstones.use(world, dx, y + 4, dz, null, new java.util.ArrayList<>());
            Bonds.release(world, base);
        });
        test.later(150, () -> {
            prepare();
            then.run();
        });
    }

    private void coachCargo(PretendPlayer player, Runnable then) {
        var visit = new StorageScreenTests.Visit(player, then);
        String chest = "Furniture_Crude_Chest_Small", iron = "Ingredient_Bar_Iron", stick = "Ingredient_Stick";
        // Sight both tanks from between the planks, clear of the corner of the coach.
        platform(player, LINE, 6);
        var actor = player.ref().getReference();
        long car = BlockPos.pack(x + 5, y, z + LINE);
        long floor = BlockPos.offset(car, UP), next = BlockPos.offset(floor, EAST);
        for (int i = 3; i <= 13; i++) {
            for (int j = -1; j <= 1; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, i == 10 ? Rail.POWERED : Rail.STRAIGHT, EAST);
        }
        test.later(4, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED, "park a wagon with two kinds of storage");
            put(5, 1, LINE, "Wood_Hardwood_Planks");
            put(6, 1, LINE, "Wood_Hardwood_Planks");
            put(5, 2, LINE, MobileWorkshop.CHEST);
            put(6, 2, LINE, chest);
            put(4, 1, LINE, KineticTank.BLOCK);
            put(7, 1, LINE, MobileWorkshop.TANK);
        });
        test.later(9, () -> {
            var portable = MobileHold.at(world, x + 5, y + 2, z + LINE);
            var wooden = BlockMotion.storage(world, BlockPos.offset(next, UP));
            test.expect(portable != null && portable.port(null).insert(new ItemStack(iron, 7), false) == 7
                && wooden != null && ItemStack.isEmpty(wooden.addItemStack(new ItemStack(stick, 13)).getRemainder())
                && Bonds.join(world, floor, next) == 1 && Bonds.join(world, floor, BlockPos.offset(floor, UP)) == 1
                && Bonds.join(world, next, BlockPos.offset(next, UP)) == 1
                && Bonds.join(world, floor, BlockPos.offset(floor, Direction.WEST)) == 1
                && Bonds.join(world, next, BlockPos.offset(next, EAST)) == 1 && WagonBody.attach(world, car, false) == 6,
                "mount two paid chests and two tanks · " + at(5, LINE).bodyStatus());
        });
        test.later(12, () -> measure(actor, 4.5, KineticTank.BLOCK, LiquidMeasure.WATER, LiquidMeasure.WATER, true));
        test.later(13, () -> measure(actor, 4.5, KineticTank.BLOCK, LiquidMeasure.WATER, LiquidMeasure.BUCKET, false));
        test.later(14, () -> measure(actor, 7.5, MobileWorkshop.TANK, LiquidMeasure.MUG, LiquidMeasure.TANKARD, false));
        test.later(16, () -> measure(actor, 4.5, KineticTank.BLOCK, LiquidMeasure.TANKARD, LiquidMeasure.MUG, false));
        test.later(15, () -> {
            var refused = hit(actor, LINE, chest, new Vector3d(0, -4, 0), true, 6.5);
            test.expect(!refused.used && refused.events == 1 && !player.hasPage(), "protect the rail before opening carriage cargo");
        });
        test.later(18, () -> {
            var result = hit(actor, LINE, chest, new Vector3d(0, -4, 0), false, 6.5);
            test.expect(result.used, "press F directly on a wooden chest aboard a coach · " + result.props);
        });
        test.later(24, () -> {
            test.expect(player.hasPage() && player.slots("Cargo0").equals(List.of("13 " + stick)),
                "start on the selected wooden chest · " + player.text("PageNumber"));
            test.expect(use(5, LINE, "", false) == RELEASED, "release the train with the cargo page open");
            player.click("Cargo0", 0, true);
        });
        test.later(33, () -> {
            test.expect(visit.count(stick) == 1 && player.slots("Cargo0").equals(List.of("12 " + stick)),
                "take just one stick while the coach moves");
            player.click("Next");
        });
        test.later(40, () -> {
            test.expect(player.slots("Cargo0").equals(List.of("7 " + iron)), "reach the other chest across a rail joint");
            player.click("Cargo0", 0, false);
        });
        test.later(51, () -> {
            test.expect(visit.count(iron) == 7 && player.slots("Cargo0").equals(List.of("")), "collect one paid stack in transit");
            player.click("Previous");
        });
        test.later(113, () -> {
            test.expect(player.hasPage() && player.slots("Cargo0").equals(List.of("12 " + stick)),
                "return to the original box at the stop");
            test.expect(use(10, LINE, "", false) == POWER && use(10, LINE, "", false) == PARKED
                && WagonBody.attach(world, BlockPos.pack(x + 10, y, z + LINE), true) == 6, "land both open chests and both tanks");
            player.click("Cargo0", 0, false);
        });
        test.later(119, () -> {
            var landed = BlockMotion.storage(world, BlockPos.pack(x + 11, y + 2, z + LINE));
            var portable = MobileHold.at(world, x + 10, y + 2, z + LINE);
            test.expect(!player.hasPage() && visit.count(stick) == 1 && visit.count(iron) == 7
                && landed != null && new ItemStack(stick, 12).equals(landed.getItemStack((short) 0))
                && portable != null && portable.contents().isEmpty(), "a stale page cannot take a second copy at set-down");
            if (landed != null) landed.clear();
            var regular = FluidLookup.find(world, x + 9, y + 1, z + LINE, UP);
            var mobile = FluidLookup.find(world, x + 12, y + 1, z + LINE, UP);
            test.expect(regular != null && regular.amount() == 750 && regular.extract("Water", 750, false) == 750
                    && mobile != null && mobile.amount() == 250 && mobile.extract("Water", 250, false) == 250,
                "the bucket and cup exchanges land as 750 mB and 250 mB");
            prepare();
            visit.finish();
        });
    }

    private void conductor(PretendPlayer player, Runnable then) {
        platform(player, LINE, 5.5);
        for (int i = 3; i <= 15; i++) {
            for (int j = -1; j <= 1; j++) put(i, -1, LINE + j, "Rock_Stone");
            rail(i, LINE, i == 5 || i == 13 ? Rail.STOP : Rail.STRAIGHT, EAST);
        }
        long first = BlockPos.pack(x + 5, y, z + LINE);
        long chair = BlockPos.offset(first, UP);
        var crew = new RailWait(RailWait.Kind.RIDERS, RailWait.Comparison.EXACT, 1, "", false);
        var empty = new RailWait(RailWait.Kind.PLAYERS, RailWait.Comparison.LESS, 1, "", false);
        var trip = new RailSchedule(List.of(
            new RailSchedule.Visit("Shed", RailSchedule.Action.VISIT, 0, 100, List.of(crew, empty)),
            new RailSchedule.Visit("Garden", RailSchedule.Action.VISIT, 0)), false, "Morning", true);
        test.later(5, () -> {
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED, "park a new crew car");
            put(5, 1, LINE, SEAT);
            test.expect(Blocks.place(world, x + 5, y + 1, z + LINE + 1, CAB, RotationTuple.NONE)
                && Bonds.join(world, chair, BlockPos.offset(chair, SOUTH)) == 1
                && WagonBody.attach(world, first, false) == 2, "assemble a passenger chair directly behind the controls");
            test.expect(RailDispatch.name(world, first, "Shed")
                && RailDispatch.name(world, BlockPos.pack(x + 13, y, z + LINE), "Garden")
                && RailDispatch.program(world, first, trip) && use(5, LINE, "", false) == RELEASED,
                "release a scheduled service with an empty cab");
        });
        test.later(25, () -> {
            test.expect(at(5, LINE).occupied() && at(5, LINE).phase() == 0 && !at(5, LINE).parked()
                && com.hytaleinfinite.api.inspect.Inspector.inspect(world, x + 5, y, z + LINE)
                    .stream().anyMatch(line -> line.contains("Conductor needed")),
                "an unstaffed service holds at the platform with a clear reason");
            var store = world.getEntityStore().getStore();
            var result = NPCPlugin.get().spawnNPC(store, "Chicken", null,
                new Vector3d(x + 5.5, y + 1.4, z + LINE + .5), new Rotation3f());
            if (!test.expect(result != null, "spawn a conductor")) {
                then.run();
                return;
            }
            var bird = result.first();
            test.expect(RailRiders.board(world, bird, x + 5, y, z + LINE)
                && com.hytaleinfinite.api.inspect.Inspector.inspect(world, x + 5, y, z + LINE).contains("Conductor aboard"),
                "an NPC at the controls takes charge of the service");
            test.later(48, () -> {
                test.expect(bird.isValid() && RailRiders.riding(world, bird) && position(bird) > 6,
                    "the train leaves when crewed");
                if (bird.isValid()) {
                    var here = store.getComponent(bird, TransformComponent.getComponentType()).getPosition();
                    test.expect(CrewCapTests.count(world, CrewCapTests.BLUE, here.x, here.y, here.z) == 1,
                        "the temporary conductor cap follows its seated wearer");
                }
                if (bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
            });
            test.later(90, () -> {
                int found = 0;
                for (int i = 6; i < 13; i++) if (at(i, LINE).occupied()) found = i;
                test.expect(found > 5 && at(found, LINE).phase() == 0 && at(found, LINE).speed() == 0
                    && com.hytaleinfinite.api.inspect.Inspector.inspect(world, x + found, y, z + LINE)
                        .stream().anyMatch(line -> line.contains("Conductor needed")),
                    "losing the conductor holds the service at the next safe centre · " + found
                        + (found == 0 ? "" : " phase " + at(found, LINE).phase() + " speed " + at(found, LINE).speed()));
                prepare();
                then.run();
            });
        });
    }

    private void junction(PretendPlayer player, boolean left, boolean crossing, Runnable then) {
        int turn = left ? -1 : 1;
        String side = left ? "Left" : "Right";
        var direction = left ? NORTH : SOUTH;
        int end = LINE + 3 * turn;
        clear(3, LINE - 4, 12, LINE + 4);
        for (int i = 4; i <= 11; i++) {
            int kind = switch (i) {
                case 5, 11 -> Rail.STOP;
                case 7 -> Rail.SIGNAL;
                case 9 -> crossing ? Rail.CROSSING : Rail.SWITCH;
                default -> Rail.STRAIGHT;
            };
            rail(i, LINE, kind, EAST);
        }
        for (int j = 1; j <= 3; j++) rail(9, LINE + j * turn, j == 3 ? Rail.STOP : Rail.STRAIGHT, direction);
        for (int i = 4; i <= 7; i++) put(i, 0, LINE + 2, "Rock_Stone");
        platform(player, LINE, 5.5);
        test.later(5, () -> {
            if (crossing) test.expect(use(9, LINE, "", true) == FREE_JUNCTION, "enable steering at the crossing");
            else if (left) test.expect(use(9, LINE, "", true) == LEFT, "mirror the junction for the return run");
            test.expect(use(7, LINE, "", false) == HOLD, "set a manual red before the points");
            test.expect(use(9, LINE + turn, Railways.WAGON, true) == PARKED, "block the branch with a parked car");
            test.expect(use(5, LINE, Railways.WAGON, true) == PARKED && fit(5, LINE, hand(CAB, 1)),
                "park a fresh driving stand on the approach");
            RailDispatch.name(world, BlockPos.pack(x + 9, y, z + end), "Quay");
        });
        test.later(11, () -> {
            press(player, LINE, 0);
            tap(player, "Toggle");
        });
        test.later(16, () -> {
            test.expect(throttle(LINE) == 9, "cab armed at the approach");
            platform(player, LINE, 7.5);
            key(player, "Ahead", true);
        });
        test.later(23, () -> {
            tap(player, "Dock");
            key(player, "Ahead", false);
            key(player, side, true);
        });
        test.later(55, () -> {
            test.expect(cab() == 7 && at(7, LINE).phase() == 0 && command(LINE) == 1
                && player.cab.getOrDefault("Order", "").contains(side)
                && player.cab.getOrDefault("Order", "").contains("Docking"),
                "Space continues toward the next station but respects the red · " + player.cab);
            key(player, "Pass", true);
        });
        test.later(68, () -> {
            test.expect(cabPosition(LINE) > 7.5 && at(7, LINE).mode() && at(9, LINE + turn).parked(),
                "a driver holding Pass can enter an occupied section while the signal stays red · " + cabPosition(LINE));
        });
        test.later(88, () -> {
            key(player, "Pass", false);
            test.expect(cab() == 9 && at(9, LINE).phase() == 0 && at(9, LINE + turn).parked(),
                "passing a signal does not let one train replace the next train on the rail · " + cab());
            test.expect(use(9, LINE + turn, "", true) == RECOVERED, "clear the branch for the driver");
        });
        test.later(104, () -> key(player, side, false));
        test.later(153, () -> {
            var stop = at(9, end);
            test.expect(stop.parked() && stop.phase() == 0 && stop.heading() == direction && !at(11, LINE).occupied()
                && at(7, LINE).mode() && "Quay".equals(player.cab.get("Track")),
                side + " steers through the " + (crossing ? "junction" : "switch")
                    + " and parks exactly at the branch stop · " + player.cab);
            tap(player, "Toggle");
        });
        test.later(158, () -> {
            test.expect(player.cab.isEmpty(), "toggle releases keyboard control at the station");
            if (at(9, end).parked()) {
                fit(9, end, hand("", 0));
                use(9, end, "", true);
            }
            clear(3, LINE - 4, 12, LINE + 4);
            test.later(4, then);
        });
    }

    private void tidy() {
        test.expect(use(10, 7, "", false) == POWER && use(10, 7, "", false) == PARKED,
            "park the waiting chair shuttle before taking it down");
        int frames = 0, panels = 0, seats = 0, upholstered = 0;
        for (int row : new int[]{7, LINE, SHUTTLE, WIDE}) {
            for (int i = 2; i <= 28; i++) {
                var rail = at(i, row);
                if (rail == null || !rail.occupied()) continue;
                var original = rail.frame();
                var fitting = rail.fitting();
                if (fitting != null) {
                    var removed = hand("", 0);
                    test.expect(fit(i, row, removed) && fitting.equals(removed.getItemStack(SLOT)),
                        "return the original fitting " + fitting.getItemId());
                    if (CAB.equals(fitting.getItemId())) panels++;
                    if (SEAT.equals(fitting.getItemId())) seats++;
                    if (SHUTTLE_CHAIR.equals(fitting.getItemId())) upholstered++;
                }
                var hand = hand("", 0);
                test.expect(RailOrders.use(world, x + i, y, z + row, hand, SLOT, true) == RECOVERED
                    && original.equals(hand.getItemStack(SLOT)) && !rail.occupied(),
                    "return one frame at " + i + ", " + row);
                frames++;
            }
        }
        test.expect(frames == 7 && panels == 2 && seats == 2 && upholstered == 1,
            "recover seven frames, two control panels, two plain seats and one upholstered seat");
        prepare();
    }

    private boolean allParked() {
        int count = 0;
        for (int i = 15; i <= 28; i++) {
            var rail = at(i, WIDE);
            if (rail.occupied() && rail.parked() && rail.phase() == 0) count++;
        }
        return count == 3;
    }
}
