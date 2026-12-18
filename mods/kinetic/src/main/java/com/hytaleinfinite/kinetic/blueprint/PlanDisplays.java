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
import com.hytaleinfinite.kinetic.building.Cladding;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.ItemPlacard;
import com.hytaleinfinite.kinetic.instruments.RemoteControl;
import com.hytaleinfinite.kinetic.rail.RailDrawing;
import com.hytaleinfinite.kinetic.rail.RailOrders;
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

    static boolean backing(String id) { return Instruments.PLACARD.equals(id) || Instruments.STAND.equals(id)
        || RailDrawing.track(id) || Cladding.frame(id); }

    @Nullable static String capture(World world, int x, int y, int z, String id, PlanCarriages carriages) {
        if (RailDrawing.track(id)) {
            var drawing = RailDrawing.capture(world, x, y, z);
            if (drawing == null || !carriages.add(drawing)) return null;
            if (drawing.frame().isEmpty()) return "";
            String note = PREFIX + drawing.frame() + (drawing.parts().isEmpty() ? "" : "#" + drawing.parts().size());
            return accepts(id, note) ? note : null;
        }
        if (Cladding.frame(id)) {
            var frame = Cladding.at(world, BlockPos.pack(x, y, z));
            if (frame == null) return null;
            if (frame.material().isEmpty()) return "";
            String note = PREFIX + frame.material();
            return accepts(id, note) ? note : null;
        }
        var placard = Instrument.at(world, x, y, z);
        if (placard == null) return null;
        var item = placard.displayItem();
        if (ItemStack.isEmpty(item)) return "";
        if (Instruments.STAND.equals(id)) return RemoteControl.ITEM.equals(item.getItemId()) ? PREFIX + RemoteControl.ITEM : null;
        return material(item.getItemId()) && item.equals(new ItemStack(item.getItemId())) ? PREFIX + item.getItemId() : null;
    }

    static boolean accepts(String id, String note) {
        if (!backing(id) || !note.startsWith(PREFIX)) return false;
        String shown = note.substring(PREFIX.length());
        if (RailDrawing.track(id)) {
            String frame = PlanCarriages.id(shown);
            return RailDrawing.frame(id, frame) && material(frame) && PlanCarriages.size(shown) >= 0;
        }
        if (Instruments.STAND.equals(id)) return RemoteControl.ITEM.equals(shown);
        return material(shown) && (Instruments.PLACARD.equals(id) || Cladding.accepts(id, shown));
    }

    static boolean marked(Cell cell) {
        return backing(cell.item()) && cell.settings().startsWith(PREFIX);
    }

    static String sample(Cell cell) {
        String item = cell.settings().substring(PREFIX.length());
        return RailDrawing.track(cell.item()) ? PlanCarriages.id(item) : item;
    }

    static boolean expand(List<Cell> cells, int copies) {
        int original = cells.size();
        for (int i = 0; i < original; i++) {
            var cell = cells.get(i);
            if (!marked(cell)) continue;
            if (cells.size() >= BlueprintPlan.MAX_BLOCKS * copies) return false;
            cells.set(i, new Cell(cell.x(), cell.y(), cell.z(), cell.item(), cell.rotation()));
            // The extra paid operation is transient. Bind it to the exact backing, including the frame profile.
            int count = RailDrawing.track(cell.item()) ? PlanCarriages.size(cell.settings()) : 0;
            String backing = count > 0 ? cell.item() + "#" + count : cell.item();
            cells.add(new Cell(cell.x(), cell.y(), cell.z(), sample(cell), cell.rotation(), backing, null, true));
        }
        return true;
    }

    private static boolean installed(World world, Cell cell, Vector3i p) {
        var type = Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z));
        return type != null && PlanCarriages.id(cell.settings()).equals(type.getId())
            && cell.rotation().equals(Blocks.rotation(world, p.x, p.y, p.z));
    }

    static boolean matches(World world, Cell cell, Vector3i at) {
        if (!installed(world, cell, at)) return false;
        if (RailDrawing.track(PlanCarriages.id(cell.settings()))) return RailDrawing.matches(world, at.x, at.y, at.z, cell.item());
        if (Cladding.frame(cell.settings())) {
            var part = Cladding.at(world, BlockPos.pack(at.x, at.y, at.z));
            return part != null && cell.item().equals(part.material());
        }
        var backing = Instrument.at(world, at.x, at.y, at.z);
        return backing != null && new ItemStack(cell.item()).equals(backing.displayItem());
    }

    static boolean clear(World world, Cell cell, Vector3i at, boolean preview) {
        if (!installed(world, cell, at)) return preview && Blocks.type(world, at.x, at.y, at.z)
            == com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (!BlockMotion.intact(world, pos)) return false;
        if (RailDrawing.track(PlanCarriages.id(cell.settings()))) return RailDrawing.frame(PlanCarriages.id(cell.settings()), cell.item())
            && RailDrawing.clear(world, at.x, at.y, at.z);
        if (Cladding.frame(cell.settings())) {
            var frame = Cladding.at(world, pos);
            return frame != null && frame.material().isEmpty() && Cladding.accepts(cell.settings(), cell.item());
        }
        var backing = Instrument.at(world, at.x, at.y, at.z);
        return backing != null && ItemStack.isEmpty(backing.displayItem());
    }

    static boolean mount(World world, Cell cell, Vector3i at) {
        if (!clear(world, cell, at, false)) return false;
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(cell.item()));
        if (RailDrawing.track(PlanCarriages.id(cell.settings()))) return RailOrders.use(world, at.x, at.y, at.z, hand, (short) 0, true)
            == RailOrders.Result.PARKED;
        if (Instruments.STAND.equals(cell.settings())) return ItemPlacard.handset(world, at, hand, (short) 0);
        if (Cladding.frame(cell.settings())) {
            Cladding.use(world, BlockPos.pack(at.x, at.y, at.z), false, hand, (short) 0);
            return ItemStack.isEmpty(hand.getItemStack((short) 0)) && matches(world, cell, at);
        }
        return ItemPlacard.use(world, at, false, hand, (short) 0) == ItemPlacard.Action.MOUNTED;
    }
}
