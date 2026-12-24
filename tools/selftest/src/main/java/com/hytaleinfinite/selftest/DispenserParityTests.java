package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.builtin.mounts.vehicle.BoatComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** What a dispenser does with the item it is given, in every direction. It stands at -2 and faces +. */
final class DispenserParityTests {
    private static final String DISPENSER = "Signals_Utility_Dispenser";
    private static final String PAD = "Signals_Target_Pad";
    private static final String POWER = "Signals_Constant";
    private static final String STONE = "Rock_Stone";
    private static final String SOIL = "Soil_Dirt_Tilled";
    private static final String ARROW = "Weapon_Arrow_Crude";
    private static final String BOAT = "Vehicle_Wood_Boat";
    private static final String STRIKER = "Circuitry_Igniter";
    private static final int USE = 6;
    private static final int FROM = -2, OUT = -1;
    private static final Direction[] TURNS = {EAST, SOUTH, WEST, NORTH};

    /** Sign has to show at some moment after the first pulse. The other two hold after each pulse. */
    private record Case(String what, ItemStack item, Consumer<Rig> build, Predicate<Rig> sign,
                        Predicate<Rig> after, Predicate<Rig> again) {}

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Case> cases = new ArrayList<>();
    private final Map<Rig, Ref<EntityStore>> birds = new HashMap<>();
    private final Map<Rig, Float> health = new HashMap<>();
    private final Set<Rig> seen = new HashSet<>();
    private final List<Rig> outfitters = new ArrayList<>();

    DispenserParityTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private void gives(String what, String item, int count, Consumer<Rig> build, Predicate<Rig> sign,
                       Predicate<Rig> after, Predicate<Rig> again) {
        cases.add(new Case("a dispenser " + what, new ItemStack(item, count), build, sign, after, again));
    }

    int schedule() {
        Predicate<Rig> spent = rig -> held(rig).equals(List.of(ARROW + " 2")) && items(rig).isEmpty();
        gives("shoots an arrow that hits a Target Pad", ARROW, 3, rig -> rig.aim(3, 0, 0, PAD, WEST),
            rig -> Controls.at(world, rig.pos(3, 0, 0)).strength() > 0, spent, null);
        gives("shoots an arrow that hurts a creature", ARROW, 3, rig -> { lane(rig); chicken(rig); }, this::hurt, spent, null);
        gives("throws a bomb that goes off", "Weapon_Bomb", 2, rig -> { lane(rig); chicken(rig); }, this::hurt,
            rig -> held(rig).equals(List.of("Weapon_Bomb 1")) && items(rig).stream().noneMatch(id -> id.startsWith("Weapon")), null);
        gives("throws a poison flask", "Weapon_Bomb_Potion_Poison", 1, this::lane, null,
            rig -> held(rig).isEmpty() && items(rig).isEmpty(), null);
        gives("keeps its arrow behind a wall", ARROW, 3, rig -> rig.put(OUT, 0, 0, STONE), null,
            rig -> held(rig).equals(List.of(ARROW + " 3")), null);
        gives("pours a bucket of water and takes it back", LiquidMeasure.WATER, 1, this::basin,
            rig -> "Water".equals(liquid(rig, 0)),
            rig -> "Water_Source".equals(liquid(rig, OUT)) && held(rig).equals(List.of(LiquidMeasure.BUCKET + " 1")),
            rig -> !"Water_Source".equals(liquid(rig, OUT)) && held(rig).equals(List.of(LiquidMeasure.WATER + " 1")));
        gives("pours a canister of lava and takes it back", "Infinite_Canister_Lava", 1, this::basin, null,
            rig -> "Lava_Source".equals(liquid(rig, OUT)) && held(rig).equals(List.of("Infinite_Canister 1")),
            rig -> !"Lava_Source".equals(liquid(rig, OUT)) && held(rig).equals(List.of("Infinite_Canister_Lava 1")));
        gives("fertilises the soil under a crop", "Tool_Fertilizer", 1, rig -> {
            rig.put(OUT, -1, 0, SOIL);
            rig.put(OUT, 0, 0, "Plant_Crop_Wheat_Block");
        }, null, rig -> fertile(rig, -1) && worn(rig) == 1, rig -> worn(rig) == 1);
        gives("fertilises the soil in front of it", "Tool_Fertilizer", 1, rig -> rig.put(OUT, 0, 0, SOIL), null,
            rig -> fertile(rig, 0) && worn(rig) == 1, null);
        gives("lights a fire with an igniter", STRIKER, 1, this::lane, rig -> "Fire".equals(liquid(rig, OUT)),
            rig -> worn(rig) == 1, null);
        gives("sets off an explosive barrel with an igniter", STRIKER, 1, rig -> rig.floor(OUT, 0, 0, "Throwable_Explosive_Barrel"),
            rig -> {
                boolean lit = Blocks.state(world, rig.x(OUT, 0), rig.oy, rig.z(OUT, 0)).startsWith("Exploding");
                if (lit) rig.put(OUT, 0, 0, "air");
                return lit;
            }, rig -> worn(rig) == 1, null);
        gives("lights a brazier with an igniter", STRIKER, 1, rig -> {
            rig.floor(OUT, 0, 0, "Furniture_Village_Brazier");
            Blocks.setState(world, rig.x(OUT, 0), rig.oy, rig.z(OUT, 0), "Off");
        }, null, rig -> !"Off".equals(Blocks.state(world, rig.x(OUT, 0), rig.oy, rig.z(OUT, 0))) && worn(rig) == 1,
            rig -> worn(rig) == 1);
        gives("puts a boat on the water", BOAT, 1, rig -> {
            for (int a = OUT; a <= 3; a++) for (int l = -3; l <= 3; l++)
                Fluids.set(world, rig.x(a, l), rig.oy - 1, rig.z(a, l), "Water_Source", 1);
        }, null, rig -> near(rig, BoatComponent.getComponentType()) == 1 && held(rig).isEmpty() && items(rig).isEmpty(), null);
        gives("drops a boat on dry land", BOAT, 1, this::lane, null,
            rig -> near(rig, BoatComponent.getComponentType()) == 0 && items(rig).equals(List.of(BOAT)), null);
        gives("puts a kart on the rail", "Rail_Kart", 1, rig -> {
            for (int a = OUT; a <= 2; a++) {
                rig.put(a, -1, 0, STONE);
                rig.aim(a, 0, 0, "Rail", EAST);
            }
        }, null, rig -> near(rig, MinecartComponent.getComponentType()) == 1 && held(rig).isEmpty() && items(rig).isEmpty(), null);

        var rigs = new ArrayList<List<Rig>>();
        for (int k = 0; k <= cases.size(); k++) {
            var turned = new ArrayList<Rig>();
            for (int n = 0; n < 4; n++) turned.add(new Rig(test, world, x + 4 + n * 8, y + k / 4 * 7, z + 4 + k % 4 * 8, TURNS[n]));
            if (k == cases.size()) outfitters.addAll(turned);
            else rigs.add(turned);
        }
        test.step(4, () -> each(rigs, (c, rig) -> {
            platform(rig);
            c.build.accept(rig);
            load(rig, c.item);
        }));
        test.step(24, () -> each(rigs, (c, rig) -> {
            if (birds.containsKey(rig)) health.put(rig, life(rig));
            rig.put(FROM - 1, 0, 0, POWER);
        }));
        for (int tick = 25; tick < 74; tick++) {
            test.step(tick, () -> each(rigs, (c, rig) -> {
                if (c.sign != null && !seen.contains(rig) && c.sign.test(rig)) seen.add(rig);
            }));
        }
        test.step(74, () -> judge(rigs, true));
        test.step(76, () -> each(rigs, (c, rig) -> { if (c.again != null) rig.put(FROM - 1, 0, 0, "air"); }));
        test.step(90, () -> each(rigs, (c, rig) -> { if (c.again != null) rig.put(FROM - 1, 0, 0, POWER); }));
        test.step(104, () -> {
            judge(rigs, false);
            var store = world.getEntityStore().getStore();
            for (var bird : birds.values()) if (bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
            // Leave no liquid or fire behind for the rest of the run.
            each(rigs, (c, rig) -> {
                for (int a = OUT; a <= 3; a++) for (int l = -3; l <= 3; l++) for (int h = -1; h <= 1; h++)
                    Fluids.set(world, rig.x(a, l), rig.oy + h, rig.z(a, l), null, 0);
            });
        });
        return 105;
    }

    private void judge(List<List<Rig>> rigs, boolean first) {
        for (int k = 0; k < cases.size(); k++) {
            var c = cases.get(k);
            var due = first ? c.after : c.again;
            if (due == null) continue;
            var wrong = new ArrayList<Direction>();
            for (var rig : rigs.get(k)) if (!due.test(rig) || first && c.sign != null && !seen.contains(rig)) wrong.add(rig.front);
            test.expect(wrong.isEmpty(), c.what + (first ? "" : ", second pulse") + (wrong.isEmpty() ? ""
                : " · not facing " + wrong + " · " + picture(rigs.get(k).get(List.of(TURNS).indexOf(wrong.getFirst())))));
        }
    }

    /** The player steps in front of four dispensers in turn, each with a different piece. */
    void use(PretendPlayer visitor, Runnable then) {
        String[] pieces = {"Armor_Iron_Head", "Armor_Iron_Chest", "Armor_Iron_Hands", "Armor_Iron_Legs"};
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var armour = store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        var worn = new ItemStack[armour.getCapacity()];
        for (short i = 0; i < worn.length; i++) {
            worn[i] = armour.getItemStack(i);
            armour.setItemStackForSlot(i, ItemStack.EMPTY, false);
        }
        for (int n = 0; n < 4; n++) {
            var rig = outfitters.get(n);
            platform(rig);
            lane(rig);
            load(rig, new ItemStack(pieces[n], 1));
        }
        var got = new ArrayList<String>();
        for (int n = 0; n < 4; n++) {
            var rig = outfitters.get(n);
            int start = 2 + n * 24;
            test.later(start, () -> {
                var at = rig.middle(OUT, .02, 0);
                visitor.stand(at.x, at.y, at.z);
            });
            test.later(start + 10, () -> rig.put(FROM - 1, 0, 0, POWER));
            test.later(start + 20, () -> got.add(held(rig) + " " + items(rig)));
        }
        test.later(100, () -> {
            var on = new ArrayList<String>();
            for (short i = 0; i < worn.length; i++) {
                var piece = armour.getItemStack(i);
                if (!ItemStack.isEmpty(piece)) on.add(piece.getItemId());
                armour.setItemStackForSlot(i, worn[i] == null ? ItemStack.EMPTY : worn[i], false);
            }
            test.expect(on.size() == 4 && on.containsAll(List.of(pieces)),
                "a dispenser dresses the player in front of it, in every direction · " + on + " left " + got);
            then.run();
        });
    }

    private interface Step { void run(Case c, Rig rig); }

    private void each(List<List<Rig>> rigs, Step step) {
        for (int k = 0; k < rigs.size(); k++) for (var rig : rigs.get(k)) step.run(cases.get(k), rig);
    }

    private void platform(Rig rig) {
        for (int a = -3; a <= 3; a++) for (int l = -3; l <= 3; l++) rig.put(a, -2, l, STONE);
    }

    private void load(Rig rig, ItemStack item) {
        rig.aim(FROM, 0, 0, DISPENSER, EAST);
        for (int i = 0; i < USE; i++) ControlInteraction.adjust(world, rig.pos(FROM, 0, 0), true);
        if (Controls.at(world, rig.pos(FROM, 0, 0)).setting() != USE) test.fail("wrong program at " + rig.where(FROM, 0, 0));
        var port = ItemLookup.find(world, rig.x(FROM, 0), rig.oy, rig.z(FROM, 0), null);
        if (port == null || port.insert(item, false) != item.getQuantity()) test.fail("could not load " + item.getItemId());
    }

    /** A closed channel one block wide, from the outlet to a wall at 3. */
    private void lane(Rig rig) {
        for (int a = OUT; a <= 3; a++) {
            rig.put(a, -1, 0, STONE);
            rig.put(a, 0, 1, STONE);
            rig.put(a, 0, -1, STONE);
        }
        rig.put(3, 0, 0, STONE);
    }

    /** The game's water runs to the nearest drop within four blocks, and looks for it straight through the dispenser. */
    private void basin(Rig rig) {
        lane(rig);
        for (int a = OUT - 2; a < OUT; a++) rig.put(a, -1, 0, STONE);
        rig.put(OUT - 3, 0, 0, STONE);
    }

    private void chicken(Rig rig) {
        var config = world.getWorldConfig();
        boolean spawning = config.isSpawningNPC();
        config.setSpawningNPC(true);
        try {
            var bird = NPCPlugin.get().spawnNPC(world.getEntityStore().getStore(), "Chicken", null, rig.middle(1, .02, 0), new Rotation3f());
            if (bird == null) test.fail("no chicken in the rig at " + rig.where(1, 0, 0));
            else {
                // On a slow server it would walk out of the line of fire.
                bird.first().getStore().ensureComponent(bird.first(), Frozen.getComponentType());
                birds.put(rig, bird.first());
            }
        } finally {
            config.setSpawningNPC(spawning);
        }
    }

    private float life(Rig rig) {
        var bird = birds.get(rig);
        if (bird == null || !bird.isValid()) return 0;
        var stats = bird.getStore().getComponent(bird, EntityStatMap.getComponentType());
        return stats == null ? 0 : stats.get(DefaultEntityStatTypes.getHealth()).get();
    }

    private boolean hurt(Rig rig) { return life(rig) < health.getOrDefault(rig, 0f); }

    private String liquid(Rig rig, int a) {
        var fluid = Fluids.fluid(world, rig.x(a, 0), rig.oy, rig.z(a, 0));
        return fluid == null ? "" : fluid.getId();
    }

    private boolean fertile(Rig rig, int h) {
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, rig.x(OUT, 0), rig.oy + h, rig.z(OUT, 0));
        return soil != null && soil.isFertilized();
    }

    private List<ItemStack> stock(Rig rig) {
        var device = Controls.at(world, rig.pos(FROM, 0, 0));
        return device == null ? List.of() : device.contents();
    }

    private List<String> held(Rig rig) {
        return stock(rig).stream().map(s -> s.getItemId() + " " + s.getQuantity()).toList();
    }

    /** Uses taken off the one tool inside. */
    private double worn(Rig rig) {
        var stock = stock(rig);
        return stock.size() != 1 ? -1 : stock.getFirst().getMaxDurability() - stock.getFirst().getDurability();
    }

    private int near(Rig rig, ComponentType<EntityStore, ?> kind) {
        int[] count = {0};
        var centre = rig.middle(0, 0, 0);
        world.getEntityStore().getStore().forEachChunk(kind, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var at = chunk.getComponent(i, TransformComponent.getComponentType());
                if (at != null && at.getPosition().distance(centre) < 3.6) count[0]++;
            }
        });
        return count[0];
    }

    private List<String> items(Rig rig) {
        var low = new Vector3d(rig.ox - 4, rig.oy - 2, rig.oz - 4);
        var found = new ArrayList<String>();
        for (var ref : DroppedItems.within(world, low, new Vector3d(low).add(8, 6, 8))) {
            var stack = ref.getStore().getComponent(ref, ItemComponent.getComponentType()).getItemStack();
            if (!ItemStack.isEmpty(stack)) found.add(stack.getItemId());
        }
        return found;
    }

    private String picture(Rig rig) {
        var row = new ArrayList<String>();
        for (int a = FROM; a < 4; a++) {
            String wet = liquid(rig, a);
            row.add(Blocks.type(world, rig.x(a, 0), rig.oy, rig.z(a, 0)).getId() + (wet.isEmpty() ? "" : "/" + wet));
        }
        return row + " holds " + held(rig) + " worn " + worn(rig) + " items " + items(rig)
            + (birds.containsKey(rig) ? " bird " + life(rig) + " of " + health.get(rig) : "")
            + " · " + Inspector.inspect(world, rig.x(FROM, 0), rig.oy, rig.z(FROM, 0));
    }
}
