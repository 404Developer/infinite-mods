package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.mining.LaserEndpoint;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalLogic;
import com.hytaleinfinite.signals.SignalSensor;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.BsonBoolean;
import org.bson.BsonInt32;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The six surrounding cells must still be authorized and isolated when a stroke lands. */
final class SpecialSignalGuardTests {
    private final SelfTest test;
    private final World world;
    private final Rig denied, stale, touching, bare, wired, hook, mate, post, relay, claim;
    private final Rig latch, pair, target, piston, reader, foreign, marked, daylight, gate, configured;
    private final List<Rig> fresh, installed;

    SpecialSignalGuardTests(ConstructionCatalogueTests plot) {
        test = plot.test();
        world = plot.world();
        fresh = List.of(denied = plot.new Rig(0, "Signals_NOT", 296),
            stale = plot.new Rig(1, "Signals_Constant", 296),
            touching = plot.new Rig(2, "Signals_Torch", 296),
            bare = plot.new Rig(3, "Signals_Sticky_Piston", 296),
            wired = plot.new Rig(4, "Signals_Observer", 296));
        installed = List.of(hook = plot.new Rig(5, "Signals_Tripwire_Hook", 296),
            mate = plot.new Rig(6, "Signals_Tripwire_Hook", 296),
            post = plot.new Rig(7, "Signals_Wire_Post", 296),
            relay = plot.new Rig(8, "Signals_Wire_Relay", 296),
            claim = plot.new Rig(9, "Signals_NAND", 296),
            latch = plot.new Rig(10, "Signals_Latch", 296),
            pair = plot.new Rig(11, "Signals_Automatic_Gate", 296),
            target = plot.new Rig(12, "Signals_Target_Pad", 296),
            piston = plot.new Rig(13, "Signals_Piston", 296),
            reader = plot.new Rig(14, "Signals_Trapped_Reader", 296),
            foreign = plot.new Rig(15, "Signals_XNOR", 296),
            marked = plot.new Rig(16, "Signals_NOR3", 296),
            daylight = plot.new Rig(17, "Signals_Daylight_Sensor", 296),
            gate = plot.new Rig(18, "Signals_Automatic_Gate", 296),
            configured = plot.new Rig(19, "Signals_NAND3", 296));
    }

    private static Vector3i at(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private BlockType type(Rig r) { return Blocks.withoutState(Blocks.type(world, r.px, r.py, r.pz)); }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    void run(PretendPlayer visitor, Runnable next) {
        fresh.forEach(r -> r.build(visitor));
        installed.forEach(r -> r.build(visitor));
        test.place(touching.px, touching.py, touching.pz + 1, "Signals_Lamp", Direction.UP);
        test.place(bare.px, bare.py - 1, bare.pz, "air", Direction.UP);
        test.place(wired.px, wired.py - 1, wired.pz + 1, "Signals_Wire", Direction.UP);
        test.later(6, () -> {
            fresh.forEach(Rig::frame);
            installed.forEach(Rig::frame);
        });
        test.when(() -> fresh.stream().allMatch(Rig::ready) && installed.stream().allMatch(Rig::ready),
            8 * world.getTps(), () -> install(visitor, next));
    }

    private void install(PretendPlayer visitor, Runnable next) {
        UUID builder = visitor.ref().getUuid();
        for (var r : installed)
            test.expect(visitor.place(new ItemStack(r.id), at(r), RotationTuple.NONE), "fit guarded " + r.id);
        test.expect("hook".equals(SensorInteraction.select(world, builder, pos(hook)))
                && "armed".equals(SensorInteraction.select(world, builder, pos(mate))),
            "arm a real six-cell tripwire");
        test.place(pair.px + 1, pair.py, pair.pz, pair.id, Direction.UP);
        test.place(piston.px + 1, piston.py, piston.pz, "Signals_Constant", Direction.UP);
        var input = Direction.WEST.toWorld(Blocks.rotation(world, latch.px, latch.py, latch.pz));
        test.place(latch.px + input.dx, latch.py, latch.pz + input.dz, "Signals_Constant", Direction.UP);
        var refused = new AtomicBoolean();
        var changed = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !builder.equals(c.builder()) || !FieldMachines.PLACER.equals(c.action()))
                return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.USE && c.x() == denied.px && c.y() == denied.py
                    && c.z() == denied.pz + 1 && denied.placer().progressShare() > .9) {
                refused.set(true);
                return MachinePermissions.Decision.DENY;
            }
            if (c.kind() == MachinePermissions.Kind.PLACE && c.x() == stale.px && c.z() == stale.pz
                    && c.y() == stale.py && stale.placer().progressShare() > .9 && changed.compareAndSet(false, true))
                test.place(stale.px + 1, stale.py, stale.pz, "Signals_Lamp", Direction.UP);
            return MachinePermissions.Decision.PASS;
        });
        for (var r : fresh) {
            var inlet = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            test.expect(inlet != null && inlet.insert(new ItemStack(r.id), false) == 1, "feed guarded " + r.id);
            r.placer().setEnergy(400);
        }
        test.later(2 * world.getTps(), () -> {
            policy.close();
            test.expect(refused.get() && changed.get(), "deny a free output and attach a lamp at final contact");
            for (var r : fresh) {
                test.expect(type(r) == BlockType.EMPTY && r.placer().getAmount() == 400 && clean(r)
                        && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))),
                    "refuse live, unsupported or unauthorized " + r.id + " without charging");
                r.placer().setEnergy(0);
            }
            test.place(latch.px + input.dx, latch.py, latch.pz + input.dz, "air", Direction.UP);
            exercise(builder, next);
        });
    }

    private <T extends Component<ChunkStore>> void edit(Rig r, ComponentType<ChunkStore, T> type, String key, BsonValue value) {
        var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var saved = codec.encode(ref.getStore().getComponent(ref, type), new ExtraInfo()).asDocument();
        saved.put(key, value);
        ref.getStore().replaceComponent(ref, type, codec.decode(saved, new ExtraInfo()));
    }

    private void exercise(UUID builder, Runnable next) {
        var registry = ChunkStore.REGISTRY.getData();
        var logic = registry.getComponentType("InfiniteSignalLogic");
        var control = registry.getComponentType("InfiniteSignalControl");
        edit(gate, control, "Setting", new BsonInt32(1));
        edit(configured, logic, "Delay", new BsonInt32(3));
        edit(daylight, logic, "Inverted", BsonBoolean.TRUE);
        SensorInteraction.configure(world, pos(reader), new ItemStack("Rock_Stone"), false);
        var stamp = BlockModule.getBlockEntity(world, foreign.px, foreign.py, foreign.pz);
        stamp.getStore().putComponent(stamp, PlacedByInteractionComponent.getComponentType(),
            new PlacedByInteractionComponent(new UUID(0, 648)));
        var receiver = BlockModule.getBlockEntity(world, marked.px, marked.py, marked.pz);
        receiver.getStore().ensureAndGetComponent(receiver, LaserEndpoint.getComponentType());
        var refused = new AtomicBoolean();
        var struck = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !builder.equals(c.builder()) || !FieldMachines.BREAKER.equals(c.action()))
                return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.USE && c.x() == claim.px && c.y() == claim.py
                    && c.z() == claim.pz + 1 && claim.breaker().progressShare() > .9) {
                refused.set(true);
                return MachinePermissions.Decision.DENY;
            }
            if (c.kind() == MachinePermissions.Kind.BREAK && c.x() == target.px && c.y() == target.py
                    && c.z() == target.pz && target.breaker().progressShare() > .9) {
                struck.set(true);
                edit(target, control, "Pending", new BsonInt32(12));
            }
            return MachinePermissions.Decision.PASS;
        });
        var event = BreakGuard.observe(world, at(relay), () -> {
            test.expect("start".equals(SensorInteraction.select(world, builder, pos(post)))
                    && "linked".equals(SensorInteraction.select(world, builder, pos(relay))),
                "connect a real wire relay during the last break callback");
            post.breaker().setEnergy(5240);
        });
        for (var r : installed) if (r != post) r.breaker().setEnergy(5240);
        test.later(5 * world.getTps(), () -> {
            policy.close();
            event.close();
            test.expect(refused.get() && struck.get() && builder.equals(event.actor()),
                "Dig rechecks empty outputs, pending strikes and new links at contact");
            for (var r : installed) {
                test.expect(r.id.equals(type(r).getId()) && r.breaker().getAmount() == 5240
                        && r.breaker().output().isEmpty() && clean(r),
                    "retain guarded " + r.id + " without payment or drops at " + r.px + "/" + r.pz);
                r.breaker().setEnergy(0);
            }
            for (var r : List.of(post, relay, hook, mate)) {
                var sensor = SignalSensor.at(world, r.px, r.py, r.pz);
                test.expect(sensor != null && sensor.connections() == 1, "preserve the remote end of " + r.id);
            }
            var controlGate = Controls.at(world, pos(pair));
            var remembered = SignalLogic.at(world, latch.px, latch.py, latch.pz);
            var filter = SignalSensor.at(world, reader.px, reader.py, reader.pz);
            test.expect(controlGate != null && controlGate.leaf() != 0
                    && remembered != null && remembered.output() == 15
                    && filter != null && "Rock_Stone".equals(filter.filter())
                    && "Signals_Piston_Head".equals(Blocks.type(world, piston.px, piston.py + 1, piston.pz).getId()),
                "preserve the gate pair, unpowered latch memory, reader filter and extended piston");
            next.run();
        });
    }
}
