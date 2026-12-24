package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.FlyMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.augmentation.Implant.*;

/** Check server-side effects on a real wearer, including combinations outside the fitting screen. */
record ImplantAbilityTests(SelfTest test, World world, Vector3i desk, PretendPlayer user, Visit visit) {
    private void toggle(Implant design) {
        Augmentations.operate(world, desk.x, desk.y, desk.z, user.ref(), design, Augmentations.Operation.SWITCH);
    }

    void run(float speed, Runnable done) {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        var health = stats.get(DefaultEntityStatTypes.getHealth());
        var oxygen = stats.get(DefaultEntityStatTypes.getOxygen());
        var manager = store.getComponent(ref, MovementManager.getComponentType());
        var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        var pilot = store.getComponent(ref, Player.getComponentType());
        var previous = new MovementStates(movement.getMovementStates());
        var origin = new Vector3d(body.getPosition());
        var rotation = new Rotation3f(body.getRotation());
        double fall = pilot.getCurrentFallDistance();
        float hp = health.get(), air = oxygen.get();
        int rate = Math.max(1, world.getTps());
        // A platform just above the nearby rigs gives the item a clear path.
        for (int i = 1; i <= 9; i++) test.place(desk.x, desk.y + 2, desk.z - i, "Rock_Stone", Direction.UP);
        user.stand(desk.x + .5, desk.y + 3.01, desk.z + .5);
        movement.setMovementStates(new MovementStates());
        user.pushes().clear();
        var item = DroppedItems.spawn(world, new Vector3d(desk.x + .5, desk.y + 3.2, desk.z - 7),
            new Vector3d(), new ItemStack("Ingredient_Bar_Iron"));
        for (int dx : new int[]{7, 9}) test.place(desk.x + dx, desk.y + 2, desk.z - 7, "Rock_Stone", Direction.UP);
        var corner = DroppedItems.spawn(world, new Vector3d(desk.x + 7.5, desk.y + 3.2, desk.z - 6.5),
            new Vector3d(), new ItemStack("Ingredient_Bar_Copper"));
        var outside = DroppedItems.spawn(world, new Vector3d(desk.x + 9.5, desk.y + 3.2, desk.z - 6.5),
            new Vector3d(), new ItemStack("Ingredient_Bar_Gold"));
        for (var implant : List.of(SURGE, NIGHT, FLIGHT, GRAVITY, BOOST, PRECISE, PULL)) toggle(implant);
        pilot.setCurrentFallDistance(9);
        stats.setStatValue(DefaultEntityStatTypes.getOxygen(), 1);
        checkTools();
        // Observe the pull as it happens. On slow frames native pickup can consume
        // the entity before the separate meal cooldown check two seconds later.
        test.when(() -> item != null && item.isValid()
                && store.getComponent(item, TransformComponent.getComponentType()).getPosition().z > desk.z - 6.7,
            2 * rate + 3, () -> {
                double z = item == null || !item.isValid() ? Double.NaN
                    : store.getComponent(item, TransformComponent.getComponentType()).getPosition().z;
                test.expect(z > desk.z - 6.7, "Attractor draws a loose item from beyond seven blocks · " + z);
                if (item != null && item.isValid()) store.removeEntity(item, RemoveReason.REMOVE);
            });
        test.later(6, () -> {
            visit.give(0, new ItemStack("Food_Bread").withMetadata("OwnerNote", Codec.STRING, "Keep"));
            visit.give(1, new ItemStack("Food_Fish_Grilled"));
            visit.give(2, new ItemStack("Food_Pie_Apple"));
            visit.give(3, new ItemStack("Food_Salad_Mushroom", 2));
            visit.give(4, new ItemStack("Plant_Fruit_Mango"));
            stats.setStatValue(DefaultEntityStatTypes.getHealth(), health.getMax() - 23);
            toggle(FEED);
        });
        test.later(rate + 8, () -> {
            var lamp = store.getComponent(ref, DynamicLight.getComponentType());
            test.expect(Math.abs(manager.getSettings().baseSpeed - speed * 3.75f) < .001
                    && manager.getSettings().fly == FlyMode.Allowed && lamp != null && lamp.getColorLight().radius > 0,
                "Stride and Surge stack while Flight and Night supply flight and light without armour");
            test.expect(pilot.getCurrentFallDistance() <= 1 && oxygen.get() == oxygen.getMax()
                    && user.pushes().stream().anyMatch(v -> Math.abs(v.y - 4.905 / rate) < .001),
                "Lightstep limits the fall and Gills replenish the entire oxygen reserve");
            test.expect(visit.count("Plant_Fruit_Mango") == 1 && visit.count("Food_Bread") == 1 && visit.count("Food_Fish_Grilled") == 1
                    && visit.count("Food_Pie_Apple") == 1 && visit.count("Food_Salad_Mushroom") == 2,
                "Feeder skips a marked ration, fruit and every prepared meal before the wearer opts in");
            CommandManager.get().handleCommand(user.ref(), "augment meals");
            visit.give(0, new ItemStack("Food_Bread"));
            stats.setStatValue(DefaultEntityStatTypes.getHealth(), health.getMax() - 23);
        });
        test.later(2 * rate + 4, () -> {
            var copy = AugmentProfile.CODEC.decode(AugmentProfile.CODEC.encode(Augmentations.profile(user.ref()),
                new ExtraInfo()), new ExtraInfo()).clone();
            var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
            test.expect(copy.active(FEED) && AugmentProfile.CODEC.encode(copy, new ExtraInfo()).asDocument()
                        .getBoolean("PreparedMeals", org.bson.BsonBoolean.FALSE).getValue()
                    && visit.count("Food_Bread") == 1 && visit.count("Food_Pie_Apple") == 1
                    && visit.count("Food_Fish_Grilled") == 1 && visit.count("Food_Salad_Mushroom") == 1
                    && health.get() >= health.getMax() - 3 && effects.hasEffect(EntityEffect.getAssetMap().getAsset("FruitVeggie_Buff_T2")),
                "Feeder selects the strongest safe meal that fits and applies its stamina buff");
            for (String name : List.of("FruitVeggie_Buff_T2", "HealthRegen_Buff_T2")) {
                int id = EntityEffect.getAssetMap().getIndex(name);
                if (effects.hasEffect(id)) effects.removeEffect(ref, id, store);
            }
            checkCombat();
            stats.setStatValue(DefaultEntityStatTypes.getHealth(), health.getMax() - 35);
            double inner = corner == null || !corner.isValid() ? Double.NaN
                : store.getComponent(corner, TransformComponent.getComponentType()).getPosition().x - desk.x;
            double outer = outside == null || !outside.isValid() ? Double.NaN
                : store.getComponent(outside, TransformComponent.getComponentType()).getPosition().x - desk.x;
            test.expect(inner < 7.25 && outer > 9.25,
                "Attractor reaches the corners of its eight-block box and leaves the next column alone · " + inner + " / " + outer);
            if (corner != null && corner.isValid()) store.removeEntity(corner, RemoveReason.REMOVE);
            if (outside != null && outside.isValid()) store.removeEntity(outside, RemoveReason.REMOVE);
            for (int dx : new int[]{7, 9}) test.place(desk.x + dx, desk.y + 2, desk.z - 7, "air", Direction.UP);
            for (var implant : List.of(SURGE, NIGHT, FLIGHT, GRAVITY, BOOST, PRECISE, PULL)) toggle(implant);
            test.place(desk.x, desk.y + 3, desk.z - 1, "Rock_Stone", Direction.UP);
            body.setRotation(new Rotation3f());
            var walking = new MovementStates();
            walking.onGround = walking.walking = true;
            movement.setMovementStates(walking);
            user.pushes().clear();
            toggle(STEP);
        });
        test.later(3 * rate + 4, () -> {
            test.expect(visit.count("Food_Bread") == 1 && visit.count("Food_Fish_Grilled") == 1
                    && visit.count("Food_Pie_Apple") == 1 && visit.count("Food_Salad_Mushroom") == 1,
                "a second injury cannot consume another meal during the cooldown");
            toggle(FEED);
            for (short i = 0; i <= 4; i++) visit.give(i, ItemStack.EMPTY);
            test.expect(user.pushes().stream().anyMatch(v -> Math.abs(v.y - 5.2) < .001),
                "Step sends an upward impulse when walking into a low obstacle");
            toggle(STEP);
            test.place(desk.x, desk.y + 3, desk.z - 1, "air", Direction.UP);
            for (int i = 1; i <= 9; i++) test.place(desk.x, desk.y + 2, desk.z - i, "air", Direction.UP);
            body.setRotation(rotation);
            user.stand(origin.x, origin.y, origin.z);
            movement.setMovementStates(previous);
            pilot.setCurrentFallDistance(fall);
            stats.setStatValue(DefaultEntityStatTypes.getHealth(), hp);
            stats.setStatValue(DefaultEntityStatTypes.getOxygen(), air);
            test.later(4 * rate, () -> freshFood(rate, done));
        });
    }

    private void freshFood(int rate, Runnable done) {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        var hp = stats.get(DefaultEntityStatTypes.getHealth());
        float before = hp.get();
        visit.give(0, new ItemStack("Plant_Fruit_Poison"));
        visit.give(1, new ItemStack("Plant_Crop_Mushroom_Glowing_Blue"));
        visit.give(2, new ItemStack("Food_Fish_Raw_Rare"));
        visit.give(3, new ItemStack("Plant_Crop_Carrot_Item").withMetadata("OwnerNote", Codec.STRING, "Keep"));
        visit.give(4, new ItemStack("Plant_Fruit_Mango", 2));
        stats.setStatValue(DefaultEntityStatTypes.getHealth(), hp.getMax() - 12);
        toggle(FEED);
        test.later(rate, () -> {
            test.expect(visit.count("Plant_Fruit_Mango") == 2 && visit.count("Plant_Fruit_Poison") == 1,
                "opting into cooked meals alone leaves fresh produce untouched after cooldown");
            CommandManager.get().handleCommand(user.ref(), "augment raw");
            stats.setStatValue(DefaultEntityStatTypes.getHealth(), hp.getMax() - 12);
        });
        test.later(2 * rate, () -> {
            var copy = AugmentProfile.CODEC.decode(AugmentProfile.CODEC.encode(Augmentations.profile(user.ref()),
                new ExtraInfo()), new ExtraInfo()).clone();
            var saved = AugmentProfile.CODEC.encode(copy, new ExtraInfo()).asDocument();
            var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
            int raw = EntityEffect.getAssetMap().getIndex("HealthRegen_Buff_Raw");
            test.expect(copy.active(FEED) && saved.getBoolean("PreparedMeals", org.bson.BsonBoolean.FALSE).getValue()
                    && saved.getBoolean("RawIngredients", org.bson.BsonBoolean.FALSE).getValue()
                    && visit.count("Plant_Fruit_Mango") == 1 && hp.get() >= hp.getMax() - 2 && effects.hasEffect(raw),
                "the independent raw food command saves, consumes one mango and grants native raw regeneration");
            test.expect(visit.count("Plant_Fruit_Poison") == 1 && visit.count("Plant_Crop_Mushroom_Glowing_Blue") == 1
                    && visit.count("Food_Fish_Raw_Rare") == 1 && visit.count("Plant_Crop_Carrot_Item") == 1,
                "Feeder leaves poison, harmful mushrooms, rare fish and marked crops alone");
            if (effects.hasEffect(raw)) effects.removeEffect(ref, raw, store);
            toggle(FEED);
            stats.setStatValue(DefaultEntityStatTypes.getHealth(), before);
            for (short i = 0; i <= 4; i++) visit.give(i, ItemStack.EMPTY);
            done.run();
        });
    }

    private void checkTools() {
        var ref = user.ref().getReference();
        var at = new Vector3i(desk).add(0, 2, -2);
        var block = Blocks.type(world, at.x, at.y, at.z);
        var pick = new ItemStack("Tool_Pickaxe_Iron");
        var first = new DamageBlockEvent(world.getChunkStore(), pick, at, block, 0, 1);
        ref.getStore().invoke(ref, first);
        ref.getStore().invoke(ref, new BreakBlockEvent(world.getChunkStore(), pick, at, block));
        var second = new DamageBlockEvent(world.getChunkStore(), pick, at, block, 0, 1);
        ref.getStore().invoke(ref, second);
        test.expect(!first.isCancelled() && (first.getDamage() == 4 || first.getDamage() == 8) && second.isCancelled(),
            "Haste and Rapid multiply gathering before Precision blocks a second strike in the same tick");
    }

    private void checkCombat() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var at = new Vector3d(desk.x + .5, desk.y + 3.1, desk.z - 3);
        var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, at, new Rotation3f());
        if (!test.expect(bird != null, "a live attacker for the implant armour check")) return;
        var target = bird.first();
        var physical = DamageCause.getAssetMap().getAsset("Physical");
        var hit = new Damage(new Damage.EntitySource(ref), physical, 2);
        DamageSystems.executeDamage(target, store, hit);
        var reply = new Damage(new Damage.EntitySource(target), physical, 25);
        DamageSystems.executeDamage(ref, store, reply);
        test.expect(!hit.isCancelled() && (hit.getAmount() == 12 || hit.getAmount() == 18)
                && !reply.isCancelled() && reply.getAmount() == 7,
            "Force and Impact add ten damage while Shell, Plating and Aegis absorb 72% · "
                + hit.getAmount() + " dealt and " + reply.getAmount() + " received");
        if (target.isValid()) store.removeEntity(target, RemoveReason.REMOVE);
    }
}
