package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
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
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.ItemPlacard;
import com.hytaleinfinite.kinetic.instruments.OutfitStand;
import com.hytaleinfinite.kinetic.instruments.RemoteControl;
import com.hytaleinfinite.kinetic.rail.RailDrawing;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A base and a second item on the same cell are separate paid placements. */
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

    /** Only a plain half block with an actual full-block state may take a second identical item. */
    private static boolean slab(String id) {
        if (!id.endsWith("_Half") || Masonry.cut(id)) return false;
        var base = BlockType.getAssetMap().getAsset(id);
        if (base == null || base.isState() || !BlockMotion.buildingShape(base)) return false;
        var pair = base.getBlockForState("Block");
        return Masonry.pair(pair) && Blocks.withoutState(pair) == base;
    }

    static boolean secondHalf(Cell cell) {
        return cell.mount() && cell.item().equals(cell.settings()) && slab(cell.item());
    }

    static boolean backing(String id) { return Instruments.PLACARD.equals(id) || Instruments.STAND.equals(id)
        || Instruments.OUTFIT.equals(id) || RailDrawing.track(id) || Cladding.frame(id) || slab(id); }

    @Nullable static String capture(World world, int x, int y, int z, String id, PlanCarriages carriages) {
        if (slab(id)) return Masonry.pair(Blocks.type(world, x, y, z)) ? PREFIX + id : "";
        if (RailDrawing.track(id)) {
            var drawing = RailDrawing.capture(world, x, y, z);
            if (drawing == null) return null;
            String note = drawing.frame().isEmpty() ? "" : PREFIX + drawing.frame()
                + (drawing.parts().isEmpty() ? "" : "#" + drawing.parts().size());
            return (note.isEmpty() || accepts(id, note)) && carriages.add(drawing) ? note : null;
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
        if (Instruments.OUTFIT.equals(id)) {
            if (placard.outfit().isEmpty()) return "";
            var pieces = new java.util.StringJoiner(",");
            for (var piece : placard.outfit()) {
                if (!BlueprintStation.plain(piece) || piece.getQuantity() != 1) return null;
                pieces.add(piece.getItemId());
            }
            String note = PREFIX + pieces;
            return accepts(id, note) ? note : null;
        }
        var item = placard.displayItem();
        if (ItemStack.isEmpty(item)) return "";
        if (Instruments.STAND.equals(id)) return RemoteControl.ITEM.equals(item.getItemId()) ? PREFIX + RemoteControl.ITEM : null;
        return material(item.getItemId()) && item.equals(new ItemStack(item.getItemId())) ? PREFIX + item.getItemId() : null;
    }

    static boolean accepts(String id, String note) {
        if (!backing(id) || !note.startsWith(PREFIX)) return false;
        String shown = note.substring(PREFIX.length());
        if (slab(id)) return id.equals(shown);
        if (RailDrawing.track(id)) {
            String frame = PlanCarriages.id(shown);
            return RailDrawing.frame(id, frame) && material(frame) && PlanCarriages.size(shown) >= 0;
        }
        if (Instruments.OUTFIT.equals(id)) {
            String[] pieces = shown.split(",", 5);
            if (pieces.length > 4) return false;
            int last = -1;
            for (String piece : pieces) {
                if (!material(piece)) return false;
                var hook = OutfitStand.hook(new ItemStack(piece));
                if (hook == null || hook.ordinal() <= last) return false;
                last = hook.ordinal();
            }
            return true;
        }
        if (Instruments.STAND.equals(id)) return RemoteControl.ITEM.equals(shown);
        return material(shown) && (Instruments.PLACARD.equals(id) || Cladding.accepts(id, shown));
    }

    static boolean marked(Cell cell) {
        return backing(cell.item()) && cell.settings().startsWith(PREFIX);
    }

    static List<String> samples(Cell cell) {
        String item = cell.settings().substring(PREFIX.length());
        if (Instruments.OUTFIT.equals(cell.item())) return List.of(item.split(","));
        return List.of(RailDrawing.track(cell.item()) ? PlanCarriages.id(item) : item);
    }

    static boolean expand(List<Cell> cells, int copies) {
        int original = cells.size();
        for (int i = 0; i < original; i++) {
            var cell = cells.get(i);
            if (!marked(cell)) continue;
            var samples = samples(cell);
            if (cells.size() + samples.size() > BlueprintPlan.MAX_BLOCKS * copies) return false;
            cells.set(i, new Cell(cell.x(), cell.y(), cell.z(), cell.item(), cell.rotation()));
            // The extra paid operation is transient. Bind it to the exact backing, including the frame profile.
            int count = RailDrawing.track(cell.item()) ? PlanCarriages.size(cell.settings()) : 0;
            String backing = count > 0 ? cell.item() + "#" + count : cell.item();
            for (String sample : samples)
                cells.add(new Cell(cell.x(), cell.y(), cell.z(), sample, cell.rotation(), backing, null, true));
        }
        return true;
    }

    private static boolean installed(World world, Cell cell, Vector3i p) {
        var type = Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z));
        return type != null && PlanCarriages.id(cell.settings()).equals(type.getId())
            && cell.rotation().equals(Blocks.rotation(world, p.x, p.y, p.z));
    }

    static boolean matches(World world, Cell cell, Vector3i at) {
        if (PlanWires.face(cell)) return PlanWires.matches(world, cell, at);
        if (!installed(world, cell, at)) return false;
        if (secondHalf(cell)) return Masonry.pair(Blocks.type(world, at.x, at.y, at.z));
        if (RailDrawing.track(PlanCarriages.id(cell.settings()))) return RailDrawing.matches(world, at.x, at.y, at.z, cell.item());
        if (Cladding.frame(cell.settings())) {
            var part = Cladding.at(world, BlockPos.pack(at.x, at.y, at.z));
            return part != null && cell.item().equals(part.material());
        }
        var backing = Instrument.at(world, at.x, at.y, at.z);
        if (backing == null) return false;
        var sample = new ItemStack(cell.item());
        return Instruments.OUTFIT.equals(cell.settings()) ? sample.equals(OutfitStand.on(backing, OutfitStand.hook(sample)))
            : sample.equals(backing.displayItem());
    }

    static String occupied(Cell cell) {
        if (PlanWires.face(cell)) return "Blocked wire at ";
        String id = PlanCarriages.id(cell.settings());
        if (secondHalf(cell)) return "Blocked slab at ";
        if (Cladding.frame(id)) return "Occupied frame at ";
        if (RailDrawing.track(id)) return "Occupied rail at ";
        if (Instruments.STAND.equals(id) || Instruments.OUTFIT.equals(id)) return "Occupied stand at ";
        return "Occupied placard at ";
    }

    static boolean clear(World world, Cell cell, Vector3i at, boolean preview) {
        if (PlanWires.face(cell)) return PlanWires.clear(world, cell, at, preview);
        if (!installed(world, cell, at)) return preview && Blocks.type(world, at.x, at.y, at.z)
            == BlockType.EMPTY;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (!BlockMotion.intact(world, pos)) return false;
        if (secondHalf(cell)) return !Blocks.type(world, at.x, at.y, at.z).isState()
            && !BlockMotion.occupied(world, pos);
        if (RailDrawing.track(PlanCarriages.id(cell.settings()))) return RailDrawing.frame(PlanCarriages.id(cell.settings()), cell.item())
            && RailDrawing.clear(world, at.x, at.y, at.z);
        if (Cladding.frame(cell.settings())) {
            var frame = Cladding.at(world, pos);
            return frame != null && frame.material().isEmpty() && Cladding.accepts(cell.settings(), cell.item());
        }
        var backing = Instrument.at(world, at.x, at.y, at.z);
        if (backing == null) return false;
        if (Instruments.OUTFIT.equals(cell.settings())) {
            var hook = OutfitStand.hook(new ItemStack(cell.item()));
            return hook != null && OutfitStand.on(backing, hook) == null;
        }
        return ItemStack.isEmpty(backing.displayItem());
    }

    static boolean mount(World world, Cell cell, Vector3i at) {
        if (PlanWires.face(cell)) return PlanWires.fit(world, cell, at);
        if (!clear(world, cell, at, false)) return false;
        if (secondHalf(cell)) return Blocks.setState(world, at.x, at.y, at.z, "Block") && matches(world, cell, at);
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(cell.item()));
        if (RailDrawing.track(PlanCarriages.id(cell.settings()))) return RailOrders.use(world, at.x, at.y, at.z, hand, (short) 0, true)
            == RailOrders.Result.PARKED;
        if (Instruments.OUTFIT.equals(cell.settings())) return OutfitStand.MOUNTED.equals(OutfitStand.use(world, at, false, hand, (short) 0));
        if (Instruments.STAND.equals(cell.settings())) return ItemPlacard.handset(world, at, hand, (short) 0);
        if (Cladding.frame(cell.settings())) {
            Cladding.use(world, BlockPos.pack(at.x, at.y, at.z), false, hand, (short) 0);
            return ItemStack.isEmpty(hand.getItemStack((short) 0)) && matches(world, cell, at);
        }
        return ItemPlacard.use(world, at, false, hand, (short) 0) == ItemPlacard.Action.MOUNTED;
    }
}
