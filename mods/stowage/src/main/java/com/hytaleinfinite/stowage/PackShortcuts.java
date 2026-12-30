package com.hytaleinfinite.stowage;

import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.protocol.MouseButtonState;
import com.hypixel.hytale.protocol.MouseButtonType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerMouseButtonEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.function.ToDoubleFunction;

/** Use the actual server aim and the selected hand. No inventory is mounted on a network by opening it. */
final class PackShortcuts {
    private static final String OPEN = "Stowage_Open_Pack", TOOL = "Stowage_Select_Tool", SWITCH = "Stowage_Toggle_Fitting";
    private PackShortcuts() {}

    static void register(JavaPlugin plugin) {
        plugin.getEventRegistry().register(EventPriority.LAST, PlayerMouseButtonEvent.class, PackShortcuts::pressed);
        plugin.registerInputAction(PlayerInputActionEvent.Started.class, OPEN, PackShortcuts::started);
        plugin.registerInputAction(PlayerInputActionEvent.Started.class, SWITCH, PackShortcuts::started);
        for (int socket = 2; socket <= Pack.maxSockets(); socket++) {
            plugin.registerInputAction(PlayerInputActionEvent.Started.class, SWITCH + "_" + socket, PackShortcuts::started);
        }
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
            String message = TOOL.equals(key) ? aim(carry, null)
                : toggle(slot, expected, bag, player.getLanguage(), socket(key));
            if (!message.isBlank()) player.sendMessage(Message.raw(message));
        };
        if (world.isInThread()) action.run();
        else world.execute(action);
    }

    static short socket(String action) {
        if (SWITCH.equals(action)) return 0;
        for (short i = 1; i < Pack.maxSockets(); i++) if ((SWITCH + "_" + (i+1)).equals(action)) return i;
        return -1;
    }

    static String toggle(Slot slot, ItemStack expected, Pack bag, String language, short socket) {
        if (socket < 0 || socket >= bag.sockets().getCapacity()) return "This pack has no such socket.";
        var module = bag.sockets().getItemStack(socket);
        var rule = FittingRule.read(module);
        if (rule == null) return socket == 0 ? "Move a fitting to the first socket to toggle it."
            : "Fit an upgrade in socket " + (socket+1) + " first.";
        rule.paused = !rule.paused;
        if (!bag.configure(socket, rule) || !slot.replace(expected, bag.write(expected))) return "That fitting needs to stay active.";
        return Fitting.label(module, language) + (rule.paused ? " paused." : " enabled.");
    }

    /** Listen for a real press. Never synthesize an attack or apply a second damage event. */
    private static void pressed(PlayerMouseButtonEvent event) {
        var key = event.getMouseButton();
        if (event.isCancelled() || key == null || key.mouseButtonType != MouseButtonType.Left
                || key.state != MouseButtonState.Pressed) return;
        var ref = event.getPlayerRefComponent();
        var actor = ref == null ? null : ref.getReference();
        if (actor == null || !actor.isValid()) return;
        var store = actor.getStore();
        var world = store.getExternalData().getWorld();
        if (!world.isInThread()) return;
        var player = store.getComponent(actor, Player.getComponentType());
        if (player == null || player.getPageManager().getCustomPage() != null) return;
        var carry = Carry.of(world, ref);
        if (carry == null) return;
        var hand = carry.hand().get();
        if (!ItemStack.isEmpty(hand) && (!usable(hand) || hand.getItem() != event.getItemInHand())) return;
        aim(carry, event);
    }

    private record Choice(Slot owner, ItemStack shell, Pack bag, short index) {}

    private static String aim(Carry carry, PlayerMouseButtonEvent press) {
        var hand = carry.hand().get();
        var holders = new java.util.ArrayList<Slot>();
        if (press == null) carry.pack().visit(holders::add);
        else for (var outer : carry.packs()) outer.visit(holders::add);
        if (holders.stream().noneMatch(owner -> Pack.hasModule(owner.get(), type -> type == Fitting.TOOL))) {
            return "Fit and enable a Tool Selector in the active pack.";
        }
        var actor = carry.player().getReference();
        var target = TargetUtil.getTargetEntity(actor, 6f, actor.getStore());
        ToDoubleFunction<ItemStack> rating;
        int x, y, z;
        boolean creature = target != null && target.isValid()
            && target.getStore().getComponent(target, NPCComponent.getComponentType()) != null;
        if (creature) {
            if (press != null && !target.equals(press.getTargetEntityRef())) return "";
            var component = target.getStore().getComponent(target, TransformComponent.getComponentType());
            if (component == null) return "";
            var at = component.getPosition();
            x = (int)Math.floor(at.x); y = (int)Math.floor(at.y); z = (int)Math.floor(at.z);
            rating = PackShortcuts::damage;
        } else {
            var at = TargetUtil.getTargetBlock(actor, 6, actor.getStore());
            if (at == null) return "Aim at a block or creature. Right-click a pack tool in Fittings to swap manually.";
            if (press != null && (press.getTargetEntityRef() != null || !at.equals(press.getTargetBlock()))) return "";
            x = at.x; y = at.y; z = at.z;
            var block = Blocks.type(carry.world(), x, y, z);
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
        boolean enabled = false;
        double best = usable(hand) ? rating.applyAsDouble(hand) : 0;
        double condition = best > 0 ? condition(hand) : 0;
        Choice choice = null;
        for (var slot : holders) {
            var expected = slot.get();
            if (!Pack.hasModule(expected, type -> type == Fitting.TOOL)) continue;
            var bag = Pack.read(expected);
            if (bag == null || Fitting.TOOL.active(bag.sockets()) == null) continue;
            enabled = true;
            if (!ItemStack.isEmpty(hand) && (!bag.input(hand) || !slot.accepts(hand))) continue;
            for (short i = 0; i < bag.items().getCapacity(); i++) {
                var item = bag.items().getItemStack(i);
                if (!eligible(bag, i, item) || !slot.releases(item)) continue;
                double score = rating.applyAsDouble(item);
                if (score > 0 && Double.isFinite(score) && (score > best || score == best && condition(item) > condition)) {
                    best = score;
                    condition = condition(item);
                    choice = new Choice(slot, expected, bag, i);
                }
            }
        }
        if (!enabled) return "Fit and enable a Tool Selector in the active pack.";
        if (choice == null) return best > 0 ? "Already holding a suitable tool." : "No suitable unprotected tool matches the fitting.";
        if (press != null && MachinePermissions.registered()) {
            var kind = creature ? MachinePermissions.Kind.ATTACK : MachinePermissions.Kind.BREAK;
            var block = Blocks.type(carry.world(), x, y, z);
            if (block == null) return "";
            var item = choice.bag.items().getItemStack(choice.index);
            for (var side : Direction.ALL) {
                var contact = new MachinePermissions.Contact(carry.world(), carry.player().getUuid(), x,y,z,
                    side, kind, "Stowage_Select_Tool", block, item, "");
                if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return "";
            }
        }
        if (!actor.isValid() || carry.hand().get() != hand || press != null && press.isCancelled()) return "";
        return swap(carry, choice.owner, choice.shell, choice.bag, choice.index);
    }

    // Compare the ordinary attack range supplied by the asset. Do not count ultimates or add combo paths together.
    static double damage(ItemStack stack) {
        var weapon = stack.getItem().getWeapon();
        if (weapon == null) return 0;
        var data = weapon.getBasicDamageBreakdown();
        double highest = 0;
        if (data != null) for (var entry : data.entries()) {
            double damage = ((double)entry.min() + entry.max()) / 2;
            if (Double.isFinite(damage)) highest = Math.max(highest, damage);
        }
        return highest > 0 ? highest : Math.max(1, stack.getItem().getItemLevel());
    }

    private static double condition(ItemStack item) {
        return item.getMaxDurability() > 0 ? item.getDurability() / item.getMaxDurability() : 1;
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
        if (slot.get() != expected || hand.equals(slot.root()) || !slot.operational()
                || !ItemStack.isEmpty(previous) && (!usable(previous) || !bag.input(previous) || !slot.accepts(previous))) {
            return "Select an empty slot or a tool that the pack accepts.";
        }
        if (index < 0 || index >= bag.items().getCapacity()) return "Select a tool in the pack.";
        var chosen = bag.items().getItemStack(index);
        if (!eligible(bag, index, chosen) || !slot.releases(chosen)) return "Check tool condition, protection and filters.";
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
