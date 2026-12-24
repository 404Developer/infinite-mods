package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalSensor;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A crossed span can connect two paid terminals without occupying a physical block. */
record SpanSignalTests(ConstructionCatalogueTests survey) {
    private static final String CONSTANT = "Signals_Constant";
    private static final String HOOK = "Signals_Tripwire_Hook";

    private record Line(Rig r, boolean dig, int dz, boolean late) {
        boolean door() { return DoorSignalTests.ID.equals(r.id); }
        int height() { return door() ? r.py + 1 : r.py; }
        int width() { return ListenerSignalTests.ID.equals(r.id) ? 11 : 6; }
        Vector3i end(int side) { return new Vector3i(r.px + side * width(), height(), r.pz + side * dz); }
        long key(int side) {
            var p = end(side);
            return BlockPos.pack(p.x, p.y, p.z);
        }
    }

    void run(PretendPlayer visitor, Runnable next) {
        var world = survey.world();
        var test = survey.test();
        var plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 192);
        var lines = List.of(
            new Line(plot.new Rig(2, CONSTANT, 205), false, 0, false),
            new Line(plot.new Rig(12, ListenerSignalTests.ID, 205), false, 0, true),
            new Line(plot.new Rig(2, CONSTANT, 237), true, 0, false),
            new Line(plot.new Rig(12, DoorSignalTests.ID, 237), false, 0, true),
            new Line(plot.new Rig(7, CONSTANT, 269), false, 5, false),
            new Line(plot.new Rig(17, DoorSignalTests.ID, 269), true, 0, false),
            new Line(plot.new Rig(2, CONSTANT, 301), false, 0, true),
            new Line(plot.new Rig(12, "Signals_Lamp", 301), false, 0, false));
        var sections = lines.stream().map(l -> l.r.py).distinct()
            .map(y -> PeerWorld.prepare(world, plot.x(), y, plot.z(), () -> true)).toList();
        test.when(() -> sections.stream().allMatch(CompletableFuture::isDone), 8 * world.getTps(), () -> {
            if (!test.expect(sections.stream().allMatch(f -> f.getNow(false)), "load the crossed span lanes")) {
                next.run();
                return;
            }
            var ref = visitor.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            visitor.stand(plot.x() + 1.5, 314, plot.z() + 1.5);
            test.later(12, () -> {
                lines.forEach(l -> l.r.build(visitor));
                test.later(6, () -> lines.forEach(l -> l.r.frame()));
                test.when(() -> lines.stream().allMatch(l -> l.r.ready()), 8 * world.getTps(),
                    () -> exercise(visitor, lines, () -> {
                        Player.setGameMode(ref, mode, store);
                        visitor.stand(start.x, start.y, start.z);
                        next.run();
                    }));
            });
        });
    }

    private boolean select(PretendPlayer owner, Line line, boolean remove) {
        var world = survey.world();
        var id = owner.ref().getUuid();
        return (line.dz == 0 ? "hook" : "start").equals(SensorInteraction.select(world, id, line.key(-1)))
            && (remove ? "removed" : line.dz == 0 ? "armed" : "linked").equals(
                SensorInteraction.select(world, id, line.key(1)));
    }

    private boolean linked(Line line) {
        for (int side : List.of(-1, 1)) {
            var p = line.end(side);
            var sensor = SignalSensor.at(survey.world(), p.x, p.y, p.z);
            if (sensor == null || sensor.connections() != 1) return false;
        }
        return true;
    }

    private boolean intact(Line line, boolean after) {
        var r = line.r;
        var world = survey.world();
        var item = new ItemStack(r.id);
        var base = Blocks.type(world, r.px, r.py, r.pz);
        var top = Blocks.type(world, r.px, r.py + 1, r.pz);
        if (!DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
                    new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty()) return false;
        if (line.dig != after) {
            if (!r.id.equals(Blocks.withoutState(base).getId()) || line.door()
                    && (top != base || Blocks.origin(world, r.px, r.py + 1, r.pz) != BlockPos.pack(r.px, r.py, r.pz)))
                return false;
        } else if (base != BlockType.EMPTY || top != BlockType.EMPTY) return false;
        return line.dig
            ? r.breaker().getAmount() == (after ? 0 : 5240)
                && Containers.stacks(r.breaker().output()).equals(after ? List.of(item) : List.of())
            : r.placer().getAmount() == (after ? 0 : 400)
                && Containers.stacks(r.placer().input()).equals(after ? List.of() : List.of(item));
    }

    private void exercise(PretendPlayer visitor, List<Line> lines, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        for (var line : lines) {
            for (int side : List.of(-1, 1)) {
                var p = line.end(side);
                test.place(p.x, p.y - 1, p.z, "Rock_Stone", Direction.UP);
                var endpoint = line.dz == 0 ? HOOK : side < 0 ? "Signals_Wire_Post" : "Signals_Wire_Relay";
                test.expect(visitor.place(new ItemStack(endpoint), p, RotationTuple.NONE), "pay " + endpoint + " at " + p);
            }
            if (!line.late) test.expect(select(visitor, line, false), "connect the span at " + line.key(0));
            var r = line.r;
            if (line.dig) test.expect(visitor.place(new ItemStack(r.id), new Vector3i(r.px, r.py, r.pz),
                RotationTuple.NONE), "hand-fit an obstruction at " + line.key(0));
        }
        var deny = new AtomicBoolean();
        var refused = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())) return MachinePermissions.Decision.PASS;
            for (var line : lines) {
                var r = line.r;
                if (r.px != c.x() || r.pz != c.z() || c.y() != line.height()) continue;
                if (deny.get() && line.door() && c.kind() == MachinePermissions.Kind.BREAK
                        && FieldMachines.BREAKER.equals(c.action()) && r.breaker().progressShare() > .9) {
                    refused.set(true);
                    return MachinePermissions.Decision.DENY;
                }
                if (!deny.get() && line.late && c.kind() == MachinePermissions.Kind.PLACE
                        && FieldMachines.PLACER.equals(c.action()) && r.placer().progressShare() > .9 && !linked(line))
                    test.expect(select(visitor, line, false), "link at the last claim for " + r.id);
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(10, () -> {
            for (var line : lines) {
                var r = line.r;
                if (line.dig) r.breaker().setEnergy(5240);
                else {
                    var inlet = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                    if (test.expect(inlet != null && inlet.insert(new ItemStack(r.id), false) == 1,
                            "stock span lane with one " + r.id)) r.placer().setEnergy(400);
                }
            }
        });
        test.later(5 * world.getTps(), () -> {
            deny.set(true);
            for (var line : lines) {
                test.expect(linked(line) && intact(line, false), "protect both ends and payment at " + line.key(0));
                test.expect(WireFaces.provider() instanceof WireFaces.Routes routes
                        && !routes.clear(world, line.key(0))
                        && routes.clear(world, BlockPos.offset(line.key(0), 0, 0, 2)),
                    "the span crosses its own line only at " + line.key(0));
                test.expect(select(visitor, line, true), "remove the span at " + line.key(0));
            }
            test.later(4 * world.getTps(), () -> {
                policy.close();
                var guarded = lines.stream().filter(l -> l.dig && l.door()).findFirst().orElseThrow();
                test.expect(refused.get() && intact(guarded, false), "a new upper claim still vetoes Dig after unlinking");
                for (var line : lines) if (line != guarded)
                    test.expect(intact(line, true), "resume only after removing the line at " + line.key(0));
                test.later(4 * world.getTps(), () -> {
                    test.expect(intact(guarded, true), "one door returns after the claim clears");
                    next.run();
                });
            });
        });
    }
}
