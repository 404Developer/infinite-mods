package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.attitude.Attitude;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.hypixel.hytale.server.npc.role.support.WorldSupport;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.workshop.CardboardSuit;
import com.hytaleinfinite.kinetic.workshop.DivingSuit;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import org.joml.Vector3d;

record CardboardTests(SelfTest test, World world, int x, int y, int z) {
    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var oldState = movement.getMovementStates();
        var crouch = new MovementStates();
        crouch.crouching = true;
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        var old = new ItemStack[armor.getCapacity()];
        for (short i = 0; i < old.length; i++) old[i] = armor.getItemStack(i);
        armor.setItemStackForSlot(Headgear.HEAD, new ItemStack(CardboardSuit.HELMET), false);
        armor.setItemStackForSlot(Backtank.CHEST, new ItemStack(CardboardSuit.CHEST), false);
        armor.setItemStackForSlot(DivingSuit.LEGS, new ItemStack(CardboardSuit.BOOTS), false);
        var gloves = new ItemStack(CardboardSuit.GLOVES);
        armor.setItemStackForSlot(DivingSuit.HANDS, gloves.withDurability(0), false);
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        var initial = new Box(bounds.getBoundingBox());
        var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
        int id = EntityEffect.getAssetMap().getIndex(CardboardSuit.EFFECT);
        test.expect(id >= 0 && EntityEffect.getAssetMap().getAsset(id).getModelOverride() != null,
            "the disguise has a parcel model");
        Blocks.place(world, x, y - 1, z, "Rock_Stone", Direction.UP);
        visitor.stand(x + .5, y + .01, z + 7.5);
        movement.setMovementStates(crouch);
        var result = NPCPlugin.get().spawnNPC(store, "Wolf_Black", null,
            new Vector3d(x + .5, y + .01, z + .5), new Rotation3f());
        var npc = result == null ? null : result.first();
        int pause = Math.max(8, world.getTps() / 3 + 2);
        test.later(pause, () -> {
            test.expect(!effects.getActiveEffects().containsKey(id) && bounds.getBoundingBox().height() > 1,
                "a broken piece leaves the crouching player visible");
            armor.setItemStackForSlot(DivingSuit.HANDS, gloves, false);
            if (test.expect(npc != null && npc.isValid(), "spawn a wolf watching the wearer")) {
                var senses = store.getComponent(npc, WorldSupport.getComponentType());
                senses.overrideAttitude(ref, Attitude.HOSTILE, 5);
                var marks = store.getComponent(npc, MarkedEntitySupport.getComponentType());
                for (int i = 0; i < marks.getMarkedEntitySlotCount(); i++) {
                    if ("LockedTarget".equals(marks.getSlotName(i))) marks.setMarkedEntity(i, ref);
                }
            }
        });
        test.later(pause * 2, () -> {
            test.expect(effects.getActiveEffects().containsKey(id) && bounds.getBoundingBox().height() <= .7,
                "crouching in four intact pieces activates the disguise and a parcel-sized hitbox · " + bounds.getBoundingBox().height());
            if (npc != null && npc.isValid()) {
                var senses = store.getComponent(npc, WorldSupport.getComponentType());
                var marks = store.getComponent(npc, MarkedEntitySupport.getComponentType());
                boolean released = true;
                for (int i = 0; i < marks.getMarkedEntitySlotCount(); i++) {
                    if ("LockedTarget".equals(marks.getSlotName(i)) && ref.equals(marks.getMarkedEntityRef(i))) released = false;
                }
                test.expect(released && senses.getOverriddenAttitude(ref) == Attitude.IGNORE, "a nearby wolf loses its hostile target");
            }
            movement.setMovementStates(new MovementStates());
        });
        test.later(pause * 3, () -> {
            test.expect(!effects.getActiveEffects().containsKey(id) && bounds.getBoundingBox().min.equals(initial.min)
                && bounds.getBoundingBox().max.equals(initial.max), "standing restores both appearance and hitbox");
        });
        test.later(pause * 2 + world.getTps() + 6, () -> {
            if (npc != null && npc.isValid()) {
                var senses = store.getComponent(npc, WorldSupport.getComponentType());
                test.expect(senses.getOverriddenAttitude(ref) != Attitude.IGNORE, "the wolf's temporary inattention expires");
                store.removeEntity(npc, RemoveReason.REMOVE);
            }
            Blocks.place(world, x, y - 1, z, "air", Direction.UP);
            for (short i = 0; i < old.length; i++) {
                if (ItemStack.isEmpty(old[i])) armor.removeItemStackFromSlot(i, false);
                else armor.setItemStackForSlot(i, old[i], false);
            }
            visitor.stand(before.x, before.y, before.z);
            movement.setMovementStates(oldState);
            new GripTests(test, world, x, y, z).use(visitor, then);
        });
    }
}
