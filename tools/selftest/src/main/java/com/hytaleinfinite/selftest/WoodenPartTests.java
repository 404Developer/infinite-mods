package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.component.query.Query;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** The wooden button and plate beside the ordinary ones. */
final class WoodenPartTests {
    private static final String BUTTON = "Signals_Button", WOODEN_BUTTON = "Signals_Wooden_Button",
        PLATE = "Signals_Pressure_Plate", WOODEN_PLATE = "Signals_Wooden_Pressure_Plate",
        STONE = "Rock_Stone", ARROW = "Weapon_Arrow_Crude";
    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, y, z;
    private final List<Rig> wooden, plain, plates;

    WoodenPartTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
        wooden = rigs(4);
        plain = rigs(12);
        plates = rigs(20);
    }

    private List<Rig> rigs(int row) {
        var rigs = new ArrayList<Rig>();
        for (var front : List.of(EAST, SOUTH, WEST, NORTH)) rigs.add(new Rig(test, world, x + 4 + rigs.size() * 8, y, z + row, front));
        return rigs;
    }

    int schedule() {
        test.step(20, () -> {
            for (var rig : wooden) lane(rig, WOODEN_BUTTON);
            for (var rig : plain) lane(rig, BUTTON);
            for (var rig : plates) {
                rig.floor(0, 0, 2, PLATE);
                rig.floor(0, 0, 0, WOODEN_PLATE);
                rig.floor(0, 0, -2, WOODEN_PLATE);
            }
        });
        test.step(30, () -> {
            for (var rig : wooden) rig.use(0, 0, 0);
            for (var rig : plain) rig.use(0, 0, 0);
        });
        count(30, wooden, 0, 30, "a wooden button stays down for one and a half seconds");
        count(30, plain, 0, 20, "the ordinary button stays down for one second");
        test.step(35, () -> test.expect(lines(wooden.getFirst(), 0).stream().anyMatch(line -> line.contains("1.5 s")),
            "inspection gives the wooden button's time · " + lines(wooden.getFirst(), 0)));

        // A dispenser two blocks away shoots at each. Whatever the arrow does then, only the wooden one can move.
        test.step(90, () -> {
            for (var rig : wooden) rig.put(-3, 0, 0, "Signals_Constant");
            for (var rig : plain) rig.put(-3, 0, 0, "Signals_Constant");
        });
        int[] hit = new int[4];
        for (int t = 91; t < 130; t++) {
            test.step(t, () -> { for (int i = 0; i < 4; i++) if (wooden.get(i).level(0, 0, 0) > 0) hit[i]++; });
        }
        test.step(130, () -> {
            for (int i = 0; i < 4; i++) {
                var rig = wooden.get(i);
                test.expect(hit[i] > 0, "an arrow presses a wooden button · " + arrows(rig).size() + " arrows near it · " + rig.where(0, 0, 0));
            }
            test.log("arrows left near the wooden buttons · " + wooden.stream().map(rig -> arrows(rig).size()).toList());
        });
        count(90, plain, 0, 0, "an arrow leaves the ordinary button alone");
        test.step(170, () -> {
            for (var rig : wooden) clear(rig);
            for (var rig : plain) clear(rig);
        });
        // One that stays in it keeps it down.
        test.step(225, () -> {
            for (var rig : wooden) {
                test.expect(rig.level(0, 0, 0) == 0, "a wooden button is up again once no arrow is in it · " + rig.where(0, 0, 0));
                // Local east points from the dispenser to the wall behind the button.
                arrow(rig, .5 - 3 / 32.0, .5, 0);
            }
            for (var rig : plain) arrow(rig, .5 - 3 / 32.0, .5, 0);
        });
        test.step(300, () -> {
            for (var rig : wooden) test.expect(rig.level(0, 0, 0) == 15, "an arrow stuck in a wooden button keeps it down · " + rig.where(0, 0, 0));
            for (var rig : plain) test.expect(rig.level(0, 0, 0) == 0, "an arrow stuck in the ordinary button does nothing · " + rig.where(0, 0, 0));
            for (var rig : wooden) clear(rig);
            for (var rig : plain) clear(rig);
        });
        test.step(360, () -> {
            for (var rig : wooden) test.expect(rig.level(0, 0, 0) == 0, "taking the arrow out releases the button · " + rig.where(0, 0, 0));
        });

        // Items press the wooden plate only, and so does an arrow.
        test.step(40, () -> {
            for (var rig : plates) {
                expect(rig, 0, 0, 0, "before anything lies on them");
                for (int l : new int[]{0, 2}) drop(rig, l);
            }
        });
        test.step(60, () -> { for (var rig : plates) expect(rig, 0, 15, 0, "with a stick on the first two"); });
        test.step(61, () -> { for (var rig : plates) for (var item : items(rig)) item.getStore().removeEntity(item, RemoveReason.REMOVE); });
        test.step(100, () -> {
            for (var rig : plates) {
                expect(rig, 0, 0, 0, "a second after the sticks are gone");
                arrow(rig, 0, 4 / 32.0, -2);
                arrow(rig, 0, 4 / 32.0, 2);
            }
        });
        test.step(120, () -> { for (var rig : plates) expect(rig, 0, 0, 15, "with an arrow in the first and the last"); });
        test.step(121, () -> { for (var rig : plates) clear(rig); });
        test.step(165, () -> { for (var rig : plates) expect(rig, 0, 0, 0, "a second after the arrows are gone"); });
        return 365;
    }

    /** A dispenser at -2 aimed at the button on the near face of the wall at 1. */
    private void lane(Rig rig, String button) {
        rig.put(1, 0, 0, STONE);
        rig.put(0, 0, 0, button, WEST);
        rig.aim(-2, 0, 0, "Signals_Utility_Dispenser", EAST);
        for (int i = 0; i < 6; i++) ControlInteraction.adjust(world, rig.pos(-2, 0, 0), true);
        var port = ItemLookup.find(world, rig.x(-2, 0), rig.oy, rig.z(-2, 0), null);
        if (port == null || port.insert(new ItemStack(ARROW), false) != 1) test.fail("could not load an arrow at " + rig.where(-2, 0, 0));
    }

    private List<String> lines(Rig rig, int l) { return Inspector.inspect(world, rig.x(0, l), y, rig.z(0, l)); }

    private void expect(Rig rig, int plain, int first, int second, String when) {
        int a = rig.level(0, 0, 2), b = rig.level(0, 0, 0), c = rig.level(0, 0, -2);
        test.expect(a == plain && b == first && c == second, "an ordinary and two wooden plates give " + plain + ", " + first + " and " + second
            + " " + when + ", read " + a + ", " + b + " and " + c + " · " + rig.where(0, 0, 0));
    }

    /** Whole signal steps for which the part gives a signal, over the two seconds after it is used. */
    private void count(int from, List<Rig> rigs, int l, int steps, String what) {
        int[] high = new int[rigs.size()];
        long[] last = {-1};
        for (int t = from + 1; t <= from + 59; t++) {
            test.step(t, () -> {
                long now = signals.stepCount();
                if (now == last[0]) return;
                last[0] = now;
                for (int i = 0; i < rigs.size(); i++) if (rigs.get(i).level(0, 0, l) > 0) high[i]++;
            });
        }
        test.step(from + 60, () -> {
            for (int i = 0; i < rigs.size(); i++) {
                test.expect(high[i] == steps, what + ", " + steps + " steps, counted " + high[i] + " · " + rigs.get(i).where(0, 0, l));
            }
        });
    }

    private void drop(Rig rig, int l) {
        DroppedItems.drop(world, rig.x(0, l) + .5, y + .3, rig.z(0, l) + .5, new ItemStack("Ingredient_Stick"));
    }

    private List<Ref<EntityStore>> items(Rig rig) {
        return DroppedItems.within(world, new Vector3d(rig.ox - 3, y - 1, rig.oz - 3), new Vector3d(rig.ox + 4, y + 2, rig.oz + 4));
    }

    /** An arrow at rest, `ahead` of the middle of the cell and `up` from its floor. */
    private void arrow(Rig rig, double ahead, double up, int l) {
        var entity = EntityStore.REGISTRY.newHolder();
        double r = 1.0 / 32;
        var at = new Vector3d(rig.x(0, l) + .5 + ahead * rig.front.dx, y + up, rig.z(0, l) + .5 + ahead * rig.front.dz);
        entity.addComponent(Projectile.getComponentType(), Projectile.INSTANCE);
        entity.addComponent(TransformComponent.getComponentType(), new TransformComponent(at, Rotation3f.ZERO));
        entity.addComponent(BoundingBox.getComponentType(), new BoundingBox(new Box(-r, -r, -r, r, r, r)));
        entity.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        world.getEntityStore().getStore().addEntity(entity, AddReason.SPAWN);
    }

    private List<Ref<EntityStore>> arrows(Rig rig) {
        var found = new ArrayList<Ref<EntityStore>>();
        var middle = rig.middle(0, .5, 0);
        world.getEntityStore().getStore().forEachChunk(Query.and(TransformComponent.getComponentType(),
            Query.or(Projectile.getComponentType(), ProjectileComponent.getComponentType())), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (chunk.getComponent(i, TransformComponent.getComponentType()).getPosition().distance(middle) < 3.6) found.add(chunk.getReferenceTo(i));
            }
        });
        return found;
    }

    private void clear(Rig rig) {
        for (var ref : arrows(rig)) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        for (var ref : items(rig)) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
    }
}
