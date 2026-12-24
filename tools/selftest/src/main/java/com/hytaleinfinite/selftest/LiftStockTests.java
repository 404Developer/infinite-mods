package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Opposing paid heads for stock that must remain disconnected and at its factory settings. */
final class LiftStockTests {
    private static final List<String> PARTS = List.of(
        "Kinetic_Elevator_Controls", "Kinetic_Elevator_Contact", "Kinetic_Elevator_Platform",
        "Kinetic_Elevator_Gate", "Kinetic_Elevator_Indicator", "Kinetic_Elevator_Pulley");
    private final ConstructionCatalogueTests plot;
    private final SelfTest test;
    private final World world;
    private final List<Rig> parts = new ArrayList<>();

    LiftStockTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 512);
        for (String id : PARTS) parts.add(plot.new Rig(parts.size(), id, 264));
    }

    static boolean stock(String id) { return PARTS.contains(id); }
    private long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private Rig part(String key) { return parts.get(PARTS.indexOf("Kinetic_Elevator_" + key)); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private int loose(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1),
            new Vector3d(r.px + 2, r.py + 5, r.pz + 2)).size();
    }

    void run(PretendPlayer owner, Runnable done) {
        var loaded = PeerWorld.prepare(world, plot.x(), 264, plot.z(), () -> true);
        test.when(loaded::isDone, 30 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load the disconnected lift fittings")) {
                done.run();
                return;
            }
            var ref = owner.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            // Keep the witness above every rotated frame and past the last row of lift shafts.
            // The first Breaker's side frame unfolds into the old standing position at eye level.
            int x = plot.x() + 27, y = 276, z = plot.z() + 27;
            test.place(x, y - 1, z, "Rock_Stone", Direction.UP);
            owner.stand(x + .5, y, z + .5);
            test.later(12, () -> build(owner, () -> {
                test.expect(ref.isValid() && owner.ref() != null && owner.ref().getReference() == ref
                        && store.getComponent(ref, DeathComponent.getComponentType()) == null
                        && Blocks.type(world, x, y, z) == BlockType.EMPTY && Blocks.type(world, x, y + 1, z) == BlockType.EMPTY,
                    "the lift witness stays alive with clear headroom through assembly and recovery");
                Player.setGameMode(ref, mode, store);
                owner.stand(start.x, start.y, start.z);
                done.run();
            }));
        });
    }

    private void build(PretendPlayer owner, Runnable done) {
        parts.forEach(r -> r.build(owner));
        test.later(6, () -> parts.forEach(Rig::frame));
        test.when(() -> parts.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
            for (var r : parts) {
                var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                var item = new ItemStack(r.id);
                test.expect(port != null && port.insert(ItemEnergy.with(item, 1, 2), false) == 0
                    && port.insert(item, true) == 1 && r.placer().input().isEmpty()
                    && port.insert(item, false) == 1, "catalogue inlet " + r.id);
                r.placer().setEnergy(400);
            }
            test.later(5 * world.getTps(), () -> installed(owner, done));
        });
    }

    private void installed(PretendPlayer owner, Runnable done) {
        for (var r : parts) {
            var drive = BlockEntities.get(KineticBlock.getComponentType(), world, r.px, r.py, r.pz);
            var stamp = drive == null ? HandFixtureTests.owner(world, r) : drive.builder();
            test.expect(r.id.equals(Blocks.withoutState(type(r)).getId()) && r.placer().input().isEmpty()
                    && r.placer().getAmount() == 0 && loose(r) == 0
                    && owner.ref().getUuid().equals(stamp)
                    && Direction.SOUTH.toWorld(Blocks.rotation(world, r.px, r.py, r.pz)) == Direction.SOUTH
                    && Blocks.rotate(Blocks.rotation(world, r.px, r.py, r.pz), 0, 1, 0).y == 1,
                "catalogue install " + r.id + " got " + type(r).getId() + " " + r.placer().status());

            if (type(r) != BlockType.EMPTY) r.breaker().setEnergy(5240);
        }
        test.later(4 * world.getTps(), () -> {
            for (var r : parts) {
                var drops = Containers.stacks(r.breaker().output());
                int count = loose(r);
                test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                        && drops.equals(List.of(new ItemStack(r.id))) && count == 0
                        && "Rock_Stone".equals(Blocks.type(world, r.px, r.py - 1, r.pz).getId()),
                    "catalogue recover " + r.id + " as " + r.id + " got " + type(r).getId()
                        + " " + r.breaker().status() + " " + drops + " loose " + count);
            }
            if (parts.stream().allMatch(r -> type(r) == BlockType.EMPTY)) hand(owner, done);
            else done.run();
        });
    }

    private void hand(PretendPlayer owner, Runnable done) {
        for (var r : parts) {
            r.placer().setEnergy(0);
            r.breaker().output().clear();
            r.breaker().setEnergy(0);
            test.expect(owner.place(new ItemStack(r.id), new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE),
                "hand fit disconnected " + r.id);
        }
        test.later(8, () -> {
            for (var r : parts) {
                test.expect(owner.ref().getUuid().equals(HandFixtureTests.owner(world, r)), "paid hand stamp " + r.id);
                r.breaker().setEnergy(5240);
            }
            test.later(5 * world.getTps(), () -> {
                for (var r : parts) {
                    test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0 && loose(r) == 0
                            && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id))),
                        "Dig recovers one hand-fitted " + r.id + " · " + type(r).getId());
                }
                if (parts.stream().allMatch(r -> type(r) == BlockType.EMPTY)) protect(owner, done);
                else done.run();
            });
        });
    }

    private static final int UPPER = 303, LOWER = 205;

    private void protect(PretendPlayer owner, Runnable done) {
        var top = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(plot.x(), UPPER, plot.z());
        var base = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(plot.x(), LOWER, plot.z());
        test.when(() -> top.isDone() && base.isDone(), 20 * world.getTps(), () -> {
            var upper = top.join();
            var lower = base.join();
            if (!test.expect(upper != null && lower != null && upper.isValid() && lower.isValid(), "load both ends of test shafts")) {
                done.run();
                return;
            }
            var store = world.getChunkStore().getStore();
            var sleep = ChunkStore.REGISTRY.getNonTickingComponentType();
            store.tryRemoveComponent(upper, sleep);
            store.tryRemoveComponent(lower, sleep);
            var column = part("Controls");
            var call = part("Contact");
            var drum = part("Pulley");
            var panel = part("Platform");
            var indicator = part("Indicator");
            var gate = part("Gate");
            test.place(column.px, UPPER, column.pz, Elevators.PULLEY, Direction.UP);
            test.place(call.px + 2, UPPER, call.pz, Elevators.PULLEY, Direction.UP);
            test.place(gate.px + 1, UPPER, gate.pz, Elevators.PULLEY, Direction.UP);
            test.place(drum.px + 1, LOWER, drum.pz, Elevators.CONTACT, Direction.UP);
            for (var r : parts) {
                r.breaker().output().clear();
                r.breaker().setEnergy(0);
                if (r == gate) {
                    var feed = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                    test.expect(feed != null && feed.insert(new ItemStack(r.id), false) == 1, "supply a gate under a remote drum");
                    r.placer().setEnergy(400);
                } else {
                    test.expect(owner.place(new ItemStack(r.id), new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE),
                        "hand place protected lift fitting " + r.id);
                }
            }
            test.expect(Bonds.join(world, BlockPos.offset(pos(panel), Direction.DOWN), pos(panel)) == 1,
                "attach a platform to its floor before Dig");
            test.place(indicator.px + 1, indicator.py, indicator.pz, "Signals_Constant", Direction.UP);
            test.later(8, () -> {
                test.expect(Elevators.serving(world, pos(column)) != null && Elevators.serving(world, pos(call)) != null,
                    "overhead pulleys have registered their cabin and landing");
                // Route links are transient. The remote connection must still veto even with both
                // far sections detached from the set of actively ticking parts.
                store.ensureComponent(upper, sleep);
                store.ensureComponent(lower, sleep);
                test.expect(Elevator.at(world, column.px, UPPER, column.pz) == null
                        && !StockFitting.of(column.id).clear(world, pos(column))
                        && !StockFitting.of(call.id).clear(world, pos(call))
                        && !StockFitting.of(gate.id).clear(world, pos(gate))
                        && !Elevators.freePulley(world, pos(drum)),
                    "a sleeping shaft retains both ends and the unoccupied landing");
                for (var r : parts) if (r != gate) r.breaker().setEnergy(5240);
                test.later(4 * world.getTps(), () -> {
                    for (var r : parts) {
                        boolean held = r == gate
                            ? type(r) == BlockType.EMPTY && r.placer().getAmount() == 400
                                && new ItemStack(r.id).equals(r.placer().input().getItemStack((short) 0))
                            : r.id.equals(Blocks.withoutState(type(r)).getId()) && r.breaker().getAmount() == 5240
                                && r.breaker().output().isEmpty();
                        test.expect(held && loose(r) == 0, "keep protected lift fitting and energy " + r.id);
                    }
                    store.tryRemoveComponent(upper, sleep);
                    store.tryRemoveComponent(lower, sleep);
                    test.place(column.px, UPPER, column.pz, "air", Direction.UP);
                    test.place(call.px + 2, UPPER, call.pz, "air", Direction.UP);
                    test.place(gate.px + 1, UPPER, gate.pz, "air", Direction.UP);
                    test.place(drum.px + 1, LOWER, drum.pz, "air", Direction.UP);
                    test.place(indicator.px + 1, indicator.py, indicator.pz, "air", Direction.UP);
                    Bonds.release(world, pos(panel));
                    test.later(5 * world.getTps(), () -> {
                        for (var r : parts) {
                            boolean installed = r.id.equals(Blocks.withoutState(type(r)).getId());
                            boolean paid = r == gate ? installed && r.placer().getAmount() == 0 && r.placer().input().isEmpty()
                                : type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                                    && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id)));
                            test.expect(paid && loose(r) == 0,
                                "retry once after disconnecting " + r.id + " got " + type(r).getId());
                        }
                        done.run();
                    });
                });
            });
        });
    }
}
