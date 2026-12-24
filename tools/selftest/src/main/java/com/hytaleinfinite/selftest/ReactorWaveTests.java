package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSpawner;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.reactor.BlastWave;
import com.hytaleinfinite.circuitry.reactor.FissionCharge;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.circuitry.reactor.FissionReactor;
import org.bson.BsonDocument;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Disposable high-altitude fixture, isolated from the active reactor stacks and headed into loaded terrain. */
final class ReactorWaveTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private MachinePermissions.Registration shield;
    private long refused, flame;
    private int attackChecks, vetoes;
    private boolean denyHeat, extinguish;

    ReactorWaveTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private void place(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private boolean clear(int dx, int dy, int dz) {
        return Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz));
    }

    private boolean is(int dx, int dy, int dz, String id) {
        var block = Blocks.type(world, x + dx, y + dy, z + dz);
        return block != null && id.equals(block.getId());
    }

    private FissionCharge charge(int dx, int dz) { return FissionPlants.charge(world, x + dx, y, z + dz); }

    void schedule() {
        test.step(1, this::loadEdge);
        test.step(10, this::prepare);
        test.step(48, this::arm);
        test.step(41 + 5 * world.getTps(), this::creatures);
        test.step(55 + 5 * world.getTps(), () -> test.expect(charge(0, 0) == null && clear(0, 0, 0),
            "the detonator is consumed after five seconds"));
        test.step(98 + 5 * world.getTps(), this::core);
        test.step(48 + 24 * world.getTps(), this::after);
    }

    private void loadEdge() {
        // Load the gap between test yards here. Production waves have no chunk-loading authority.
        var gap = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x + 32, y, z);
        var end = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x + 96, y, z);
        test.when(() -> gap.isDone() && end.isDone(), 100, () -> {
            for (var load : java.util.List.of(gap, end)) {
                var ref = load.getNow(null);
                if (!test.expect(ref != null && ref.isValid(), "the directional test corridor is loaded")) return;
                ref.getStore().getComponent(ref, ChunkSection.getComponentType()).addKeepLoaded();
            }
            for (int dx = 2; dx <= 95; dx++) {
                if (dx != 2 && dx != 25 && !clear(dx, 0, 0)) place(dx, 0, 0, "air");
            }
            for (int dz = -1; dz <= 1; dz++) place(90, 8, dz, "Rock_Sandstone");
            place(95, 8, 0, "Rock_Sandstone");
            place(90, 7, 0, "Wood_Oak_Trunk");
            place(90, 6, 2, "Soil_Grass_Dry");
        });
    }

    private void prepare() {
        var ember = ParticleSystem.getAssetMap().getAsset("Circuitry_Fission_Ember");
        var effect = ember == null ? null : ember.toPacket();
        test.expect(effect != null && effect.lifeSpan == .5f && effect.spawners.length == 3
            && java.util.Arrays.stream(effect.spawners).allMatch(g -> ParticleSpawner.getAssetMap().getAsset(g.spawnerId) != null),
            "all three flame spawners load and the client effect ends after half a second");
        place(0, 0, 0, FissionCharge.SMALL);
        place(0, 0, -3, FissionCharge.LARGE);
        place(0, 0, 3, FissionCharge.SMALL);
        place(2, 0, 0, FissionCharge.LARGE);
        place(1, 0, 0, "Rock_Stone");
        place(-1, 0, 0, "Circuitry_Reactor_Wall");
        place(0, 0, 1, "Soil_Dirt");
        place(0, 0, -1, "Soil_Dirt");
        place(0, 16, 0, "Rock_Stone");
        for (int a = -4; a <= 9; a++) for (int d = -9; d <= 9; d++) {
            if (a * a + d * d <= 88 && !(a >= 0 && a <= 3 && d == 0)) place(a, 22, d, "Rock_Stone");
        }
        place(0, 22, 0, "Rock_Sandstone");
        place(1, 22, 0, "Rock_Stone");
        place(2, 22, 0, "Soil_Dirt");
        place(3, 22, 0, "Rock_Stone");
        place(0, 21, -3, "Circuitry_Reactor_Wall");
        place(25, 0, 0, "Circuitry_Reactor_Wall");
        place(25, 1, 0, "Circuitry_Reactor_Wall");
    }

    private boolean alive(Ref<EntityStore> ref) {
        return ref.isValid() && ref.getStore().getComponent(ref, DeathComponent.getComponentType()) == null;
    }

    private void creatures() {
        var store = world.getEntityStore().getStore();
        place(4, -1, -4, "Rock_Stone");
        place(4, -1, 4, "Rock_Stone");
        var a = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + 4.5, y + .01, z - 3.5), new Rotation3f());
        var b = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + 4.5, y + .01, z + 4.5), new Rotation3f());
        if (!test.expect(a != null && b != null && alive(a.first()) && alive(b.first()),
                "two equal-distance wildlife targets are present before the blast")) return;
        test.later(13, () -> {
            test.expect(!alive(a.first()) && alive(b.first()), "the blast obeys the wildlife attack denial at the target");
            if (a.first().isValid()) store.removeEntity(a.first(), RemoveReason.REMOVE);
            if (b.first().isValid()) store.removeEntity(b.first(), RemoveReason.REMOVE);
        });
    }

    private void arm() {
        var device = charge(0, 0);
        test.expect(device != null && !device.extended() && device.reach() == 14,
            "a fresh Fission Charge uses the original 14-block radius");
        var old = FissionCharge.CODEC.decode(BsonDocument.parse("{Large:true,Fuse:45}"), new ExtraInfo());
        var panel = FissionReactor.CODEC.decode(BsonDocument.parse("{Enabled:true,Failure:20}"), new ExtraInfo());
        panel.setExtended(true);
        test.expect(!old.extended() && old.reach() == 20 && old.fuse() == 45 && !panel.extended() && panel.enabled()
                && panel.failure() == 20 && BlastWave.extendedReach(9) == 40 && BlastWave.extendedReach(20) == 194,
            "old saves retain their blast range and cannot extend it mid-failure");
        device.setExtended(true);
        device.arm();
        device.setExtended(false);
        var saved = FissionCharge.CODEC.decode(FissionCharge.CODEC.encode(device, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.radius() == 14 && saved.extended() && saved.reach() == 95 && saved.fuse() == 100,
            "a primed charge retains the fuse and chosen reach on reload and refuses changes while armed");
        shield = MachinePermissions.register(c -> {
            if (c.world() != world) return MachinePermissions.Decision.PASS;
            int a = c.x() - x, b = c.y() - y, d = c.z() - z;
            if ("Deco_Fire".equals(c.product()) && b == 23) {
                if (c.kind() == Kind.PLACE) {
                    long pos = BlockPos.pack(c.x(), c.y(), c.z());
                    if (refused == 0) refused = pos;
                    if (refused == pos || extinguish) {
                        vetoes++;
                        return MachinePermissions.Decision.DENY;
                    }
                    flame = pos;
                }
                if (c.kind() == Kind.ATTACK) {
                    attackChecks++;
                    if (denyHeat) return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            }
            boolean deny = a == 0 && b == 0 && d == 3 && c.kind() == Kind.BREAK
                || (d > 0 || b >= 22) && c.kind() == Kind.ATTACK
                || a == 2 && b == 0 && d == 0 && c.kind() == Kind.USE
                || a == 1 && b == 22 && d == 0 && c.kind() == Kind.PLACE
                || a == 90 && b == 8 && d == -1 && c.kind() == Kind.PLACE
                || a == 90 && b == 8 && d == 1 && c.kind() == Kind.BREAK
                || a == 25 && b == 1 && d == 0 && c.kind() == Kind.BREAK;
            return deny ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS;
        });
    }

    private void core() {
        var second = charge(0, -3);
        test.expect(second != null && !second.extended() && second.radius() == 20 && second.fuse() > 0 && second.fuse() < 100,
            "an authorized blast starts the neighbouring Nova Charge's own fuse");
        test.expect(charge(2, 0) != null && charge(2, 0).fuse() == 0, "denying use prevents a second ignition");
        test.expect(clear(1, 0, 0) && clear(-1, 0, 0) && clear(0, 0, 1) && clear(0, 0, -1) && clear(0, 16, 0),
            "extended mode breaks blocks in the ordinary radius and beyond it");
        test.expect(is(0, 22, 0, "Kinetic_Clear_Glass") && is(2, 22, 0, "Soil_Dirt_Burnt")
                && is(3, 22, 0, "Rock_Magma_Cooled") && is(1, 22, 0, "Rock_Stone"),
            "the thermal rim changes sandstone, dirt and rock while obeying a separate placement denial");
        contact();
    }

    private static float health(Ref<EntityStore> ref) {
        return !ref.isValid() ? 0 : ref.getStore().getComponent(ref, EntityStatMap.getComponentType())
            .get(DefaultEntityStatTypes.getHealth()).get();
    }

    private void contact() {
        if (!test.expect(flame != 0 && refused != 0 && vetoes > 0,
                "the heated rim offers temporary fires and checks placement above the affected terrain")) return;
        long site = flame;
        var store = world.getEntityStore().getStore();
        var at = new Vector3d(BlockPos.x(site) + .5, BlockPos.y(site) + .03, BlockPos.z(site) + .5);
        var animal = NPCPlugin.get().spawnNPC(store, "Cow", null, new Vector3d(at), new Rotation3f());
        if (!test.expect(animal != null, "a test animal can stand in an active surface fire")) return;
        var cow = animal.first();
        var effects = store.getComponent(cow, EffectControllerComponent.getComponentType());
        effects.addEffect(cow, EntityEffect.getAssetMap().getAsset("Immunity_Fire"), 30f, OverlapBehavior.OVERWRITE, store);
        float hp = health(cow);
        int delay = Math.ceilDiv(world.getTps(), 2) + 3;
        test.later(delay, () -> {
            test.expect(health(cow) == hp, "an immune target crosses a fission flame safely");
            if (!cow.isValid()) return;
            effects.removeEffect(cow, EntityEffect.getAssetMap().getIndex("Immunity_Fire"), store);
            store.getComponent(cow, TransformComponent.getComponentType()).teleportPosition(new Vector3d(at));
            denyHeat = true;
            int checked = attackChecks;
            test.later(delay, () -> {
                test.expect(health(cow) == hp && attackChecks > checked, "an attack denial blocks contact heat");
                denyHeat = false;
                if (!cow.isValid()) return;
                store.getComponent(cow, TransformComponent.getComponentType()).teleportPosition(new Vector3d(at));
                test.later(delay, () -> {
                    var after = health(cow);
                    test.expect(after < hp && after > 0, "unprotected contact takes checked fire damage");
                    int before = vetoes;
                    extinguish = true;
                    if (cow.isValid()) store.getComponent(cow, TransformComponent.getComponentType()).teleportPosition(new Vector3d(at));
                    test.later(delay * 2, () -> {
                        test.expect(vetoes > before && health(cow) == after
                                && clear(BlockPos.x(site) - x, 23, BlockPos.z(site) - z),
                            "revoking permission extinguishes the fire without a lingering burn or orphan block");
                        if (cow.isValid()) store.removeEntity(cow, RemoveReason.REMOVE);
                    });
                });
            });
        });
    }

    private void after() {
        shield.close();
        var denied = charge(0, 3);
        test.expect(charge(0, -3) == null && denied != null && denied.fuse() == 0,
            "the chain finishes once and leaves the break-protected charge unarmed");
        test.expect(is(0, 21, -3, "Circuitry_Reactor_Wall"), "the secondary Nova keeps its ordinary 20-block radius");
        test.expect(clear(25, 0, 0) && is(25, 1, 0, "Circuitry_Reactor_Wall"),
            "a directional front reaches beyond the core and rim and checks claims on each target");
        test.expect(is(90, 8, 0, "Kinetic_Clear_Glass") && !is(90, 7, 0, "Wood_Oak_Trunk")
                && !is(90, 6, 2, "Soil_Grass_Dry"), "terminal scatter reaches the outer terrain beyond the narrow front");
        test.expect(is(90, 8, -1, "Rock_Sandstone") && is(90, 8, 1, "Rock_Sandstone")
                && is(95, 8, 0, "Rock_Sandstone"), "edge scatter respects both permissions and the advertised maximum reach");
    }
}
