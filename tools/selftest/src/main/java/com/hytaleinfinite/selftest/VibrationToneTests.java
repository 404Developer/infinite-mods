package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/**
 * Four copies of a rig listen to one spot from four sides. In each, a comparator reads what the plain sensor
 * heard, and two more sensors are tuned to a single kind of event by the signal aimed at them.
 */
final class VibrationToneTests {
    private static final String SENSOR = "Signals_Vibration_Sensor", COMPARATOR = "Signals_Comparator", WIRE = "Signals_Wire",
        STONE = "Rock_Stone", LEVER = "Signals_Lever", CHEST = "Furniture_Crude_Chest_Small";
    private static final int PLACED = 13, BROKEN = 12;
    // Out of earshot, travel, the pulse and the pause after it.
    private static final int GAP = 80;

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Rig> rigs = new ArrayList<>();
    private int at = 60;

    /** The spot is in the middle of the yard. */
    VibrationToneTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x + 16;
        this.y = y;
        this.z = z + 16;
        for (var front : List.of(EAST, SOUTH, WEST, NORTH)) {
            rigs.add(new Rig(test, world, this.x + 3 * front.dx, y, this.z + 3 * front.dz, front));
        }
    }

    void use(PretendPlayer visitor, Runnable then) {
        for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k++) test.place(x + i, y - 1, z + k, STONE, UP);
        test.place(x - 13, y - 1, z - 13, STONE, UP);
        visitor.stand(x - 12.5, y, z - 12.5);
        for (var rig : rigs) {
            rig.floor(0, 0, 0, SENSOR);
            rig.put(1, -1, 0, STONE);
            rig.aim(1, 0, 0, COMPARATOR, EAST);
            tuned(rig, 2, PLACED);
            tuned(rig, -2, BROKEN);
        }
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var spot = new Vector3i(x, y, z);
        hear(PLACED, "placing a block", () ->
            test.expect(visitor.place(new ItemStack(STONE), spot, RotationTuple.NONE), "place a block to listen to"));
        hear(BROKEN, "breaking a block", () -> {
            store.invoke(ref, new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(spot), Blocks.type(world, x, y, z)));
            test.place(x, y, z, "air", UP);
        });
        hear(2, "dropping an item", () -> DroppedItems.drop(world, x + .5, y + 2, z + .5, new ItemStack("Ingredient_Stick")));
        // A lever placed on it would push it aside, and that is a sound too.
        test.later(at - GAP / 2, () -> {
            for (var drop : DroppedItems.within(world, new Vector3d(x - 2, y - 1, z - 2), new Vector3d(x + 3, y + 3, z + 3))) {
                store.removeEntity(drop, RemoveReason.REMOVE);
            }
        });
        hear(10, "switching a lever on", () -> press(visitor, LEVER, true));
        hear(9, "switching a lever off", () -> press(visitor, LEVER, false));
        hear(10, "opening a chest", () -> press(visitor, CHEST, true));
        hear(7, "hurting a creature", () -> hurt(1));
        hear(15, "a creature's death", () -> hurt(1000));
        // The first jump is too long to be a step.
        test.later(at - 6, () -> visitor.stand(x + .5, y, z - 1));
        hear(1, "walking", () -> visitor.stand(x + .5, y, z - .3));
        test.later(at, () -> {
            visitor.stand(x - 12.5, y, z - 12.5);
            for (var rig : rigs) for (int l = -2; l <= 2; l += 2) rig.put(0, 0, l, "air");
            then.run();
        });
    }

    /** A comparator passes a strength on as it is, so the length of the wire sets it. */
    private void tuned(Rig rig, int l, int tone) {
        rig.floor(0, 0, l, SENSOR);
        rig.put(1, -1, l, STONE);
        rig.aim(1, 0, l, COMPARATOR, WEST);
        int far = 18 - tone;
        for (int a = 2; a < far; a++) rig.floor(a, 0, l, WIRE);
        rig.floor(far, 0, l, "Signals_Constant");
    }

    private void press(PretendPlayer visitor, String id, boolean first) {
        if (first) test.place(x, y, z, id, UP);
        if (id.equals(LEVER)) test.expect(LeverInteraction.use(world, x, y, z), "throw the lever");
        var ref = visitor.ref().getReference();
        ref.getStore().invoke(ref, new UseBlockEvent.Post(world.getChunkStore(), InteractionType.Use, null, new Vector3i(x, y, z),
            Blocks.type(world, x, y, z)));
    }

    private void hurt(int amount) {
        test.place(x, y, z, "air", UP);
        var store = world.getEntityStore().getStore();
        var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .01, z + .5), new Rotation3f());
        if (!test.expect(bird != null, "a creature to listen to")) return;
        DamageSystems.executeDamage(bird.first(), store,
            new Damage(Damage.NULL_SOURCE, DamageCause.getAssetMap().getAsset("Physical"), amount));
        // Its next steps must not reach the sensors once they listen again.
        test.later(GAP / 2, () -> { if (bird.first().isValid()) store.removeEntity(bird.first(), RemoveReason.REMOVE); });
    }

    private void hear(int tone, String event, Runnable act) {
        test.later(at, () -> {
            for (var rig : rigs) test.expect(rig.level(0, 0, 0) + rig.level(0, 0, 2) + rig.level(0, 0, -2) == 0, "quiet before " + event);
            act.run();
        });
        test.later(at + 25, () -> {
            for (var rig : rigs) {
                var lines = Inspector.inspect(world, rig.x(0, 0), y, rig.z(0, 0));
                test.expect(rig.level(0, 0, 0) > 0 && rig.level(1, 0, 0) == tone, "a comparator reads " + tone + " after " + event
                    + ", read " + rig.level(1, 0, 0) + " with " + rig.level(0, 0, 0) + " from the sensor · " + lines + " · " + rig.where(0, 0, 0));
                test.expect(lines.stream().anyMatch(line -> line.startsWith("Heard " + tone + " ·")), "inspection names " + event + " · " + lines);
                test.expect(rig.level(0, 0, 2) > 0 == (tone == PLACED), "a sensor tuned to 13 after " + event + " gave " + rig.level(0, 0, 2));
                test.expect(rig.level(0, 0, -2) > 0 == (tone == BROKEN), "a sensor tuned to 12 after " + event + " gave " + rig.level(0, 0, -2));
            }
        });
        at += GAP;
    }
}
