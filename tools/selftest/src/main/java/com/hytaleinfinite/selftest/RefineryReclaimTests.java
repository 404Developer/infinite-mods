package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import java.util.Objects;

/** Exercise the equipped controller through its registered server interaction. */
record RefineryReclaimTests(SelfTest test) {
    private static final InteractionType ACTION = InteractionType.Ability1;

    private static boolean press(PretendPlayer player, ItemStack controller) {
        var root = HeldToolAssetTests.binding(controller, ACTION);
        if (root == null) return false;
        var actor = player.ref().getReference();
        boolean[] started = {false};
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!actor.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, ACTION, buffer);
                started[0] = manager.tryStartChain(actor, buffer, ACTION, context, root);
            }
        });
        return started[0];
    }

    void run(PretendPlayer player, Runnable next) {
        var plain = new ItemStack(FluidProcessors.TAINTED);
        var normal = new ItemStack(FluidProcessors.REFINERY);
        var root = HeldToolAssetTests.binding(plain, ACTION);
        var bindings = plain.getItem().getInteractions();
        test.expect(normal.getItem().getInteractions().entrySet().stream()
                .allMatch(entry -> Objects.equals(bindings.get(entry.getKey()), entry.getValue())),
            "reclaim keeps the original controller placement and mining controls " + bindings);
        if (!test.expect(root != null && root.toPacket().requireNewClick,
                "the held Tainted Refinery has a deliberate Ability 1 recovery action")) {
            next.run();
            return;
        }
        var actor = player.ref().getReference();
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var items = bar.getInventory();
        var motion = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType());
        var before = new MovementStates(motion.getMovementStates());
        var pose = new MovementStates(before);
        short slot = bar.getActiveSlot();
        var visit = new StorageScreenTests.Visit(player, next);
        var other = new ItemStack("Circuitry_Machine_Frame");
        var charged = ItemEnergy.with(plain, 500_000_000L, 500_000_000L);
        var label = plain.withMetadata("Trial", Codec.STRING, "keep");
        var pair = plain.withQuantity(2);
        // Space real input chains beyond the native ability cooldown.
        int gap = Math.max(20, actor.getStore().getExternalData().getWorld().getTps());
        pose.crouching = false;
        motion.setMovementStates(pose);
        items.setItemStackForSlot(slot, plain, false);
        test.expect(press(player, plain), "invoke the server binding while standing");
        test.later(gap, () -> {
            test.expect(plain.equals(items.getItemStack(slot)), "standing keeps the upgrade");
            pose.crouching = true;
            motion.setMovementStates(pose);
            items.setItemStackForSlot(slot, charged, false);
            test.expect(press(player, plain), "attempt to clean a charged controller");
        });
        test.later(2 * gap, () -> {
            test.expect(charged.equals(items.getItemStack(slot)), "retain every stored energy unit");
            items.setItemStackForSlot(slot, label, false);
            test.expect(press(player, plain), "attempt to clean a labelled controller");
        });
        test.later(3 * gap, () -> {
            test.expect(label.equals(items.getItemStack(slot)), "an uncharged label is still saved state");
            items.setItemStackForSlot(slot, pair, false);
            test.expect(press(player, plain), "attempt to clean two controllers at once");
        });
        test.later(4 * gap, () -> {
            test.expect(pair.equals(items.getItemStack(slot)), "a stack of two remains intact");
            items.setItemStackForSlot(slot, plain, false);
            test.expect(press(player, plain), "queue a clean controller");
            items.setItemStackForSlot(slot, charged, false);
        });
        test.later(5 * gap, () -> {
            test.expect(charged.equals(items.getItemStack(slot)), "a replacement controller never inherits the old action");
            items.setItemStackForSlot(slot, other, false);
            press(player, plain);
        });
        test.later(6 * gap, () -> {
            test.expect(other.equals(items.getItemStack(slot)) && visit.count(FluidProcessors.REFINERY) == 0,
                "replaying the binding on another item never creates a controller");
            items.setItemStackForSlot(slot, plain, false);
            test.expect(press(player, plain), "recover one empty controller");
        });
        test.later(7 * gap, () -> {
            test.expect(normal.equals(items.getItemStack(slot)) && visit.count(FluidProcessors.REFINERY) == 1
                    && visit.count(FluidProcessors.TAINTED) == 0,
                "one clean Tainted Refinery becomes exactly one ordinary Refinery");
            motion.setMovementStates(before);
            visit.finish();
        });
    }
}
