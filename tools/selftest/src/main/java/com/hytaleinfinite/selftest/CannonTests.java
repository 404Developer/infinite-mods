package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.instruments.ArcanePower;
import com.hytaleinfinite.kinetic.workshop.CannonRunes;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.PotatoCannon;
import com.hytaleinfinite.kinetic.workshop.Produce;
import org.joml.Vector3d;

record CannonTests(SelfTest test, World world, int x, int y, int z) {
    private boolean fire(PretendPlayer visitor) { return trigger(visitor, false); }

    private boolean trigger(PretendPlayer visitor, boolean fit) {
        boolean[] fired = {false};
        var actor = visitor.ref().getReference();
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (actor.equals(chunk.getReferenceTo(i))) {
                fired[0] = PotatoCannon.use(buffer, actor, null, fit);
            }
        });
        return fired[0];
    }

    private int flying(Produce kind) {
        int[] shots = {0};
        var type = PotatoCannon.Shot.type();
        world.getEntityStore().getStore().forEachChunk(type, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var flight = chunk.getComponent(i, type);
                if (flight.round() == kind && chunk.getComponent(i, Projectile.getComponentType()) != null) shots[0]++;
            }
        });
        return shots[0];
    }

    private void effect(PretendPlayer visitor, ItemContainer bar, short next, Produce kind) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var result = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .01, z + .5), new Rotation3f());
        if (!test.expect(result != null && result.first().isValid(), "spawn a produce target · " + kind)) return;
        var npc = result.first();
        var effects = store.getComponent(npc, EffectControllerComponent.getComponentType());
        var effect = EntityEffect.getAssetMap().getAsset(switch (kind) {
            case CHILLI -> "Burn";
            case COTTON -> "Kinetic_Cotton_Snare";
            case AUBERGINE -> "Kinetic_Produce_Slow";
            case PINKBERRY -> "Kinetic_Berry_Glow";
            case APPLE -> "Food_Health_Boost_Tiny";
            case CARROT -> "Food_Stamina_Boost_Tiny";
            default -> "Poison_T1";
        });
        if (kind == Produce.AZURE) effects.addEffect(npc, effect, 4f, OverlapBehavior.OVERWRITE, store);
        bar.setItemStackForSlot(next, new ItemStack(kind.item()), false);
        test.later(3, () -> {
            var at = new Vector3d(store.getComponent(npc, TransformComponent.getComponentType()).getPosition()).add(0, .58, 0);
            store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(BlockHit.eye(store, actor), at));
            test.expect(effects.hasEffect(effect) == (kind == Produce.AZURE) && fire(visitor), "launch the selected " + kind);
        });
        test.later(13, () -> {
            test.expect(effects.hasEffect(effect) == (kind != Produce.AZURE), "native status after " + kind + " impact");
            if (npc.isValid()) store.removeEntity(npc, RemoveReason.REMOVE);
        });
    }

    private void spiral(PretendPlayer visitor, ItemContainer bar, short next) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var shooter = store.getComponent(actor, TransformComponent.getComponentType());
        var before = new Vector3d(shooter.getPosition());
        for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) {
            if (Math.max(Math.abs(i), Math.abs(j)) >= 2)
                Blocks.place(world, x + i, y - 1, z + j, "Rock_Stone", Direction.UP);
        }
        var result = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .01, z + .5), new Rotation3f());
        if (!test.expect(result != null && result.first().isValid(), "spawn the spiral target")) return;
        var npc = result.first();
        var pose = store.getComponent(npc, TransformComponent.getComponentType());
        bar.setItemStackForSlot(next, new ItemStack(Produce.SPIRAL.item()), false);
        test.later(3, () -> {
            var aim = new Vector3d(pose.getPosition()).add(0, .58, 0);
            store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(BlockHit.eye(store, actor), aim));
            test.expect(fire(visitor), "fire a spiral fruit at a creature");
        });
        test.later(14, () -> {
            test.expect(npc.isValid() && pose.getPosition().distance(x + .5, y, z + .5) > 2
                && before.distance(shooter.getPosition()) < .1, "spiral fruit shifts the target to a nearby clear floor · " + pose.getPosition());
            if (npc.isValid()) store.removeEntity(npc, RemoveReason.REMOVE);
            for (int i = -4; i <= 4; i++) for (int j = -4; j <= 4; j++) {
                if (Math.max(Math.abs(i), Math.abs(j)) >= 2)
                    Blocks.place(world, x + i, y - 1, z + j, "air", Direction.UP);
            }
        });
    }

    private static void restore(ItemContainer items, short slot, ItemStack item) {
        if (ItemStack.isEmpty(item)) items.removeItemStackFromSlot(slot, false);
        else items.setItemStackForSlot(slot, item, false);
    }

    void use(PretendPlayer visitor, Runnable then) {
        var cannon = new ItemStack(PotatoCannon.ID);
        var binding = HeldToolAssetTests.binding(cannon, InteractionType.Primary);
        test.expect(binding != null && Interaction.getAssetMap().getAsset(binding.getInteractionIds()[0]) instanceof PotatoCannon
            && cannon.getMaxDurability() == 100 && Produce.values().length == 25, "the 100-shot cannon binds a native primary action");
        for (var round : Produce.values()) {
            var config = round.projectile();
            test.expect(Item.getAssetMap().getAsset(round.item()) != null && Produce.of(new ItemStack(round.item())) == round
                && config != null && config.getModel() != null && config.getLaunchForce() > 0
                && config.getInteractions().containsKey(InteractionType.ProjectileHit)
                && config.getInteractions().containsKey(InteractionType.ProjectileMiss)
                && round.knockback() >= .05 && round.knockback() <= 2
                && round.power() >= 1 && round.power() <= 15 && round.reload() >= 5 && round.reload() <= 100,
                "live ammunition profile · " + round);
        }
        var tank = Headgear.charged(new ItemStack(Backtank.COPPER), 900);
        var last = tank;
        for (int i = 0; i < 200; i++) last = Backtank.spend(last, 45);
        test.expect(last != null && Backtank.tenths(last) == 0 && Backtank.spend(last, 45) == null,
            "exactly 200 shots per base tank");
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var pose = store.getComponent(actor, TransformComponent.getComponentType());
        var before = new Vector3d(pose.getPosition());
        var rotation = new Rotation3f(head.getRotation());
        var mode = store.getComponent(actor, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, store);
        var main = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var armor = store.getComponent(actor, InventoryComponent.Armor.getComponentType()).getInventory();
        var bar = main.getInventory();
        byte active = main.getActiveSlot();
        if (active < 0) main.setActiveSlot((byte) 0, actor, store);
        short slot = main.getActiveSlot();
        short next = (short) ((slot + 1) % bar.getCapacity());
        var tool = bar.getItemStack(slot);
        var food = bar.getItemStack(next);
        var chest = armor.getItemStack(Backtank.CHEST);
        armor.setItemStackForSlot(Backtank.CHEST, tank, false);
        bar.setItemStackForSlot(slot, cannon, false);
        bar.setItemStackForSlot(next, new ItemStack(Produce.POTATO.item(), 2), false);
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
            Blocks.place(world, x + i, y - 1, z + j, "Rock_Stone", Direction.UP);
            Blocks.place(world, x + i, y + j, z - 2, "Rock_Stone", Direction.UP);
        }
        double height = BlockHit.eye(store, actor).y - pose.getPosition().y;
        visitor.stand(x + .5, y + .5 - height, z + 6.5);
        head.setRotation(Rotation3f.lookAt(.001, .04, -1));
        var result = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .01, z + .5), new Rotation3f());
        var target = result == null ? null : result.first();
        var stats = target == null ? null : store.getComponent(target, EntityStatMap.getComponentType());
        int hp = DefaultEntityStatTypes.getHealth();
        float health = stats == null ? 0 : stats.get(hp).get();
        test.later(3, () -> {
            if (target != null && target.isValid()) {
                var at = new Vector3d(store.getComponent(target, TransformComponent.getComponentType()).getPosition()).add(0, .58, 0);
                head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, actor), at));
            }
            boolean fired = fire(visitor);
            int n = flying(Produce.POTATO);
            test.expect(fired && n == 1 && !fire(visitor) && bar.getItemStack(next).getQuantity() == 1
                && cannon.equals(bar.getItemStack(slot)) && Backtank.tenths(armor.getItemStack(Backtank.CHEST)) == 8955,
                "one live potato, 4.5 seconds of air and a reload lock · fired=" + fired + " count=" + n);
        });
        int reload = 9 + Produce.POTATO.delay(world.getTps());
        test.later(reload, () -> {
            float after = target == null || !target.isValid() ? 0 : stats.get(hp).get();
            test.expect(health > after && flying(Produce.POTATO) == 0, "a potato hits once and despawns · " + health + " to " + after);
            if (target != null && target.isValid()) store.removeEntity(target, RemoveReason.REMOVE);
            test.expect(visitor.tools.getOrDefault("AirValue", "").endsWith("199 shots"), "the cannon reports paid shots left · " + visitor.tools);
            armor.removeItemStackFromSlot(Backtank.CHEST, false);
            bar.setItemStackForSlot(next, new ItemStack(Produce.RICE.item(), 2), false);
            head.setRotation(Rotation3f.lookAt(.001, 0, -1));
            boolean fired = fire(visitor);
            int n = flying(Produce.RICE);
            test.expect(fired && n == 8 && bar.getItemStack(next).getQuantity() == 1
                && bar.getItemStack(slot).getDurability() == 99, "one rice makes eight projectiles for one point of wear · " + n);
        });
        test.later(reload + 25, () -> {
            test.expect(flying(Produce.RICE) == 0, "a wall stops the whole spread");
        });
        int start = reload + 31;
        for (var kind : new Produce[]{Produce.CHILLI, Produce.POISON, Produce.AZURE, Produce.COTTON,
                Produce.AUBERGINE, Produce.PINKBERRY, Produce.APPLE, Produce.CARROT}) {
            test.later(start, () -> effect(visitor, bar, next, kind));
            start += Math.max(15, kind.delay(world.getTps()) + 5);
        }
        test.later(start, () -> spiral(visitor, bar, next));
        start += Produce.SPIRAL.delay(world.getTps()) + 8;
        test.later(start, () -> {
            Blocks.place(world, x, y - 1, z, "Soil_Dirt_Tilled", Direction.UP);
            bar.setItemStackForSlot(next, new ItemStack(Produce.POTATO.item()), false);
            visitor.stand(x + .5, y + 3.5, z + .5);
            head.setRotation(Rotation3f.lookAt(.001, -1, 0));
            test.expect(fire(visitor), "fire a potato down at tilled soil");
        });
        start += Produce.POTATO.delay(world.getTps()) + 6;
        test.later(start, () -> {
            var crop = Blocks.withoutState(Blocks.type(world, x, y, z));
            test.expect(crop != null && "Plant_Crop_Potato_Block".equals(crop.getId()),
                "a top hit plants a potato on the tilled bed · " + (crop == null ? null : crop.getId()));
            Blocks.place(world, x, y, z, "air", Direction.UP);
            Blocks.place(world, x, y - 1, z, "Rock_Stone", Direction.UP);
            bar.setItemStackForSlot(next, new ItemStack(Produce.PUMPKIN.item()), false);
            test.expect(fire(visitor), "launch a pumpkin at an ordinary stone floor");
        });
        start += Produce.PUMPKIN.delay(world.getTps()) + 6;
        test.later(start, () -> {
            test.expect(Produce.PUMPKIN.item().equals(Blocks.type(world, x, y, z).getId()) && ItemStack.isEmpty(bar.getItemStack(next)),
                "a pumpkin stays whole on a solid floor and spends its round");
            Blocks.place(world, x, y, z, "air", Direction.UP);
            bar.setItemStackForSlot(next, new ItemStack(Produce.MELON.item()), false);
            test.expect(fire(visitor), "fire a pressed melon at the stone");
        });
        start += Produce.MELON.delay(world.getTps()) + 6;
        test.later(start, () -> {
            test.expect(Produce.MELON.item().equals(Blocks.type(world, x, y, z).getId()) && ItemStack.isEmpty(bar.getItemStack(next)),
                "the melon lands as its own placeable block");
            Blocks.place(world, x, y, z, "air", Direction.UP);
            bar.setItemStackForSlot(next, new ItemStack(Produce.SPIRAL.item()), false);
            test.expect(fire(visitor), "fire a spiral fruit at the ground");
        });
        test.later(start + 17, () -> {
            test.expect(pose.getPosition().distance(x + .5, y + 3.5, z + .5) < .1,
                "a spiral shot into the ground leaves the shooter alone · " + pose.getPosition());
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
                Blocks.place(world, x + i, y - 1, z + j, "air", Direction.UP);
                Blocks.place(world, x + i, y + j, z - 2, "air", Direction.UP);
            }
            for (var rune : CannonRunes.values()) {
                bar.setItemStackForSlot(next, new ItemStack(rune.id(), rune.max() + 1), false);
                for (int n = 1; n <= rune.max(); n++) {
                    test.expect(trigger(visitor, true) && rune.level(bar.getItemStack(slot)) == n,
                        "fit " + rune + " level " + n);
                }
                test.expect(!trigger(visitor, true) && bar.getItemStack(next).getQuantity() == 1, "keep the spare " + rune);
            }
            var gun = bar.getItemStack(slot);
            var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(gun, new ExtraInfo()), new ExtraInfo());
            var runes = CannonRunes.read(saved);
            test.expect(saved.equals(gun) && runes.power() == 5 && runes.punch() == 2 && runes.looting() == 3
                && runes.recovery() == 3 && runes.returns(3) && !runes.returns(4),
                "all four rune choices persist with a one-in-two top recovery chance");
            for (int level = 0; level <= 3; level++) {
                var shot = new CannonRunes.Shot(0, 0, level, 0);
                test.expect(java.util.stream.IntStream.range(0, 8).filter(shot::returns).count() == (level == 0 ? 0 : level + 1)
                    && !shot.returns(-1) && !shot.returns(8), "recovery probability in eighths at level " + level);
            }
            visitor.stand(x + .5, y + 2.5, z + .5);
            head.setRotation(Rotation3f.lookAt(.001, -1, 0));
            var states = store.getComponent(actor, MovementStatesComponent.getComponentType()).getMovementStates();
            boolean crouched = states.crouching;
            try {
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
                    Blocks.place(world, x + dx, y - 1, z + dz, "Rock_Stone", Direction.UP);
                Blocks.place(world, x, y, z, "Bench_Arcane", Direction.UP);
                for (int dx : new int[]{-1, 1}) for (int dz : new int[]{-2, 2})
                    Blocks.place(world, x + dx, y, z + dz, "Furniture_Bookshelf_Single", Direction.UP);
                int power = ArcanePower.read(world, x, y, z);
                test.expect(power == 4 && ArcanePower.batch(power) == 2 && ArcanePower.batch(7) == 2
                    && ArcanePower.batch(8) == 3 && ArcanePower.batch(12) == 4 && ArcanePower.batch(15) == 5,
                    "the arcane reading determines the fitting limit · " + power);
                bar.setItemStackForSlot(slot, cannon, false);
                bar.setItemStackForSlot(next, new ItemStack(CannonRunes.POWER.id(), 6), false);
                states.crouching = false;
                test.expect(trigger(visitor, true) && CannonRunes.POWER.level(bar.getItemStack(slot)) == 1,
                    "ordinary fitting still uses a single rune near the bench");
                states.crouching = true;
                test.expect(trigger(visitor, true) && CannonRunes.POWER.level(bar.getItemStack(slot)) == 3
                    && bar.getItemStack(next).getQuantity() == 3, "batch fitting consumes two matching runes");
                Blocks.place(world, x, y, z + 1, "Rock_Stone", Direction.UP);
                test.expect(ArcanePower.read(world, x, y, z) == 2 && trigger(visitor, true)
                    && CannonRunes.POWER.level(bar.getItemStack(slot)) == 4, "blocked shelves immediately reduce batch size");
                Blocks.place(world, x, y, z + 1, "air", Direction.UP);
                test.expect(trigger(visitor, true) && CannonRunes.POWER.level(bar.getItemStack(slot)) == 5
                    && bar.getItemStack(next).getQuantity() == 1, "a batch never charges for levels beyond the cap");
                bar.setItemStackForSlot(slot, cannon, false);
                test.expect(trigger(visitor, true) && CannonRunes.POWER.level(bar.getItemStack(slot)) == 1
                    && ItemStack.isEmpty(bar.getItemStack(next)), "one remaining rune grants only one level");
            } finally {
                states.crouching = crouched;
                Blocks.place(world, x, y, z, "air", Direction.UP);
                for (int dx : new int[]{-1, 1}) for (int dz : new int[]{-2, 2})
                    Blocks.place(world, x + dx, y, z + dz, "air", Direction.UP);
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
                    Blocks.place(world, x + dx, y - 1, z + dz, "air", Direction.UP);
            }
            restore(bar, slot, tool);
            restore(bar, next, food);
            restore(armor, Backtank.CHEST, chest);
            if (active < 0) main.setActiveSlot(active, actor, store);
            visitor.stand(before.x, before.y, before.z);
            head.setRotation(rotation);
            if (mode != GameMode.Adventure) Player.setGameMode(actor, mode, store);
            then.run();
        });
    }
}
