package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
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
        var plan = BeltChange.plan(world, at, extend);
        if (plan.refusal() != null) hand.tell(plan.refusal());
        else world.execute(() -> edit(hand, at, extend, plan));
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
