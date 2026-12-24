package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.NPCMountComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.FlyMode;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.Dirty;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.circuitry.companion.GildedBlossom;
import com.hytaleinfinite.circuitry.companion.Growth;
import com.hytaleinfinite.circuitry.companion.SkyCocoon;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Live water, protected hatching, paid growth, native rider control and dismount. */
final class SkyTests {
    private static final String STONE = "Rock_Stone";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final PretendPlayer player;
    private final Ref<EntityStore> actor;
    private final InventoryComponent.Hotbar bar;
    private final int second;
    private final short slot;
    private final Runnable finish;
    private Ref<EntityStore> creature;

    SkyTests(SelfTest test, World world, int x, int y, int z, PretendPlayer visitor, Runnable done) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        player = visitor;
        actor = visitor.ref().getReference();
        second = world.getTps();
        var store = actor.getStore();
        bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        slot = active < 0 ? 0 : active;
        var config = world.getWorldConfig();
        var saved = bar.getInventory().getItemStack(slot);
        var mode = store.getComponent(actor, Player.getComponentType()).getGameMode();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var angles = new Rotation3f(head.getRotation());
        var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var stance = motion.getMovementStates();
        boolean spawning = config.isSpawningNPC(), frozen = config.isAllNPCFrozen();
        finish = () -> {
            var user = store.getComponent(actor, Player.getComponentType());
            if (user.getMountEntityId() > 0) MountPlugin.checkDismountNpc(store, actor, user);
            if (creature != null && creature.isValid()) store.removeEntity(creature, RemoveReason.REMOVE);
            config.setSpawningNPC(spawning);
            config.setIsAllNPCFrozen(frozen);
            if (ItemStack.isEmpty(saved)) bar.getInventory().removeItemStackFromSlot(slot, false);
            else bar.getInventory().setItemStackForSlot(slot, saved, false);
            if (active < 0) bar.setActiveSlot(active, actor, store);
            head.setRotation(angles);
            motion.setMovementStates(stance);
            if (mode != GameMode.Adventure) Player.setGameMode(actor, mode, store);
            for (int i = -2; i <= 2; i++) for (int k = -2; k <= 2; k++) {
                Fluids.set(world, x + i, y, z + k, null, 0);
                Blocks.place(world, x + i, y, z + k, "air", Direction.UP);
                Blocks.place(world, x + i, y - 1, z + k, "air", Direction.UP);
            }
            done.run();
        };
        if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
        if (mode != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, store);
        config.setSpawningNPC(true);
        config.setIsAllNPCFrozen(false);
        head.setRotation(new Rotation3f());
    }

    void run() {
        recipe(GildedBlossom.ID, "Plant_Flower_Common_Yellow", "Circuitry_Nugget_Gold");
        recipe(SkyCocoon.ID, "Soil_Sand_Ashen", "Ingredient_Water_Essence");
        for (int i = -2; i <= 2; i++) for (int k = -2; k <= 2; k++) {
            test.place(x + i, y - 1, z + k, STONE, Direction.UP);
            for (int dy = 0; dy <= 5; dy++) {
                test.place(x + i, y + dy, z + k, "air", Direction.UP);
                Fluids.set(world, x + i, y + dy, z + k, null, 0);
            }
        }
        player.stand(x + .5, y, z + 3.5);
        test.place(x + 2, y, z, STONE, Direction.UP);
        test.place(x + 1, y, z - 1, STONE, Direction.UP);
        test.place(x + 1, y, z + 1, STONE, Direction.UP);
        test.place(x, y, z, SkyCocoon.ID, Direction.UP);
        test.later(4, this::start);
    }

    private void recipe(String id, String base, String additive) {
        test.expect(new ItemStack(id).isValid() && MachineRecipes.of("Circuitry_Assembler").stream().anyMatch(r ->
                id.equals(r.getPrimaryOutput().getItemId()) && r.getPrimaryOutput().getQuantity() == 1
                && r.getInput().length == 2 && base.equals(r.getInput()[0].getItemId()) && r.getInput()[0].getQuantity() == 1
                && additive.equals(r.getInput()[1].getItemId()) && r.getInput()[1].getQuantity() == 3 && r.getTimeSeconds() == 2.4f),
            "one " + id + " takes the four-part 2.4 second assembly job");
    }

    private SkyCocoon nest() { return SkyCocoon.at(world, x, y, z); }

    @SuppressWarnings("unchecked")
    private void start() {
        var owner = player.ref();
        var guard = MachinePermissions.register(c -> SkyCocoon.ID.equals(c.action())
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try {
            test.expect(!SkyCocoon.tend(world, owner, x, y, z) && nest() != null && nest().seconds() == 0,
                "a denied claim leaves the shell untouched");
        } finally { guard.close(); }
        if (!test.expect(SkyCocoon.tend(world, owner, x, y, z), "a keeper tends an empty shell")) {
            finish.run();
            return;
        }
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        var kind = (ComponentType<ChunkStore, SkyCocoon>) ChunkStore.REGISTRY.getData().getComponentType("CircuitrySkyCocoon");
        var state = SkyCocoon.CODEC.encode(nest(), new ExtraInfo()).asDocument();
        state.put("Seconds", new BsonInt32(SkyCocoon.SECONDS - 1));
        var restored = SkyCocoon.CODEC.decode(state, new ExtraInfo()).clone();
        ref.getStore().putComponent(ref, kind, restored);
        test.expect(nest().seconds() == 1199 && SkyCocoon.tend(world, owner, x, y, z) && nest().seconds() == 1199,
            "retending a saved shell preserves its paid keeper and remaining second");
        test.later(second + 3, () -> {
            test.expect(nest().seconds() < 1199 && nest().seconds() >= 1197 && "Stage3".equals(Blocks.state(world, x, y, z)),
                "an uncovered shell dries back while loaded · " + nest().seconds() + " / " + Blocks.state(world, x, y, z));
            test.place(x, y + 2, z, STONE, Direction.UP);
            test.expect(Fluids.set(world, x + 1, y, z, "Water_Source", 8), "soak the shell in a real source");
            test.later(second * 4 + 3, this::blocked);
        });
    }

    private List<Ref<EntityStore>> birds() {
        return Creatures.touching(world, new Vector3d(x - 4, y - 2, z - 4), new Vector3d(x + 5, y + 7, z + 5))
            .stream().filter(r -> r.isValid() && Growth.of(r) != null).toList();
    }

    private void blocked() {
        if (!test.expect(nest() != null && nest().seconds() == 1200 && birds().isEmpty()
                && "Stage4".equals(Blocks.state(world, x, y, z)), "a blocked hatch holds at four full rings")) {
            finish.run();
            return;
        }
        test.place(x, y + 2, z, "air", Direction.UP);
        int[] calls = {0};
        var guard = MachinePermissions.register(c -> {
            if (SkyCocoon.ID.equals(c.action()) && c.kind() == MachinePermissions.Kind.USE && c.x() == x + 1) {
                calls[0]++;
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(second + 3, () -> {
            guard.close();
            test.expect(calls[0] > 0 && nest() != null && birds().isEmpty(), "a neighboring claim blocks the whole future body · " + calls[0]);
            world.getWorldConfig().setSpawningNPC(false);
            test.later(second + 3, () -> {
                test.expect(nest() != null && birds().isEmpty(), "a ripe cocoon honors disabled spawning");
                world.getWorldConfig().setSpawningNPC(true);
                var veto = BreakGuard.protect(world, new Vector3i(x, y, z));
                test.later(second + 3, () -> {
                    veto.close();
                    test.expect(veto.denied() > 0 && player.ref().getUuid().equals(veto.actor())
                            && nest() != null && birds().isEmpty(),
                        "the keeper's native break veto preserves the full shell and prevents a hatch");
                    lostWater();
                });
            });
        });
    }

    private void lostWater() {
        var guard = MachinePermissions.register(c -> {
            if (SkyCocoon.ID.equals(c.action()) && c.kind() == MachinePermissions.Kind.BREAK)
                Fluids.set(world, x + 1, y, z, null, 0);
            return MachinePermissions.Decision.PASS;
        });
        test.later(second + 3, () -> {
            guard.close();
            test.expect(nest() != null && birds().isEmpty() && Fluids.level(world, x + 1, y, z) == 0,
                "a final removal callback draining the pool cancels an otherwise ready hatch");
            Fluids.set(world, x + 1, y, z, "Water_Source", 8);
            test.when(() -> nest() == null && !birds().isEmpty(), second * 4, this::hatched);
        });
    }

    private void hatched() {
        var born = birds();
        if (!test.expect(nest() == null && born.size() == 1, "one paid shell becomes exactly one companion · " + born.size())) {
            finish.run();
            return;
        }
        creature = born.getFirst();
        Fluids.set(world, x + 1, y, z, null, 0);
        var age = Growth.of(creature);
        test.expect(age != null && age.owned(player.ref().getUuid()) && age.seconds() < 4 && !age.mature() && !age.paused()
                && Growth.BIRD.equals(npc().getRoleName()) && scale() < .6f, "a small flying hatchling retains the keeper · " + scale());
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(GildedBlossom.ID, 8), false);
        aim(false);
        var guard = MachinePermissions.register(c -> GildedBlossom.ID.equals(c.action())
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try {
            test.expect(!use() && number() == 8 && !age.paused(), "a denied growth change consumes nothing");
        } finally { guard.close(); }
        var switcher = MachinePermissions.register(c -> {
            if (GildedBlossom.ID.equals(c.action()))
                bar.getInventory().setItemStackForSlot(slot, new ItemStack("Ingredient_Bar_Iron"), false);
            return MachinePermissions.Decision.PASS;
        });
        try {
            test.expect(!use() && !age.paused() && "Ingredient_Bar_Iron".equals(bar.getInventory().getItemStack(slot).getItemId()),
                "a transferred blossom cannot be spent after the final permission callback");
        } finally {
            switcher.close();
            bar.getInventory().setItemStackForSlot(slot, new ItemStack(GildedBlossom.ID, 8), false);
        }
        // An NPC can already have a saved snapshot on its first tick. Exercise the clean entity path.
        var dirty = creature.getStore().getComponent(creature, Dirty.getComponentType());
        if (dirty != null) dirty.consumeDirty();
        if (!test.expect(use() && number() == 7 && age.paused(), "one flower pauses the real young flier")) {
            finish.run();
            return;
        }
        test.expect(dirty != null && dirty.isDirty(), "pausing schedules a fresh NPC save even after the initial snapshot");
        var saved = Growth.CODEC.encode(age, new ExtraInfo()).asDocument();
        var restored = Growth.CODEC.decode(saved, new ExtraInfo()).clone();
        var store = creature.getStore();
        store.putComponent(creature, Growth.type(), restored);
        double prior = restored.seconds();
        test.later(second + 2, () -> {
            test.expect(restored.paused() && restored.seconds() == prior && restored.owned(player.ref().getUuid()),
                "growth stays paused on a saved and reloaded bird");
            var other = saved.clone();
            other.put("Keeper", new BsonString(UUID.randomUUID().toString()));
            store.putComponent(creature, Growth.type(), Growth.CODEC.decode(other, new ExtraInfo()));
            aim(false);
            test.expect(!use() && number() == 7, "a different keeper's companion is protected");
            var flowers = bar.getInventory().getItemStack(slot);
            var empty = new ItemStack(MobContainer.ITEM);
            bar.getInventory().setItemStackForSlot(slot, empty, false);
            test.expect(!MobContainer.capture(world, player.ref()) && empty.equals(bar.getInventory().getItemStack(slot)),
                "a different keeper cannot distill a bonded flying companion");
            bar.getInventory().setItemStackForSlot(slot, flowers, false);
            store.putComponent(creature, Growth.type(), restored);
            if (dirty != null) dirty.consumeDirty();
            test.expect(use() && !restored.paused() && number() == 6, "another flower resumes its clock");
            test.expect(dirty != null && dirty.isDirty(), "resuming replaces the paused snapshot");
            aim(true);
            if (dirty != null) dirty.consumeDirty();
            test.expect(use() && restored.seconds() >= 120 && number() == 5, "a crouched feed removes one tenth of remaining growth");
            test.expect(dirty != null && dirty.isDirty(), "paid growth progress is scheduled for persistence");
            aim(false);
            accelerate();
            test.when(() -> Growth.of(creature).mature(), second * 3, this::ride);
        });
    }

    private void accelerate() {
        var data = Growth.CODEC.encode(Growth.of(creature), new ExtraInfo()).asDocument();
        data.put("Seconds", new BsonDouble(Growth.SECONDS - .05));
        creature.getStore().putComponent(creature, Growth.type(), Growth.CODEC.decode(data, new ExtraInfo()));
    }

    private boolean use() { return GildedBlossom.use(world, player.ref()); }
    private int number() { return bar.getInventory().getItemStack(slot).getQuantity(); }
    private NPCComponent npc() { return creature.getStore().getComponent(creature, NPCComponent.getComponentType()); }
    private float scale() { return creature.getStore().getComponent(creature, ModelComponent.getComponentType()).getModel().getScale(); }

    private void aim(boolean crouch) {
        var store = actor.getStore();
        var state = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var stance = new MovementStates(state.getMovementStates());
        stance.crouching = crouch;
        state.setMovementStates(stance);
        var point = store.getComponent(creature, TransformComponent.getComponentType()).getPosition();
        var eye = TargetUtil.getLook(actor, store);
        var delta = new Vector3d(eye.getPosition()).sub(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        var at = new Vector3d(point).add(0, Growth.BIRD.equals(npc().getRoleName()) ? .5 : .18, 0)
            .fma(-2, eye.getDirection()).sub(delta);
        player.stand(at.x, at.y, at.z);
    }

    private void ride() {
        if (!test.expect(Growth.of(creature).mature() && scale() >= .99f, "a saved flying companion matures at twenty minutes · " + scale())) {
            finish.run();
            return;
        }
        aim(false);
        var store = actor.getStore();
        var movement = store.getComponent(actor, MovementManager.getComponentType());
        var user = store.getComponent(actor, Player.getComponentType());
        var normal = movement.getSettings().fly;
        var id = store.getComponent(creature, UUIDComponent.getComponentType()).getUuid();
        boolean accepted = use();
        test.later(12, () -> {
            if (!again(id)) return;
            var holder = store.getComponent(creature, NPCMountComponent.getComponentType());
            test.expect(accepted && user.getMountEntityId() > 0 && holder != null && holder.getOwnerPlayerRef() == player.ref()
                    && movement.getSettings().fly == FlyMode.Forced && number() == 5,
                "native mounting grants flight without spending a riding flower · " + accepted + " / " + user.getMountEntityId()
                    + " / " + movement.getSettings().fly + " / " + npc().getRoleName());
            test.expect(store.getComponent(creature, Interactable.getComponentType()) == null && !use(),
                "an occupied native mount closes interaction and rejects a second rider request");
            if (user.getMountEntityId() > 0) MountPlugin.checkDismountNpc(store, actor, user);
            test.later(12, () -> {
                if (!again(id)) return;
                test.expect(user.getMountEntityId() <= 0 && movement.getSettings().fly == normal
                        && Growth.BIRD.equals(npc().getRoleName()) && Growth.of(creature) != null && Growth.of(creature).mature(),
                    "dismount restores the bird and the player's original movement · " + npc().getRoleName() + " / " + movement.getSettings().fly);
                store.removeEntity(creature, RemoveReason.REMOVE);
                livestock();
            });
        });
    }

    private boolean again(UUID id) {
        creature = world.getEntityStore().getRefFromUUID(id);
        if (test.expect(creature != null && creature.isValid(), "a native role change kept the persistent individual")) return true;
        finish.run();
        return false;
    }

    private void livestock() {
        player.stand(x + .5, y, z + 3.5);
        var born = NPCPlugin.get().spawnNPC(actor.getStore(), "Chicken_Chick", null,
            new Vector3d(x - .5, y + .05, z + .5), new Rotation3f());
        if (!test.expect(born != null, "spawn a native chick for a separate growth clock")) {
            finish.run();
            return;
        }
        creature = born.first();
        test.later(4, () -> {
            aim(false);
            if (!test.expect(use() && Growth.of(creature).paused() && number() == 4 && use() && !Growth.of(creature).paused()
                    && number() == 3, "a native chick can pause and resume without replacing the individual")) {
                finish.run();
                return;
            }
            var id = creature.getStore().getComponent(creature, UUIDComponent.getComponentType()).getUuid();
            accelerate();
            test.later(second * 2, () -> {
                if (!again(id)) return;
                test.expect("Chicken".equals(npc().getRoleName()) && number() == 3,
                    "the same native chick grows into its adult role once · " + npc().getRoleName());
                finish.run();
            });
        });
    }
}
