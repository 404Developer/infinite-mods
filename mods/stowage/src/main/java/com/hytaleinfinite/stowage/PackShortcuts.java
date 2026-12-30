package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.function.ToDoubleFunction;

/** Use the actual server aim and the selected hand. No inventory is mounted on a network by opening it. */
final class PackShortcuts {
    private static final String OPEN = "Stowage_Open_Pack", TOOL = "Stowage_Select_Tool", SWITCH = "Stowage_Toggle_Fitting";
    private PackShortcuts() {}

    static void register(JavaPlugin plugin) {
        plugin.registerInputAction(PlayerInputActionEvent.Started.class, OPEN, PackShortcuts::started);
        plugin.registerInputAction(PlayerInputActionEvent.Started.class, SWITCH, PackShortcuts::started);
        plugin.registerInputAction(PlayerInputActionEvent.Started.class, TOOL, PackShortcuts::started);
    }

    private static void started(PlayerInputActionEvent.Started event) {
        var key = event.getActionId();
        var ref = event.getPlayerRef();
        var player = event.getPlayerRefComponent();
        if (ref == null || player == null || !ref.isValid()) return;
        var world = ref.getStore().getExternalData().getWorld();
        Runnable action = () -> {
            if (!ref.isValid() || ref != player.getReference()) return;
            var body = ref.getStore().getComponent(ref, Player.getComponentType());
            if (body == null || body.getPageManager().getCustomPage() != null) return;
            if (OPEN.equals(key)) {
                // Match Secondary, including the linked pack's channel and access checks.
                var page = SharedPage.carried(world, player);
                if (page != null) body.getPageManager().openCustomPage(ref, ref.getStore(), page);
                return;
            }
            var carry = Carry.of(world, player);
            var slot = carry == null ? null : carry.pack();
            if (slot == null) return;
            var expected = slot.get();
            var bag = Pack.read(expected);
            if (bag == null) return;
            String message = SWITCH.equals(key) ? toggle(slot, expected, bag, player.getLanguage()) : aim(carry, slot, expected, bag);
            if (!message.isBlank()) player.sendMessage(Message.raw(message));
        };
        if (world.isInThread()) action.run();
        else world.execute(action);
    }

    static String toggle(Slot slot, ItemStack expected, Pack bag, String language) {
        short first = 0;
        var module = bag.sockets().getItemStack(first);
        var rule = FittingRule.read(module);
        if (rule == null) return "Move a fitting to the first socket to toggle it.";
        rule.paused = !rule.paused;
        if (!bag.configure(first, rule) || !slot.replace(expected, bag.write(expected))) return "That fitting needs to stay active.";
        return Fitting.label(module, language) + (rule.paused ? " paused." : " enabled.");
    }

    private static String aim(Carry carry, Slot slot, ItemStack expected, Pack bag) {
        var rule = Fitting.TOOL.active(bag.sockets());
        if (rule == null) return "Fit and enable a Tool Selector in the active pack.";
        var actor = carry.player().getReference();
        var target = TargetUtil.getTargetEntity(actor, 6f, actor.getStore());
        ToDoubleFunction<ItemStack> rating;
        if (target != null && target.isValid() && target.getStore().getComponent(target, NPCComponent.getComponentType()) != null) {
            rating = item -> item.getItem().getWeapon() != null ? 1 : 0;
        } else {
            var at = TargetUtil.getTargetBlock(actor, 6, actor.getStore());
            if (at == null) return "Aim at a block or creature. Right-click a pack tool in Fittings to swap manually.";
            var block = Blocks.type(carry.world(), at.x, at.y, at.z);
            rating = item -> {
                if (!BlockBreaking.effective(block, item)) return 0;
                var breaking = block.getGathering().getBreaking();
                double best = 0;
                for (var spec : item.getItem().getTool().getSpecs()) {
                    if (!spec.isIncorrect() && spec.getQuality() >= breaking.getQuality()
                            && breaking.getGatherType().equals(spec.getGatherType())) best = Math.max(best, spec.getPower());
                }
                return best;
            };
        }
        var hand = carry.hand().get();
        double best = usable(hand) && rule.matches(hand, bag.items()) ? rating.applyAsDouble(hand) : 0;
        short choice = -1;
        for (short i = 0; i < bag.items().getCapacity(); i++) {
            var stack = bag.items().getItemStack(i);
            if (!eligible(bag, i, stack)) continue;
            double score = rating.applyAsDouble(stack);
            if (score > best) {
                best = score;
                choice = i;
            }
        }
        if (choice >= 0) return swap(carry, slot, expected, bag, choice);
        return best > 0 ? "Already holding a suitable tool." : "No suitable unprotected tool matches the fitting.";
    }

    private static boolean usable(ItemStack item) {
        return Cargo.allowed(item) && item.getQuantity() == 1 && !item.isBroken()
            && (item.getItem().getTool() != null || item.getItem().getWeapon() != null);
    }

    private static boolean eligible(Pack bag, short index, ItemStack stack) {
        var rule = Fitting.TOOL.active(bag.sockets());
        return rule != null && usable(stack) && !bag.protectedSlot(index) && bag.output(stack) && rule.matches(stack, bag.items());
    }

    static String swap(Carry carry, Slot slot, ItemStack expected, Pack bag, short index) {
        var hand = carry.hand();
        var previous = hand.get();
        if (slot.get() != expected || hand.equals(slot) || !ItemStack.isEmpty(previous) && (!usable(previous) || !bag.input(previous))) {
            return "Select an empty slot or a tool that the pack accepts.";
        }
        if (index < 0 || index >= bag.items().getCapacity()) return "Select a tool in the pack.";
        var chosen = bag.items().getItemStack(index);
        if (!eligible(bag, index, chosen)) return "Check tool condition, protection and filters.";
        boolean occupied = !ItemStack.isEmpty(previous);
        bag.items().setItemStackForSlot(index, occupied ? previous : ItemStack.EMPTY, false);
        var written = bag.write(expected);
        if (written == null || hand.get() != previous || slot.get() != expected) return "The pack changed. Try again.";
        if (occupied && !hand.container().removeItemStackFromSlot(hand.index(), previous, 1, true, true).succeeded()) {
            return "The selected tool moved.";
        }
        if (!slot.replace(expected, written)) {
            if (occupied) returnTool(carry, hand, previous);
            return "The pack moved. Tool returned.";
        }
        returnTool(carry, hand, chosen);
        return "Selected " + chosen.getItemId().replace('_', ' ') + ".";
    }

    private static void returnTool(Carry carry, Slot hand, ItemStack tool) {
        if (!ItemStack.isEmpty(hand.get()) || !hand.container().addItemStackToSlot(hand.index(), tool, true, true).succeeded()) {
            carry.recover(tool);
        }
    }
}
