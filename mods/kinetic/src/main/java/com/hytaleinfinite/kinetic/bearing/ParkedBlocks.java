package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Keep a machine's models on their last whole-block pose between strokes. The real blocks
 * are usable immediately. Only viewers tracking the corresponding model get a blank skin.
 */
public final class ParkedBlocks {
    private final Long2ObjectOpenHashMap<BlockMasks.Cover> next = new Long2ObjectOpenHashMap<>();
    private BlockMasks.Frame shown;

    /** Idle machines without an audience need no entities. */
    public static boolean nearby(World world, long pos) {
        for (var viewer : world.getPlayerRefs()) {
            var transform = viewer.getTransform();
            if (transform != null && transform.getPosition().distanceSquared(
                    BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5) <= 64 * 64) return true;
        }
        return false;
    }

    /** Preserve the oriented use and collision boxes of a machine. A full cube may use the
     * gantry support only if the client will dispatch exactly the same interactions. */
    public static int skin(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        if (type == null || type.getMaterial() != BlockMaterial.Solid || type.getDrawType() == DrawType.Empty
                || Blocks.origin(world, x, y, z) != pos) return -1;
        var base = Blocks.withoutState(type);
        var assets = BlockType.getAssetMap();
        if (base.getId().startsWith("Kinetic_")) {
            var skin = base.getBlockForState("Open".equals(type.getCurrentInteractionState()) ? "SlidingOpen" : "Sliding");
            if (skin != null && skin.getDrawType() == DrawType.Empty && skin.getMaterial() == type.getMaterial()
                    && skin.getHitboxTypeIndex() == type.getHitboxTypeIndex()
                    && skin.getInteractionHitboxTypeIndex() == type.getInteractionHitboxTypeIndex()) {
                return assets.getIndexOrDefault(skin.getId(), -1);
            }
        }
        // No explicit interaction box is normal for stone, wood and other building blocks.
        int use = type.getInteractionHitboxTypeIndex();
        if (use >= 0 && use != type.getHitboxTypeIndex()) return -1;
        if (type.getHitboxTypeIndex() != BlockBoundingBoxes.DEFAULT_ID) {
            var boxes = Blocks.boxes(world, x, y, z);
            if (boxes.length != 1 || !boxes[0].min.equals(0, 0, 0) || !boxes[0].max.equals(1, 1, 1)) return -1;
        }
        var actions = type.getInteractions();
        boolean storage = actions != null && !actions.isEmpty();
        if (storage && (actions.size() != 1 || !"Open_Container".equals(actions.get(InteractionType.Use)))) return -1;
        var support = assets.getAsset("Kinetic_Adhesive_Block");
        var skin = support == null ? null : support.getBlockForState(storage ? "SlidingStorage" : "Sliding");
        if (skin == null || skin.getDrawType() != DrawType.Empty || skin.getMaterial() != type.getMaterial()
                || storage && !actions.equals(skin.getInteractions())) return -1;
        return assets.getIndexOrDefault(skin.getId(), -1);
    }

    /** A stationary block can keep its last pose until replaced, turned or lost to unloading. */
    public boolean park(World world, long pos, BlockProp prop) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var section = Blocks.section(world, x, y, z);
        if (section == null) return false;
        var live = prop.live(world);
        var previous = shown == null ? null : shown.at(pos);
        int turn = section.getRotationIndex(x, y, z);
        if (previous != null && live != null && previous.original() == section.get(x, y, z)
                && previous.rotation() == turn && live.equals(world.getEntityStore().getRefFromNetworkId(previous.model()))) {
            next.put(pos, previous);
            return true;
        }
        int skin = skin(world, pos);
        if (skin < 0) return false;
        MovingUse.parked(live);
        return prop.move(world, Blocks.type(world, x, y, z).getId(), turn, new Vector3d(x + .5, y + .5, z + .5), 0)
            && add(world, pos, skin, prop.live(world));
    }

    public boolean add(World world, long pos, int skin, @Nullable Ref<EntityStore> model) {
        if (skin <= BlockType.EMPTY_ID || model == null || !model.isValid()) return false;
        var network = model.getStore().getComponent(model, NetworkId.getComponentType());
        if (network == null) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var section = Blocks.section(world, x, y, z);
        if (section == null) return false;
        next.put(pos, new BlockMasks.Cover(skin, (byte) section.getRotationIndex(x, y, z), network.getId(), section.get(x, y, z)));
        return true;
    }

    /** Publish the complete set once. Discard stale cells when the load changes or leaves. */
    public void finish(World world) {
        if (shown != null && !shown.matches(next)) {
            shown.restore(world);
            shown = null;
        }
        if (shown == null && !next.isEmpty()) {
            shown = new BlockMasks.Frame(next);
            shown.hide(world);
        }
        next.clear();
    }

    public void remove(World world) {
        next.clear();
        finish(world);
    }
}
