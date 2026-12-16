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
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailWrench;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Aim across two compact sidings. Only the first train in sight may consume a wrench click. */
final class RailWrenchTests {
    private static final String STONE = "Rock_Stone";
    private static final double PIN = 11.5 / 32;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final long front, back, gap, hook, remote, other, neighbor, outside;
    private final List<Long> frames;
    private List<Ref<EntityStore>> hookContacts = List.of();

    RailWrenchTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 3;
        this.z = z;
        front = pos(12, 10);
        gap = pos(12, 11);
        back = pos(12, 12);
        hook = pos(12, 13);
        remote = pos(12, 14);
        other = pos(15, 10);
        neighbor = pos(15, 11);
        outside = pos(15, 8);
        frames = List.of(front, back, other, neighbor, outside, pos(20, 10), pos(26, 10));
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        // The same marked rear cart starts out of reach, then moves into hook range.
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
        siding(12, Rail.COMPACT, 16);
        siding(15, Rail.COMPACT, 12);
        siding(20, Rail.STANDARD, 12);
        siding(26, Rail.WIDE, 12);
        for (int j = 10; j <= 14; j++) test.place(x + 9, y - 3, z + j, STONE, UP);
        for (int j = 10; j <= 11; j++) test.place(x + 18, y - 3, z + j, STONE, UP);
    }

    private void siding(int column, int gauge, int end) {
        String id = Railways.track(gauge).get(Rail.STRAIGHT);
        for (int j = z + 7; j <= z + end; j++) {
            test.place(x + column, y - 1, j, STONE, UP);
            test.expect(Blocks.place(world, x + column, y, j, id, RotationTuple.NONE), "wrench siding on gauge " + gauge);
        }
    }

    private ItemStack frame(long p) {
        return new ItemStack(p == front || p == back ? CartWorks.CART : CartWorks.BOGIE, 1)
            .withMetadata("Frame", Codec.INTEGER, frames.indexOf(p));
    }

    private void park(long p, ItemStack stock) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, stock);
        test.expect(RailOrders.use(world, x(p), y, z(p), hand, (short) 0, true) == PARKED
                && hand.isEmpty() && stock.equals(rail(p).frame()),
            "one marked chassis parked at " + x(p) + ", " + z(p));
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

    private static final class Click {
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

    private enum Action { MISS, DENIED, CROUCH, STANDING }

    /** A level ray at the coupler pin has no solid block behind it to supply a block interaction. */
    private void click(PretendPlayer visitor, long p, Action action, String label) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var motion = new MovementStates();
        motion.crouching = action != Action.STANDING;
        motion.onGround = true;
        store.getComponent(actor, MovementStatesComponent.getComponentType()).setMovementStates(motion);
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        double height = BlockHit.eye(store, actor).y - feet.y;
        // Approach the other train from its outer side and aim between its two adjacent frames.
        int dx = p == other ? -1 : 1;
        visitor.stand(x(p) + .5 - 3 * dx, y + PIN - height, z(p) + (p == other ? 1 : .5));
        store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(dx, 0, 0));
        boolean hit = action != Action.MISS;
        var click = new Click(actor, action == Action.DENIED);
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
        test.expect(click.dispatched && click.consumed == hit && click.replayed == hit && click.checks == (hit ? 1 : 0)
                && (!hit || click.use && new Vector3i(x(p), y, z(p)).equals(click.at)),
            label + " · consumed " + click.consumed + ", replay " + click.replayed
                + ", permission checks " + click.checks + " at " + click.at);
    }

    private boolean separate(long rear) {
        for (int row = 11; row <= 14; row++) {
            long p = pos(12, row);
            if (p != rear && rail(p).occupied()) return false;
        }
        return !rail(front).coupled() && !rail(rear).coupled() && rail(front).parked() && rail(rear).parked()
            && frame(front).equals(rail(front).frame()) && frame(back).equals(rail(rear).frame());
    }

    private boolean joined() {
        for (int row = 10; row <= 12; row++) {
            Rail part = rail(pos(12, row));
            if (!part.coupled() || part.index() != row - 10 || part.length() != 3 || !part.parked()
                    || part.spacer() != (row == 11)) return false;
        }
        return frame(front).equals(rail(front).frame()) && frame(back).equals(rail(back).frame())
            && !rail(hook).occupied() && !rail(remote).occupied();
    }

    private double chassisZ(long p) {
        var contacts = RailPlatforms.entities(world, x(p), y, z(p));
        if (contacts.size() != 1) return Double.NaN;
        var ref = contacts.getFirst();
        var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return at == null ? Double.NaN : at.getPosition().z - z;
    }

    private void takeup() {
        double rear = chassisZ(back);
        double travel = CouplerTakeup.progress(world, front);
        hookContacts = RailCouplers.entities(world, x(gap), y, z(gap)).stream()
            .filter(ref -> RailPlatformTests.hard(ref, 1.5 / 32, 6.0 / 32, 5.0 / 32) == null).toList();
        test.expect(hookContacts.size() == 2 && hookContacts.stream().allMatch(ref -> {
            var at = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            return at != null && Math.abs(at.getRotation().pitch()) > .1
                && at.getPosition().z > z(front) + .5 && at.getPosition().z < z + rear;
        }), "both folding hooks are solid between the approaching frames");
        test.expect(joined() && travel > 0 && travel < 1 && Math.abs(chassisZ(front) - 10.5) < 1e-5
                && rear > 12.5 && rear < 13.5 && Objects.equals(aim(9.5, PIN, rear, 1), back),
            "the rear contact and wrench target slide toward the fixed cart · z " + rear + ", travel " + travel);
    }

    private void blocked(PretendPlayer visitor, long p) {
        test.place(x(p) - 2, y, z(p), STONE, UP);
        try {
            click(visitor, p, Action.MISS, "a wall shields the train from the wrench");
        } finally {
            test.place(x(p) - 2, y, z(p), "air", UP);
        }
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
        test.later(1, () -> {
            click(visitor, front, Action.MISS, "holding a different item cannot operate a train");
            items.setItemStackForSlot(slot, wrench, false);
            blocked(visitor, front);
        });
        test.later(3, () -> click(visitor, front, Action.CROUCH, "try to couple a cart four cells away"));
        test.later(6, () -> {
            test.expect(separate(remote) && rail(front).heading() == NORTH && CouplerTakeup.progress(world, front) == 1,
                "a remote cart cannot be linked or pulled into compact range");
            var stock = recover(remote, frame(back));
            if (!ItemStack.isEmpty(stock)) park(hook, stock);
        });
        test.later(9, () -> click(visitor, front, Action.DENIED, "a protected frame consumes the click"));
        test.later(12, () -> {
            test.expect(separate(hook) && CouplerTakeup.progress(world, front) == 1,
                "denied wrench leaves the cart parked at the hook limit");
            click(visitor, front, Action.CROUCH, "crouch-click through air pulls the rear cart one cell");
        });
        test.later(19, () -> {
            takeup();
            click(visitor, front, Action.CROUCH, "the busy hook consumes a second click during pull-in");
        });
        test.later(46, () -> {
            test.expect(joined() && CouplerTakeup.progress(world, front) == 1 && Math.abs(chassisZ(back) - 12.5) < 1e-5
                    && hookContacts.stream().noneMatch(Ref::isValid) && rail(other).length() == 2 && rail(other).heading() == NORTH,
                "the nearer pair locks at compact range with exactly one reserved rail");
            test.expect(Objects.equals(aim(9.5, PIN, 11.5, 1), gap),
                "the centre lock screens the compact cart on the farther siding");
            blocked(visitor, gap);
        });
        test.later(48, () -> click(visitor, gap, Action.DENIED, "the drawbar checks permission at its own rail"));
        test.later(51, () -> {
            test.expect(joined(), "a denied drawbar click leaves the link intact");
            click(visitor, gap, Action.CROUCH, "crouch-click the visible lock once to separate");
        });
        test.later(54, () -> {
            test.expect(separate(back) && aim(9, PIN, 11.5, 1) == null
                    && Objects.equals(aim(9.5, PIN, 11.5, 1), neighbor),
                "separation releases the spacer and the farther cart is visible through the gap again");
            click(visitor, other, Action.CROUCH, "a short lock selects its leading frame");
        });
        test.later(70, () -> {
            click(visitor, front, Action.CROUCH, "join directly at two-cell range");
            test.expect(joined() && CouplerTakeup.progress(world, front) == 1,
                "the direct connection holds both frames in place without a second pull");
        });
        test.later(73, () -> click(visitor, front, Action.CROUCH, "release the frame at the free end"));
        test.later(76, () -> click(visitor, back, Action.STANDING, "a standing click targets the rear cart"));
        test.later(79, () -> {
            try {
                test.expect(!rail(other).coupled() && !rail(neighbor).coupled() && !rail(outside).coupled()
                        && !rail(pos(15, 9)).occupied(),
                    "the short lock splits its joint without joining the cart beyond the open end");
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
                            || CartWorks.BOGIE.equals(item.getItemId()) || WrenchInteraction.ID.equals(item.getItemId())),
                        "no duplicate frames or tools drop after the marked stock is recovered");
                    then.run();
                });
            }
        });
    }
}
