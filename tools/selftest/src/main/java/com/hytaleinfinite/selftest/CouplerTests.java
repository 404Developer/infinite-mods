package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventItemMerging;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Observe the actual noncollectible drawbars on three parked trains and a moving mountain line. */
final class CouplerTests {
    private static final String LOCK = "Kinetic_Coupler_Lock";
    private static final String[] CLOSE = {LOCK, "Kinetic_Standard_Coupler_Lock", "Kinetic_Wide_Coupler_Lock"};
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private List<Part> parked = List.of(), moving = List.of();
    private Part movingLock;
    private boolean pitched, turned, lost;

    private record Part(Ref<EntityStore> ref, String id) {
        TransformComponent transform() {
            return ref.isValid() ? ref.getStore().getComponent(ref, TransformComponent.getComponentType()) : null;
        }

        boolean at(double x, double y, double z) {
            var t = transform();
            return t != null && t.getPosition().equals(new Vector3d(x, y, z), 1e-5);
        }

        boolean protectedItem() {
            return ref.isValid() && ref.getStore().getComponent(ref, PreventPickup.getComponentType()) != null
                && ref.getStore().getComponent(ref, PreventItemMerging.getComponentType()) != null;
        }
    }

    CouplerTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 2;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(13, this::join);
        test.step(17, this::extending);
        test.step(35, this::closed);
        test.step(37, () -> {
            for (int i = 0; i < 3; i++) wrench(row(i, 12), false, REVERSED);
            use(line(7), false, RELEASED);
        });
        test.step(41, this::split);
        test.step(44, this::unlock);
        test.step(64, this::detached);
        for (int tick = 39; tick <= 230; tick++) test.step(tick, this::observe);
        test.step(234, this::finish);
        test.step(240, this::clear);
        test.step(248, () -> {
            test.expect(moving.stream().noneMatch(p -> p.ref.isValid()) && displays().isEmpty(),
                "removed frames retire every moving coupler entity");
            sweep();
        });
        return 249;
    }

    private long row(int gauge, int n) { return pack(x + n, y, z + 4 + gauge * 5); }
    private long line(int n) { return pack(x + n, y + Math.clamp(n - 9, 0, 3), z + 26); }

    private void clear() {
        for (int a = 2; a <= 20; a++) for (int c = 2; c <= 28; c++) {
            for (int b = y + 6; b >= y - 1; b--) {
                if (Blocks.type(world, x + a, b, z + c) != BlockType.EMPTY) {
                    Blocks.place(world, x + a, b, z + c, "air", RotationTuple.NONE);
                }
                if (Fluids.fluid(world, x + a, b, z + c) != null) Fluids.set(world, x + a, b, z + c, null, 0);
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 2, z), new Vector3d(x + 23, y + 8, z + 30),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
    }

    private void build() {
        sweep();
        for (int i = 0; i < 3; i++) {
            for (int n = 5; n <= 14; n++) track(row(i, n), i, Rail.STRAIGHT, EAST);
        }
        for (int n = 3; n <= 17; n++) {
            int kind = n == 17 ? Rail.CURVE : n >= 9 && n < 12 ? Rail.RAMP : Rail.STRAIGHT;
            track(line(n), 0, kind, n == 17 ? WEST : EAST);
        }
        for (int n = 1; n <= 7; n++) track(offset(line(17), 0, 0, -n), 0, Rail.STRAIGHT, NORTH);
    }

    private void track(long p, int gauge, int kind, Direction heading) {
        test.place(x(p), y(p) - 1, z(p), "Rock_Stone", UP);
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == heading)
            .findFirst().orElseThrow();
        test.expect(Blocks.place(world, x(p), y(p), z(p), Railways.track(gauge).get(kind), turn),
            "lay coupler test rail " + gauge + " at " + x(p) + ", " + y(p) + ", " + z(p));
    }

    private ItemStack frame(long pos) {
        int gauge = Rail.at(world, x(pos), y(pos), z(pos)).gauge();
        return new ItemStack(CartWorks.bogie(gauge), 1).withMetadata("CouplerOrigin", Codec.LONG, pos);
    }

    private void use(long pos, boolean place, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (place) hand.setItemStackForSlot((short) 0, frame(pos));
        var result = RailOrders.use(world, x(pos), y(pos), z(pos), hand, (short) 0, place);
        test.expect(result == expected && ItemStack.isEmpty(hand.getItemStack((short) 0)),
            "coupler test action expected " + expected + " got " + result);
    }

    private void wrench(long pos, boolean crouch, RailOrders.Result expected) {
        var result = RailOrders.wrench(world, x(pos), y(pos), z(pos), crouch);
        test.expect(result == expected, "coupler wrench expected " + expected + " got " + result);
    }

    private int rear(int gauge) { return gauge == 0 ? 9 : 7; }

    private void join() {
        for (int i = 0; i < 3; i++) {
            use(row(i, 12), true, PARKED);
            use(row(i, 11), true, PARKED);
            use(row(i, rear(i)), true, PARKED);
            wrench(row(i, 12), true, COUPLED);
            SavedTrain.spaced(world, row(i, 12), EAST, 13 - rear(i));
        }
        use(line(7), true, PARKED);
        use(line(5), true, PARKED);
        SavedTrain.spaced(world, line(7), EAST, 3);
    }

    private List<Part> displays() {
        var parts = new ArrayList<Part>();
        Query<EntityStore> query = Query.and(TransformComponent.getComponentType(), ItemComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var p = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (p.x < x + 2 || p.x > x + 20 || p.y < y || p.y >= y + 6 || p.z < z + 2 || p.z > z + 28) continue;
                String id = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack().getItemId();
                if (id.contains("_Coupler_")) parts.add(new Part(chunk.getReferenceTo(i), id));
            }
        });
        return parts;
    }

    private void extending() {
        var parts = displays();
        test.expect(parts.stream().anyMatch(p -> CLOSE[2].equals(p.id)
                && p.transform().getPosition().y > y + 21 / 32.0 && Math.abs(p.transform().getPosition().x - x - 12) > .05),
            "wide lock slides along the frame while its jaws are raised");
    }

    private void closed() {
        var parts = displays();
        parked = parts.stream().filter(p -> p.transform().getPosition().z < z + 17).toList();
        moving = parts.stream().filter(p -> p.transform().getPosition().z > z + 17).toList();
        test.expect(parked.size() == 36 && moving.size() == 5 && parts.stream().allMatch(Part::protectedItem),
            "six parked links plus a one-spacer drawbar remain noncollectible · " + parked.size() + " / " + moving.size());
        for (int i = 0; i < 3; i++) {
            double h = y + (i == 0 ? 11.5 : 21) / 32.0, center = z(row(i, 7)) + .5;
            String lock = CLOSE[i];
            int back = rear(i);
            test.expect(parked.stream().anyMatch(p -> p.id.equals(lock) && p.at(x + 12, h, center))
                    && parked.stream().anyMatch(p -> p.id.equals(LOCK) && p.at(x + (back + 12) / 2.0, h, center))
                    && parked.stream().filter(p -> p.id.equals("Kinetic_Coupler_Joint")
                        && (p.at(x + 8.5, h, center) || p.at(x + 10.5, h, center))).count() == (i == 0 ? 0 : 2),
                "gauge " + i + " has a flush end lock, the expected hinges and a central drawbar lock");
        }
        movingLock = moving.stream().filter(p -> LOCK.equals(p.id)).findFirst().orElse(null);
        test.expect(movingLock != null && movingLock.at(x + 6.5, y + 11.5 / 32.0, z + 26.5),
            "one empty pitch carries a real lock between frames");
    }

    private void split() {
        var reversed = displays().stream().filter(p -> p.transform().getPosition().z < z + 17).toList();
        test.expect(parked.stream().allMatch(p -> p.ref.isValid()) && reversed.size() == parked.size()
            && reversed.containsAll(parked), "reversal preserves the actual drawbar entities without spawning copies");
        for (int i = 0; i < 3; i++) {
            int back = rear(i);
            for (int n = back; n <= 12; n++) {
                long pos = row(i, n);
                var r = Rail.at(world, x(pos), y, z(pos));
                boolean gap = n > back && n < 11;
                test.expect(r.coupled() && r.index() == n - back && r.length() == 13 - back && !RailOrders.bodyCoupled(r)
                    && r.buddy() == 0 && r.spacer() == gap && (gap ? r.contents().isEmpty() : frame(pos).equals(r.frame())),
                    "reversed ordinary drawbar keeps its exact frames and gaps at gauge " + i + " rail " + n);
            }
            wrench(row(i, 11), true, UNLINKED);
            wrench(row(i, (rear(i) + 11) / 2), true, UNLINKED);
        }
    }

    private void unlock() {
        test.expect(parked.stream().anyMatch(p -> p.id.equals(CLOSE[1]) && p.transform() != null
            && p.transform().getPosition().y > y + 21 / 32.0), "split lifts the same brass lock before it retracts");
    }

    private void detached() {
        test.expect(parked.stream().noneMatch(p -> p.ref.isValid())
                && displays().stream().noneMatch(p -> p.transform().getPosition().z < z + 17),
            "no lingering or duplicated link on the three split sidings");
        for (int i = 0; i < 3; i++) {
            for (int n = 7; n <= 12; n++) {
                long pos = row(i, n);
                var r = Rail.at(world, x(pos), y, z(pos));
                if (n == rear(i) || n >= 11) {
                    var hand = new SimpleItemContainer((short) 1);
                    test.expect(!r.coupled() && RailOrders.use(world, x(pos), y, z(pos), hand, (short) 0, true) == RECOVERED
                        && frame(pos).equals(hand.getItemStack((short) 0)), "recover exactly the marked frame at " + i + "/" + n);
                }
                test.expect(!r.occupied() && r.contents().isEmpty(), "the cut fully frees gauge " + i + " rail " + n);
            }
        }
    }

    private void observe() {
        if (movingLock == null || moving.stream().anyMatch(p -> !p.ref.isValid())) {
            lost = true;
            return;
        }
        var t = movingLock.transform();
        if (Math.abs(t.getRotation().pitch()) > .5 && t.getPosition().y > y + 1) pitched = true;
        if (t.getPosition().z < z + 25 && Math.abs(Math.sin(t.getRotation().yaw())) < .1) turned = true;
    }

    private void finish() {
        test.expect(!lost && pitched && turned, "one continuous drawbar climbs, turns and keeps all its entities · "
            + lost + " / " + pitched + " / " + turned);
    }
}
