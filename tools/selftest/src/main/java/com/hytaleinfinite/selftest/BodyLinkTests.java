package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A glued carriage travels on two pivots. Only a deliberate wrench action adds hardware between them. */
record BodyLinkTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";

    int schedule() {
        new Deck(0, 2).schedule();
        new Deck(1, 1).schedule();
        new Deck(2, 17).schedule();
        test.step(4, this::sweep);
        test.step(132, this::sweep);
        return 133;
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y, z), new Vector3d(x + 28, y + 8, z + 26),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
    }

    private record Part(Ref<EntityStore> ref, String id, Vector3d at) {}

    private final class Deck {
        private final int gauge, span, row;
        private final String label;
        private List<Part> fitted = List.of();
        private Ref<EntityStore> lock;

        Deck(int gauge, int span) {
            this.gauge = gauge;
            this.span = span;
            row = z + 5 + 8 * gauge;
            label = "shared deck " + gauge + " over " + span + " pitches · ";
        }

        void schedule() {
            test.step(0, this::clear);
            test.step(6, this::build);
            test.step(14, this::assemble);
            test.step(19, this::hidden);
            test.step(28, () -> toggle(span, false, true));
            test.step(32, this::raised);
            test.step(54, () -> {
                latched();
                test.expect(RailOrders.wrench(world, column(0), y + 2, row, false) == REVERSED, label + "reverse");
            });
            test.step(58, () -> {
                latched();
                // The actual joint selects the travel-leading frame, including on the reversed train.
                toggle(rail(0).index() == 0 ? 0 : span, true, false);
            });
            test.step(61, () -> {
                raised();
                toggle(span / 2, false, true);
            });
            test.step(72, () -> {
                latched();
                test.expect(WagonBody.attach(world, pos(0), true) == span + 1, label + "set down with link");
            });
            test.step(77, () -> {
                latched();
                test.expect(WagonBody.attach(world, pos(0), false) == span + 1, label + "lift with existing link");
            });
            test.step(82, () -> {
                latched();
                toggle(span / 2, false, false);
            });
            test.step(85, this::raised);
            test.step(110, this::hidden);
            test.step(114, this::separate);
            test.step(123, this::clear);
        }

        private int column(int index) { return x + 5 + index; }
        private long pos(int index) { return pack(column(index), y + 2, row); }
        private Rail rail(int index) { return Rail.at(world, column(index), y + 2, row); }

        private void clear() {
            for (int a = x + 2; a <= x + 8 + span; a++) for (int c = row - 2; c <= row + 2; c++) {
                for (int b = y + 5; b >= y; b--) {
                    if (Blocks.type(world, a, b, c) != BlockType.EMPTY) Blocks.place(world, a, b, c, "air", RotationTuple.NONE);
                    if (Fluids.fluid(world, a, b, c) != null) Fluids.set(world, a, b, c, null, 0);
                }
            }
        }

        private void build() {
            var east = Arrays.stream(RotationTuple.VALUES)
                .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                    && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST).findFirst().orElseThrow();
            for (int i = -2; i <= span + 2; i++) {
                int a = column(i);
                test.place(a, y + 1, row, STONE, UP);
                test.expect(Blocks.place(world, a, y + 2, row, Railways.track(gauge).get(Rail.STRAIGHT), east),
                    label + "lay straight rail " + i);
            }
        }

        private void frame(int index, boolean install) {
            var hand = new SimpleItemContainer((short) 1);
            if (install) hand.setItemStackForSlot((short) 0, new ItemStack(CartWorks.BOGIE, 1));
            var result = RailOrders.use(world, column(index), y + 2, row, hand, (short) 0, true);
            var item = hand.getItemStack((short) 0);
            test.expect(install ? result == PARKED && ItemStack.isEmpty(item)
                    : result == RECOVERED && !ItemStack.isEmpty(item) && item.getQuantity() == 1
                        && item.getItemId().equals(CartWorks.BOGIE), label + "frame " + index + " · " + result);
        }

        private void assemble() {
            frame(0, true);
            frame(span, true);
            for (int i = 0; i <= span; i++) test.place(column(i), y + 3, row, STONE, UP);
            test.expect(Bonds.join(world, offset(pos(0), UP), offset(pos(span), UP)) == span, label + "glue deck");
            int count = WagonBody.attach(world, pos(span), false);
            test.expect(count == span + 1, label + "lift without a wrench · " + count + " " + rail(span).bodyStatus());
        }

        private void toggle(int index, boolean joint, boolean show) {
            var result = RailOrders.wrench(world, column(index), y + 2, row, true, joint);
            test.expect(result == (show ? COUPLED : UNLINKED) && RailOrders.bodyCoupled(rail(0)) == show
                    && RailOrders.bodyCoupled(rail(span)) == show && Math.abs(rail(0).buddy()) == span
                    && rail(span).buddy() == -rail(0).buddy(), label + "toggle preserves shared pivots · " + result);
        }

        private void hidden() {
            int owner = rail(0).body() == null ? span : 0;
            test.expect(!RailOrders.bodyCoupled(rail(0)) && !RailOrders.bodyCoupled(rail(span))
                    && rail(0).coupled() && rail(span).coupled()
                    && WagonDisplays.bodyEntities(world, column(owner), y + 2, row).size() == span + 1
                    && hardware().isEmpty() && fitted.stream().noneMatch(p -> p.ref.isValid()),
                label + "body visible with no drawbar or old props");
            for (int i = 1; i < span; i++) {
                test.expect(rail(i).spacer() && rail(i).contents().isEmpty(), label + "reserved gap " + i);
            }
        }

        private void raised() {
            test.expect(hardware().stream().anyMatch(p -> p.id.endsWith("_Lock") && p.at.y > height() + .001
                && (lock == null || lock.equals(p.ref))), label + "same latch slides above the drawbar");
        }

        private double height() { return y + 2 + (gauge == 0 ? 11.5 : 21) / 32.0; }

        private void latched() {
            var parts = hardware();
            var center = new Vector3d(column(0) + .5 + span * .5, height(), row + .5);
            String id = gauge == 1 ? "Kinetic_Standard_Coupler_Lock" : "Kinetic_Coupler_Lock";
            var latch = parts.stream().filter(p -> id.equals(p.id) && p.at.equals(center, 1e-5)).findFirst();
            int expected = 3 * span - (span % 2 == 0 ? 1 : 0);
            test.expect(parts.size() == expected && latch.isPresent() && (lock == null || lock.equals(latch.get().ref)),
                label + "one persistent central latch and complete drawbar · " + parts.size() + " parts");
            if (lock == null && latch.isPresent()) lock = latch.get().ref;
            fitted = parts;
        }

        /** Query native displays independently of the formation flags. */
        private List<Part> hardware() {
            var found = new ArrayList<Part>();
            Query<EntityStore> query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType());
            world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    var p = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                    if (Math.abs(p.z - row - .5) > 1.5 || p.y < y + 2 || p.y >= y + 3
                            || p.x < x + 3 || p.x > x + span + 7) continue;
                    var id = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack().getItemId();
                    if (id.contains("_Coupler_")) found.add(new Part(chunk.getReferenceTo(i), id, new Vector3d(p)));
                }
            });
            return found;
        }

        private void separate() {
            test.expect(WagonBody.attach(world, pos(span), true) == span + 1
                    && !rail(0).coupled() && !rail(span).coupled(),
                label + "unmarked deck returns with independent bogies");
            if (span == 17) savedDrawbar();
            test.expect(Bonds.release(world, offset(pos(0), UP)) == span, label + "recover every glued joint");
            frame(0, false);
            frame(span, false);
        }

        /** A drawbar left by a returned deck has the same saved layout as a pre-limit long link. */
        private void savedDrawbar() {
            test.expect(WagonBody.attach(world, pos(0), false) == span + 1, label + "lift the long deck again");
            toggle(span / 2, false, true);
            test.expect(WagonBody.attach(world, pos(span), true) == span + 1, label + "retain just the long link");
            var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
            for (int i = 0; i <= span; i++) GlueTrainTests.reload(test, world, pos(i), type);
            test.expect(RailOrders.wrench(world, column(0), y + 2, row, false) == REVERSED
                    && rail(0).index() == span && rail(span).index() == 0
                    && rail(0).buddy() == 0 && rail(span).buddy() == 0,
                label + "the saved long link can still reverse without a deck");
            test.expect(RailOrders.wrench(world, column(span / 2), y + 2, row, true, true) == UNLINKED
                    && RailOrders.wrench(world, column(span), y + 2, row, true) == LINE
                    && !rail(0).coupled() && !rail(span).coupled(),
                label + "the saved link can be cut but cannot be remade between distant frames");
            for (int i = 1; i < span; i++) test.expect(!rail(i).occupied(), label + "free former spacer " + i);
        }
    }
}
