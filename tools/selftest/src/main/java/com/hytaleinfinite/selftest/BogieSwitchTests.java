package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;
import static com.hytaleinfinite.kinetic.rail.RailSchedule.Action.VISIT;

/** Measure the actual wheel displays where a timetable turns on a normally straight switch.
 * Returning over the same joint exposes an incorrect trailing axle, even on a lone chassis. */
record BogieSwitchTests(SelfTest test, World world, int x, int y, int z) {
    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::sweep);
        for (int gauge : new int[]{Rail.STANDARD, Rail.WIDE}) {
            for (boolean coupled : new boolean[]{false, true}) {
                var route = new Route(gauge, coupled);
                test.step(6, route::build);
                test.step(12, route::send);
                for (int tick = 13; tick < 300; tick++) test.step(tick, route::observe);
                test.step(300, route::verify);
            }
        }
        test.step(305, this::clear);
        test.step(310, this::sweep);
        return 312;
    }

    private void clear() {
        for (int i = x + 1; i <= x + 29; i++) for (int k = z + 1; k <= z + 30; k++) {
            for (int h = y + 3; h >= y - 1; h--) {
                if (Blocks.type(world, i, h, k) != BlockType.EMPTY) Blocks.place(world, i, h, k, "air", UP);
                if (Fluids.fluid(world, i, h, k) != null) Fluids.set(world, i, h, k, null, 0);
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 2, z), new Vector3d(x + 31, y + 5, z + 31),
            ContainerPort.of(new SimpleItemContainer((short) 112)));
    }

    private final class Route {
        private final int gauge, a, b;
        private final boolean coupled;
        private final String label, wheel;
        private boolean outbound, follower, returning, tail;

        Route(int gauge, boolean coupled) {
            this.gauge = gauge;
            this.coupled = coupled;
            a = x + (gauge == Rail.WIDE ? 18 : 4);
            b = z + (coupled ? 20 : 5);
            label = (gauge == Rail.WIDE ? "Wide" : "Standard") + (coupled ? " duo" : " one");
            wheel = CartWorks.bogie(gauge, true) + "_Wheel";
        }

        private void track(int i, int k, int kind, Direction direction) {
            var rotation = Arrays.stream(RotationTuple.VALUES)
                .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                    && Direction.of(Blocks.rotate(r, 0, 0, -1)) == direction).findFirst().orElseThrow();
            test.place(a + i, y - 1, b + k, "Rock_Stone", UP);
            if (!Blocks.place(world, a + i, y, b + k, Railways.track(gauge).get(kind), rotation)) {
                test.expect(false, label + " track at " + i + " " + k);
            }
        }

        void build() {
            for (int k = -2; k <= 9; k++) {
                track(0, k, k == 0 ? Rail.SWITCH : k == 5 ? Rail.STOP : Rail.STRAIGHT, NORTH);
            }
            for (int i = 1; i <= 8; i++) track(i, 0, i == 7 ? Rail.STOP : Rail.STRAIGHT, EAST);
        }

        void send() {
            long start = pack(a, y, b + 5), end = pack(a + 7, y, b);
            test.expect(RailDispatch.name(world, start, label + " A")
                && RailDispatch.name(world, end, label + " B"), label + " name both stops");
            var hand = new SimpleItemContainer((short) 1);
            var bogie = new ItemStack(CartWorks.bogie(gauge, true), 1);
            hand.setItemStackForSlot((short) 0, bogie);
            test.expect(RailOrders.use(world, a, y, b + 5, hand, (short) 0, true) == PARKED,
                label + " install a long bogie");
            if (coupled) {
                hand.setItemStackForSlot((short) 0, bogie);
                test.expect(RailOrders.use(world, a, y, b + 5, hand, (short) 0, false) == COUPLED,
                    label + " attach the trailing frame behind two spacers");
            }
            var order = new RailSchedule(List.of(new RailSchedule.Visit(label + " B", VISIT, 0),
                new RailSchedule.Visit(label + " A", VISIT, 0)), false);
            test.expect(RailDispatch.program(world, start, order)
                && RailOrders.use(world, a, y, b + 5, hand, (short) 0, false) == RELEASED,
                label + " depart for a timetable turn");
        }

        void observe() {
            Rail approach = Rail.at(world, a, y, b + 1);
            if (approach == null || !approach.occupied() || approach.spacer()) return;
            boolean north = approach.heading() == NORTH;
            if (north ? approach.phase() <= 0 : approach.phase() >= 0) return;
            boolean front = approach.index() == 0;
            if (north ? (front ? outbound : follower) : (front ? returning : tail)) return;
            // At the switch the axle is displaced east. A straight route leaves it exactly on the stem.
            var wheels = new java.util.ArrayList<Vector3d>();
            var query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType());
            world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    var p = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                    if (Math.abs(p.x - a - .5) > .95 || Math.abs(p.z - b - .5) > .85 || Math.abs(p.y - y) > 1) continue;
                    if (wheel.equals(chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack().getItemId())) {
                        wheels.add(new Vector3d(p).sub(a + .5, y, b + .5));
                    }
                }
            });
            if (wheels.isEmpty()) return;
            test.expect(wheels.size() == 1 && wheels.getFirst().x > .06, label + " "
                + (front ? "leader" : "follower") + (north ? " leading" : " trailing")
                + " axle takes the branch at phase " + approach.phase() + " " + wheels);
            if (north && front) outbound = true;
            else if (north) follower = true;
            else if (front) returning = true;
            else tail = true;
        }

        void verify() {
            var points = Rail.at(world, a, y, b);
            var home = Rail.at(world, a, y, b + 5);
            test.expect(outbound && returning && (!coupled || follower && tail),
                label + " sampled all wheelsets in both directions " + outbound + "/" + follower + "/" + returning + "/" + tail);
            test.expect(points.line() == 0 && !points.mode() && home.occupied() && home.reversed(),
                label + " returned without changing the default straight route");
        }
    }
}
