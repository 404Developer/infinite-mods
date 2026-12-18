package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.function.BooleanSupplier;
import org.joml.Vector3i;

/** Change the enamel without breaking the block, replacing its inventory or invalidating links. */
final class ToolboxPaint {
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER | SetBlockSettings.NO_UPDATE_STATE;
    private static final String STOP = "Could not repaint this toolbox";

    private ToolboxPaint() {}

    static String apply(World world, Ref<EntityStore> actor, Vector3i pos, Toolbox box, ItemContainer bar,
                        short slot, ItemStack held, BooleanSupplier live) {
        var id = ItemStack.isEmpty(held) ? null : Toolbox.TINTS.get(held.getItemId());
        if (id == null) return "Select the colour ingredient from a toolbox recipe in your hotbar";
        if (id.equals(box.item)) return "This toolbox already has that finish";
        int x = pos.x, y = pos.y, z = pos.z;
        var before = Blocks.type(world, x, y, z);
        var base = Blocks.withoutState(before);
        var section = Blocks.sectionRef(world, x, y, z);
        var rotation = Blocks.rotation(world, x, y, z);
        var after = BlockType.getAssetMap().getAsset(id);
        if (section == null || rotation == null || base == null || !box.item.equals(base.getId()) || after == null) return STOP;
        if (before.isState()) after = after.getBlockForState(Blocks.state(world, x, y, z));
        if (after == null || after.isUnknown()) return STOP;
        int index = BlockType.getAssetMap().getIndex(after.getId());
        if (index < 0) return STOP;
        var proposed = new ItemStack(id);
        var event = new PlaceBlockEvent(world.getChunkStore(), proposed, new Vector3i(pos), rotation);
        var store = actor.getStore();
        store.invoke(actor, event);
        if (event.isCancelled() || !pos.equals(event.getTargetBlock()) || !rotation.equals(event.getRotation())
                || !proposed.equals(event.getItemInHand()) || !live.getAsBoolean() || !held.equals(bar.getItemStack(slot))) return STOP;
        boolean spend = store.getComponent(actor, Player.getComponentType()).getGameMode() != GameMode.Creative;
        if (spend && !bar.removeItemStackFromSlot(slot, held, 1, true, true).succeeded()) return STOP;
        if (!live.getAsBoolean() || before != Blocks.type(world, x, y, z) || !rotation.equals(Blocks.rotation(world, x, y, z))
                || !BlockOperations.setBlock(world.getChunkStore(), section, x, y, z, index, after, rotation.index(),
                    FillerBlockUtil.NO_FILLER, FLAGS)) {
            if (spend && ContainerPort.of(bar).insert(held.withQuantity(1), false) == 0)
                DroppedItems.drop(world, x + .5, y + .5, z + .5, held.withQuantity(1));
            return STOP;
        }
        box.item = id;
        BlockEntities.markChanged(world, x, y, z);
        Blocks.resend(world, x, y, z);
        return "Applied " + id.substring(Toolbox.PREFIX.length()).replace('_', ' ') + " finish";
    }
}
