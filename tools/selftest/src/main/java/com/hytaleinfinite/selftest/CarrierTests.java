package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import org.joml.Vector3d;

/** Handheld flight samples, including two races between the attack claim and final capture. */
record CarrierTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar, short slot) {
    void run(Runnable done) {
        flight(false, false, () -> flight(true, false, () -> flight(false, true, () -> flight(true, true, done))));
    }

    private void flight(boolean crouch, boolean stacked, Runnable done) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var hand = bar.getInventory();
        var empty = new ItemStack(MobContainer.ITEM, stacked ? 16 : 1);
        if (stacked) test.expect(empty.isValid() && empty.getItem().getMaxStack() == 16,
            "a player may hold sixteen empty Mob Containers");
        hand.setItemStackForSlot(slot, empty, false);
        var look = TargetUtil.getLook(ref, store);
        // Stay in front of the previous bird's death animation and aim at the body.
        var point = new Vector3d(look.getPosition()).fma(1.35, look.getDirection()).sub(0, .4, 0);
        var animal = NPCPlugin.get().spawnNPC(store, "Bat", null, new Vector3d(point), new Rotation3f());
        test.later(4, () -> {
            if (!test.expect(animal != null && animal.first().isValid(), "spawn a flying creature for a handheld sample")) {
                done.run();
                return;
            }
            var target = animal.first();
            var body = store.getComponent(target, TransformComponent.getComponentType());
            var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
            var before = motion.getMovementStates();
            var stance = new MovementStates(before);
            stance.crouching = crouch;
            motion.setMovementStates(stance);
            body.setPosition(new Vector3d(point));
            var view = TargetUtil.getLook(ref, store);
            var hit = FieldRay.aim(world, ref, view.getPosition(), view.getDirection(), 5);
            test.expect(target.equals(hit.target()), "the server is aiming at the bat before the attack claim");
            var replacement = new ItemStack("Ingredient_Bar_Iron");
            var guard = MachinePermissions.register(c -> {
                if (c.world() == world && c.kind() == MachinePermissions.Kind.ATTACK
                        && MobContainer.ITEM.equals(c.action()) && player.ref().getUuid().equals(c.builder())) {
                    if (crouch) body.setPosition(new Vector3d(point).add(3, 0, 0));
                    else hand.setItemStackForSlot(slot, replacement, false);
                }
                return MachinePermissions.Decision.PASS;
            });
            try {
                test.expect(!MobContainer.capture(world, player.ref()) && target.isValid()
                        && store.getComponent(target, DeathComponent.getComponentType()) == null
                        && (crouch ? body.getPosition().distanceSquared(point) > 1 && empty.equals(hand.getItemStack(slot))
                            : replacement.equals(hand.getItemStack(slot))),
                    crouch ? "moving a bat out of aim cancels its capture" : "losing the container prevents the lethal hit");
            } finally {
                guard.close();
            }
            if (target.isValid()) body.setPosition(new Vector3d(point));
            hand.setItemStackForSlot(slot, empty, false);
            var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            var vacant = new java.util.ArrayList<Short>();
            if (stacked) {
                for (short i = 0; i < inventory.getCapacity(); i++) {
                    if (ItemStack.isEmpty(inventory.getItemStack(i))) vacant.add(i);
                }
                for (var i : vacant) inventory.setItemStackForSlot(i, replacement, false);
                var spare = vacant.getFirst();
                inventory.removeItemStackFromSlot(spare, false);
                var filled = new boolean[1];
                var closer = MachinePermissions.register(c -> {
                    if (c.world() == world && c.kind() == MachinePermissions.Kind.ATTACK && MobContainer.ITEM.equals(c.action())) {
                        filled[0] = inventory.setItemStackForSlot(spare, replacement, false).succeeded();
                    }
                    return MachinePermissions.Decision.PASS;
                });
                try {
                    test.expect(!MobContainer.capture(world, player.ref()) && filled[0] && target.isValid()
                            && store.getComponent(target, DeathComponent.getComponentType()) == null
                            && empty.equals(hand.getItemStack(slot)) && replacement.equals(inventory.getItemStack(spare)),
                        "losing the last free slot in an attack claim preserves the bat and all sixteen containers");
                } finally {
                    closer.close();
                    inventory.removeItemStackFromSlot(spare, false);
                }
            }
            boolean ok = MobContainer.capture(world, player.ref());
            var result = stacked ? inventory.getItemStack(vacant.getFirst()) : hand.getItemStack(slot);
            var specimen = MobContainer.sample(result);
            test.expect(ok && !ItemStack.isEmpty(result) && result.getQuantity() == 1 && (crouch ? specimen != null && "Bat".equals(specimen.role())
                    : MobContainer.INTELLIGENCE.equals(result.getItemId())),
                (crouch ? "crouching preserves a flight imprint" : "ordinary flying capture returns Unholy Intelligence")
                    + " · " + (ItemStack.isEmpty(result) ? "no result" : result.getItemId()));
            if (stacked) {
                test.expect(empty.withQuantity(15).equals(hand.getItemStack(slot)) && MobContainer.sample(hand.getItemStack(slot)) == null,
                    "only one empty container becomes a result and the remaining fifteen have no imprint");
                for (var i : vacant) inventory.removeItemStackFromSlot(i, false);
            }
            motion.setMovementStates(before);
            if (target.isValid()) store.removeEntity(target, RemoveReason.REMOVE);
            test.later(5, done);
        });
    }
}
