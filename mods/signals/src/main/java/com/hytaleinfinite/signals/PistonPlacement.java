package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** The plate faces away from the surface the player built on. Its local axis is +Y. */
final class PistonPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    PistonPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled()) {
            return;
        }
        ItemStack item = event.getItemInHand();
        String id = item == null ? null : item.getBlockKey();
        if (Pistons.head(id)) {
            event.setCancelled(true);
            return;
        }
        Vector3i target = event.getTargetBlock();
        if (target == null || !Pistons.base(id) || !event.getChunkGrid().isMainChunkGrid() || KineticPlacement.planned(event)) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Vector3i hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
        Direction out = hit == null ? null : Direction.of(target.x - hit.x, target.y - hit.y, target.z - hit.z);
        if (out != null) {
            event.setRotation(RotationTuple.get(Blocks.rotationFacing(out)));
        }
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i p) {
        if (SignalPiston.at(world, p.x, p.y, p.z) == null) {
            return false;
        }
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        BlockHit hit = BlockHit.of(world, buffer, player, p);
        if (ref == null || hit == null) {
            return false;
        }
        if (Pistons.head(Pistons.id(Blocks.type(world, p.x, p.y, p.z)))) {
            ref.sendMessage(Message.translation("signals.piston.head"));
        } else if (Pistons.aim(world, p.x, p.y, p.z, hit.face())) {
            ref.sendMessage(Message.translation("signals.piston.aim"));
            LeverInteraction.sound(world, p.x, p.y, p.z, "Press");
        } else {
            ref.sendMessage(Message.translation("signals.piston.locked"));
        }
        return true;
    }
}
