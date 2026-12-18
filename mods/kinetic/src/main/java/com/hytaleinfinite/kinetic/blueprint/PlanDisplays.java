package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BlueprintPlan.Cell;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.ItemPlacard;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The backing plate and its displayed object are separate paid placements. */
final class PlanDisplays {
    private PlanDisplays() {}
    private static final String PREFIX = "P:";

    static boolean material(String id) {
        if (id == null || id.length() > 192 || BlueprintPlan.ITEM.equals(id)) return false;
        var item = Item.getAssetMap().getAsset(id);
        if (item == null || item.isState() || !id.equals(item.getId()) || item.getIcon() == null
                || item.getBuilderTool() != null || item.getCategories() == null || item.getCategories().length == 0) return false;
        var stack = new ItemStack(id);
        return !Containers.holdsItems(stack) && !RoutingTools.card(stack);
    }

    @Nullable static String capture(World world, int x, int y, int z) {
        var placard = Instrument.at(world, x, y, z);
        if (placard == null) return null;
        var item = placard.displayItem();
        if (ItemStack.isEmpty(item)) return "";
        return material(item.getItemId()) && item.equals(new ItemStack(item.getItemId())) ? PREFIX + item.getItemId() : null;
    }

    static boolean accepts(String id, String note) {
        return Instruments.PLACARD.equals(id) && note.startsWith(PREFIX) && material(note.substring(PREFIX.length()));
    }

    static boolean marked(Cell cell) {
        return Instruments.PLACARD.equals(cell.item()) && cell.settings().startsWith(PREFIX);
    }

    static String sample(Cell cell) { return cell.settings().substring(PREFIX.length()); }

    static boolean expand(List<Cell> cells, int copies) {
        int original = cells.size();
        for (int i = 0; i < original; i++) {
            var cell = cells.get(i);
            if (!marked(cell)) continue;
            if (cells.size() >= BlueprintPlan.MAX_BLOCKS * copies) return false;
            cells.set(i, new Cell(cell.x(), cell.y(), cell.z(), cell.item(), cell.rotation()));
            cells.add(new Cell(cell.x(), cell.y(), cell.z(), sample(cell), cell.rotation(), "", null, true));
        }
        return true;
    }

    @Nullable private static Instrument backing(World world, Cell cell, Vector3i p) {
        var type = Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z));
        if (type == null || !Instruments.PLACARD.equals(type.getId())
                || !cell.rotation().equals(Blocks.rotation(world, p.x, p.y, p.z))) return null;
        return Instrument.at(world, p.x, p.y, p.z);
    }

    static boolean matches(World world, Cell cell, Vector3i at) {
        var backing = backing(world, cell, at);
        return backing != null && new ItemStack(cell.item()).equals(backing.displayItem());
    }

    static boolean clear(World world, Cell cell, Vector3i at, boolean preview) {
        var backing = backing(world, cell, at);
        if (backing == null) return preview && Blocks.type(world, at.x, at.y, at.z)
            == com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY;
        return ItemStack.isEmpty(backing.displayItem()) && BlockMotion.intact(world, BlockPos.pack(at.x, at.y, at.z));
    }

    static boolean mount(World world, Cell cell, Vector3i at) {
        if (!clear(world, cell, at, false)) return false;
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(cell.item()));
        return ItemPlacard.use(world, at, false, hand, (short) 0) == ItemPlacard.Action.MOUNTED;
    }
}
