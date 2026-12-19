package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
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
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.PassengerMount;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.farm.FieldMaterials;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Planting requires a top face. Spiral fruit can move only a confirmed, unmounted target. */
final class ProduceLanding {
    private ProduceLanding() {}

    static void contact(CommandBuffer<EntityStore> buffer, Ref<EntityStore> pellet, Ref<EntityStore> owner, Produce round,
                        @Nullable ItemStack refund) {
        if (refund == null && round != Produce.MELON && (round.count() != 1 || !round.item().startsWith("Plant_Crop_"))) return;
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

    private static final int[] LEVELS = {0, -1, 1, -2, 2};
    private static final int[][] OFFSETS = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};

    static void shift(World world, Ref<EntityStore> target) {
        if (!PassengerMount.available(world, target, true) || Creatures.isCreative(target.getStore(), target)) return;
        var store = target.getStore();
        var transform = store.getComponent(target, TransformComponent.getComponentType());
        var bounds = store.getComponent(target, BoundingBox.getComponentType());
        if (transform == null || bounds == null || bounds.getBoundingBox() == null) return;
        var box = bounds.getBoundingBox();
        int radius = (int) Math.floor(.5 + Math.max(Math.max(Math.abs(box.min.x), Math.abs(box.max.x)),
            Math.max(Math.abs(box.min.z), Math.abs(box.max.z))));
        int height = Math.max(2, (int) Math.ceil(box.max.y + .02));
        if (radius > 2 || height > 6) return;
        var at = transform.getPosition();
        int start = ThreadLocalRandom.current().nextInt(OFFSETS.length);
        for (int distance = 3; distance <= 6; distance++) for (int i = 0; i < OFFSETS.length; i++) {
            var d = OFFSETS[(start + i) % OFFSETS.length];
            int x = (int) Math.floor(at.x) + distance * d[0];
            int z = (int) Math.floor(at.z) + distance * d[1];
            for (int dy : LEVELS) {
                int y = (int) Math.floor(at.y) + dy;
                if (safe(world, x, y, z, radius, height)) {
                    Creatures.put(world, target, new Vector3d(x + .5, y + .02, z + .5));
                    return;
                }
            }
        }
    }

    private static boolean safe(World world, int x, int y, int z, int radius, int height) {
        if (y < 1 || BlockPos.y(BlockPos.pack(x, y + height, z)) != y + height) return false;
        var drive = KineticNetworks.of(world);
        for (int i = x - radius; i <= x + radius; i++) for (int j = z - radius; j <= z + radius; j++) {
            var block = Blocks.type(world, i, y - 1, j);
            if (block == null || block.isUnknown() || block.getMaterial() != BlockMaterial.Solid
                    || block.getDamageToEntities() > 0 || block.getBlockEntity() != null || drive.isSwept(i, y - 1, j)) return false;
            for (int h = y; h < y + height; h++) {
                if (drive.isSwept(i, h, j) || !BlockMotion.clear(world, BlockPos.pack(i, h, j))
                        || Fluids.fluid(world, i, h, j) != null) return false;
            }
        }
        return true;
    }

    static boolean land(World world, Ref<EntityStore> owner, Vector3i floor, Produce round) {
        if (!owner.isValid() || owner.getStore() != world.getEntityStore().getStore()) return false;
        var player = owner.getStore().getComponent(owner, PlayerRef.getComponentType());
        if (player == null || !owner.equals(WorkshopKit.live(world, player)) || !clear(world, floor)) return false;
        var block = Blocks.type(world, floor.x, floor.y, floor.z);
        if (block == null || block.isUnknown()) return false;
        var above = new Vector3i(floor).add(0, 1, 0);
        if (round != Produce.MELON && (!round.item().startsWith("Plant_Crop_") || round.count() != 1)) return false;
        var bed = BlockEntities.get(TilledSoilBlock.getComponentType(), world, floor.x, floor.y, floor.z);
        boolean whole = round == Produce.MELON || round == Produce.PUMPKIN && bed == null;
        if (whole) {
            if (block.getMaterial() != BlockMaterial.Solid || block.getDamageToEntities() > 0) return false;
        } else if (bed == null) return false;
        String item = whole ? round.item() : FieldMaterials.SEEDS
            + round.item().substring("Plant_Crop_".length(), round.item().length() - "_Item".length());
        String crop = whole ? round.item() : FieldMaterials.plant(item);
        if (crop == null || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return false;
        var unit = new ItemStack(item);
        var place = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(above), RotationTuple.NONE);
        LiveMirror.generated(owner, place);
        return !place.isCancelled() && above.equals(place.getTargetBlock()) && RotationTuple.NONE.equals(place.getRotation())
            && unit.equals(place.getItemInHand()) && owner.equals(WorkshopKit.live(world, player)) && clear(world, floor)
            && block == Blocks.type(world, floor.x, floor.y, floor.z)
            && bed == BlockEntities.get(TilledSoilBlock.getComponentType(), world, floor.x, floor.y, floor.z)
            && Blocks.place(world, above.x, above.y, above.z, crop, Direction.UP);
    }
}
