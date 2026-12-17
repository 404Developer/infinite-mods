package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import org.joml.Vector3i;

/** The held wool or plank is a swatch. Only the first panel must be within sight, but every edit is authorized. */
final class PowerPaint {
    private static final String SAIL = "Kinetic_Sail";
    private static final String VALVE = "Kinetic_Valve_Handle";
    private static final String SMALL = "Kinetic_Water_Wheel";
    private static final String LARGE = "Kinetic_Large_Water_Wheel";
    private static final String WOOL = "Cloth_Block_Wool_";
    private static final String SHEARS = "Tool_Shears_Basic";
    private static final int LIMIT = 100;

    private PowerPaint() {}

    private static boolean plank(String item) {
        return item.startsWith("Wood_") && item.endsWith("_Planks") && item.length() > 12;
    }

    static boolean sample(String item) {
        if (SHEARS.equals(item) || plank(item)) return true;
        if (!item.startsWith(WOOL)) return false;
        var type = BlockType.getAssetMap().getAsset(item);
        return type != null && type.isCubeDrawType() && !item.endsWith("_Half") && !item.endsWith("_Stairs");
    }

    static boolean accepts(String block, String item) {
        if (plank(item)) return SMALL.equals(block) || LARGE.equals(block);
        return SAIL.equals(block) || VALVE.equals(block) && !SHEARS.equals(item);
    }

    static void apply(GadgetHand hand, long root, ToolPlan.Block anchor) {
        String item = hand.tool().getItemId();
        if (!accepts(anchor.id(), item)) return;
        if (SHEARS.equals(item)) {
            shear(hand, root, anchor);
            return;
        }
        var world = hand.world();
        String colour = plank(item) ? item.substring(5, item.length() - 7) : item.substring(WOOL.length());
        String tint = "Tint" + colour.replace("_", "");
        boolean sheet = SAIL.equals(anchor.id()) && !hand.crouch();
        int normal = Direction.of(Blocks.rotate(anchor.rotation(), 0, 1, 0)).axis();
        var queue = new LongArrayFIFOQueue();
        var seen = new LongOpenHashSet();
        seen.add(root);
        queue.enqueue(root);
        int changed = 0;
        while (!queue.isEmpty() && changed < LIMIT) {
            long pos = queue.dequeueLong();
            var panel = ToolPlan.block(world, pos);
            if (panel == null || !anchor.id().equals(panel.id())
                    || Direction.of(Blocks.rotate(panel.rotation(), 0, 1, 0)).axis() != normal) continue;
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            String old = Blocks.state(world, x, y, z);
            String state = old.startsWith("Reverse") ? "Reverse" + tint : tint;
            if (panel.type().getBlockForState(state) == null || !safe(hand, pos, panel)) continue;
            if (!state.equals(old)) {
                var event = new PlaceBlockEvent(world.getChunkStore(), hand.tool(), new Vector3i(x, y, z), panel.rotation());
                LiveMirror.generated(hand.ref(), event);
                if (event.isCancelled() || !new Vector3i(x, y, z).equals(event.getTargetBlock())
                        || !panel.rotation().equals(event.getRotation()) || !hand.tool().equals(event.getItemInHand())
                        || !safe(hand, pos, panel) || !Blocks.setState(world, x, y, z, state)) continue;
                changed++;
                if (!sheet) KineticNetworks.of(world).controlChanged(x, y, z);
            }
            if (!sheet) break;
            for (Direction side : Direction.ALL) {
                if (side.axis() == normal) continue;
                long next = BlockPos.offset(pos, side);
                if (seen.size() <= LIMIT * 5 && seen.add(next)) queue.enqueue(next);
            }
        }
        if (changed > 0) {
            Gadgets.sound(world, root, "Shift");
            hand.tell(colour.replace('_', ' ') + " · " + changed + " coloured");
        }
    }

    private static boolean safe(GadgetHand hand, long pos, ToolPlan.Block block) {
        var world = hand.world();
        var net = KineticNetworks.of(world);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return hand.valid() && world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            && block.equals(ToolPlan.block(world, pos)) && BlockMotion.intact(world, pos)
            && !net.isCarried(x, y, z) && !net.isSwept(x, y, z) && Bonds.selectable(world, pos);
    }

    private static void shear(GadgetHand hand, long pos, ToolPlan.Block panel) {
        var world = hand.world();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockBreakingAllowed(panel.type()) || !rules.isBlockGatheringAllowed() || !safe(hand, pos, panel)) return;
        var event = new BreakBlockEvent(world.getChunkStore(), hand.tool(), new Vector3i(x, y, z), panel.type());
        hand.ref().getStore().invoke(hand.ref(), event);
        if (event.isCancelled() || !new Vector3i(x, y, z).equals(event.getTargetBlock())
                || !hand.tool().equals(event.getItemInHand()) || event.getBlockType() != panel.type() || !safe(hand, pos, panel)) return;
        if (Blocks.place(world, x, y, z, "Kinetic_Sail_Frame", panel.rotation())) {
            Bonds.rebind(world, pos);
            if (!hand.creative()) DroppedItems.scatter(world, x, y, z, List.of(new ItemStack("Ingredient_Bolt_Linen")));
            Gadgets.sound(world, pos, "Shift");
        }
    }
}
