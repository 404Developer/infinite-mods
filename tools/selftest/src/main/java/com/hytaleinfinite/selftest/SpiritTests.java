package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mixing.EmberCage;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

record SpiritTests(SelfTest test, World world, PretendPlayer visitor) {
    void aim(String role, boolean wall) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var eye = BlockHit.eye(store, ref);
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        short slot = hotbar.getActiveSlot();
        var cage = new ItemStack(EmberCage.ID);
        bar.setItemStackForSlot(slot, cage, false);
        var click = HeldToolAssetTests.binding(cage, InteractionType.Primary);
        test.expect(click != null && Interaction.getAssetMap().getAsset(click.getInteractionIds()[0]) instanceof WorkshopUse,
            "cage left-click uses server sight");
        var look = new Vector3d(store.getComponent(ref, HeadRotation.getComponentType()).getDirection()).normalize();
        var barrier = new Vector3d(eye).fma(1.5, look).floor();
        var position = new Vector3d(eye).fma(3, look).sub(0, .33, 0);
        var spawn = NPCPlugin.get().spawnNPC(store, role, null, position, new Rotation3f());
        if (!test.expect(spawn != null && spawn.first().isValid(), "spawn for cage · " + role)) return;
        var npc = spawn.first();
        if (wall) test.place((int) barrier.x, (int) barrier.y, (int) barrier.z, "Rock_Stone", UP);
        test.later(3, () -> {
            boolean used = WorkshopUse.primary(world, visitor.ref());
            boolean capture = !wall && "Spirit_Ember".equals(role);
            var expected = capture ? new ItemStack("Kinetic_Burner") : cage;
            test.expect(used == capture && npc.isValid() != capture && expected.equals(bar.getItemStack(slot)),
                "only a visible ember spirit fills one cage · " + role + " wall=" + wall + " result=" + bar.getItemStack(slot));
            if (npc.isValid()) store.removeEntity(npc, RemoveReason.REMOVE);
            if (wall) Blocks.place(world, (int) barrier.x, (int) barrier.y, (int) barrier.z, "air", UP);
        });
    }
}
