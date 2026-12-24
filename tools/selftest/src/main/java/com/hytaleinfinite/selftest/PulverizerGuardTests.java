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
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import javax.annotation.Nonnull;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Exercise deliberate guard removal, genuine paid grinding and native damage events. */
final class PulverizerGuardTests {
    private static final String ID = PulverizerPage.ID;
    private static final ThreadLocal<PulverizerGuardTests> ACTIVE = new ThreadLocal<>();

    static final class Guard extends DamageEventSystem {
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
        @Override public Query<EntityStore> getQuery() { return EntityStatMap.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> commands, @Nonnull Damage hit) {
            var t = ACTIVE.get();
            if (t == null || t.world.getEntityStore().getStore() != store) return;
            var struck = chunk.getReferenceTo(i);
            var builder = t.owner.ref() == null ? null : t.owner.ref().getReference();
            if (!struck.equals(t.bird) && !struck.equals(t.pet) && !struck.equals(builder)
                    && !struck.equals(t.guest.ref().getReference())) return;
            if (hit.getInitialAmount() != 1) t.wrongDamage++;
            if (struck.equals(builder)) t.self++;
            else if (!(hit.getSource() instanceof Damage.EntitySource s) || !s.getRef().equals(builder)) t.wrongDamage++;
            else if (struck.equals(t.bird)) {
                t.wild++;
                if (t.allowHit) {
                    t.allowHit = false;
                    return;
                }
            } else if (struck.equals(t.pet)) t.tame++;
            else t.visitor++;
            hit.setCancelled(true);
        }
    }

    private final SelfTest test;
    private final World world;
    private final int x, y, z, gap;
    private final PretendPlayer owner = new PretendPlayer(917);
    private final PretendPlayer guest = new PretendPlayer(918);
    private Ref<EntityStore> bird, pet;
    private int self, visitor, wild, tame, wrongDamage, denied, refused;
    private boolean allowHit, protect, locked;
    private float before;

    PulverizerGuardTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        gap = Math.max(12, world.getTps() * 2 / 3);
    }

    private PoweredMachine mill(int dx) { return PoweredMachines.at(world, x + dx, y, z); }
    private BsonDocument save(int dx) { return PoweredMachine.CODEC.encode(mill(dx), new ExtraInfo()).asDocument(); }

    @SuppressWarnings("unchecked")
    private void load(int dx, BsonDocument data) {
        var type = (ComponentType<ChunkStore, PoweredMachine>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryMachine");
        var block = BlockModule.getBlockEntity(world, x + dx, y, z);
        block.getStore().putComponent(block, type, PoweredMachine.CODEC.decode(data, new ExtraInfo()).clone());
    }

    private boolean exposed(int dx) {
        return Inspector.inspect(world, x + dx, y, z).stream().anyMatch(s -> s.contains("Rollers exposed"));
    }

    private Player body(PretendPlayer who) {
        var actor = who.ref().getReference();
        return actor.getStore().getComponent(actor, Player.getComponentType());
    }

    private void open(PretendPlayer who) {
        who.open(PulverizerPage.open(who.ref(), BlockModule.getBlockEntity(world, x, y, z)));
    }

    private void signal(boolean on) { test.place(x, y, z + 1, on ? "Signals_Constant" : "air", Direction.UP); }

    void run(Runnable done) {
        for (int dx : new int[]{0, 3}) {
            test.place(x + dx, y, z, "air", Direction.UP);
            test.place(x + dx, y + 1, z, "air", Direction.UP);
            test.place(x + dx, y + 2, z, "air", Direction.UP);
        }
        signal(false);
        owner.join();
        guest.join();
        test.when(() -> owner.hasJoined() && guest.hasJoined(), world.getTps() * 20, () -> {
            if (!test.expect(owner.hasJoined() && guest.hasJoined(), "join a Pulverizer installer and a visitor")) {
                done.run();
                return;
            }
            var actor = owner.ref().getReference();
            var store = actor.getStore();
            owner.keepUp(true);
            guest.keepUp(true);
            owner.stand(x - 2, y + 1, z + .5);
            guest.stand(x - 3, y + 1, z + .5);
            test.place(x + 3, y, z, ID, Direction.UP);
            test.expect(owner.place(new ItemStack(ID), new Vector3i(x, y, z), RotationTuple.NONE),
                "place a Pulverizer through the builder event");
            var rule = MachinePermissions.register(c -> {
                if (c.world() != world || !ID.equals(c.action()) || c.x() != x || c.z() != z) return Decision.PASS;
                if (locked && c.kind() == Kind.USE && "Expose rollers".equals(c.product())) {
                    refused++;
                    return Decision.DENY;
                }
                if (c.kind() != Kind.ATTACK || !protect || !owner.ref().getUuid().equals(c.builder())
                        || c.y() != y + 1) return Decision.PASS;
                denied++;
                return Decision.DENY;
            });
            boolean pvp = world.getWorldConfig().isPvpEnabled();
            Runnable restore = () -> {
                CanisterTests.FORBID.remove();
                ACTIVE.remove();
                rule.close();
                world.getWorldConfig().setPvpEnabled(pvp);
                if (bird != null && bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
                if (pet != null && pet.isValid()) store.removeEntity(pet, RemoveReason.REMOVE);
                Universe.get().removePlayer(guest.ref());
                if (owner.ref() != null) Universe.get().removePlayer(owner.ref());
                done.run();
            };
            test.later(6, () -> {
                test.expect(save(0).containsKey("Builder") && !save(3).containsKey("Builder") && !exposed(0) && !exposed(3),
                    "only the installed Pulverizer records a builder, both start guarded");
                open(owner);
                guest.open(PulverizerPage.open(guest.ref(), BlockModule.getBlockEntity(world, x + 3, y, z)));
            });
            test.later(14, () -> {
                test.expect("Guard on".equals(owner.text("RollersText")), "the Pulverizer page advertises guarded rollers");
                locked = true;
                guest.click("Rollers");
                owner.click("Rollers");
            });
            test.later(24, () -> {
                test.expect(refused > 0 && "Guard on".equals(owner.text("RollersText")),
                    "a Use policy can refuse even the first request to expose the rollers");
                locked = false;
                guest.click("Rollers");
                CanisterTests.FORBID.set(new Vector3i(x, y, z));
                owner.click("Rollers");
            });
            test.later(34, () -> {
                CanisterTests.FORBID.remove();
                test.expect("Guard on".equals(owner.text("RollersText")), "a native Use veto cannot prime a guard change");
                test.expect("Guard on".equals(guest.text("RollersText")) && !exposed(3) && !save(3).containsKey("Builder"),
                    "two clicks on an older unowned Pulverizer cannot claim it or remove the guard");
                guest.dismiss();
            });
            test.later(44, () -> open(guest));
            test.later(54, () -> {
                owner.click("Rollers");
                guest.click("Rollers");
            });
            test.later(64, () -> {
                test.expect(!exposed(0) && "Confirm!".equals(owner.text("RollersText"))
                        && owner.text("Status").contains("Crushing hazard"),
                    "the first click only warns about crushing");
                guest.click("Rollers");
            });
            test.later(74, () -> {
                test.expect(!exposed(0), "a visitor cannot accept another player's crushing risk");
                owner.click("Rollers");
            });
            test.later(86, () -> {
                if (!test.expect(exposed(0) && "Exposed!".equals(owner.text("RollersText")),
                        "the builder's second click exposes only this machine")) {
                    restore.run();
                    return;
                }
                guest.dismiss();
                owner.dismiss();
                var active = save(0);
                load(3, active);
                load(0, active);
                test.expect(exposed(0) && !exposed(3), "exposure survives same-site save and clone but never follows a moved copy");
                test.when(() -> !body(owner).hasSpawnProtection() && !body(guest).hasSpawnProtection(),
                    world.getTps() * 15, () -> operation(restore));
            });
        });
    }

    private void operation(Runnable done) {
        ACTIVE.set(this);
        world.getWorldConfig().setPvpEnabled(false);
        owner.stand(x + .5, y + 1, z + .5);
        guest.stand(x + .5, y + 1, z + .5);
        test.later(gap, () -> {
            test.expect(self == 0 && visitor == 0, "idle exposed rollers are harmless");
            machineMode(GameMode.Creative);
            mill(0).restoreEnergy(25_000);
            mill(0).input().setItemStackForSlot((short) 0, new ItemStack("Ore_Iron", 32), false);
        });
        test.later(2 * gap, () -> {
            test.expect(mill(0).status() == PoweredMachine.Status.WORKING && mill(0).getAmount() < 25_000
                    && self == 0 && visitor == 0, "paid grinding protects Creative and PvP-off visitors");
            machineMode(GameMode.Adventure);
        });
        test.later(3 * gap, () -> {
            test.expect(self >= 1 && self <= 2 && visitor == 0, "a consenting builder alone takes a point each half-second in PvE");
            before = self;
            signal(true);
        });
        test.later(4 * gap, () -> {
            test.expect(mill(0).progressShare() > 0 && mill(0).status() != PoweredMachine.Status.WORKING
                    && before == self && visitor == 0, "a paused batch keeps progress without contact damage");
            owner.stand(x - 2, y + 1, z + .5);
            world.getWorldConfig().setPvpEnabled(true);
            protect = true;
            signal(false);
        });
        test.later(5 * gap, () -> {
            test.expect(denied > 0 && visitor == 0, "a claim over the rollers can block a live attack in PvP");
            protect = false;
            CanisterTests.FORBID.set(new Vector3i(x, y, z));
        });
        test.later(6 * gap, () -> {
            CanisterTests.FORBID.remove();
            test.expect(visitor == 0, "a native Use veto also blocks already exposed rollers");
        });
        test.later(7 * gap, () -> {
            test.expect(visitor > 0 && wrongDamage == 0, "PvP visitor hits carry the builder's identity and exactly one damage");
            before = visitor;
            guest.stand(x + .5, y + 1.2, z + .5);
        });
        test.later(8 * gap, () -> {
            test.expect(before == visitor, "hovering above the rollers is safe");
            guest.stand(x + 20, y + 1, z + .5);
            owner.stand(x + 21, y + 1, z + .5);
            wildlife(done);
        });
    }

    private void machineMode(GameMode mode) {
        var ref = owner.ref().getReference();
        Player.setGameMode(ref, mode, ref.getStore());
    }

    private float health() {
        return bird.getStore().getComponent(bird, EntityStatMap.getComponentType())
            .get(DefaultEntityStatTypes.getHealth()).get();
    }

    private void wildlife(Runnable done) {
        var store = world.getEntityStore().getStore();
        var at = new Vector3d(x + .5, y + 1, z + .5);
        bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(at), new Rotation3f()).first();
        pet = NPCPlugin.get().spawnNPC(store, "Tamed_Chicken", null, new Vector3d(at), new Rotation3f()).first();
        for (int t = 1; t < 3 * gap; t++) test.later(t, () -> {
            for (var mob : java.util.List.of(bird, pet)) {
                store.getComponent(mob, TransformComponent.getComponentType()).teleportPosition(new Vector3d(at));
            }
        });
        test.later(gap, () -> {
            test.expect(wild > 0 && tame == 0 && wrongDamage == 0, "a native damage filter spares a wild bird and a tamed one is never hit");
            before = health();
            allowHit = true;
        });
        test.later(2 * gap, () -> {
            test.expect(before - health() == 1 && !allowHit && tame == 0, "one permitted grinding hit removes one health");
            owner.stand(x - 2, y + 1, z + .5);
            open(owner);
        });
        test.later(3 * gap, () -> owner.click("Rollers"));
        test.later(4 * gap, () -> {
            test.expect(!exposed(0) && "Guard on".equals(owner.text("RollersText")), "one click closes the guard without stopping production");
            owner.dismiss();
            owner.stand(x + .5, y + 1, z + .5);
            before = self;
        });
        test.later(5 * gap, () -> {
            test.expect(before == self && mill(0).status() == PoweredMachine.Status.WORKING,
                "a guarded Pulverizer still grinds with someone standing on it");
            owner.stand(x - 2, y + 1, z + .5);
            open(owner);
        });
        test.later(6 * gap, () -> owner.click("Rollers"));
        test.later(7 * gap, () -> owner.click("Rollers"));
        test.later(8 * gap, () -> {
            test.expect(exposed(0), "restore the live roller hazard for an offline-owner check");
            before = visitor;
            Universe.get().removePlayer(owner.ref());
            guest.stand(x + .5, y + 1, z + .5);
        });
        test.later(10 * gap, () -> {
            test.expect(owner.ref() == null && visitor == before && wrongDamage == 0
                    && mill(0).status() == PoweredMachine.Status.WORKING,
                "an exposed and powered Pulverizer cannot attack with the builder offline");
            done.run();
        });
    }
}
