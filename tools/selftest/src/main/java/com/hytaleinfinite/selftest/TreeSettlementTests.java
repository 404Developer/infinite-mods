package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import javax.annotation.Nonnull;

/** Interrupt a full cutter between the first log and the remaining two approved cuts. */
final class TreeSettlementTests extends RefSystem<EntityStore> {
    private static final String LOG = "Wood_Oak_Trunk";
    private static final String REPLACEMENT = "Rock_Stone_Cobble";
    private static volatile Trial active;

    private static final class Trial {
        final World world;
        final int x, y, z;
        long available = -1, preview = -1, added = -1;

        Trial(World world, int x, int y, int z) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    static void run(SelfTest test, World world, int x, int y, int z, Runnable next) {
        cut(test, world, x, y, z, 50_000, () -> cut(test, world, x + 7, y, z, 49_700, next));
    }

    private static void cut(SelfTest test, World world, int x, int y, int z, int initial, Runnable next) {
        test.place(x, y, z - 1, FieldMachines.CUTTER, Direction.UP);
        test.place(x, y - 1, z, "Soil_Dirt", Direction.UP);
        for (int i = 0; i < 3; i++) test.place(x, y + i, z, LOG, Direction.UP);
        test.place(x, y + 3, z, "Plant_Leaves_Oak", Direction.UP);
        var cutter = FieldMachines.at(world, x, y, z - 1);
        var trial = new Trial(world, x, y, z);
        active = trial;
        cutter.setEnergy(initial);
        test.later(2 * world.getTps(), () -> {
            active = null;
            int logs = Containers.stacks(cutter.output()).stream().filter(i -> LOG.equals(i.getItemId()))
                .mapToInt(i -> i.getQuantity()).sum();
            test.expect(trial.available >= 0 && logs == 1 && REPLACEMENT.equals(Blocks.type(world, x, y, z).getId())
                    && REPLACEMENT.equals(Blocks.type(world, x, y + 1, z).getId())
                    && Blocks.type(world, x, y + 2, z) == BlockType.EMPTY && Blocks.type(world, x, y + 3, z) == BlockType.EMPTY,
                "the first native log interrupts the cut before either replacement is touched · " + logs + " logs");
            long remaining = cutter.getAmount();
            test.expect(trial.preview == trial.added && trial.added == 50_000 - initial && remaining + 110 == initial + trial.added
                    && remaining <= cutter.getCapacity() && cutter.insert(4_000, false) == 50_000 - remaining,
                "a partial stroke owes exactly one leaf and one log even during a refill · "
                    + trial.available + " E at contact, accepted " + trial.added + ", retained " + remaining);
            next.run();
        });
    }

    @Override public Query<EntityStore> getQuery() { return ItemComponent.getComponentType(); }

    @Override public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                                        @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        var t = active;
        if (t == null || reason != AddReason.SPAWN || t.world != store.getExternalData().getWorld() || t.available >= 0) return;
        var component = buffer.getComponent(ref, ItemComponent.getComponentType());
        var transform = buffer.getComponent(ref, TransformComponent.getComponentType());
        if (component == null || transform == null || component.getItemStack() == null
                || !LOG.equals(component.getItemStack().getItemId())
                || transform.getPosition().distanceSquared(t.x + .5, t.y + 2.5, t.z + .5) > 4) return;
        var cutter = FieldMachines.at(t.world, t.x, t.y, t.z - 1);
        t.available = cutter.getAmount();
        t.preview = cutter.insert(4_000, true);
        t.added = cutter.insert(4_000, false);
        for (int i = 0; i < 2; i++) Blocks.place(t.world, t.x, t.y + i, t.z, REPLACEMENT, Direction.UP);
    }

    @Override public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                                         @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {}
}
