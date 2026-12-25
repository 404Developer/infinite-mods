package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** A Vibration Sensor beside a falling item, with and without a stall of the whole world, and beside a teleported player. */
final class SlowTickTests {
    private static final String SENSOR = "Signals_Vibration_Sensor", STONE = "Rock_Stone";
    private static final int WATCH = 70;

    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    SlowTickTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x + 16;
        this.y = y;
        this.z = z + 16;
    }

    void use(PretendPlayer visitor, Runnable then) {
        for (int i = -5; i <= 5; i++) for (int k = -2; k <= 2; k++)
            if (Blocks.isClear(Blocks.type(world, x + i, y - 1, z + k))) test.place(x + i, y - 1, z + k, STONE, UP);
        test.place(x, y, z, SENSOR, UP);
        test.place(x, y - 1, z - 14, STONE, UP);
        visitor.stand(x + .5, y, z - 13.5);
        test.later(40, () -> drop(11, 0, "an item that falls", () -> drop(11, 1500, "an item that falls through a stall", () ->
            drop(6, 1500, "one that was near before the stall", () -> appear(() -> teleport(visitor, -5, () -> teleport(visitor, -3, () -> {
                test.place(x, y, z, "air", UP);
                visitor.stand(x + .5, y, z - 13.5);
                then.run();
            })))))));
    }

    /** Whether the sensor sends anything within the next few seconds. */
    private void watch(int left, boolean heard, java.util.function.Consumer<Boolean> then) {
        boolean now = heard || com.hytaleinfinite.signals.SignalNetwork.of(world).strength(x, y, z) > 0;
        if (left == 0) then.accept(now);
        else test.later(1, () -> watch(left - 1, now, then));
    }

    private void drop(int height, int stall, String what, Runnable then) {
        DroppedItems.drop(world, x + 1.5, y + height, z + .5, new ItemStack("Ingredient_Stick"));
        if (stall > 0) test.later(5, () -> {
            try {
                Thread.sleep(stall);
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
            }
        });
        watch(WATCH, false, heard -> {
            test.expect(heard, "a sensor hears " + what);
            clear();
            test.later(60, then);
        });
    }

    /** It lies still from the start. */
    private void appear(Runnable then) {
        DroppedItems.drop(world, x + 1.5, y + .01, z + .5, new ItemStack("Ingredient_Stick"));
        watch(WATCH, false, heard -> {
            test.expect(!heard, "a sensor doesn't hear an item that only appears");
            clear();
            test.later(60, then);
        });
    }

    private void clear() {
        for (var drop : DroppedItems.within(world, new Vector3d(x - 4, y - 14, z - 4), new Vector3d(x + 5, y + 14, z + 5)))
            drop.getStore().removeEntity(drop, RemoveReason.REMOVE);
    }

    /** By the game's own way, to a place in earshot and then on to one a few blocks from there. */
    private void teleport(PretendPlayer visitor, int side, Runnable then) {
        visitor.jump(x + side + .5, y, z + .5);
        watch(WATCH, false, heard -> {
            var body = visitor.ref().getReference();
            test.expect(!heard, "a sensor doesn't take a teleport for a step, " + side);
            test.expect(body.getStore().getComponent(body, TransformComponent.getComponentType()).getPosition().distance(x + side + .5, y, z + .5) < .1,
                "the game teleported the visitor");
            visitor.stand(x + side + .5, y, z + 1.2);
            watch(WATCH, false, step -> {
                test.expect(step, "but it hears the next step");
                test.later(40, then);
            });
        });
    }
}
