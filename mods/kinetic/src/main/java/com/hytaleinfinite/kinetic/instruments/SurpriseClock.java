package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.ExplosionConfig;
import com.hypixel.hytale.server.core.entity.ExplosionUtils;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import org.bson.BsonDocument;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A one-shot timepiece. Dispatch after the instrument pass so all links see a consistent frame. */
final class SurpriseClock {
    static void burst(World world, Instruments.Station at) {
        int x = x(at.pos()), y = y(at.pos()), z = z(at.pos());
        if (Instrument.at(world, x, y, z) != at.device() || at.rpm(world) == 0
            || !Instruments.SURPRISE.equals(Instruments.block(world, x, y, z))) return;
        var config = ExplosionConfig.CODEC.decode(BsonDocument.parse("""
            {
              "SoundEventId": "SFX_Explosion_Boomshroom",
              "Particles": [{"SystemId": "Explosion_Barrel"}],
              "DamageEntities": true, "EntityDamage": 18.0, "EntityDamageRadius": 3,
              "DamageBlocks": %s, "BlockDamageRadius": 3, "BlockDropChance": 1.0,
              "DetonateExplosiveBlocks": false
            }
            """.formatted(KineticSettings.current().clockBlockDamage())));
        if (config == null || !Blocks.place(world, x, y, z, "air", Direction.UP)) return;
        ExplosionUtils.performExplosion(Damage.NULL_SOURCE, new Vector3d(x + .5, y + .5, z + .5), new Rotation3f(),
            config, null, world.getEntityStore().getStore(), world.getChunkStore().getStore());
    }
}
