package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Exercise drive faults through a real builder's placement and break protection events. */
record DriveFaultTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String COG = "Kinetic_Cogwheel";
    private static final String LARGE = "Kinetic_Large_Cogwheel";
    private static volatile DriveFaultTests active;
    private static volatile int denials;

    static final class Protection extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Protection() { super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            var trial = active;
            if (trial != null && store.getExternalData().getWorld() == trial.world
                    && event.getTargetBlock().equals(trial.x + 1, trial.y, trial.z + 4)) {
                denials++;
                event.setCancelled(true);
            }
        }
    }

    void tuning(PretendPlayer visitor, Runnable done) {
        visitor.stand(x + 5.5, y, z + 2.5);
        test.later(8, () -> {
            test.place(x, y, z, MOTOR, Direction.EAST);
            test.place(x, y, z + 3, MOTOR, Direction.EAST);
            KineticSource.set(world, x, y, z + 3, 64);
            test.place(x, y, z + 6, "SelfTest_Weak_Motor", Direction.EAST);
            test.place(x + 1, y, z + 6, "Kinetic_Dynamo", Direction.WEST);
        });
        test.later(17, () -> {
            var sounds = KineticSounds.of(world);
            var slow = sounds.heard(x + .5, y + .5, z + .5);
            var fast = sounds.heard(x + .5, y + .5, z + 3.5);
            test.expect(slow.size() == 1 && fast.size() == 1 && !slow.getFirst().sound().equals(fast.getFirst().sound())
                    && slow.getFirst().pos() == BlockPos.pack(x, y, z) && fast.getFirst().pos() == BlockPos.pack(x, y, z + 3),
                "one drive channel prioritizes the nearer motor in either speed band");
            test.expect(sounds.heard(x + .5, y + .5, z - 5.5).size() == 1
                    && sounds.heard(x + .5, y + .5, z - 5.51).isEmpty(),
                "a motor is audible at the configured six blocks and quiet just beyond");
            var stalled = KineticNetworks.of(world).node(x + 1, y, z + 6);
            test.expect(stalled != null && stalled.network().status() == KineticNetworks.Status.OVERSTRESSED,
                "turning off stress particles leaves the overload protection in force");
            test.place(x, y, z + 6, MOTOR, Direction.EAST);
            connect(visitor, 1, 0, 0, SHAFT, false);
        });
        test.later(25, () -> {
            var rpm = KineticNetworks.of(world).speed(x + 1, y, z + 6);
            test.expect(rpm == -16, "the west-facing dynamo restarts at -16 local RPM, got " + rpm);
            var effects = visitor.particles().stream().filter(effect -> effect.startsWith("Kinetic_Ring_")
                || effect.startsWith("Kinetic_Overload ") || effect.startsWith("Kinetic_Recovery ")).toList();
            test.expect(effects.isEmpty(), "zero ring and puff budgets suppress drive particles through stall and recovery " + effects);
        });
        for (int i = 0; i < 8; i++) {
            int speed = (i & 1) == 0 ? -16 : 16;
            test.later(28 + i, () -> KineticSource.set(world, x, y, z, speed));
        }
        test.later(30, () -> test.expect(!open(1, 0, 0), "brief changes stay below the custom fault threshold"));
        test.later(39, () -> {
            test.expect(open(1, 0, 0) && count(0, SHAFT) == 1,
                "a configured lower threshold releases only one rapidly reversing shaft");
            done.run();
        });
    }

    void use(PretendPlayer visitor, Runnable done) {
        denials = 0;
        active = this;
        visitor.stand(x + 7.5, y, z + 6.5);
        for (int row : new int[]{0, 4, 8, 12, 16, 20}) {
            for (int i = 0; i <= 3; i++) {
                for (int h = 0; h <= 1; h++) {
                    for (int j = 0; j <= 1; j++) test.place(x + i, y + h, z + row + j, "air", Direction.UP);
                }
            }
            test.place(x, y, z + row, MOTOR, Direction.EAST);
            if (row == 8 || row == 12) {
                test.place(x + 1, y, z + row, LARGE, Direction.EAST);
            } else if (row != 20) {
                test.place(x + 2, y, z + row, MOTOR, Direction.WEST);
            }
        }
        KineticSource.set(world, x, y, z + 8, 192);
        test.place(x + 1, y + 1, z + 13, COG, Direction.EAST);
        test.place(x + 2, y, z + 12, COG, Direction.EAST);
        test.place(x + 2, y + 1, z + 13, COG, Direction.EAST);
        test.later(5, () -> {
            connect(visitor, 1, 0, 0, SHAFT, false);
            connect(visitor, 1, 0, 4, SHAFT, false);
            connect(visitor, 1, 1, 9, COG, false);
            connect(visitor, 2, 1, 12, COG, false);
            connect(visitor, 1, 0, 16, SHAFT, true);
            connect(visitor, 1, 0, 20, SHAFT, false);
            test.later(6, () -> {
                try {
                    var networks = KineticNetworks.of(world);
                    test.expect(open(1, 0, 0) && count(0, SHAFT) == 1 && networks.speed(x, y, z) == 16
                        && networks.speed(x + 2, y, z) == 16, "the opposing motors recover and drop only their new connector");
                    var blocked = networks.node(x + 1, y, z + 4);
                    test.expect(denials == 1 && blocked != null && blocked.network().status() == KineticNetworks.Status.JAMMED
                        && count(4, SHAFT) == 0, "a cancelled break leaves a jam intact without a drop");
                    test.expect(open(1, 1, 9) && count(8, COG) == 1 && networks.speed(x + 1, y, z + 8) == 192,
                        "an overspeed small cog drops and leaves its large driver running");
                    test.expect(open(2, 1, 12) && count(12, COG) == 1 && networks.speed(x + 1, y, z + 12) == 16,
                        "the final cog closing an impossible ratio loop releases once");
                    var cancelled = networks.node(x + 1, y, z + 16);
                    test.expect(cancelled != null && cancelled.network().status() == KineticNetworks.Status.JAMMED
                        && count(16, SHAFT) == 0, "cancelled placement never authorizes a fault drop");
                } finally {
                    active = null;
                    flicker(0, done);
                }
            });
        });
    }

    private void flicker(int i, Runnable done) {
        if (i == 24) {
            test.expect(!open(1, 0, 20) && count(20, SHAFT) == 0, "a short series of changes stays below the fault threshold");
        }
        if (i == 40) {
            test.expect(open(1, 0, 20) && count(20, SHAFT) == 1
                && KineticNetworks.of(world).speed(x, y, z + 20) == 16,
                "sustained rapid reversals eject one shaft and leave its drive intact");
            done.run();
            return;
        }
        KineticSource.set(world, x, y, z + 20, (i & 1) == 0 ? -16 : 16);
        test.later(1, () -> flicker(i + 1, done));
    }

    private void connect(PretendPlayer visitor, int i, int h, int j, String block, boolean cancel) {
        var at = new Vector3i(x + i, y + h, z + j);
        var rotation = RotationTuple.get(Blocks.rotationFacing(Direction.EAST));
        var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(block), new Vector3i(at), rotation);
        KineticPlacement.planned(visitor.ref().getReference(), event);
        test.expect(!event.isCancelled() && at.equals(event.getTargetBlock()), "place " + block + " at " + j);
        if (cancel) event.setCancelled(true);
        test.place(at.x, at.y, at.z, block, Direction.EAST);
    }

    private boolean open(int i, int h, int j) {
        return Blocks.isClear(Blocks.type(world, x + i, y + h, z + j));
    }

    private int count(int row, String item) {
        int count = 0;
        var store = world.getEntityStore().getStore();
        for (var ref : DroppedItems.within(world, new Vector3d(x - 1, y - 1, z + row - 1),
                new Vector3d(x + 5, y + 4, z + row + 3))) {
            var stack = store.getComponent(ref, ItemComponent.getComponentType()).getItemStack();
            if (stack.getItemId().equals(item)) count += stack.getQuantity();
        }
        return count;
    }
}
