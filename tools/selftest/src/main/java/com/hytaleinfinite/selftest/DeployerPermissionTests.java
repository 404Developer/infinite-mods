package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;

/** The connected visitor places both hands and stays out of the way. Deny, retarget, then allow. */
final class DeployerPermissionTests {
    private static final String STONE = "Rock_Stone", PICK = "Tool_Pickaxe_Iron";
    private static volatile DeployerPermissionTests active;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private PlayerRef builder;
    private int places, breaks, uses, throwsChecked;
    private boolean allow;
    private boolean doorChecked;
    private Ref<EntityStore> victim;
    private int attacks;
    private float strength;
    private String cause;
    private int impact;

    DeployerPermissionTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    static final class Placement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placement() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var trial = active;
            if (trial != null && trial.world == store.getExternalData().getWorld()
                    && trial.builder == chunk.getComponent(index, PlayerRef.getComponentType())
                    && event.getTargetBlock().equals(trial.x, trial.y + 1, trial.z) && event.getItemInHand() != null
                    && STONE.equals(event.getItemInHand().getItemId()) && event.getItemInHand().getQuantity() == 1) {
                trial.places++;
                if (!trial.allow) event.setTargetBlock(new Vector3i(trial.x + 1, trial.y + 1, trial.z));
            }
        }
    }

    static final class Use extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        Use() { super(UseBlockEvent.Pre.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var trial = active;
            if (trial != null && trial.world == store.getExternalData().getWorld()
                    && trial.builder == chunk.getComponent(index, PlayerRef.getComponentType())
                    && event.getTargetBlock().equals(trial.x + 10, trial.y + 1, trial.z)) {
                trial.uses++;
                var held = event.getContext().getHeldItem();
                if (!ItemStack.isEmpty(held) && held.getItemId().equals("Weapon_Kunai")) trial.throwsChecked++;
                if (!trial.allow) event.setCancelled(true);
            }
        }
    }

    static final class Strike extends DamageEventSystem {
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
        @Override public Query<EntityStore> getQuery() { return NPCComponent.getComponentType(); }
        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage hit) {
            var trial = active;
            if (trial == null || !chunk.getReferenceTo(index).equals(trial.victim)) return;
            if (hit.getSource() instanceof Damage.EntitySource source && source.getRef().equals(trial.builder.getReference())) {
                trial.attacks++;
                trial.strength = hit.getInitialAmount();
                trial.cause = hit.getCause().getId();
                var sound = hit.getIfPresentMetaObject(Damage.IMPACT_SOUND_EFFECT);
                trial.impact = sound == null ? -1 : sound.getSoundEventIndex();
                if (trial.allow) return;
            }
            hit.setCancelled(true);
        }
    }

    static final class Break extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Break() { super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            var trial = active;
            if (trial != null && trial.world == store.getExternalData().getWorld()
                    && trial.builder == chunk.getComponent(index, PlayerRef.getComponentType())
                    && event.getTargetBlock().equals(trial.x + 5, trial.y + 1, trial.z) && event.getItemInHand() != null
                    && PICK.equals(event.getItemInHand().getItemId()) && STONE.equals(event.getBlockType().getId())) {
                trial.breaks++;
                if (!trial.allow) event.setCancelled(true);
            }
        }
    }

    void use(PretendPlayer visitor, Runnable next) {
        builder = visitor.ref();
        for (int dx : new int[]{0, 5, 10}) {
            test.place(x + dx, y, z, STONE, UP);
            var at = new Vector3i(x + dx, y + 3, z);
            var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(Deployer.BLOCK, 1), at, RotationTuple.NONE);
            LiveMirror.generated(builder.getReference(), event);
            test.expect(!event.isCancelled() && at.equals(event.getTargetBlock())
                    && Blocks.place(world, at.x, at.y, at.z, Deployer.BLOCK, event.getRotation()), "place a hand as a player " + dx);
            test.place(x + dx, y + 4, z, "Kinetic_Creative_Motor", DOWN);
        }
        test.place(x + 5, y + 1, z, STONE, UP);
        test.place(x + 10, y + 1, z, "Furniture_Crude_Trapdoor", UP);
        test.later(5, () -> load(next));
    }

    private void load(Runnable next) {
        var build = Deployer.at(world, x, y + 3, z);
        var mine = Deployer.at(world, x + 5, y + 3, z);
        var owner = builder.getUuid();
        test.expect(owner.equals(build.owner()) && owner.equals(mine.clone().owner())
                && owner.equals(Deployer.CODEC.decode(Deployer.CODEC.encode(build, new ExtraInfo()), new ExtraInfo()).owner()),
            "two printed hands and a save remember their real builder");
        var pick = new ItemStack(PICK, 1).withMaxDurability(12).withDurability(12);
        test.expect(build.insert(new ItemStack(STONE, 2), false) == 2 && Deployers.toggleMode(world, x + 5, y + 3, z)
                && mine.insert(pick, false) == 1, "load protected hands");
        active = this;
        for (int dx : new int[]{0, 5, 10}) KineticSource.set(world, x + dx, y + 4, z, 256);
        test.when(() -> places > 0 && breaks > 0 && uses > 0, 60, () -> {
            test.expect(uses > 0 && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 10, y + 1, z)),
                "an empty hand cannot operate a trapdoor after the builder's use event is denied");
            test.expect(places > 0 && breaks > 0 && build.hand() != null && build.hand().getQuantity() == 2
                    && pick.equals(mine.hand()) && Blocks.isClear(Blocks.type(world, x, y + 1, z))
                    && Blocks.isClear(Blocks.type(world, x + 1, y + 1, z))
                    && STONE.equals(Blocks.type(world, x + 5, y + 1, z).getId()),
                "retargeted placement and cancelled mining spend no materials or wear");
            allow = true;
            test.when(() -> Blocks.state(world, x + 10, y + 1, z).startsWith("OpenDoor"), 45, () -> {
                test.expect(uses > 1 && Blocks.state(world, x + 10, y + 1, z).startsWith("OpenDoor"),
                    "only a fresh builder-authorised stroke opens the trapdoor");
                KineticSource.set(world, x + 10, y + 4, z, 0);
                doorChecked = true;
            });
            // Placement and mining can finish first. Keep the use listener and door until their own check runs.
            test.when(() -> doorChecked && !mine.products().isEmpty() && !Blocks.isClear(Blocks.type(world, x, y + 1, z)), 90, () -> {
                active = null;
                test.expect(places > 1 && breaks > 1 && build.hand() != null && build.hand().getQuantity() == 1
                        && STONE.equals(Blocks.type(world, x, y + 1, z).getId())
                        && Blocks.isClear(Blocks.type(world, x + 5, y + 1, z)) && mine.products().size() == 1,
                    "a fresh authorised stroke can build and mine in the same world at a distance");
                for (int dx : new int[]{0, 5, 10}) {
                    var hand = Deployer.at(world, x + dx, y + 3, z);
                    Deployers.toggleMode(world, x + dx, y + 3, z);
                    for (int slot = 0; slot < 3; slot++) hand.extract(99, s -> true, false);
                    for (int h = 4; h >= 0; h--) Blocks.place(world, x + dx, y + h, z, "air", UP);
                }
                test.later(4, () -> throwing(() -> melee("Weapon_Sword_Iron", "Physical", 10,
                        () -> melee("Weapon_Longsword_Flame", "Fire", 31, () -> serve(next)))));
            });
        });
    }

    private boolean inFlight() {
        return world.getEntityStore().getStore().forEachChunk(Projectile.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var pose = chunk.getComponent(i, TransformComponent.getComponentType());
                if (pose == null) continue;
                var at = pose.getPosition();
                if (Math.abs(at.x - x - 10.5) < 1.5 && Math.abs(at.z - z - .5) < 1.5
                        && at.y > y - 1 && at.y < y + 4) return true;
            }
            return false;
        });
    }

    private void throwing(Runnable next) {
        int column = x + 10;
        test.place(column, y - 1, z, STONE, UP);
        test.place(column, y + 3, z, Deployer.BLOCK, UP);
        test.place(column, y + 4, z, "Kinetic_Creative_Motor", DOWN);
        test.later(5, () -> {
            var arm = Deployer.at(world, column, y + 3, z);
            arm.bind(builder.getUuid());
            var knife = new ItemStack("Weapon_Kunai").withMaxDurability(12).withDurability(12);
            allow = false;
            active = this;
            test.expect(arm.insert(knife, false) == 1, "load a reusable thrown weapon in Use mode");
            KineticSource.set(world, column, y + 4, z, 256);
            test.when(() -> throwsChecked != 0, 45, () -> {
                test.expect(throwsChecked != 0 && knife.equals(arm.hand()) && !inFlight(),
                    "the builder's use event sees the actual knife and can veto a throw without wear");
                allow = true;
                int prior = throwsChecked;
                test.when(() -> arm.hand() != null && arm.hand().getDurability() < 12, 45, () -> {
                    test.expect(inFlight() && arm.hand() != null && arm.hand().getDurability() == 11,
                        "one native projectile leaves the hand into open air with one wear");
                    test.later(5, () -> {
                        test.expect(throwsChecked == prior + 1 && arm.hand() != null && arm.hand().getDurability() == 11,
                            "the throwing cooldown prevents a second use on the next stroke");
                        active = null;
                        for (int h : new int[]{4, 3, -1}) Blocks.place(world, column, y + h, z, "air", UP);
                        test.later(4, next);
                    });
                });
            });
        });
    }

    private void serve(Runnable next) {
        var ref = builder.getReference();
        var store = ref.getStore();
        var position = store.getComponent(ref, TransformComponent.getComponentType());
        var from = new Vector3d(position.getPosition());
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int hp = DefaultEntityStatTypes.getHealth();
        float before = stats.get(hp).get(), half = stats.get(hp).getMax() / 2;
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var previous = new MovementStates(motion.getMovementStates());
        var flags = new MovementStates(previous);
        flags.crouching = false;
        motion.setMovementStates(flags);
        test.place(x, y, z, STONE, UP);
        test.place(x, y + 3, z, Deployer.BLOCK, UP);
        test.place(x, y + 4, z, "Kinetic_Creative_Motor", DOWN);
        position.teleportPosition(new Vector3d(x + .5, y + 1.01, z + .5));
        test.later(5, () -> {
            var arm = Deployer.at(world, x, y + 3, z);
            arm.bind(builder.getUuid());
            var loaves = new ItemStack("Food_Bread", 3);
            stats.setStatValue(hp, half);
            test.expect(arm.insert(loaves, false) == 3, "load a player meal station");
            KineticSource.set(world, x, y + 4, z, 256);
            test.later(22, () -> {
                test.expect(loaves.equals(arm.hand()), "a standing visitor never consumes food");
                var ask = new MovementStates(motion.getMovementStates());
                ask.crouching = true;
                motion.setMovementStates(ask);
                stats.setStatValue(hp, half);
            });
            test.later(66, () -> {
                test.expect(loaves.withQuantity(2).equals(arm.hand()) && stats.get(hp).get() > half,
                    "one sustained crouch requests just one loaf and restores health · " + arm.hand() + " · " + stats.get(hp).get());
                motion.setMovementStates(previous);
                stats.setStatValue(hp, before);
                position.teleportPosition(from);
                for (int h = 4; h >= 0; h--) Blocks.place(world, x, y + h, z, "air", UP);
                next.run();
            });
        });
    }

    private void melee(String weapon, String kind, int power, Runnable next) {
        attacks = 0;
        cause = null;
        impact = -1;
        test.place(x, y, z, STONE, UP);
        for (var side : Direction.ALL) if (side.dy == 0) {
            for (int h = 1; h < 3; h++) test.place(x + side.dx, y + h, z + side.dz, STONE, UP);
        }
        test.place(x, y + 3, z, Deployer.BLOCK, UP);
        test.place(x, y + 4, z, "Kinetic_Creative_Motor", DOWN);
        test.later(5, () -> {
            var arm = Deployer.at(world, x, y + 3, z);
            arm.bind(builder.getUuid());
            var tool = new ItemStack(weapon).withMaxDurability(12).withDurability(12);
            var store = world.getEntityStore().getStore();
            var spawn = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + 1.01, z + .5), new Rotation3f());
            if (!test.expect(spawn != null && spawn.first().isValid() && Deployers.toggleMode(world, x, y + 3, z)
                    && arm.insert(tool, false) == 1, "set up a protected melee target")) {
                next.run();
                return;
            }
            victim = spawn.first();
            allow = false;
            active = this;
            KineticSource.set(world, x, y + 4, z, 128);
            test.when(() -> attacks > 0, 60, () -> {
                var profile = tool.getItem().getWeapon().getBasicDamageBreakdown();
                if (profile == null || profile.entries().isEmpty())
                    profile = com.hypixel.hytale.server.core.asset.type.item.config.damageData.WeaponDamageDataCollector
                        .calculate(tool.getItem(), com.hypixel.hytale.protocol.InteractionType.Primary);
                test.expect(profile != null && !profile.entries().isEmpty() && strength > 0
                    && strength >= profile.entries().getFirst().min() && strength <= profile.entries().getFirst().max(),
                    "the mechanical sword uses its primary attack data · " + strength + " · " + profile);
                test.expect(strength == power && kind.equals(cause) && impact >= 0,
                        "a single contact uses the opening damage and impact sound of " + weapon + " · "
                                + strength + " " + cause + " · " + impact);
                test.expect(attacks > 0 && tool.equals(arm.hand()) && victim.isValid() && arm.products().isEmpty(),
                    "the damage filter sees the actual builder and cancellation costs no wear");
                allow = true;
                test.when(() -> attacks > 1, 50, () -> {
                    active = null;
                    test.expect(attacks > 1 && arm.hand().getDurability() == 11,
                        "the next authorised blow costs exactly one use");
                    if (victim.isValid()) store.removeEntity(victim, RemoveReason.REMOVE);
                    for (int h = 4; h >= 0; h--) Blocks.place(world, x, y + h, z, "air", UP);
                    for (var side : Direction.ALL) if (side.dy == 0) {
                        for (int h = 1; h < 3; h++) Blocks.place(world, x + side.dx, y + h, z + side.dz, "air", UP);
                    }
                    test.later(4, next);
                });
            });
        });
    }
}
