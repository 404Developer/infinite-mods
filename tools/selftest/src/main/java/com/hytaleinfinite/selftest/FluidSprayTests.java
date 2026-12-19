package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Drive a real open end beside a connected player and check each paid dose. */
record FluidSprayTests(SelfTest test, World world, int x, int y, int z) {
    private void dose(String liquid, int amount) {
        var tank = FluidLookup.find(world, x + 1, y + 1, z, UP);
        test.expect(tank != null && tank.insert(liquid, amount, false) == amount, "load " + amount + " mB of " + liquid);
    }

    private static boolean has(EffectControllerComponent effects, String id) {
        int index = EntityEffect.getAssetMap().getIndex(id);
        return index != Integer.MIN_VALUE && effects.hasEffect(index);
    }

    private void clear() {
        Fluids.set(world, x + 4, y + 1, z, null, 0);
    }

    void run(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var player = store.getComponent(ref, Player.getComponentType());
        var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
        var origin = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        GameMode old = player.getGameMode();
        if (old != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        test.place(x + 1, y + 1, z, "Kinetic_Fluid_Tank", UP);
        test.place(x + 2, y + 1, z, MechanicalPump.BLOCK, EAST);
        test.place(x + 2, y + 1, z + 1, "Kinetic_Cogwheel", EAST);
        test.place(x + 1, y + 1, z + 1, "Kinetic_Creative_Motor", EAST);
        test.place(x + 3, y + 1, z, FluidPipe.BLOCK, UP);
        test.place(x + 4, y - 2, z, "Rock_Stone", UP);
        test.place(x + 5, y + 1, z, "Rock_Stone", UP);
        test.place(x + 4, y + 1, z + 1, "Rock_Stone", UP);
        test.place(x + 4, y + 1, z - 1, "Rock_Stone", UP);
        test.place(x + 1, y + 1, z + 3, "Kinetic_Cauldron", UP);
        test.place(x + 1, y + 2, z + 3, "Kinetic_Spout", UP);
        test.place(x + 2, y + 1, z + 3, "Kinetic_Item_Drain", UP);
        visitor.stand(x + 4.5, y - 1, z + .5);
        test.later(7, () -> {
            KineticSource.set(world, x + 1, y + 1, z + 1, -256);
            dose("Potion_Health", 249);
            FluidLookup.find(world, x + 1, y + 2, z + 3, UP).insert("Honey", 250, false);
            ItemLookup.find(world, x + 2, y + 1, z + 3, UP)
                .insert(new ItemStack(LiquidMeasure.MILK), false);
        });
        test.later(20, () -> {
            test.expect(!has(effects, "Potion_Health_Regen") && FluidPipe.at(world, x + 3, y + 1, z).buffered() == 249,
                "a short dose stays in the pipe");
            dose("Potion_Health", 1);
        });
        test.later(28, () -> {
            test.expect(has(effects, "Potion_Health_Regen") && Fluids.fluid(world, x + 4, y + 1, z) == null,
                "one paid potion sprays the cell below without creating a world source");
            dose("Milk", 250);
        });
        test.later(37, () -> {
            test.expect(!has(effects, "Potion_Health_Regen"), "a milk spray clears the potion effect");
            visitor.stand(x + 4.5, y + 1, z + .5);
            test.place(x + 4, y, z, "Rock_Stone", UP);
            dose("BuildersTea", 250);
        });
        test.later(46, () -> {
            var block = Blocks.type(world, x + 4, y, z);
            var hit = new DamageBlockEvent(world.getChunkStore(), null, new Vector3i(x + 4, y, z), block, 0, 10);
            hit.setDamage(10);
            store.invoke(ref, hit);
            test.expect(has(effects, "Kinetic_Builders_Tea") && hit.getDamage() == 12,
                "the tea spray improves mining hits by 20 percent · " + hit.getDamage());
            var denied = new DamageBlockEvent(world.getChunkStore(), null, new Vector3i(x + 4, y, z), block, 0, 10);
            denied.setDamage(10);
            denied.setCancelled(true);
            store.invoke(ref, denied);
            test.expect(denied.isCancelled() && denied.getDamage() == 10, "tea leaves cancelled mining hits untouched");
            dose("Lava", 128);
        });
        test.later(52, () -> {
            test.expect(has(effects, "Lava_Burn") && Fluids.fluid(world, x + 4, y + 1, z) == null,
                "a flowing stream burns before a world source forms");
            effects.clearEffects(ref, store);
            dose("Lava", 872);
        });
        test.later(68, () -> {
            test.expect(has(effects, "Lava_Burn"), "an open lava outlet sets its occupant alight");
            clear();
            dose("Water", 128);
        });
        test.later(74, () -> {
            test.expect(!has(effects, "Lava_Burn") && Fluids.fluid(world, x + 4, y + 1, z) == null,
                "the first water pulse extinguishes before a whole bucket has arrived");
            dose("Water", 872);
        });
        test.later(89, () -> {
            test.expect(!has(effects, "Lava_Burn"), "water from the same pipe extinguishes the burn");
            var seen = visitor.particles();
            for (String key : new String[]{"Water_Dripping", "Water_Splash_Soft", "Block_Land_Lava_Soft", "Kinetic_Fan_Wash",
                    "Kinetic_Splash_Amber", "Kinetic_Splash_Cream"}) {
                test.expect(seen.stream().anyMatch(p -> p.startsWith(key + " ")), "receive pipe particle " + key);
            }
            clear();
            Player.setGameMode(ref, GameMode.Creative, store);
            dose("Potion_Health", 250);
        });
        test.later(98, () -> {
            test.expect(!has(effects, "Potion_Health_Regen"), "Creative players are unaffected by spray");
            if (old != GameMode.Creative) Player.setGameMode(ref, old, store);
            effects.clearEffects(ref, store);
            visitor.stand(origin.x, origin.y, origin.z);
            for (int i = 1; i <= 5; i++) {
                for (int j = -1; j <= 1; j++) Blocks.place(world, x + i, y + 1, z + j, "air", UP);
            }
            ItemLookup.find(world, x + 2, y + 1, z + 3, EAST).extract(1, item -> true, false);
            for (int i = 1; i <= 2; i++) for (int h = 1; h <= 2; h++) Blocks.place(world, x + i, y + h, z + 3, "air", UP);
            Blocks.place(world, x + 4, y, z, "air", UP);
            Blocks.place(world, x + 4, y - 2, z, "air", UP);
            test.later(2, then);
        });
    }
}
