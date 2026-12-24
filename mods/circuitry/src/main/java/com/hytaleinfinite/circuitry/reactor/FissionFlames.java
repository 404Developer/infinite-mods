package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import org.joml.Vector3d;

/** Four seconds of local surface heat. A permanent fire block would apply unguarded collision damage. */
final class FissionFlames {
    private static final WorldCache<FissionFlames> ACTIVE = new WorldCache<>();
    private static final int MAX_FIRES = 128;
    private static final String FIRE = "Deco_Fire";
    private final ArrayList<Site> fires = new ArrayList<>();
    private double elapsed;
    private record Site(int x, int y, int z, BlockSection section, String ground, double end, long origin, int reach) {
        boolean allowed(World world) {
            if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                    || Blocks.section(world, x, y, z) != section || Blocks.type(world, x, y, z) != BlockType.EMPTY
                    || Fluids.fluid(world, x, y, z) != null) return false;
            var support = Blocks.type(world, x, y - 1, z);
            return support != null && ground.equals(support.getId())
                && BlastWave.allowed(world, x, y - 1, z, support)
                && BlastWave.permits(world, x, y - 1, z, support, null, Kind.USE, FIRE)
                && BlastWave.permits(world, x, y, z, BlockType.EMPTY, null, Kind.PLACE, FIRE)
                && Blocks.type(world, x, y - 1, z) == support && Blocks.type(world, x, y, z) == BlockType.EMPTY;
        }

        void pulse(World world, Set<Ref<EntityStore>> struck) {
            var store = world.getEntityStore().getStore();
            ParticleUtil.spawnParticleEffect("Circuitry_Fission_Ember", new Vector3d(x + .5, y + .05, z + .5), store);
            var cause = DamageCause.getAssetMap().getAsset("Fire");
            if (cause == null || cause.doesBypassResistances()) return;
            var from = new Vector3d(x, y, z);
            var to = new Vector3d(x + 1, y + 1, z + 1);
            for (var ref : Creatures.touching(world, from, to)) {
                if (!ref.isValid() || struck.contains(ref) || store.getComponent(ref, Invulnerable.getComponentType()) != null
                        || store.getComponent(ref, PendingTeleport.getComponentType()) != null
                        || store.getComponent(ref, Teleport.getComponentType()) != null) continue;
                var player = store.getComponent(ref, Player.getComponentType());
                if (player != null && (player.getGameMode() != GameMode.Adventure || !world.getWorldConfig().isPvpEnabled()
                        || player.hasSpawnProtection())) continue;
                var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
                if (effects == null || immune(effects, "Immunity_Fire") || immune(effects, "Immunity_Environmental")) continue;
                var body = store.getComponent(ref, TransformComponent.getComponentType());
                if (body == null) continue;
                var at = body.getPosition();
                int a = (int) Math.floor(at.x), b = (int) Math.floor(at.y), c = (int) Math.floor(at.z);
                var target = Blocks.type(world, a, b, c);
                if (target == null || target.isUnknown() || !FissionFront.inRange(origin, reach, a, b, c)
                        || !BlastWave.permits(world, x, y, z, BlockType.EMPTY, null, Kind.ATTACK, FIRE)
                        || !BlastWave.permits(world, a, b, c, target, null, Kind.ATTACK, FIRE)
                        || !ref.isValid() || !Creatures.isIn(store, ref, from, to)) continue;
                struck.add(ref);
                Creatures.hurt(world, ref, "Fire", 4);
            }
        }
    }

    private static boolean immune(EffectControllerComponent effects, String id) {
        var effect = EntityEffect.getAssetMap().getAsset(id);
        return effect != null && effects.hasEffect(effect);
    }

    static void ignite(World world, int x, int y, int z, String ground, long origin, int reach) {
        if (y < 1 || y >= ChunkUtil.HEIGHT) return;
        var section = Blocks.section(world, x, y, z);
        if (section == null) return;
        var active = ACTIVE.computeIfAbsent(world, ignored -> new FissionFlames());
        if (active.fires.size() >= MAX_FIRES) return;
        var site = new Site(x, y, z, section, ground, active.elapsed + 4, origin, reach);
        if (site.allowed(world)) active.fires.add(site);
    }

    static void tick(World world) {
        var active = ACTIVE.get(world);
        if (active == null || active.fires.isEmpty()) return;
        double last = active.elapsed;
        active.elapsed += 1.0 / Math.max(1, world.getTps());
        if ((long) (last * 2) == (long) (active.elapsed * 2)) return;
        var struck = new HashSet<Ref<EntityStore>>();
        active.fires.removeIf(site -> active.elapsed > site.end || !site.allowed(world));
        for (var site : active.fires) site.pulse(world, struck);
    }
}
