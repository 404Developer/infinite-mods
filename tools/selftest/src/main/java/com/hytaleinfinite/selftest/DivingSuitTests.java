package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.workshop.DivingSuit;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import org.joml.Vector3d;

record DivingSuitTests(SelfTest test, World world, int x, int y, int z) {
    private void pool(String id) {
        Blocks.place(world, x, y - 1, z, id == null ? "air" : "Rock_Stone", Direction.UP);
        for (int h = 0; h < 3; h++) {
            for (var d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
                Blocks.place(world, x + d.dx, y + h, z + d.dz, id == null ? "air" : "Rock_Stone", Direction.UP);
            }
            Fluids.set(world, x, y + h, z, id, id == null ? 0 : 1);
        }
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var stance = motion.getMovementStates();
        var submerged = new MovementStates();
        submerged.inFluid = true;
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var worn = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
        var armor = worn.getInventory();
        var old = new ItemStack[armor.getCapacity()];
        for (short i = 0; i < old.length; i++) old[i] = armor.getItemStack(i);
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int oxygen = DefaultEntityStatTypes.getOxygen();
        float breath = stats.get(oxygen).get();
        var gloves = new ItemStack(DivingSuit.GLOVES);
        var boots = new ItemStack(DivingSuit.BOOTS);
        test.expect(new ItemStack(WorkshopKit.HELMET).getMaxDurability() == 77
            && new ItemStack(DivingSuit.COPPER_BOOTS).getMaxDurability() == 105
            && new ItemStack("Kinetic_Diving_Gloves").getMaxDurability() == 91
            && gloves.getMaxDurability() == 481 && boots.getMaxDurability() == 555, "two durability grades use the intended armour slots");
        var fx = com.hypixel.hytale.server.core.asset.type.fluidfx.config.FluidFX.getAssetMap();
        int waterId = fx.getIndex("Water"), lavaId = fx.getIndex("Lava");
        var water = fx.getAsset("Water").toPacket().clone();
        var lava = fx.getAsset("Lava").toPacket().clone();
        armor.setItemStackForSlot(Headgear.HEAD, new ItemStack(DivingSuit.HELMET), false);
        armor.setItemStackForSlot(Backtank.CHEST, Headgear.charged(new ItemStack(Backtank.ADAMANTITE), 35), false);
        armor.setItemStackForSlot(DivingSuit.LEGS, boots, false);
        armor.setItemStackForSlot(DivingSuit.HANDS, gloves.withDurability(0), false);
        test.expect(!DivingSuit.sealed(armor), "a broken glove opens the heat seal");
        armor.setItemStackForSlot(DivingSuit.HANDS, gloves, false);
        test.expect(DivingSuit.sealed(armor) && DivingSuit.weighted(worn), "all four working pieces close the suit");
        var fire = new Damage(Damage.NULL_SOURCE, DamageCause.getAssetMap().getAsset("Fire"), 10);
        DamageSystems.executeDamage(ref, store, fire);
        test.expect(fire.isCancelled(), "a complete suit absorbs actual fire damage");
        pool("Lava_Source");
        visitor.stand(x + .5, y + .01, z + .5);
        motion.setMovementStates(submerged);
        visitor.forgetPushes();
        stats.setStatValue(oxygen, stats.get(oxygen).getMax() / 3);
        int wait = world.getTps() + 4;
        test.later(wait, () -> {
            var clear = visitor.fluids.get(waterId);
            var hot = visitor.fluids.get(lavaId);
            test.expect(clear != null && hot != null && hot.fogDistance.far >= 20
                && clear.fogDistance.far == water.fogDistance.far * 6.25f && clear.fogDistance.near >= 0
                && java.util.Objects.equals(clear.movementSettings, water.movementSettings)
                && fx.getAsset("Water").toPacket().equals(water) && fx.getAsset("Lava").toPacket().equals(lava),
                "a reinforced helmet pushes out fog for its wearer without changing global water, lava or movement");
            armor.setItemStackForSlot(Headgear.HEAD, new ItemStack(WorkshopKit.HELMET), false);
            int left = Headgear.air(armor.getItemStack(Backtank.CHEST));
            test.expect(left < 35 && left >= 33 && stats.get(oxygen).get() > stats.get(oxygen).getMax() / 2,
                "the reinforced breathing pair pays for air in lava · " + left);
            test.expect(visitor.pushes().stream().anyMatch(p -> p.y < 0), "reinforced boots sink in lava · " + visitor.pushes());
            pool("Water_Source");
            armor.setItemStackForSlot(DivingSuit.LEGS, new ItemStack(DivingSuit.COPPER_BOOTS), false);
            test.expect(!DivingSuit.sealed(armor), "swapping to copper boots removes fire protection immediately");
            visitor.forgetPushes();
        });
        test.later(wait + 11, () -> {
            test.expect(lava.equals(visitor.fluids.get(lavaId)) && !water.equals(visitor.fluids.get(waterId)),
                "switching to a copper helmet restores ordinary lava fog only");
            test.expect(visitor.pushes().stream().anyMatch(p -> p.y < 0), "copper boots sink in water");
            submerged.onGround = true;
            submerged.swimJumping = true;
            motion.setMovementStates(submerged);
            visitor.forgetPushes();
        });
        test.later(wait + 24, () -> {
            var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
            int id = EntityEffect.getAssetMap().getIndex(DivingSuit.FOOTING);
            test.expect(effects.getActiveEffects().containsKey(id), "a submerged diver gains the seabed walking effect");
            test.expect(visitor.pushes().stream().filter(p -> p.y > 0).count() == 1,
                "one boost per underwater jump · " + visitor.pushes());
            submerged.onGround = false;
            submerged.swimJumping = false;
            motion.setMovementStates(submerged);
            visitor.forgetPushes();
        });
        test.later(wait + 36, () -> {
            armor.removeItemStackFromSlot(Headgear.HEAD, false);
            test.expect(visitor.pushes().stream().anyMatch(p -> p.y < 0), "sinking resumes off the floor");
            submerged.swimJumping = true;
            motion.setMovementStates(submerged);
        });
        test.later(wait + 48, () -> {
            test.expect(visitor.pushes().stream().noneMatch(p -> p.y > 0),
                "releasing and pressing jump in midwater cannot add a second boost");
            test.expect(water.equals(visitor.fluids.get(waterId)) && lava.equals(visitor.fluids.get(lavaId)),
                "removing the helmet restores both native fluid definitions");
            pool(null);
            for (short i = 0; i < old.length; i++) {
                if (ItemStack.isEmpty(old[i])) armor.removeItemStackFromSlot(i, false);
                else armor.setItemStackForSlot(i, old[i], false);
            }
            visitor.stand(before.x, before.y, before.z);
            motion.setMovementStates(stance);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
            stats.setStatValue(oxygen, breath);
            new CardboardTests(test, world, x, y, z).use(visitor, then);
        });
    }
}
