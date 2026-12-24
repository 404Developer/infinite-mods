package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.RefineryTaint;
import com.hytaleinfinite.circuitry.reactor.BlastWave;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Carry the builder identity through the entire blast. An unloaded or protected cell is never edited. */
record SoulOverload(@Nullable UUID owner) implements BlastWave.Guard {
    static boolean detonate(World world, int x, int y, int z, SoulMachine machine) {
        var blast = new SoulOverload(machine.ownerId());
        var block = Blocks.type(world, x, y, z);
        if (block == null || !blast.permitBreak(world, x, y, z, block)
                || SoulMachines.at(world, x, y, z) != machine
                || !java.util.Objects.equals(machine.ownerId(), blast.owner)) return false;
        int radius = Math.clamp((int) Math.sqrt(machine.souls() - 50), 1, BlastWave.MAX_RADIUS);
        // The registered removal observer releases each inventoried item exactly once.
        if (!Blocks.place(world, x, y, z, "air", Direction.UP)) return false;
        RefineryTaint.overload(world, BlockPos.pack(x, y, z), radius, blast.owner);
        var center = new Vector3d(x + .5, y + .5, z + .5);
        if (!world.getPlayerRefs().isEmpty()) {
            var store = world.getEntityStore().getStore();
            ParticleUtil.spawnParticleEffect("Explosion_Barrel", center, store);
            int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Explosion_Boomshroom_Barrel", -1);
            if (sound >= 0) SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, center.x, center.y, center.z, 1, 1, store);
        }
        blast.shock(world, center, radius);
        BlastWave.start(world, BlockPos.pack(x, y, z), radius, blast);
        return true;
    }

    @Nullable private Ref<EntityStore> builder(World world) {
        if (owner == null) return null;
        for (var player : world.getPlayerRefs()) {
            if (!owner.equals(player.getUuid())) continue;
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore()) return ref;
        }
        return null;
    }

    private boolean permits(World world, int x, int y, int z, BlockType block, Kind kind) {
        return !MachinePermissions.registered() || MachinePermissions.check(new MachinePermissions.Contact(
            world, owner, x, y, z, Direction.DOWN, kind, SoulMachine.CRUCIBLE, block, ItemStack.EMPTY, ""))
            != MachinePermissions.Decision.DENY;
    }

    private boolean permitBreak(World world, int x, int y, int z, BlockType block) {
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(block) || BlockBreaking.hardness(block) < 0
                || !permits(world, x, y, z, block, Kind.BREAK)) return false;
        var ref = builder(world);
        if (ref != null) {
            var event = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(x, y, z), block);
            BlockBreaks.consult(ref, event);
            if (!ref.isValid() || event.isCancelled() || event.getBlockType() != block
                    || event.getChunkGrid() != world.getChunkStore() || !new Vector3i(x, y, z).equals(event.getTargetBlock())
                    || !permits(world, x, y, z, block, Kind.BREAK)) return false;
        }
        return Blocks.type(world, x, y, z) == block;
    }

    @Override public boolean allowed(World world, int x, int y, int z, BlockType block) {
        return block.getBench() == null && block.getBlockEntity() == null
            && BlockModule.getBlockEntity(world, x, y, z) == null && Blocks.spaces(world, x, y, z).length == 1
            && permitBreak(world, x, y, z, block);
    }

    private void shock(World world, Vector3d center, int radius) {
        int range = radius + 2;
        var store = world.getEntityStore().getStore();
        var source = builder(world);
        for (var ref : Creatures.touching(world, new Vector3d(center).sub(range, range, range),
                new Vector3d(center).add(range, range, range))) {
            if (!ref.isValid()) continue;
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body == null) continue;
            var point = body.getPosition();
            double distance = point.distance(center);
            if (!(distance < range)) continue;
            if (store.getComponent(ref, Player.getComponentType()) != null && !world.getWorldConfig().isPvpEnabled()) {
                var user = store.getComponent(ref, PlayerRef.getComponentType());
                if (user == null || !user.getUuid().equals(owner)) continue;
            }
            int x = (int) Math.floor(point.x), y = (int) Math.floor(point.y), z = (int) Math.floor(point.z);
            var block = Blocks.type(world, x, y, z);
            if (block != null && permits(world, x, y, z, block, Kind.ATTACK)) {
                Creatures.hurt(world, ref, "Explosion", (float) ((range - distance) * 8), ref.equals(source) ? null : source);
            }
        }
    }
}
