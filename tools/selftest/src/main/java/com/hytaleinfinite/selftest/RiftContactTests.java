package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldRift;
import javax.annotation.Nonnull;
import org.bson.BsonDocument;
import org.bson.BsonInt64;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Exercise direct contact at the already collapsed, extended hole. Catch player damage before it applies. */
final class RiftContactTests {
    private static final ThreadLocal<RiftContactTests> ACTIVE = new ThreadLocal<>();

    static final class Guard extends DamageEventSystem {
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
        @Override public Query<EntityStore> getQuery() { return EntityStatMap.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> commands, @Nonnull Damage hit) {
            var trial = ACTIVE.get();
            if (trial == null || hit.getInitialAmount() < 100 || trial.world.getEntityStore().getStore() != store) return;
            var struck = chunk.getReferenceTo(i);
            if (!struck.equals(trial.owner.ref().getReference()) && !struck.equals(trial.bird) && !struck.equals(trial.pet)
                    && (trial.guest.ref() == null || !struck.equals(trial.guest.ref().getReference()))) return;
            if (struck.equals(trial.owner.ref().getReference())) {
                trial.self++;
            } else if (hit.getSource() instanceof Damage.EntitySource source && source.getRef().equals(trial.owner.ref().getReference())) {
                if (struck.equals(trial.bird)) {
                    trial.wild++;
                    if (trial.pass) return;
                } else if (struck.equals(trial.pet)) trial.tame++;
                else if (trial.guest.ref() != null && struck.equals(trial.guest.ref().getReference())) trial.visitor++;
            }
            hit.setCancelled(true);
        }
    }

    private final SelfTest test;
    private final World world;
    private final long pos;
    private final PretendPlayer owner;
    private final PretendPlayer guest = new PretendPlayer(897);
    private final Vector3i here;
    private final Vector3d middle;
    private final int gap;
    private Ref<EntityStore> bird, pet;
    private int wild, tame, visitor, self, denied;
    private boolean protect, pass;

    RiftContactTests(SelfTest test, World world, long pos, PretendPlayer owner) {
        this.test = test;
        this.world = world;
        this.pos = pos;
        this.owner = owner;
        here = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        middle = new Vector3d(here.x + .5, here.y, here.z + .5);
        gap = Math.max(10, world.getTps() / 2);
    }

    private BsonDocument save() {
        return FieldRift.CODEC.encode(Accelerators.rift(world, pos), new ExtraInfo()).asDocument();
    }

    @SuppressWarnings("unchecked")
    private void load(BsonDocument data) {
        var type = (ComponentType<ChunkStore, FieldRift>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryFieldRift");
        var block = BlockModule.getBlockEntity(world, here.x, here.y, here.z);
        block.getStore().putComponent(block, type, FieldRift.CODEC.decode(data, new ExtraInfo()).clone());
    }

    private boolean armed() { return save().containsKey("Contact"); }
    private void near() { owner.stand(middle.x - 3, middle.y, middle.z); }
    private void pause(boolean high) {
        test.place(here.x + 1, here.y, here.z, high ? "Signals_Constant" : "air", Direction.UP);
    }

    private void click() { click(owner); }

    private void click(PretendPlayer player) {
        var ref = player.ref().getReference();
        boolean[] hit = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (ref.equals(chunk.getReferenceTo(i))) hit[0] = Accelerators.wrenchRift(world, buffer, ref, new Vector3i(here));
            }
        });
        test.expect(hit[0], "dispatch a crouched wrench click on the collapsed gate");
    }

    void run(Runnable done) {
        var ref = owner.ref().getReference();
        var store = ref.getStore();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var before = new MovementStates(motion.getMovementStates());
        var crouch = new MovementStates(before);
        crouch.crouching = true;
        byte previous = hotbar.getActiveSlot();
        hotbar.setActiveSlot((byte) 0, ref, store);
        var held = hotbar.getInventory().getItemStack((short) 0);
        var tool = new ItemStack(WrenchInteraction.ID);
        hotbar.getInventory().setItemStackForSlot((short) 0, tool, false);
        motion.setMovementStates(crouch);
        near();
        boolean pvp = world.getWorldConfig().isPvpEnabled();
        GameMode mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var original = save();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !Accelerators.RIFT.equals(c.action())) return Decision.PASS;
            if (c.kind() == Kind.BREAK) return Decision.DENY;
            if (c.kind() != Kind.ATTACK || !protect) return Decision.PASS;
            if (owner.ref().getUuid().equals(c.builder()) && here.equals(c.x(), c.y(), c.z())
                    && "Chicken".equals(c.product())) denied++;
            return Decision.DENY;
        });
        Runnable restore = () -> {
            CanisterTests.FORBID.remove();
            ACTIVE.remove();
            policy.close();
            if (guest.ref() != null) Universe.get().removePlayer(guest.ref());
            if (bird != null && bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
            if (pet != null && pet.isValid()) store.removeEntity(pet, RemoveReason.REMOVE);
            world.getWorldConfig().setPvpEnabled(pvp);
            if (store.getComponent(ref, Player.getComponentType()).getGameMode() != mode) Player.setGameMode(ref, mode, store);
            hotbar.getInventory().setItemStackForSlot((short) 0, held, false);
            hotbar.setActiveSlot(previous, ref, store);
            motion.setMovementStates(before);
            near();
            // The growth and restart fixtures inherit the owner's fresh approval at this very site.
            if (!armed()) load(original);
            done.run();
        };
        test.expect(!armed() && Accelerators.rift(world, pos).extended(),
            "an existing extended hole has no automatic permission for contact damage");
        test.expect(Inspector.inspect(world, here.x, here.y, here.z).stream()
                .anyMatch(line -> line.contains("contact") && line.toLowerCase().contains("crouch")),
            "the Probe advertises a separate opt-in for lethal contact");
        CanisterTests.FORBID.set(here);
        click();
        test.later(gap, () -> {
            CanisterTests.FORBID.remove();
            test.expect(original.equals(save()), "a native Use veto leaves both contact and reach untouched");
            click();
            hotbar.getInventory().setItemStackForSlot((short) 0, new ItemStack("Rock_Stone"), false);
        });
        test.later(2 * gap, () -> {
            hotbar.getInventory().setItemStackForSlot((short) 0, tool, false);
            click();
        });
        test.later(3 * gap, () -> {
            test.expect(original.equals(save()), "the first authorized click only warns, without changing old reach");
            click();
        });
        test.later(4 * gap, () -> {
            if (!test.expect(armed() && Accelerators.rift(world, pos).extended(),
                    "a second deliberate crouch-wrench arms only direct contact")) {
                restore.run();
                return;
            }
            var snapshot = save();
            var elsewhere = save();
            elsewhere.getDocument("Contact").put("Gate", new BsonInt64(BlockPos.offset(pos, Direction.WEST)));
            load(elsewhere);
            test.expect(Inspector.inspect(world, here.x, here.y, here.z).stream().anyMatch(line -> line.contains("Safe contact")),
                "a contact grant from a different cell cannot activate a copied hole");
            load(snapshot);
            test.expect(armed() && Inspector.inspect(world, here.x, here.y, here.z).stream()
                    .anyMatch(line -> line.toLowerCase().contains("lethal")),
                "contact authorization survives a save and clone at the original site and warns in the Probe");
            ACTIVE.set(this);
            guest.join();
            test.when(guest::hasJoined, 20 * world.getTps(), () -> {
                if (!test.expect(guest.hasJoined(), "connect a separate visitor for the PvP checks")) {
                    restore.run();
                    return;
                }
                guest.keepUp(true);
                var other = guest.ref().getReference();
                Player.setGameMode(other, GameMode.Adventure, store);
                guest.stand(middle.x - 4, middle.y, middle.z);
                var visitor = store.getComponent(other, Player.getComponentType());
                var guestBar = store.getComponent(other, InventoryComponent.Hotbar.getComponentType());
                guestBar.setActiveSlot((byte) 0, other, store);
                guestBar.getInventory().setItemStackForSlot((short) 0, tool, false);
                var guestMotion = store.getComponent(other, MovementStatesComponent.getComponentType());
                guestMotion.getMovementStates().crouching = true;
                click(guest);
                new RiftPullPermitTests(test, world, pos, guest).click();
                test.later(2 * world.getTps(), () -> test.when(() -> !visitor.hasSpawnProtection(), 15 * world.getTps(), () -> {
                    test.expect(armed(), "a visitor with a wrench cannot change another player's contact setting");
                    test.expect(guest.messages().contains("circuitry.accelerator.pausePulls") && !RiftPullPermitTests.running(world, pos),
                        "the visitor cannot authorize unattended pulls at another owner's gate");
                    guestBar.getInventory().clear();
                    guestMotion.getMovementStates().crouching = false;
                    test.expect(!visitor.hasSpawnProtection() && store.getComponent(other, Invulnerable.getComponentType()) == null,
                        "wait for the visitor's native spawn protection to expire");
                    players(restore);
                }));
            });
        });
    }

    private void players(Runnable done) {
        var actor = owner.ref().getReference();
        var other = guest.ref().getReference();
        var store = actor.getStore();
        world.getWorldConfig().setPvpEnabled(false);
        Player.setGameMode(actor, GameMode.Creative, store);
        guest.stand(middle.x, middle.y, middle.z);
        owner.stand(middle.x, middle.y, middle.z);
        test.later(gap, () -> {
            test.expect(self == 0 && visitor == 0, "a signal keeps armed contact paused");
            pause(false);
        });
        test.later(2 * gap, () -> {
            test.expect(self == 0 && visitor == 0, "Creative stays immune and PvP-off protects visitors");
            Player.setGameMode(actor, GameMode.Adventure, store);
        });
        test.later(3 * gap, () -> {
            test.expect(self > 0 && visitor == 0, "the consenting owner alone can take environmental contact with PvP off");
            near();
            guest.stand(middle.x - .55, middle.y, middle.z);
            world.getWorldConfig().setPvpEnabled(true);
        });
        test.later(4 * gap, () -> {
            test.expect(visitor == 0, "an overlapping hitbox with feet outside the centre stays safe in PvP");
            guest.stand(middle.x, middle.y, middle.z);
        });
        test.later(5 * gap, () -> {
            test.expect(visitor > 0 && other.isValid() && store.getComponent(other, DeathComponent.getComponentType()) == null,
                "PvP-on contact is attributed to the owner and obeys the native damage veto · hits " + visitor
                    + " at " + store.getComponent(other, TransformComponent.getComponentType()).getPosition());
            // Keep both players outside the bird's attention range. An active marked
            // target is deliberately ineligible, even if the bird has no inventory.
            guest.stand(middle.x + 20, middle.y, middle.z);
            owner.stand(middle.x + 21, middle.y, middle.z);
            animals(done);
        });
    }

    private void animals(Runnable done) {
        var store = world.getEntityStore().getStore();
        protect = true;
        // Give both birds a floor. At an open hole gravity carries their feet into the lower
        // cell between a move and the following rift tick, which is correctly outside contact.
        boolean temporaryFloor = Blocks.type(world, here.x, here.y - 1, here.z) == BlockType.EMPTY;
        if (temporaryFloor) test.place(here.x, here.y - 1, here.z, "Rock_Stone", Direction.UP);
        bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(middle), new Rotation3f()).first();
        pet = NPCPlugin.get().spawnNPC(store, "Tamed_Chicken", null, new Vector3d(middle), new Rotation3f()).first();
        for (int t = 1; t < 6 * gap; t++) test.later(t, () -> {
            if (bird.isValid() && store.getComponent(bird, DeathComponent.getComponentType()) == null)
                store.getComponent(bird, TransformComponent.getComponentType()).teleportPosition(new Vector3d(middle));
            if (pet.isValid()) store.getComponent(pet, TransformComponent.getComponentType()).teleportPosition(new Vector3d(middle));
        });
        test.later(gap, () -> {
            test.expect(denied > 0 && wild == 0, "a claim prevents all damage at a live contact site");
            protect = false;
            CanisterTests.FORBID.set(here);
        });
        test.later(2 * gap, () -> {
            CanisterTests.FORBID.remove();
            test.expect(wild == 0, "a later native Use veto blocks an already armed operator");
            store.putComponent(bird, InventoryComponent.Hotbar.getComponentType(), new InventoryComponent.Hotbar((short) 3));
            store.getComponent(bird, InventoryComponent.Hotbar.getComponentType()).getInventory()
                .setItemStackForSlot((short) 1, new ItemStack("Rock_Stone"), false);
        });
        test.later(3 * gap, () -> {
            test.expect(wild == 0, "even a single item carried by a wild mob protects it");
            store.getComponent(bird, InventoryComponent.Hotbar.getComponentType()).getInventory().clear();
            store.putComponent(bird, InventoryComponent.Tool.getComponentType(), new InventoryComponent.Tool((short) 3));
            store.getComponent(bird, InventoryComponent.Tool.getComponentType()).getInventory()
                .setItemStackForSlot((short) 1, new ItemStack(WrenchInteraction.ID), false);
        });
        test.later(4 * gap, () -> {
            var tools = store.getComponent(bird, InventoryComponent.Tool.getComponentType()).getInventory();
            test.expect(wild == 0 && !tools.isEmpty(), "a tool outside the combined storage group also prevents contact");
            tools.clear();
        });
        test.later(5 * gap, () -> {
            test.expect(wild > 0 && store.getComponent(bird, DeathComponent.getComponentType()) == null,
                "the native damage filter can keep an unprotected creature alive · hits " + wild
                    + " at " + store.getComponent(bird, TransformComponent.getComponentType()).getPosition());
            pass = true;
        });
        test.later(6 * gap, () -> {
            test.expect(!bird.isValid() || store.getComponent(bird, DeathComponent.getComponentType()) != null,
                "a permitted direct hit is lethal to exposed wildlife");
            test.expect(tame == 0 && pet.isValid(), "a tamed creature in the same block stays safe");
            pause(true);
            near();
        });
        test.later(7 * gap, () -> {
            if (temporaryFloor) test.place(here.x, here.y - 1, here.z, "air", Direction.UP);
            var motion = owner.ref().getReference().getStore().getComponent(owner.ref().getReference(), MovementStatesComponent.getComponentType());
            motion.getMovementStates().crouching = true;
            click();
        });
        test.later(8 * gap, () -> {
            test.expect(!armed() && Accelerators.rift(world, pos).extended(), "one crouch-wrench disarms without changing reach");
            click();
        });
        test.later(9 * gap, () -> {
            test.expect(!armed(), "disarming clears the earlier warning and approval");
            click();
        });
        test.later(10 * gap, () -> {
            test.expect(armed(), "the same owner explicitly re-arms the paused hole before shutdown");
            done.run();
        });
    }
}
