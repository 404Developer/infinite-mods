package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalSensor;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Separate quiet rooms. A paid sensor can look unused before the world delivers its next event. */
record ListenerSignalTests(ConstructionCatalogueTests survey) {
    static final String ID = "Signals_Vibration_Sensor";
    private static final String STONE = "Rock_Stone";

    void run(PretendPlayer visitor, Runnable next) {
        var world = survey.world();
        var test = survey.test();
        var plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 160);
        var sections = new ArrayList<CompletableFuture<Boolean>>();
        var rigs = new ArrayList<Rig>();
        for (int height : List.of(205, 237, 269, 301)) {
            var r = plot.new Rig(12, ID, height);
            sections.add(PeerWorld.prepare(world, r.px, r.py, r.pz, () -> true));
            rigs.add(r);
        }
        test.when(() -> sections.stream().allMatch(CompletableFuture::isDone), 8 * world.getTps(), () -> {
            if (!test.expect(sections.stream().allMatch(f -> f.getNow(false)), "load four independent sensing rooms")) {
                next.run();
                return;
            }
            var ref = visitor.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            visitor.stand(plot.x() + 1.5, 314, plot.z() + 1.5);
            test.later(12, () -> build(visitor, rigs, () -> {
                Player.setGameMode(ref, mode, store);
                visitor.stand(start.x, start.y, start.z);
                next.run();
            }));
        });
    }

    private void build(PretendPlayer visitor, List<Rig> rigs, Runnable next) {
        var test = survey.test();
        rigs.forEach(r -> r.build(visitor));
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * survey.world().getTps(),
            () -> exercise(visitor, rigs.get(0), rigs.get(1), rigs.get(2), rigs.get(3), next));
    }

    private static Vector3i at(Rig r, int dx) { return new Vector3i(r.px + dx, r.py, r.pz); }

    private boolean quiet(Rig r) {
        return SignalOutputs.source(BlockType.getAssetMap().getAsset(ID)) instanceof SignalOutputs.Listener provider
            && provider.quiet(survey.world(), r.px, r.py, r.pz);
    }

    private boolean clean(Rig r) {
        return DroppedItems.within(survey.world(), new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    private void exercise(PretendPlayer visitor, Rig hand, Rig powered, Rig watched, Rig late, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var item = new ItemStack(ID);
        test.place(late.px + 8, late.py - 1, late.pz, STONE, Direction.UP);
        test.expect(!powered.placer().takes(item.withMetadata("Echo", Codec.INTEGER, 12)), "reject a preloaded echo");
        for (var r : List.of(hand, late))
            test.expect(visitor.place(item, at(r, 0), RotationTuple.NONE), "buy the dormant listener at " + r.py);
        test.place(watched.px + 8, watched.py - 1, watched.pz, STONE, Direction.UP);
        test.expect(visitor.place(item, at(watched, 8), RotationTuple.NONE), "fit a second listener at the edge of hearing");
        var inlet = ItemLookup.find(world, watched.px, watched.py, watched.pz - watched.reach, Direction.UP);
        test.expect(inlet != null && inlet.insert(item, false) == 1, "stock the watched room");
        watched.placer().setEnergy(400);
        powered.supply();
        test.later(3 * world.getTps(), () -> {
            var idle = SignalSensor.at(world, watched.px + 8, watched.py, watched.pz);
            test.expect(!quiet(watched) && idle != null && idle.level() == 0 && idle.travel() == 0
                    && watched.placer().getAmount() == 400 && Containers.stacks(watched.placer().input()).equals(List.of(item))
                    && Blocks.type(world, watched.px, watched.py, watched.pz) == BlockType.EMPTY,
                "an idle listener eight cells away protects the installation site");
            watched.placer().setEnergy(0);
            var stamp = BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, powered.px, powered.py, powered.pz);
            if (test.expect(stamp != null && visitor.ref().getUuid().equals(stamp.getWhoPlacedUuid())
                    && quiet(powered) && quiet(hand) && quiet(late), "both placement paths settle before recovery")) powered.startDig();
            hand.breaker().setEnergy(5240);
            strike(visitor, hand, powered, late, next);
        });
    }

    private void strike(PretendPlayer visitor, Rig hand, Rig powered, Rig late, Runnable next) {
        var world = survey.world();
        var test = survey.test();
        var changed = new AtomicBoolean();
        var uses = new AtomicInteger();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                    || !FieldMachines.BREAKER.equals(c.action()) || Math.abs(c.y() - late.py) > 9)
                return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.USE) uses.incrementAndGet();
            if (c.kind() == MachinePermissions.Kind.BREAK && c.x() == late.px && c.y() == late.py
                    && c.z() == late.pz && late.breaker().progressShare() > .9 && changed.compareAndSet(false, true)) {
                // Leave an empty room but a real, committed edit in the native sensor queue.
                var p = at(late, 5);
                test.place(p.x, p.y, p.z, STONE, Direction.UP);
                var event = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, p, Blocks.type(world, p.x, p.y, p.z));
                BlockBreaks.consult(visitor.ref().getReference(), event);
                test.place(p.x, p.y, p.z, "air", Direction.UP);
                var sensor = SignalSensor.at(world, late.px, late.py, late.pz);
                long step = SignalNetwork.of(world).stepCount();
                test.expect(!event.isCancelled() && sensor != null && sensor.travel() == 0 && sensor.level() == 0
                        && !quiet(late) && !quiet(late) && SignalNetwork.of(world).stepCount() == step,
                    "two read-only checks see the queued edit without advancing or consuming it");
            }
            return MachinePermissions.Decision.PASS;
        });
        late.breaker().setEnergy(5240);
        test.when(() -> {
            var echo = SignalSensor.at(world, late.px, late.py, late.pz);
            return changed.get() && echo != null && echo.level() == 6;
        }, 6 * world.getTps(), () -> {
            policy.close();
            var echo = SignalSensor.at(world, late.px, late.py, late.pz);
            test.expect(changed.get() && echo != null && echo.level() == 6 && echo.remaining() > 0
                    && late.breaker().getAmount() == 5240 && late.breaker().output().isEmpty() && clean(late),
                "a paid five-cell echo survives the final Dig check");
            test.expect(uses.get() >= 6 && uses.get() < 100, "consult only actual sensor contacts · " + uses.get());
            late.breaker().setEnergy(0);
            test.expect(Blocks.type(world, hand.px, hand.py, hand.pz) == BlockType.EMPTY
                    && hand.breaker().getAmount() == 0 && clean(hand)
                    && Containers.stacks(hand.breaker().output()).equals(List.of(new ItemStack(ID))),
                "Dig recovers one hand-fitted " + ID + " for 5,240 E without a loose copy");
            powered.finish();
            test.when(() -> quiet(late), 5 * world.getTps(), () -> intruders(visitor, late, next));
        });
    }

    private void intruders(PretendPlayer visitor, Rig r, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        test.place(r.px + 8, r.py, r.pz, ID, Direction.UP);
        test.expect(!quiet(r), "a new listener protects its surroundings before its first native sample");
        test.place(r.px + 8, r.py, r.pz, "air", Direction.UP);
        test.expect(quiet(r), "removing the idle listener releases the site");
        var at = new Vector3d(r.px + 5.5, r.py + .5, r.pz + .5);
        DroppedItems.drop(world, at.x, at.y, at.z, new ItemStack(STONE));
        var min = new Vector3d(at).sub(3, 3, 3);
        var max = new Vector3d(at).add(3, 3, 3);
        test.when(() -> !DroppedItems.within(world, min, max).isEmpty(), 2 * world.getTps(), () -> {
            test.expect(!quiet(r), "a loose item still in earshot blocks recovery");
            test.when(() -> quiet(r), 6 * world.getTps(), () -> movement(visitor, r, next));
        });
    }

    private void movement(PretendPlayer visitor, Rig r, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        visitor.stand(r.px + 6.5, r.py, r.pz + .5);
        test.later(world.getTps() / 2, () -> {
            test.expect(!quiet(r), "an actor inside the chamber blocks sensor recovery");
            visitor.stand(r.px + 6.5, r.py + 13, r.pz + .5);
            test.expect(!quiet(r), "the previous movement sample remains protected until the next native step");
            test.when(() -> quiet(r), 5 * world.getTps(), () -> {
                r.breaker().setEnergy(5240);
                test.later(4 * world.getTps(), () -> {
                    test.expect(Blocks.type(world, r.px, r.py, r.pz) == BlockType.EMPTY
                            && r.breaker().getAmount() == 0 && clean(r)
                            && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(ID))),
                        "after the final sample Dig can recover one quiet listener");
                    next.run();
                });
            });
        });
    }
}
