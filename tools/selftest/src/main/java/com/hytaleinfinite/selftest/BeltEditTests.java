package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Check the preview sent to a builder before and after a route changes in the world. */
record BeltEditTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String CLEAR = "Kinetic_Belt_Route";
    private static final String STOP = "Kinetic_Belt_Blocked";

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte) 0, ref, store);
        bar.getInventory().setItemStackForSlot((short) 0, new ItemStack(BeltBuilder.ITEM, 3));
        for (int i = 0; i <= 5; i++) {
            test.place(x, y, z + i, i == 0 || i == 5 ? SHAFT : "air", Direction.EAST);
        }
        player.stand(x + 4.5, y, z + 5.5);
        var eye = BlockHit.eye(store, ref);
        store.getComponent(ref, HeadRotation.getComponentType()).setRotation(
            Rotation3f.lookAt(eye, new Vector3d(x + .5, y + .5, z + 5.5)));
        player.forgetParticles();
        test.expect(BeltBuilder.click(world, player.ref(), false, new Vector3i(x, y, z), key -> {})
            == BeltBuilder.Click.CHOSEN, "choose the first preview shaft");
        test.later(8, () -> {
            test.expect(markers(player, CLEAR) == 5 && markers(player, STOP) == 0, "green route reaches the other shaft");
            test.place(x, y, z + 2, "Rock_Stone", Direction.UP);
        });
        test.later(16, () -> {
            test.expect(markers(player, STOP) == 5 && markers(player, CLEAR) == 0, "a new obstruction redraws the path in red");
            test.place(x, y, z + 2, "air", Direction.UP);
        });
        test.later(24, () -> {
            test.expect(markers(player, CLEAR) == 5 && markers(player, STOP) == 0, "clearing the path restores the valid route");
            BeltBuilder.click(world, player.ref(), true, new Vector3i(x, y, z), key -> {});
        });
        test.later(30, () -> {
            test.expect(markers(player, CLEAR) == 0 && markers(player, STOP) == 0, "cancelling removes all the route markers");
            then.run();
        });
    }

    private static long markers(PretendPlayer player, String effect) {
        return player.particlesLeft().stream().filter(p -> p.startsWith(effect + " ")).count();
    }
}
