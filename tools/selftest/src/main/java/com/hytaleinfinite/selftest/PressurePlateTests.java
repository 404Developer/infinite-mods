package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.PressurePlate;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The same physical contacts and powered fixtures run with either signal driver. */
record PressurePlateTests(SelfTest test, World world, int x, int y, int z) {
    private int at(int index) { return x + 3 + 4 * index; }
    private int row() { return z + 5; }
    private FieldMachine head(int px, int side) { return FieldMachines.at(world, px, y, row() + side); }
    private Vector3d center(int px) { return new Vector3d(px + .5, y + .125, row() + .5); }

    private boolean allowed(PretendPlayer visitor, int px, int pz, String id, RotationTuple facing) {
        var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(id), new Vector3i(px, y, pz), facing);
        var actor = visitor.ref().getReference();
        actor.getStore().invoke(actor, event);
        return !event.isCancelled();
    }

    private MachinePermissions.Registration guard(PretendPlayer visitor, String action, AtomicBoolean seen) {
        return MachinePermissions.register(c -> {
            if (c.world() != world || c.x() != at(5) || c.y() != y - 1 || c.z() != row() || !action.equals(c.action())
                    || c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            seen.set(visitor.ref().getUuid().equals(c.builder()));
            return MachinePermissions.Decision.DENY;
        });
    }

    void run(PretendPlayer visitor, Runnable next) {
        int rate = world.getTps();
        visitor.stand(x + .5, y, z + .5);
        var north = Arrays.stream(RotationTuple.VALUES)
            .filter(turn -> Blocks.rotate(turn, 0, 1, 0).y == 1 && Blocks.rotate(turn, 0, 0, 1).z == -1)
            .findFirst().orElseThrow();
        var tilt = Arrays.stream(RotationTuple.VALUES).filter(turn -> Blocks.rotate(turn, 0, 1, 0).y == 0)
            .findFirst().orElseThrow();
        for (int i = 0; i < PressurePlate.IDS.size(); i++) {
            int px = at(i);
            String id = PressurePlate.IDS.get(i);
            test.expect(!allowed(visitor, px, row(), id, RotationTuple.NONE), id + " rejects an unsupported hand placement");
            // Use real machine receivers directly beside the switch and below its conducting support.
            test.place(px, y - 2, row(), FieldMachines.PLACER, Direction.UP);
            if (i != 0) test.place(px, y - 1, row(), "Rock_Stone", Direction.UP);
            if (i == 1) test.expect(!allowed(visitor, px, row(), id, tilt) && allowed(visitor, px, row(), id, RotationTuple.NONE),
                "pressure plate accepts a full floor only in its upright rotation");
            for (int side : List.of(-1, 1)) {
                String machine = side < 0 ? FieldMachines.BREAKER : FieldMachines.PLACER;
                var facing = side < 0 ? RotationTuple.NONE : north;
                test.expect(visitor.place(new ItemStack(machine), new Vector3i(px, y, row() + side), facing),
                    "mount " + machine + " beside " + id);
            }
        }
        test.later(6, () -> {
            for (int i = 0; i < PressurePlate.IDS.size(); i++) {
                for (int dx : List.of(-1, 1)) test.place(at(i) + dx, y, row() - 1, "Circuitry_Machine_Frame", Direction.UP);
            }
        });
        var veto = new AtomicBoolean();
        var guard = guard(visitor, FieldMachines.PLACER, veto);
        test.later(rate, () -> {
            for (int i = 0; i < PressurePlate.IDS.size(); i++) {
                var port = ItemLookup.find(world, at(i), y, row() + 1, Direction.UP);
                var id = PressurePlate.IDS.get(i);
                test.expect(port != null && port.insert(new ItemStack(id), false) == 1, "Placer accepts " + id);
                head(at(i), 1).setEnergy(400);
            }
        });
        test.later(2 * rate, () -> {
            guard.close();
            test.expect(veto.get() && head(at(5), 1).getAmount() == 400 && !head(at(5), 1).input().isEmpty()
                    && Blocks.type(world, at(5), y, row()) == BlockType.EMPTY,
                "a denied conducting floor protects plate placement without spending stock or power");
            var placer = head(at(0), 1);
            test.expect(Blocks.type(world, at(0), y, row()) == BlockType.EMPTY && placer.getAmount() == 400
                    && !placer.input().isEmpty(), "unsupported switch placement keeps both the switch and the power");
            test.place(at(0), y - 1, row(), "Rock_Stone", Direction.UP);
        });
        test.later(4 * rate, () -> begin(visitor, next));
    }

    private boolean level(int px, int expected) {
        return SignalInputs.level(world, px, y, row() - 1) == expected
            && SignalInputs.level(world, px, y, row() + 1) == expected
            && SignalInputs.level(world, px, y - 2, row()) == expected
            && (expected == 0 ? Blocks.DEFAULT_STATE : "Pressed").equals(Blocks.state(world, px, y, row()));
    }

    private void begin(PretendPlayer visitor, Runnable next) {
        boolean present = true;
        for (int i = 0; i < PressurePlate.IDS.size(); i++) {
            int px = at(i);
            String id = PressurePlate.IDS.get(i);
            var placer = head(px, 1);
            var block = Blocks.type(world, px, y, row());
            present &= test.expect(id.equals(block.getId()) && placer.input().isEmpty() && placer.getAmount() == 0
                    && SignalOutputs.source(block) != null && level(px, 0),
                "fresh " + id + " is idle after a 400 E placement, got " + block.getId() + " and " + placer.status());
        }
        if (!present) {
            next.run();
            return;
        }
        int rate = world.getTps();
        var store = world.getEntityStore().getStore();
        var loose = DroppedItems.spawn(world, center(at(2)), new Vector3d(), new ItemStack("Rock_Stone"));
        var animal = NPCPlugin.get().spawnNPC(store, "Chicken", null, center(at(1)), new Rotation3f());
        var point = center(at(0));
        visitor.stand(point.x, point.y, point.z);
        test.later(rate / 4, () -> {
            test.expect(level(at(0), 15), "player sends 15 to both adjacent machines and through the floor");
            test.expect(animal != null && animal.first().isValid() && level(at(1), 15),
                "a chicken depresses the plate and powers all three machines");
            test.expect(loose.isValid() && DroppedItems.within(world, center(at(2)).sub(.5, .3, .5),
                    center(at(2)).add(.5, .5, .5)).contains(loose) && level(at(2), 0),
                "a loose stack on the tread supplies no signal");
            sleep(at(0), false);
            if (animal != null && animal.first().isValid()) store.removeEntity(animal.first(), RemoveReason.REMOVE);
            if (loose.isValid()) store.removeEntity(loose, RemoveReason.REMOVE);
            var dig = head(at(0), -1);
            if (dig.crops()) dig.toggleCrops();
            dig.cycleMode();
            dig.setEnergy(5240);
        });
        test.later(rate * 2 / 3, () -> test.expect(level(at(1), 15),
            "removing the chicken keeps the plate down until the one-second sample"));
        test.later(rate * 5 / 4, () -> {
            test.expect(level(at(0), 15) && level(at(1), 0) && head(at(0), -1).getAmount() == 5240
                    && head(at(0), -1).output().isEmpty(),
                "only the occupied plate stays active and the adjacent Breaker retains its power");
            visitor.stand(x + .5, y, z + .5);
        });
        var veto = new AtomicBoolean();
        var guard = guard(visitor, FieldMachines.BREAKER, veto);
        test.later(rate * 9 / 4, () -> {
            test.expect(level(at(0), 0), "a vacated tread releases on the following one-second sample");
            for (int i = 1; i < PressurePlate.IDS.size(); i++) {
                var dig = head(at(i), -1);
                if (dig.crops()) dig.toggleCrops();
                dig.cycleMode();
                dig.setEnergy(5240);
            }
        });
        test.later(rate * 4, () -> {
            guard.close();
            var dig = head(at(5), -1);
            test.expect(veto.get() && dig.getAmount() == 5240 && dig.output().isEmpty()
                    && PressurePlate.IDS.get(5).equals(Blocks.type(world, at(5), y, row()).getId()),
                "a denied conducting floor protects the installed switch and keeps the Dig charge");
        });
        test.later(rate * 7, () -> recover(visitor, next));
    }

    private void sleep(int px, boolean section) {
        var block = Blocks.type(world, px, y, row());
        var source = SignalOutputs.source(block);
        var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
        var ref = section ? Blocks.sectionRef(world, px, y, row()) : BlockModule.getBlockEntity(world, px, y, row());
        var store = ref.getStore();
        store.ensureAndGetComponent(ref, sleeping);
        try {
            test.expect(source.sample(world, px, y, row()).level() == 0,
                "a non-ticking " + (section ? "section" : "switch") + " cannot keep a circuit powered");
        } finally {
            store.tryRemoveComponent(ref, sleeping);
        }
        if (!section) test.expect(source.sample(world, px, y, row()).level() == 15, "the awake occupied tread supplies 15");
    }

    private void recover(PretendPlayer visitor, Runnable next) {
        for (int i = 0; i < PressurePlate.IDS.size(); i++) {
            int px = at(i);
            var id = PressurePlate.IDS.get(i);
            var dig = head(px, -1);
            var drops = Containers.stacks(dig.output());
            test.expect(Blocks.type(world, px, y, row()) == BlockType.EMPTY && dig.getAmount() == 0
                    && drops.equals(List.of(new ItemStack(id))) && SignalInputs.level(world, px, y - 2, row()) == 0
                    && DroppedItems.within(world, center(px).sub(1, 1, 1), center(px).add(1, 1, 1)).isEmpty(),
                "paid placement and Dig return one " + id + " for 400 E and 5240 E, got " + drops + " from " + dig.status());
        }
        int px = at(0);
        String id = PressurePlate.IDS.getFirst();
        if (!test.expect(allowed(visitor, px, row(), id, RotationTuple.NONE)
                && Blocks.place(world, px, y, row(), id, RotationTuple.NONE), "hand-install a pressure plate on stone")) {
            next.run();
            return;
        }
        var point = center(px);
        visitor.stand(point.x, point.y, point.z);
        int rate = world.getTps();
        test.later(rate / 3, () -> {
            test.expect(level(px, 15), "a hand-installed plate supplies 15");
            // A whole section going to sleep detaches every component in it. Exercise this
            // only in the separate field probe, without evicting unrelated fixtures.
            if ("plates".equals(System.getProperty("infinite.fieldRateScope"))
                    || "direct".equals(System.getProperty("infinite.test"))) sleep(px, true);
        });
        test.later(rate, () -> {
            test.expect(level(px, 15), "a waking plate sees the player still on it");
            visitor.stand(x + .5, y, z + .5);
            test.expect(BlockBreaking.shatter(world, px, y - 1, row()), "break the powered plate's supporting floor");
        });
        test.later(2 * rate, () -> {
            test.expect(Blocks.type(world, px, y, row()) == BlockType.EMPTY && SignalInputs.level(world, px, y, row() - 1) == 0
                    && SignalInputs.level(world, px, y - 2, row()) == 0,
                "native floor loss releases both the plate and its signal");
            next.run();
        });
    }
}
