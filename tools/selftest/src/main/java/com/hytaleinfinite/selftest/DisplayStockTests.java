package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.DisplayPairing;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Check live receiver addresses held on a different block, including an empty destination. */
final class DisplayStockTests {
    private final SelfTest test;
    private final World world;
    private final List<Rig> rigs = new ArrayList<>();

    DisplayStockTests(ConstructionCatalogueTests plot) {
        test = plot.test();
        world = plot.world();
        int row = 1;
        for (String id : List.of(Instruments.BOARD, Instruments.TUBE, Instruments.SIGN)) {
            rigs.add(plot.new Rig(5 * row, id, 236));
            rigs.add(plot.new Rig(5 * row + 2, id, 236));
            row++;
        }
    }

    private static Vector3i cell(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private Instrument sender(Rig r) { return Instrument.at(world, r.px + 5, r.py, r.pz); }
    private BlockType type(Rig r) { return Blocks.withoutState(Blocks.type(world, r.px, r.py, r.pz)); }
    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1),
            new Vector3d(r.px + 2, r.py + 3, r.pz + 2)).isEmpty();
    }

    void run(PretendPlayer owner, Runnable next) {
        var ref = owner.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var prior = new Rotation3f(head.getRotation());
        for (var r : rigs) {
            r.build(owner);
            test.place(r.px + 4, r.py, r.pz, "Rock_Stone", Direction.UP);
            test.expect(owner.place(new ItemStack(r.id), cell(r), RotationTuple.NONE), "place the initial " + r.id);
        }
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 20 * world.getTps(), () -> {
            var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            var items = bar.getInventory();
            short slot = bar.getActiveSlot();
            var before = items.getItemStack(slot);
            items.setItemStackForSlot(slot, new ItemStack(Instruments.LINK), false);
            pair(owner, 0, () -> {
                items.setItemStackForSlot(slot, before, false);
                head.setRotation(prior);
                owner.stand(rigs.getFirst().px + 1.5, 254, rigs.getFirst().pz + 1.5);
                test.later(8, () -> exercise(next));
            });
        });
    }

    private void pair(PretendPlayer owner, int i, Runnable done) {
        if (i == rigs.size()) {
            done.run();
            return;
        }
        var r = rigs.get(i);
        owner.stand(r.px + .5, r.py - 1, r.pz + 3.5);
        test.later(4, () -> {
            test.expect(DisplayPairing.select(world, owner.ref(), cell(r), false), "mark the target " + r.id);
            owner.stand(r.px + 8.5, r.py - 1, r.pz + .5);
            var ref = owner.ref().getReference();
            var store = ref.getStore();
            var head = store.getComponent(ref, HeadRotation.getComponentType());
            var eye = BlockHit.eye(store, ref);
            head.setRotation(Rotation3f.lookAt(new Vector3d(r.px + 5, r.py + .5, r.pz + .5).sub(eye)));
            test.later(4, () -> {
                test.expect(owner.place(new ItemStack(Instruments.LINK), cell(r).add(5, 0, 0), RotationTuple.NONE),
                    "install a remote Display Link for " + r.id);
                test.later(5, () -> {
                    var link = sender(r);
                    test.expect(link != null && Long.valueOf(pos(r)).equals(link.destination())
                            && Instruments.configure(world, r.px + 5, r.py, r.pz, 4, link.port(),
                                Instrument.Mode.TEXT, 0, "LIVE", ""),
                        "address an independent cell on " + r.id);
                    pair(owner, i + 1, done);
                });
            });
        });
    }

    private void exercise(Runnable next) {
        for (int i = 0; i < rigs.size(); i++) {
            var r = rigs.get(i);
            test.expect(Instrument.at(world, r.px, r.py, r.pz).text().startsWith("LIVE"),
                "the direct transmission reaches " + r.id);
            if (i % 2 == 0) r.breaker().setEnergy(5240);
            else {
                // Simulate a previously removed display. The sender still addresses its empty cell.
                test.place(r.px, r.py, r.pz, "air", Direction.UP);
                var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                test.expect(port != null && port.insert(new ItemStack(r.id), false) == 1,
                    "offer plain receiver stock " + r.id);
                r.placer().setEnergy(400);
            }
        }
        test.later(4 * world.getTps(), () -> {
            for (int i = 0; i < rigs.size(); i++) {
                var r = rigs.get(i);
                var link = sender(r);
                test.expect(link != null && Long.valueOf(pos(r)).equals(link.destination()) && clean(r)
                        && (i % 2 == 0 ? held(r) : blocked(r)), "hold payment and receiver at addressed " + r.id
                    + " during " + (i % 2 == 0 ? "Dig" : "placement"));
                InstrumentUse.adjust(world, r.px + 5, r.py, r.pz, true, null, false);
            }
            test.later(5 * world.getTps(), () -> afterDirect(next));
        });
    }

    private boolean blocked(Rig r) {
        return type(r) == BlockType.EMPTY && r.placer().getAmount() == 400
            && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id)));
    }

    private boolean held(Rig r) {
        return r.id.equals(type(r).getId()) && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty();
    }

    private boolean recovered(Rig r) {
        return type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
            && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id))) && clean(r);
    }

    private void afterDirect(Runnable next) {
        for (int i = 0; i < rigs.size(); i++) {
            var r = rigs.get(i);
            test.expect(sender(r).destination() == null && (i % 2 == 0 ? recovered(r)
                    : r.id.equals(type(r).getId()) && r.placer().getAmount() == 0 && r.placer().input().isEmpty()
                        && clean(r)), "pay once after clearing the sender for " + r.id);
        }
        var link = rigs.getFirst();
        test.expect(Instruments.configure(world, link.px + 5, link.py, link.pz, 1, Instrument.Port.LEFT,
            Instrument.Mode.TEXT, 0, "AIR", ""), "broadcast on the default display channel");
        test.later(7, () -> {
            for (int i = 1; i < rigs.size(); i += 2) rigs.get(i).breaker().setEnergy(5240);
            test.later(4 * world.getTps(), () -> {
                test.expect(held(rigs.get(1)) && held(rigs.get(3)) && recovered(rigs.get(5)),
                    "the broadcast protects boards and tubes, leaving an unaddressed sign independent");
                for (var r : rigs) {
                    test.place(r.px + 5, r.py, r.pz, "air", Direction.UP);
                    test.place(r.px + 4, r.py, r.pz, "air", Direction.UP);
                }
                test.later(5 * world.getTps(), () -> {
                    for (var r : rigs) test.expect(recovered(r), "return exactly one detached " + r.id);
                    next.run();
                });
            });
        });
    }
}
