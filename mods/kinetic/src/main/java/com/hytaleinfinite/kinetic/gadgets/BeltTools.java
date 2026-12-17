package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.BeltChange;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import org.joml.Vector3i;

/** A fitted belt can cross several plots. Recheck the hand and the whole run after protection events. */
public final class BeltTools {
    private static final String SHAFT = "Kinetic_Shaft";

    private BeltTools() {}

    public static boolean request(World world, PlayerRef player, Vector3i target, boolean extend) {
        var hand = GadgetHand.read(world, player);
        if (hand == null || !(extend ? BeltBuilder.ITEM : WrenchInteraction.ID).equals(hand.tool().getItemId())
                || Belts.at(world, target.x, target.y, target.z) == null || !GadgetHand.visible(world, hand.ref(), target)) return false;
        var at = new Vector3i(target);
        if (!extend && hand.crouch() && BeltChange.cased(world, at)) return finish(hand, at, "Case");
        var plan = BeltChange.plan(world, at, extend);
        if (plan.refusal() != null) hand.tell(plan.refusal());
        else world.execute(() -> edit(hand, at, extend, plan));
        return true;
    }

    private static final String WOOL = "Cloth_Block_Wool_";

    static boolean swatch(ItemStack item) {
        if (DriveFittings.casing(item.getItemId())) return true;
        if (item.getItemId().startsWith(WOOL) && PowerPaint.sample(item.getItemId())) return true;
        var measure = LiquidMeasure.drain(item);
        return measure != null && "Water".equals(measure.liquid());
    }

    /** Crouch to carry a swatch on the belt as ordinary freight. */
    public static boolean decorate(World world, PlayerRef player, Vector3i target, ItemStack held) {
        if (ItemStack.isEmpty(held) || !swatch(held)) return false;
        var hand = GadgetHand.read(world, player);
        if (hand == null || !held.equals(hand.tool()) || hand.crouch() || !GadgetHand.visible(world, hand.ref(), target)) return false;
        var at = new Vector3i(target);
        String id = held.getItemId();
        if (DriveFittings.casing(id)) return finish(hand, at, "Case" + id.substring("Kinetic_".length(), id.length() - "_Casing".length()));
        return finish(hand, at, id.startsWith(WOOL) ? "Tint" + id.substring(WOOL.length()).replace("_", "") : "");
    }

    private static boolean finish(GadgetHand hand, Vector3i at, String colour) {
        var world = hand.world();
        var plan = BeltChange.decorate(world, at, colour);
        if (plan.refusal() != null) hand.tell(plan.refusal());
        else world.execute(() -> {
            if (!hand.valid() || !plan.equals(BeltChange.decorate(world, at, colour))) return;
            for (var entry : plan.after().entrySet()) {
                if (!permit(hand, entry.getKey(), entry.getValue())) {
                    hand.tell("You need permission to change the belt finish.");
                    return;
                }
            }
            if (hand.valid() && GadgetHand.visible(world, hand.ref(), at) && plan.equals(BeltChange.decorate(world, at, colour))
                    && plan.decorate(world)) Gadgets.sound(world, BlockPos.pack(at.x, at.y, at.z), "Shift");
        });
        return true;
    }

    private static boolean permit(GadgetHand hand, long pos, BeltChange.Part to) {
        var world = hand.world();
        var ref = hand.ref();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var was = ToolPlan.block(world, pos);
        if (was == null || !hand.valid()) return false;
        if (!was.empty()) {
            var event = new BreakBlockEvent(world.getChunkStore(), hand.tool(), new Vector3i(x, y, z), was.type());
            ref.getStore().invoke(ref, event);
            if (event.isCancelled() || !new Vector3i(x, y, z).equals(event.getTargetBlock()) || event.getBlockType() != was.type()
                    || !hand.tool().equals(event.getItemInHand()) || !hand.valid()) return false;
        }
        if (to.empty()) return true;
        var event = new PlaceBlockEvent(world.getChunkStore(), hand.tool(), new Vector3i(x, y, z), to.rotation());
        LiveMirror.generated(ref, event);
        return !event.isCancelled() && new Vector3i(x, y, z).equals(event.getTargetBlock())
            && to.rotation().equals(event.getRotation()) && hand.tool().equals(event.getItemInHand());
    }

    private static boolean current(GadgetHand hand, Vector3i at, boolean extend, BeltChange plan) {
        return hand.valid() && GadgetHand.visible(hand.world(), hand.ref(), at)
            && plan.equals(BeltChange.plan(hand.world(), at, extend));
    }

    private static void edit(GadgetHand hand, Vector3i at, boolean extend, BeltChange plan) {
        if (!current(hand, at, extend, plan)) return;
        for (var entry : plan.after().entrySet()) {
            if (!permit(hand, entry.getKey(), entry.getValue())) {
                hand.tell("You need permission to change the whole belt.");
                return;
            }
        }
        if (!current(hand, at, extend, plan)) return;
        var bag = hand.inventory();
        int belts = hand.creative() ? 0 : plan.belts();
        int shafts = hand.creative() ? 0 : plan.shafts();
        if (belts > 0 && ToolEdits.stock(bag, BeltBuilder.ITEM, belts, false) < belts
                || shafts > 0 && ToolEdits.stock(bag, SHAFT, shafts, false) < shafts) {
            hand.tell("Splitting here needs one belt and " + shafts + (shafts == 1 ? " shaft." : " shafts."));
            return;
        }
        long anchor = BlockPos.pack(at.x, at.y, at.z);
        int paidBelts = 0, paidShafts = 0;
        boolean done = false;
        try {
            if (belts > 0) paidBelts = ToolEdits.stock(bag, BeltBuilder.ITEM, belts, true);
            if (shafts > 0) paidShafts = ToolEdits.stock(bag, SHAFT, shafts, true);
            done = paidBelts >= belts && paidShafts >= shafts && current(hand, at, extend, plan) && plan.apply(hand.world());
        } finally {
            int giveBelts = done ? -belts : paidBelts;
            int giveShafts = done ? -shafts : paidShafts;
            if (giveBelts > 0) ToolEdits.give(hand, bag, anchor, new ItemStack(BeltBuilder.ITEM, giveBelts));
            if (giveShafts > 0) ToolEdits.give(hand, bag, anchor, new ItemStack(SHAFT, giveShafts));
        }
        if (done) Gadgets.sound(hand.world(), anchor, "Shift");
        else hand.tell("Clear items from the end and let any tools finish before changing the belt.");
    }
}
