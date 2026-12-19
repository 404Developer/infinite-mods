package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightFacing;

/** Process one complete stroke on the world thread. Nothing leaves inventory until all cells pass protection. */
final class ToolEdits {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER | SetBlockSettings.NO_SEND_AUDIO
        | SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;

    private ToolEdits() {}

    static void commit(GadgetHand hand, GadgetHand.Aim aim, GadgetSettings settings, ToolPlan plan) {
        var world = hand.world();
        var bag = hand.inventory();
        String material = plan.material();
        int cost = hand.creative() ? 0 : plan.count();
        if (cost > 0 && stock(bag, material, cost, false) < cost) {
            hand.tell("Need " + cost + " plain " + GadgetSettings.name(material) + " in your inventory.");
            return;
        }
        for (var edit : plan.edits()) {
            if (!permission(hand, edit)) {
                hand.tell("Permission denied at " + BlockPos.toString(edit.pos()) + ". No blocks changed.");
                return;
            }
        }
        if (!current(hand, aim, settings, plan)) {
            hand.tell("The selection changed. Preview again.");
            return;
        }
        int paid = cost > 0 ? stock(bag, material, cost, true) : 0;
        int attempted = 0;
        boolean complete = false;
        try {
            if (paid != cost || paid > 0 && !current(hand, aim, settings, plan)) {
                hand.tell("Inventory or selection changed. Preview again.");
                return;
            }
            for (var edit : plan.edits()) {
                if (!edit.before().equals(ToolPlan.block(world, edit.pos()))) break;
                attempted++;
                if (edit.after().empty() && FreightFacing.press(edit.before().id())) {
                    var at = edit.at();
                    var press = Freight.at(world, at.x, at.y, at.z);
                    if (press == null || plan.edits().size() != 1 || !press.collectPress(
                        () -> write(world, edit, edit.after()), stack -> give(hand, bag, edit.pos(), stack))) break;
                } else if (edit.after().empty() && WrenchInteraction.ID.equals(settings.id())) {
                    if (plan.edits().size() != 1 || !ScatterOnBreak.collect(world, edit.pos(),
                        () -> write(world, edit, edit.after()), stack -> give(hand, bag, edit.pos(), stack))) break;
                } else if (!write(world, edit, edit.after())) break;
            }
            complete = attempted == plan.edits().size()
                && plan.edits().stream().allMatch(e -> matches(world, e, e.after()));
        } finally {
            if (!complete) {
                int retained = rollback(world, plan, attempted);
                if (paid > retained) give(hand, bag, plan.anchor(), new ItemStack(material, paid - retained));
            }
        }
        if (!complete) {
            hand.tell("Could not finish that stroke. Check the ground before trying again.");
            return;
        }
        for (var edit : plan.edits()) refreshJoins(world, edit);
        if (!hand.creative()) {
            for (var edit : plan.edits()) if (edit.yields()) recover(hand, bag, edit);
        }
        Gadgets.sound(world, aim.pos(), plan.edits().getFirst().rotate() ? "Shift" : "Blueprint");
        hand.tell(plan.label() + " · " + plan.edits().size() + " changed"
            + (paid > 0 ? " · spent " + paid + " " + GadgetSettings.name(material) : ""));
    }

    private static boolean current(GadgetHand hand, GadgetHand.Aim aim, GadgetSettings settings, ToolPlan plan) {
        return hand.valid() && GadgetHand.visible(hand.world(), hand.ref(), aim.block())
            && plan.equals(ToolPlan.prepare(hand, aim, settings));
    }

    static boolean permission(GadgetHand hand, ToolPlan.Edit edit) {
        if (!hand.valid()) return false;
        var ref = hand.ref();
        var grid = hand.world().getChunkStore();
        if (!edit.before().empty() && !canBreak(hand, edit)) return false;
        if (edit.door()) {
            long above = BlockPos.offset(edit.pos(), Direction.UP);
            var top = ToolPlan.block(hand.world(), above);
            if (top == null || !Gadgets.DOOR.equals(top.id())
                    || !canBreak(hand, new ToolPlan.Edit(above, top, edit.after()))) return false;
        }
        if (!edit.after().empty()) {
            // A turn uses the actual wrench. Reporting a fresh shaft would trigger belt insertion handlers.
            var item = edit.rotate() ? hand.tool() : new ItemStack(edit.after().id());
            var event = new PlaceBlockEvent(grid, item, edit.at(), edit.after().rotation());
            LiveMirror.generated(ref, event);
            if (event.isCancelled() || !edit.at().equals(event.getTargetBlock())
                    || !edit.after().rotation().equals(event.getRotation()) || !item.equals(event.getItemInHand())) return false;
        }
        return true;
    }

    private static boolean canBreak(GadgetHand hand, ToolPlan.Edit edit) {
        var event = new BreakBlockEvent(hand.world().getChunkStore(), hand.tool(), edit.at(), edit.before().type());
        hand.ref().getStore().invoke(hand.ref(), event);
        return !event.isCancelled() && edit.at().equals(event.getTargetBlock()) && event.getBlockType() == edit.before().type()
            && hand.tool().equals(event.getItemInHand()) && hand.valid();
    }

    /** Only exact plain stacks can pay for a block. Never consume named or configured gear. */
    static int stock(ItemContainer bag, String id, int count, boolean take) {
        int paid = 0;
        for (short slot = 0; slot < bag.getCapacity() && paid < count; slot++) {
            var stack = bag.getItemStack(slot);
            if (ItemStack.isEmpty(stack) || !id.equals(stack.getItemId())
                    || !stack.equals(new ItemStack(id, stack.getQuantity()))) continue;
            int n = Math.min(stack.getQuantity(), count - paid);
            if (!take || bag.removeItemStackFromSlot(slot, stack, n, true, true).succeeded()) paid += n;
        }
        return paid;
    }

    static void refreshJoins(World world, ToolPlan.Edit edit) {
        var at = edit.at();
        Blocks.refreshJoins(world, at.x, at.y, at.z, edit.before().type(), edit.after().type());
    }

    static boolean write(World world, ToolPlan.Edit edit, ToolPlan.Block to) {
        return write(world, edit, to, false);
    }

    static boolean write(World world, ToolPlan.Edit edit, ToolPlan.Block to, boolean footprint) {
        var at = edit.at();
        var section = Blocks.sectionRef(world, at.x, at.y, at.z);
        if (section == null) return false;
        int id = to.empty() ? BlockType.EMPTY_ID : BlockType.getAssetMap().getIndex(to.type().getId());
        // Let the world update the door filler from the lower cell, including on rollback.
        int flags = edit.door() ? FLAGS & ~(SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER) : FLAGS;
        if (footprint && !to.empty() && !edit.rotate()) flags &= ~SetBlockSettings.NO_SET_FILLER;
        boolean changed = edit.rotate() ? Blocks.reorient(world, at.x, at.y, at.z, to.rotation())
            : BlockOperations.setBlock(world.getChunkStore(), section, at.x, at.y, at.z, id,
                to.type(), to.rotation().index(), FillerBlockUtil.NO_FILLER, flags);
        var part = WrenchInteraction.part(edit.before().id());
        if (changed && part != null) part.changed(world, edit.pos());
        if (changed && !edit.before().empty() && KineticBlock.of(edit.before().type()) != null) {
            var network = KineticNetworks.of(world);
            network.markDirtyAround(at.x, at.y, at.z);
            if (edit.rotate()) network.refreshLater(at.x, at.y, at.z);
        }
        return changed && matches(world, edit, to);
    }

    private static boolean matches(World world, ToolPlan.Edit edit, ToolPlan.Block to) {
        if (!to.equals(ToolPlan.block(world, edit.pos()))) return false;
        if (!edit.door()) return true;
        var at = edit.at();
        var top = ToolPlan.block(world, BlockPos.offset(edit.pos(), Direction.UP));
        if (top == null) return false;
        long origin = Blocks.origin(world, at.x, at.y + 1, at.z);
        return to.empty() ? top.empty() && origin == BlockPos.offset(edit.pos(), Direction.UP)
            : Gadgets.DOOR.equals(top.id()) && origin == edit.pos();
    }

    /** Undo only our own writes. Never refund material still represented by an unverified cell. */
    private static int rollback(World world, ToolPlan plan, int attempted) {
        int retained = 0;
        for (int i = attempted - 1; i >= 0; --i) {
            var edit = plan.edits().get(i);
            var found = ToolPlan.block(world, edit.pos());
            if (edit.before().equals(found)) continue;
            if (edit.after().equals(found) && write(world, edit, edit.before())) continue;
            if (edit.costs()) retained++;
            LOGGER.atSevere().log("Could not restore workshop edit at %s", BlockPos.toString(edit.pos()));
        }
        return retained;
    }

    private static void recover(GadgetHand hand, ItemContainer bag, ToolPlan.Edit edit) {
        var prior = edit.before();
        // Mounted items, drawers and sealed tanks are paid in full by their removal observers.
        if (WrenchParts.mounted(prior.id())) return;
        if (com.hytaleinfinite.kinetic.mobile.MobileWorkshop.TANK.equals(prior.id())) return;
        if (prior.id().startsWith(com.hytaleinfinite.kinetic.workshop.Toolbox.PREFIX)) return;
        if (Gadgets.wrenchable(prior.id())) {
            give(hand, bag, edit.pos(), new ItemStack(prior.id(), Masonry.pair(prior.type()) ? 2 : 1));
            return;
        }
        for (var stack : drops(prior)) give(hand, bag, edit.pos(), stack);
    }

    static java.util.List<ItemStack> drops(ToolPlan.Block prior) {
        var gathering = prior.type().getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        if (breaking == null) return java.util.List.of();
        var table = breaking.getDropListId();
        if (table != null && !table.isBlank()) {
            return java.util.List.copyOf(ItemModule.get().getRandomItemDrops(table));
        } else {
            var item = breaking.getItemId();
            return java.util.List.of(new ItemStack(item == null || item.isBlank() ? prior.id() : item,
                Math.max(1, breaking.getQuantity())));
        }
    }

    static void give(GadgetHand hand, ItemContainer bag, long pos, ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return;
        int remainder = stack.getQuantity() - ContainerPort.of(bag).insert(stack, false);
        if (remainder > 0) DroppedItems.drop(hand.world(), BlockPos.x(pos) + .5, BlockPos.y(pos) + 1.1,
            BlockPos.z(pos) + .5, stack.withQuantity(remainder));
    }
}
