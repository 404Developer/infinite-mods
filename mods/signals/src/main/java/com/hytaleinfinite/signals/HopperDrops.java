package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A freshly dropped stack can cross an idle hopper before its next inventory poll. */
final class HopperDrops extends RefSystem<EntityStore> {
    private static void collect(World world, long pos, Tube hopper, Ref<EntityStore> ref) {
        if (!ref.isValid() || Tube.at(world, pos) != hopper || !available(world, pos, hopper)) return;
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;
        var p = transform.getPosition();
        // Reject items already taken, thrown away or moved through another block.
        if (!p.isFinite() || Math.abs(p.x - x(pos) - .5) > .47 || Math.abs(p.z - z(pos) - .5) > .47
                || p.y < y(pos) || p.y > y(pos) + 1.62) return;
        var port = TubePort.lookup(world, x(pos), y(pos), z(pos), Direction.UP);
        if (port != null && DroppedItems.collect(world, ref, port) > 0) {
            hopper.receivedAt = SignalNetwork.of(world).stepCount();
            hopper.cooldown = Tube.INTERVAL;
            hopper.retry = 0;
            Tubes.changed(world, pos);
        }
    }

    private static boolean available(World world, long pos, Tube hopper) {
        return hopper.kind == Tube.Kind.HOPPER && !hopper.locked() && hopper.cooldown == 0
            && hopper.output(world, pos) == Direction.DOWN && Blocks.isClear(Blocks.type(world, x(pos), y(pos) + 1, z(pos)));
    }

    @Override public Query<EntityStore> getQuery() { return ItemComponent.getComponentType(); }

    @Override
    public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store,
                              @Nonnull CommandBuffer<EntityStore> buffer) {
        if (reason != AddReason.SPAWN || buffer.getComponent(ref, PreventPickup.getComponentType()) != null) return;
        var transform = buffer.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;
        var p = transform.getPosition();
        if (!p.isFinite() || p.y < 1 || p.y - Math.floor(p.y) > .62) return;
        long pos = pack((int) Math.floor(p.x), (int) Math.floor(p.y) - 1, (int) Math.floor(p.z));
        if (Math.abs(p.x - x(pos) - .5) > .47 || Math.abs(p.z - z(pos) - .5) > .47) return;
        var world = store.getExternalData().getWorld();
        if (world == null || !world.isInThread()) return;
        var hopper = Tube.at(world, pos);
        if (hopper != null && available(world, pos, hopper)) {
            // The ECS must finish adding this entity before we can remove it. At the
            // next inventory poll physics may have ejected it into an adjacent cell.
            world.execute(() -> collect(world, pos, hopper, ref));
        }
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store,
                               @Nonnull CommandBuffer<EntityStore> buffer) {}
}
