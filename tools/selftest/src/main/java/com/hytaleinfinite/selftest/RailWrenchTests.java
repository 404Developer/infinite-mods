package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hytaleinfinite.api.entity.Creatures;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.side.WrenchRay;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.CouplerTakeup;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailWrench;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Aim across neighboring compact trains and operate the exposed brass latch on every gauge. */
final class RailWrenchTests {
    static final Set<String> BOGIES = Set.of(CartWorks.BOGIE, CartWorks.bogie(Rail.STANDARD), CartWorks.bogie(Rail.WIDE),
        CartWorks.bogie(Rail.STANDARD, true), CartWorks.bogie(Rail.WIDE, true));
    private static final String STONE = "Rock_Stone";
    private static final double PIN = 11.5 / 32;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final long front, back, reachable, remote, other, neighbor, outside, standard, wide;
    private final List<Long> frames;
    private final List<Long> leads;

    RailWrenchTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 3;
        this.z = z;
        front = pos(12, 10);
        back = pos(12, 11);
        reachable = pos(12, 15);
        remote = pos(12, 16);
        other = pos(15, 10);
        neighbor = pos(15, 11);
        outside = pos(15, 9);
        standard = pos(20, 10);
        wide = pos(26, 10);
        leads = List.of(front, standard, wide);
        frames = List.of(front, back, other, neighbor, outside, standard, offset(standard, SOUTH), wide, offset(wide, SOUTH));
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        // A mixed pair reels in at five cells. Two workshop carts keep a long drawbar instead.
        test.step(12, () -> frames.forEach(p -> park(p == back ? remote : p, frame(p))));
        test.step(15, () -> test.expect(RailOrders.wrench(world, x(other), y, z(other), true) == COUPLED
                && rail(other).length() == 2 && rail(neighbor).index() == 1 && !rail(outside).coupled(),
            "the opposite siding has a short drawbar and another cart beyond the open end"));
        test.step(22, this::sight);
        return Math.max(23, new CouplerCollisionTests(test, world, x, y + 5, z).schedule());
    }

    private long pos(int column, int row) { return pack(x + column, y, z + row); }
    private Rail rail(long p) { return Rail.at(world, x(p), y, z(p)); }

    private void clear() {
        for (int i = x + 4; i <= x + 29; i++) for (int j = z + 7; j <= z + 17; j++) {
            for (int h = y + 3; h >= y - 3; h--) {
                if (Blocks.type(world, i, h, j) != BlockType.EMPTY) Blocks.place(world, i, h, j, "air", UP);
                if (Fluids.fluid(world, i, h, j) != null) Fluids.set(world, i, h, j, null, 0);
            }
        }
    }

    private SimpleItemContainer sweep() {
        var bin = new SimpleItemContainer((short) 40);
        DroppedItems.collect(world, new Vector3d(x + 3, y - 3, z + 6), new Vector3d(x + 30, y + 4, z + 19),
            ContainerPort.of(bin));
        return bin;
    }

    private void build() {
        sweep();
        siding(12, Rail.COMPACT, 17);
        siding(15, Rail.COMPACT, 12);
        siding(20, Rail.STANDARD, 12);
        siding(26, Rail.WIDE, 12);
        for (int i = 6; i <= 8; i++) test.place(x + i, i == 8 ? y : y - 1, z + 14, STONE, UP);
        var east = TrackBuilderTests.facing(EAST);
        test.expect(Blocks.place(world, x + 6, y, z + 14, Railways.TRACK.get(Rail.CURVE), RotationTuple.NONE)
            && Blocks.place(world, x + 7, y, z + 14, Railways.TRACK.get(Rail.RAMP), east)
            && Blocks.place(world, x + 8, y + 1, z + 14, Railways.TRACK.get(Rail.STRAIGHT), east),
            "build a curved siding with a descending approach");
        for (int j = 10; j <= 14; j++) test.place(x + 9, y - 3, z + j, STONE, UP);
        for (int i : new int[]{17, 18, 23}) {
            for (int j = 10; j <= 11; j++) test.place(x + i, y - 3, z + j, STONE, UP);
        }
    }

    private void siding(int column, int gauge, int end) {
        String id = Railways.track(gauge).get(Rail.STRAIGHT);
        for (int j = z + 7; j <= z + end; j++) {
            test.place(x + column, y - 1, j, STONE, UP);
            test.expect(Blocks.place(world, x + column, y, j, id, RotationTuple.NONE), "wrench siding on gauge " + gauge);
        }
    }

    private ItemStack frame(long p) {
        return new ItemStack(p == back ? CartWorks.CART : CartWorks.bogie(rail(p).gauge()), 1)
            .withMetadata("Frame", Codec.INTEGER, frames.indexOf(p));
    }

    private void park(long p, ItemStack stock) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, stock);
        test.expect(RailOrders.use(world, x(p), y, z(p), hand, (short) 0, true) == PARKED
                && hand.isEmpty() && stock.equals(rail(p).frame()),
            "one marked chassis parked at " + x(p) + ", " + z(p));
        var piece = WrenchInteraction.part(Railways.track(rail(p).gauge()).get(rail(p).shape()));
        test.expect(piece != null && !piece.canRemove(world, p, true), "a parked chassis protects its rail from pickup");
    }

    private ItemStack recover(long p, ItemStack expected) {
        var hand = new SimpleItemContainer((short) 1);
        test.expect(RailOrders.use(world, x(p), y, z(p), hand, (short) 0, true) == RECOVERED
                && expected.equals(hand.getItemStack((short) 0)) && !rail(p).occupied(),
            "recover just the original marked chassis at " + x(p) + ", " + z(p));
        return hand.getItemStack((short) 0);
    }

    private Long aim(double column, double height, double row, double dx) {
        return RailWrench.target(world, new Vector3d(x + column, y + height, z + row), new Vector3d(dx, 0, 0));
    }

    private void sight() {
        test.expect(Objects.equals(aim(9.5, PIN, 10.5, 1), front) && Objects.equals(aim(18.5, PIN, 10.5, -1), other),
            "opposite side views select opposite compact trains on the same ray");
        test.expect(aim(4.5, PIN, 10.5, 2) == null && aim(9.5, PIN + 2, 10.5, 1) == null
                && aim(9, PIN, 11.5, 1) == null,
            "a distant frame, the air above it and bare rail between carts are all misses");
        test.expect(Objects.equals(aim(16.5, 21.0 / 32, 10.5, 1), pos(20, 10))
                && Objects.equals(aim(22.5, 21.0 / 32, 10.5, 1), pos(26, 10)),
            "standard and wide frames can be aimed at from beside the track");
    }

    /** Observe only the synchronous permission check for this visitor's click. */
    static final class Protection extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        private static final ThreadLocal<Click> ACTIVE = new ThreadLocal<>();

        Protection() { super(UseBlockEvent.Pre.class); }

        @Override
        public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var click = ACTIVE.get();
            if (click == null || !click.actor.equals(chunk.getReferenceTo(index))) return;
            click.checks++;
            click.at = new Vector3i(event.getTargetBlock());
            click.use = event.getInteractionType() == InteractionType.Use && click.actor.equals(event.getContext().getEntity())
                && event.getChunkGrid().isMainChunkGrid() && event.getBlockType() == Blocks.type(store.getExternalData().getWorld(),
                    click.at.x, click.at.y, click.at.z);
            if (click.deny) event.setCancelled(true);
        }
    }

    static final class Click {
        final Ref<EntityStore> actor;
        final boolean deny;
        boolean dispatched, consumed, replayed, use;
        int checks;
        Vector3i at;

        Click(Ref<EntityStore> actor, boolean deny) {
            this.actor = actor;
            this.deny = deny;
        }
    }

    static Click wrench(World world, Ref<EntityStore> actor, boolean deny, boolean hit) {
        var store = actor.getStore();
        var click = new Click(actor, deny);
        store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (actor.equals(chunk.getReferenceTo(i))) {
                Protection.ACTIVE.set(click);
                try {
                    click.dispatched = true;
                    click.consumed = WrenchRay.hit(world, buffer, actor);
                    // Duplicate delivery in the same tick must consume without repeating the order.
                    if (hit) click.replayed = WrenchRay.hit(world, buffer, actor);
                } finally {
                    Protection.ACTIVE.remove();
                }
            }
        });
        return click;
    }

    private enum Action { MISS, DENIED, CROUCH, STANDING }

    private double pin(long p) { return rail(p).gauge() == Rail.COMPACT ? PIN : 21.0 / 32; }

    private void click(PretendPlayer visitor, long p, Action action, String label) {
        click(visitor, p, false, action, label);
    }

    /** Aim at the body centre or the exposed latch exactly between touching frames. */
    private void click(PretendPlayer visitor, long p, boolean latch, Action action, String label) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var motion = new MovementStates();
        motion.crouching = action != Action.STANDING;
        motion.onGround = true;
        store.getComponent(actor, MovementStatesComponent.getComponentType()).setMovementStates(motion);
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        double height = BlockHit.eye(store, actor).y - feet.y;
        int dx = p == other ? -1 : 1;
        visitor.stand(x(p) + .5 - 3 * dx, y + pin(p) - height, z(p) + (latch ? 1 : .5));
        store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(dx, 0, 0));
        boolean hit = action != Action.MISS;
        var click = wrench(world, actor, action == Action.DENIED, hit);
        test.expect(click.dispatched && click.consumed == hit && click.replayed == hit && click.checks == (hit ? 1 : 0)
                && (!hit || click.use && new Vector3i(x(p), y, z(p)).equals(click.at)),
            label + " · consumed " + click.consumed + ", replay " + click.replayed
                + ", permission checks " + click.checks + " at " + click.at);
    }

    private void select(PretendPlayer player, long p, boolean deny, int checks) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var motion = new MovementStates();
        motion.onGround = true;
        store.getComponent(actor, MovementStatesComponent.getComponentType()).setMovementStates(motion);
        player.stand(x(p) - 2.5, y, z(p) + .5);
        var click = new Click(actor, deny);
        store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (actor.equals(chunk.getReferenceTo(i))) {
                Protection.ACTIVE.set(click);
                try {
                    click.consumed = RailWrench.pickup(world, buffer, actor, new Vector3i(x(p), y, z(p)));
                } finally {
                    Protection.ACTIVE.remove();
                }
            }
        });
        test.expect(click.consumed && click.checks == checks && (checks == 0 || click.use),
            "primary transfer checks both sidings · " + checks + " / " + click.checks + " at " + z(p));
    }

    private int recoveredRails;

    private int carriedRails(Ref<EntityStore> actor) {
        var bag = InventoryComponent.getCombined(actor.getStore(), actor, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        return Containers.stacks(bag).stream().filter(stack -> Railways.TRACK.get(Rail.STRAIGHT).equals(stack.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private void breakTrack(PretendPlayer player) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        player.stand(x(front) - 2.5, y, z(front) + .5);
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(STONE, 5));
        test.expect(RailOrders.use(world, x(front), y, z(front), hand, (short) 0, false) == LOADED, "load a frame above a failing joint");
        recoveredRails = carriedRails(actor) + (Creatures.isCreative(store, actor) ? 0 : 1);
        var event = new BreakBlockEvent(world.getChunkStore(), InventoryComponent.getItemInHand(store, actor),
            new Vector3i(x(front), y, z(front)), Blocks.type(world, x(front), y, z(front)));
        store.invoke(actor, event);
        test.expect(event.isCancelled(), "player break under a wheel waits for protected recovery");
    }

    private void salvage(PretendPlayer player) {
        var rail = rail(front);
        var copy = rail == null ? null : Rail.CODEC.decode(Rail.CODEC.encode(rail, new ExtraInfo()), new ExtraInfo());
        test.expect(copy != null && copy.wreck() && copy.derailed() && copy.parked() && copy.clone().wreck()
            && frame(front).equals(copy.frame()) && new ItemStack(STONE, 5).equals(copy.cargo()) && rail(back).derailed()
            && carriedRails(player.ref().getReference()) == recoveredRails,
            "the paid rail comes back once while the wreck and its marked, coupled load survive reload");
        test.expect(RailOrders.wrench(world, x(back), y, z(back), false) == BROKEN_TRACK,
            "the intact trailing car cannot bypass a missing rail");
        select(player, front, false, 1);
        select(player, reachable, false, 4);
        test.expect(rail(front) == null && Blocks.type(world, x(front), y, z(front)) == BlockType.EMPTY
            && !rail(back).occupied() && !rail(reachable).derailed() && rail(reachable).parked() && rail(remote).parked()
            && new ItemStack(STONE, 5).equals(rail(reachable).cargo()), "recovery clears the temporary target after moving every frame");
        Blocks.place(world, x(front), y, z(front), Railways.TRACK.get(Rail.STRAIGHT), RotationTuple.NONE);
    }

    private void relocate(PretendPlayer player) {
        var hand = new SimpleItemContainer((short) 1);
        var stack = new ItemStack(STONE, 7).withMetadata("Freight", Codec.INTEGER, 61);
        hand.setItemStackForSlot((short) 0, stack);
        test.expect(RailOrders.use(world, x(back), y, z(back), hand, (short) 0, false) == LOADED
            && hand.isEmpty() && RailDispatch.renameTrain(world, front, "South Yard"),
            "load the second car and name a coupled train before relocation");
        select(player, front, false, 1);
        select(player, offset(standard, NORTH), false, 0);
        test.expect(joined(front) && !rail(offset(standard, NORTH)).occupied(), "a mismatched gauge keeps the train parked");
        select(player, reachable, true, 1);
        test.expect(joined(front) && !rail(reachable).occupied(), "a denied move leaves both sidings intact");
        select(player, front, false, 1);
        select(player, reachable, false, 4);
        test.expect(!rail(front).occupied() && !rail(back).occupied() && rail(reachable).index() == 0
            && rail(remote).index() == 1 && frame(front).equals(rail(reachable).frame())
            && frame(back).equals(rail(remote).frame()) && rail(remote).parked()
            && stack.equals(rail(remote).cargo()) && "South Yard".equals(rail(remote).trainName()),
            "the complete train moves with both marked frames, freight, brakes, name and coupling");
        select(player, reachable, false, 1);
        long corner = pos(6, 14), slope = pos(7, 14);
        select(player, corner, false, 4);
        test.expect(rail(corner).index() == 0 && rail(corner).heading() == NORTH
            && rail(slope).index() == 1 && rail(slope).heading() == WEST && rail(slope).grade() == -1
            && stack.equals(rail(slope).cargo()) && "South Yard".equals(rail(slope).trainName())
            && !rail(reachable).occupied() && !rail(remote).occupied(),
            "follow the rear socket around a corner and align the loaded last car with the ramp");
        select(player, slope, false, 1);
        select(player, back, false, 4);
        test.expect(joined(front) && !rail(reachable).occupied() && !rail(remote).occupied()
            && RailOrders.use(world, x(back), y, z(back), hand, (short) 0, true) == COLLECTED
            && stack.equals(hand.getItemStack((short) 0)) && rail(back).cargo() == null,
            "the rear anchor can return the pair and recover its freight exactly once");
    }

    private boolean separate(long rear) {
        for (int row = 11; row <= 16; row++) {
            long p = pos(12, row);
            if (p != rear && rail(p).occupied()) return false;
        }
        return !rail(front).coupled() && !rail(rear).coupled() && rail(front).parked() && rail(rear).parked()
            && frame(front).equals(rail(front).frame()) && frame(back).equals(rail(rear).frame());
    }

    private boolean joined(long lead) {
        long tail = offset(lead, SOUTH);
        Rail a = rail(lead), b = rail(tail);
        return a.coupled() && b.coupled() && a.parked() && b.parked()
            && a.index() == 0 && b.index() == 1 && a.length() == 2 && b.length() == 2
            && frame(lead).equals(a.frame()) && frame(tail).equals(b.frame());
    }

    private void reposition(long from, long to, int line) {
        test.expect(separate(from) && rail(front).wagonLine() == line && rail(front).heading() == NORTH
                && Math.abs(chassisZ(front) - 10.5) < 1e-5 && Math.abs(chassisZ(from) - (z(from) - z + .5)) < 1e-5
                && RailCouplers.entities(world, x(front), y, z(front)).isEmpty(),
            "a wrench changes the line once without moving or linking a cart " + (z(from) - z(front)) + " cells away");
        var stock = recover(from, frame(back));
        if (!ItemStack.isEmpty(stock)) park(to, stock);
    }

    private double chassisZ(long p) {
        var contacts = RailPlatforms.entities(world, x(p), y, z(p));
        if (contacts.size() != 1) return Double.NaN;
        var ref = contacts.getFirst();
        var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return at == null ? Double.NaN : at.getPosition().z - z;
    }

    /** The server owns the final two cells immediately. The chassis and sight ray must still follow the roll. */
    private void approaching() {
        double travel = CouplerTakeup.progress(world, front);
        double rear = chassisZ(back);
        boolean clear = true;
        for (int row = 12; row <= 16; row++) {
            long p = pos(12, row);
            clear &= !rail(p).occupied() && RailCouplers.entities(world, x(p), y, z(p)).isEmpty();
        }
        test.expect(joined(front) && clear && travel > 0 && travel < 1
                && Math.abs(chassisZ(front) - 10.5) < 1e-5 && rear > 11.5 && rear < 15.5
                && Math.abs(rear - (15.5 - 4 * travel)) < .3
                && Objects.equals(aim(9.5, PIN, rear, 1), back) && aim(9.5, PIN, 15.5, 1) == null,
            "the rolling rear end stays selectable while its old rail clears · travel " + travel + ", z " + rear);
    }

    private void blocked(PretendPlayer visitor, boolean latch) {
        // The latch lies on a cell boundary. Cover both sides even with small head rotation errors.
        test.place(x(front) - 2, y, z(front), STONE, UP);
        test.place(x(front) - 2, y, z(back), STONE, UP);
        try {
            click(visitor, front, latch, Action.MISS, "a wall shields the train from the wrench");
        } finally {
            test.place(x(front) - 2, y, z(front), "air", UP);
            test.place(x(front) - 2, y, z(back), "air", UP);
        }
    }

    private void checkLatch(long lead) {
        long tail = offset(lead, SOUTH);
        var contacts = RailCouplers.entities(world, x(lead), y, z(lead));
        int gauge = rail(lead).gauge();
        double column = x(lead) - x + .5;
        double cheek = gauge == Rail.COMPACT ? 0 : (gauge == Rail.STANDARD ? 32.5 : 42.5) / 32;
        double halfWidth = (gauge == Rail.COMPACT ? 6 : 2.5) / 32;
        // The exposed face under the reticle belongs to the lock itself, never the narrow crosspiece.
        var base = new Vector3d(x(lead) + .5 - cheek, y + pin(lead) - 5.0 / 32, z(lead) + 1);
        boolean solid = contacts.stream().anyMatch(ref -> {
            if (!ref.isValid()) return false;
            var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            return at != null && at.getPosition().equals(base, 1e-5)
                && RailPlatformTests.hard(ref, halfWidth, 10.0 / 32, 5.0 / 32) == null;
        });
        test.expect(joined(lead) && rail(lead).heading() == NORTH
                && Math.abs(chassisZ(lead) - 10.5) < 1e-5 && Math.abs(chassisZ(tail) - 11.5) < 1e-5
                && solid && contacts.stream().allMatch(Ref::isValid)
                && Objects.equals(aim(column - 3, pin(lead), 11, 1), lead)
                && Objects.equals(aim(column + 2, pin(lead), 11, -1), lead),
            "gauge " + gauge + " exposes the solid brass latch from both sides of the stationary pair");
    }

    void use(PretendPlayer visitor, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var home = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        var look = new Rotation3f(head.getRotation());
        var state = motion.getMovementStates();
        byte active = bar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var items = bar.getInventory();
        var before = items.getItemStack(slot);
        var wrench = new ItemStack(WrenchInteraction.ID);
        if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
        items.setItemStackForSlot(slot, new ItemStack(STONE), false);
        int line = rail(front).wagonLine() % Rail.LINES + 1;
        test.later(1, () -> {
            click(visitor, front, Action.MISS, "holding a different item cannot operate a train");
            items.setItemStackForSlot(slot, wrench, false);
            blocked(visitor, false);
        });
        test.later(3, () -> click(visitor, front, Action.CROUCH, "try to couple a cart six cells away"));
        test.later(6, () -> reposition(remote, reachable, line));
        test.later(9, () -> click(visitor, front, Action.DENIED, "a protected frame consumes the click"));
        test.later(12, () -> {
            test.expect(separate(reachable) && CouplerTakeup.progress(world, front) == 1
                    && !rail(standard).coupled() && !rail(wide).coupled(),
                "a denied wrench leaves the far cart parked at the five-cell limit");
            click(visitor, front, Action.CROUCH, "crouch-click through air draws the cart four cells toward the lead");
        });
        test.later(14, () -> click(visitor, standard, Action.CROUCH, "join adjacent standard bogies"));
        test.later(16, () -> click(visitor, wide, Action.CROUCH, "join adjacent wide bogies"));
        test.later(28, () -> {
            approaching();
            click(visitor, front, Action.CROUCH, "a second click while reeling cannot split or repeat the pull");
        });
        test.later(68, () -> {
            leads.forEach(this::checkLatch);
            test.expect(joined(other) && !rail(outside).coupled() && CouplerTakeup.progress(world, front) == 1
                    && !rail(reachable).occupied() && !rail(remote).occupied(),
                "only the selected neighbors join, with no gap reservations");
            blocked(visitor, true);
        });
        test.later(70, () -> click(visitor, front, true, Action.DENIED, "the latch checks its leading frame's permission"));
        test.later(73, () -> {
            test.expect(leads.stream().allMatch(this::joined), "a denied latch click leaves all three pairs intact");
            click(visitor, front, true, Action.CROUCH, "split the compact pair at its visible latch");
        });
        test.later(76, () -> {
            test.expect(separate(back) && joined(standard) && joined(wide) && joined(other)
                    && aim(9, PIN, 11, 1) == null && Objects.equals(aim(9.5, PIN, 11, 1), other),
                "a withdrawing lock exposes only the farther train's lock through the compact seam");
            click(visitor, standard, true, Action.CROUCH, "split at the exposed standard brass cheek");
        });
        test.later(79, () -> {
            test.expect(!rail(standard).coupled() && joined(wide), "the standard latch operates independently");
            click(visitor, wide, true, Action.CROUCH, "split at the exposed wide brass cheek");
        });
        test.later(82, () -> click(visitor, other, true, Action.CROUCH, "select the short lock beside an open socket"));
        test.later(100, () -> {
            test.expect(frames.stream().allMatch(p -> !rail(p).coupled() && rail(p).parked()
                    && frame(p).equals(rail(p).frame()) && RailCouplers.entities(world, x(p), y, z(p)).isEmpty()),
                "every latch retracts without joining the third bogie or displacing a paid frame");
            click(visitor, front, Action.CROUCH, "rejoin the touching compact pair");
            test.expect(joined(front) && CouplerTakeup.progress(world, front) == 1,
                "adjacent reconnection holds both original frames in place without a pull");
        });
        test.later(132, () -> relocate(visitor));
        test.later(134, () -> breakTrack(visitor));
        test.later(139, () -> salvage(visitor));
        test.later(145, () -> {
            select(visitor, reachable, false, 1);
            select(visitor, front, false, 4);
            var cargo = new SimpleItemContainer((short) 1);
            test.expect(joined(front) && RailOrders.use(world, x(front), y, z(front), cargo, (short) 0, true) == COLLECTED
                && new ItemStack(STONE, 5).equals(cargo.getItemStack((short) 0)), "the intact pair can return to repaired track");
        });
        test.later(150, () -> click(visitor, front, Action.CROUCH, "release the frame at the free end"));
        test.later(153, () -> click(visitor, back, Action.STANDING, "a standing click targets the rear cart"));
        test.later(156, () -> {
            try {
                test.expect(separate(back) && rail(back).heading() == SOUTH && rail(front).heading() == NORTH
                        && rail(other).heading() == NORTH && wrench.equals(items.getItemStack(slot)),
                    "only the selected chassis reverses and the wrench stays in hand");
                frames.forEach(p -> recover(p, frame(p)));
            } finally {
                if (ItemStack.isEmpty(before)) items.removeItemStackFromSlot(slot, false);
                else items.setItemStackForSlot(slot, before, false);
                if (active < 0) bar.setActiveSlot(active, actor, store);
                motion.setMovementStates(state);
                head.setRotation(look);
                visitor.stand(home.x, home.y, home.z);
                clear();
                test.later(5, () -> {
                    test.expect(Containers.stacks(sweep()).stream().noneMatch(item -> CartWorks.CART.equals(item.getItemId())
                            || BOGIES.contains(item.getItemId()) || WrenchInteraction.ID.equals(item.getItemId())),
                        "no duplicate frames or tools drop after the marked stock is recovered");
                    then.run();
                });
            }
        });
    }
}
