package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.kinetic.blueprint.PlanWater;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import org.joml.Vector3i;
import javax.annotation.Nullable;

/** The printer shares the building tool's live protection, support and moving-body checks. */
public final class PrinterEdit {
    private final ToolPlan.Edit edit;

    @Nullable private final BlockMotion.Surface cover;
    @Nullable private final String source;

    private final boolean matching;
    private final boolean dismantle;

    private PrinterEdit(ToolPlan.Edit edit) {
        this.edit = edit;
        this.cover = null;
        this.source = null;
        this.matching = true;
        this.dismantle = false;
    }

    PrinterEdit(ToolPlan.Edit edit, @Nullable BlockMotion.Surface cover) {
        this(edit, cover, false);
    }

    private PrinterEdit(ToolPlan.Edit edit, @Nullable BlockMotion.Surface cover, boolean dismantle) {
        this(edit, cover, dismantle, null);
    }

    private PrinterEdit(ToolPlan.Edit edit, @Nullable BlockMotion.Surface cover, boolean dismantle, @Nullable String source) {
        this.source = source;
        this.dismantle = dismantle;
        this.edit = edit;
        this.cover = cover;
        this.matching = false;
    }

    public static boolean soft(World world, Vector3i at) {
        return BlockMotion.printSurface(world, BlockPos.pack(at.x, at.y, at.z)) != null;
    }

    @Nullable
    public static PrinterEdit prepare(World world, long pos, String item, RotationTuple rotation, boolean replace) {
        return prepare(world, pos, item, rotation, replace, false);
    }

    @Nullable
    public static PrinterEdit prepare(World world, long pos, String item, RotationTuple rotation, boolean replace,
                                      boolean dismantle) {
        var before = ToolPlan.block(world, pos);
        if (before == null) return null;
        boolean occupied = !before.empty() || Fluids.fluid(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null;
        if (occupied && !replace) return null;
        var cover = occupied ? BlockMotion.printSurface(world, pos) : null;
        if (before.empty() && occupied && cover == null) return null;
        if (PlanWater.source(item)) {
            if (!PlanWater.available(item)) return null;
            var air = new ToolPlan.Block(BlockType.EMPTY, RotationTuple.NONE);
            return new PrinterEdit(new ToolPlan.Edit(pos, before, air), cover, replace && dismantle, item);
        }
        var type = BlockType.getAssetMap().getAsset(item);
        if (type == null) return null;
        return new PrinterEdit(new ToolPlan.Edit(pos, before, new ToolPlan.Block(type, rotation)), cover, replace && dismantle);
    }

    @Nullable
    public static PrinterEdit matching(World world, Vector3i target, BlockType expected, RotationTuple rotation) {
        long pos = BlockPos.pack(target.x, target.y, target.z);
        var before = ToolPlan.block(world, pos);
        if (before == null || before.empty() || Masonry.stock(before.type()) != expected
                || expected.getVariantRotation() != VariantRotation.None && !Blocks.joining(expected) && !before.rotation().equals(rotation)
                || Blocks.spaces(world, target.x, target.y, target.z).length != 1) return null;
        return new PrinterEdit(new ToolPlan.Edit(pos, before, new ToolPlan.Block(BlockType.EMPTY, RotationTuple.NONE)));
    }

    @Nullable
    public static PrinterEdit clear(World world, long pos) {
        return clear(world, pos, false);
    }

    @Nullable
    public static PrinterEdit clear(World world, long pos, boolean dismantle) {
        var before = ToolPlan.block(world, pos);
        if (before == null || before.empty()
            || Blocks.spaces(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).length != 1) return null;
        return new PrinterEdit(new ToolPlan.Edit(pos, before, new ToolPlan.Block(BlockType.EMPTY, RotationTuple.NONE)),
            BlockMotion.printSurface(world, pos), dismantle);
    }

    public Vector3i position() { return edit.at(); }

    public boolean breakMatching(World world, boolean creative) {
        if (!edit.after().empty() || !allowed(world)) return false;
        var at = edit.at();
        return creative ? Blocks.place(world, at.x, at.y, at.z, "air", RotationTuple.NONE)
            : BlockBreaking.shatter(world, at.x, at.y, at.z);
    }

    public boolean allowed(World world) {
        if (source != null) {
            if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || !PlanWater.available(source)) return false;
            var at = edit.at();
            var fluid = Fluids.fluid(world, at.x, at.y, at.z);
            // Never consume a different liquid or replace an existing source with a renewable one.
            if (fluid != null && (!Fluids.isWater(fluid) || Fluids.isSource(fluid))) return false;
        }
        return matching ? ToolSafety.allowed(world, edit) : ToolSafety.print(world, edit, cover, dismantle);
    }

    public boolean permitBreak(World world, Ref<EntityStore> player, ItemStack scroll) {
        if (edit.before().empty()) return true;
        var event = new BreakBlockEvent(world.getChunkStore(), scroll, edit.at(), edit.before().type());
        try {
            com.hytaleinfinite.api.world.BlockBreaks.consult(player, event);
            return !event.isCancelled() && edit.at().equals(event.getTargetBlock())
                && event.getBlockType() == edit.before().type() && scroll.equals(event.getItemInHand());
        } finally {
            event.setCancelled(true);
        }
    }

    public boolean write(World world, int x, int y, int z, boolean creative) {
        var at = edit.at();
        var to = edit.after();
        if (cover != null) {
            if (!cover.clearForPrint(world)) return false;
            if (source != null ? !Fluids.set(world, at.x, at.y, at.z, source, 1)
                    : !to.empty() && !Blocks.place(world, at.x, at.y, at.z, to.id(), to.rotation())) {
                cover.restore(world);
                return false;
            }
            cover.replaced(world);
            if (!creative) cover.drops(world);
            return true;
        }
        if (edit.before().empty()) return source != null ? Fluids.set(world, at.x, at.y, at.z, source, 1)
            : Blocks.place(world, at.x, at.y, at.z, to.id(), to.rotation());
        if (!ToolEdits.write(world, edit, to, true)) return false;
        if (source != null && !Fluids.set(world, at.x, at.y, at.z, source, 1)) {
            ToolEdits.write(world, edit, edit.before(), true);
            ToolEdits.refreshJoins(world, edit);
            return false;
        }
        ToolEdits.refreshJoins(world, edit);
        if (!creative) DroppedItems.scatter(world, x, y, z, ToolEdits.drops(edit.before()));
        return true;
    }
}
