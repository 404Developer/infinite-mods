package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.projectile.config.StandardPhysicsProvider;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.PassengerMount;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.farm.FieldMaterials;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Only a confirmed top-face impact may place a crop or bring the shooter to a safe landing. */
final class ProduceLanding {
    private ProduceLanding() {}

    static void contact(CommandBuffer<EntityStore> buffer, Ref<EntityStore> pellet, Ref<EntityStore> owner, Produce round,
                        @Nullable ItemStack refund) {
        if (refund == null && round != Produce.SPIRAL && (round.count() != 1 || !round.item().startsWith("Plant_Crop_"))) return;
        var physics = buffer.getComponent(pellet, StandardPhysicsProvider.getComponentType());
        if (physics == null) return;
        var normal = physics.getContactNormal();
        var block = physics.getContactBlock();
        if (normal == null || block == null) return;
        boolean top = normal.y >= .9;
        if (!top && refund == null) return;
        var world = buffer.getExternalData().getWorld();
        var pos = new Vector3i(block.x, block.y, block.z);
        var floor = Blocks.type(world, pos.x, pos.y, pos.z);
        if (floor == null || floor.isUnknown() || Blocks.isClear(floor)) return;
        var drop = new Vector3d(pos.x + .5, pos.y + .5, pos.z + .5).add(normal.x * .8, normal.y * .8, normal.z * .8);
        world.execute(() -> {
            if (floor != Blocks.type(world, pos.x, pos.y, pos.z)) return;
            // A planted or placed round was already put to use. Only the first paid pellet can return.
            if (top && land(world, owner, pos, round)) return;
            if (refund != null && drop.isFinite()) DroppedItems.drop(world, drop.x, drop.y, drop.z, refund);
        });
    }

    private static boolean clear(World world, Vector3i floor) {
        long p = BlockPos.pack(floor.x, floor.y, floor.z);
        var drive = KineticNetworks.of(world);
        return floor.y >= 0 && Blocks.base(world, floor.x, floor.y, floor.z) == p
            && !drive.isSwept(floor.x, floor.y, floor.z)
            && BlockMotion.clear(world, BlockPos.offset(p, Direction.UP))
            && BlockMotion.clear(world, BlockPos.pack(floor.x, floor.y + 2, floor.z));
    }

    static boolean land(World world, Ref<EntityStore> owner, Vector3i floor, Produce round) {
        if (!owner.isValid() || owner.getStore() != world.getEntityStore().getStore()) return false;
        var player = owner.getStore().getComponent(owner, PlayerRef.getComponentType());
        if (player == null || !owner.equals(WorkshopKit.live(world, player)) || !clear(world, floor)) return false;
        var block = Blocks.type(world, floor.x, floor.y, floor.z);
        if (block == null || block.isUnknown()) return false;
        var above = new Vector3i(floor).add(0, 1, 0);
        if (round == Produce.SPIRAL) {
            if (block.getMaterial() != BlockMaterial.Solid || block.getDamageToEntities() > 0
                || block.getBlockEntity() != null || !PassengerMount.available(world, owner)) return false;
            Creatures.put(world, owner, new Vector3d(above.x + .5, above.y + .02, above.z + .5));
            return true;
        }
        if (!round.item().startsWith("Plant_Crop_") || round.count() != 1) return false;
        String seed = FieldMaterials.SEEDS + round.item().substring("Plant_Crop_".length(), round.item().length() - "_Item".length());
        String crop = FieldMaterials.plant(seed);
        var bed = BlockEntities.get(TilledSoilBlock.getComponentType(), world, floor.x, floor.y, floor.z);
        var rules = world.getGameplayConfig().getWorldConfig();
        if (crop == null || bed == null || !rules.isBlockPlacementAllowed()) return false;
        var unit = new ItemStack(seed);
        var place = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(above), RotationTuple.NONE);
        LiveMirror.generated(owner, place);
        return !place.isCancelled() && above.equals(place.getTargetBlock()) && RotationTuple.NONE.equals(place.getRotation())
            && unit.equals(place.getItemInHand()) && owner.equals(WorkshopKit.live(world, player)) && clear(world, floor)
            && bed == BlockEntities.get(TilledSoilBlock.getComponentType(), world, floor.x, floor.y, floor.z)
            && Blocks.place(world, above.x, above.y, above.z, crop, Direction.UP);
    }
}
