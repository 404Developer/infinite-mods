package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** The printer shares the building tool's live protection, support and moving-body checks. */
public final class PrinterEdit {
    private final ToolPlan.Edit edit;

    private PrinterEdit(ToolPlan.Edit edit) { this.edit = edit; }

    @Nullable
    public static PrinterEdit prepare(World world, long pos, String item, RotationTuple rotation, boolean replace) {
        var before = ToolPlan.block(world, pos);
        if (before == null || !before.empty() && (!replace || !ToolSafety.buildable(before.id()))) return null;
        var type = BlockType.getAssetMap().getAsset(item);
        if (type == null) return null;
        return new PrinterEdit(new ToolPlan.Edit(pos, before, new ToolPlan.Block(type, rotation)));
    }

    public boolean allowed(World world) { return ToolSafety.allowed(world, edit); }

    public boolean permitBreak(World world, Ref<EntityStore> player, ItemStack scroll) {
        if (edit.before().empty()) return true;
        var event = new BreakBlockEvent(world.getChunkStore(), scroll, edit.at(), edit.before().type());
        player.getStore().invoke(player, event);
        return !event.isCancelled() && edit.at().equals(event.getTargetBlock())
            && event.getBlockType() == edit.before().type() && scroll.equals(event.getItemInHand());
    }

    public boolean write(World world, int x, int y, int z, boolean creative) {
        var at = edit.at();
        var to = edit.after();
        if (edit.before().empty()) return Blocks.place(world, at.x, at.y, at.z, to.id(), to.rotation());
        if (!ToolEdits.write(world, edit, to)) return false;
        if (!creative) DroppedItems.scatter(world, x, y, z, ToolEdits.drops(edit.before()));
        return true;
    }
}
