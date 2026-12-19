package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.ProjectileInteraction;
import com.hypixel.hytale.protocol.SerialInteraction;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Reusable thrown weapons whose secondary use is a single projectile, optionally preceded
 * by one winding animation. Leave ammo, inventory changes, charges and branching interactions
 * with the player. Never borrow the operator's inventory, view direction or physical location. */
record HandThrow(ProjectileConfig projectile, float seconds) {
    @Nullable static HandThrow find(@Nullable ItemStack held) {
        if (ItemStack.isEmpty(held) || held.isBroken() || !held.isValid()) return null;
        var item = held.getItem();
        if (item == null || item.getWeapon() == null || item.getMaxStack() != 1 || item.isConsumable()
                || item.getInteractions() == null) return null;
        var use = item.getInteractions().get(InteractionType.Secondary);
        var root = use == null ? null : RootInteraction.getAssetMap().getAsset(use);
        if (root == null || root.getInteractionIds() == null || root.getInteractionIds().length != 1
                || root.getCooldown() == null) return null;
        var steps = Interaction.getAssetMap();
        var action = steps.getAsset(root.getInteractionIds()[0]);
        if (action == null) return null;
        var packet = action.toPacket();
        if (packet instanceof SerialInteraction serial) {
            int[] sequence = serial.serialInteractions;
            if (sequence == null || sequence.length != 2) return null;
            var wind = steps.getAsset(sequence[0]);
            if (wind == null || !(wind.toPacket() instanceof SimpleInteraction start)
                    || start.getClass() != SimpleInteraction.class || start.next >= 0 || start.failed >= 0) return null;
            var launch = steps.getAsset(sequence[1]);
            if (launch == null) return null;
            packet = launch.toPacket();
        }
        if (!(packet instanceof ProjectileInteraction shot) || shot.next >= 0 || shot.failed >= 0
                || shot.ignoreYaw || shot.ignorePitch || shot.configId == null) return null;
        var config = ProjectileConfig.getAssetMap().getAsset(shot.configId);
        var cooldown = root.getCooldown();
        float seconds = cooldown.cooldown;
        // A mechanical hand throws continuously. Use the sustained recharge rate.
        if (cooldown.chargeTimes != null) for (float time : cooldown.chargeTimes) seconds = Math.max(seconds, time);
        return config != null && Float.isFinite(seconds) && seconds > 0 ? new HandThrow(config, seconds) : null;
    }

    static boolean launch(World world, int x, int y, int z, Direction face, Deployer arm, String expected) {
        var action = find(arm.hand());
        if (action == null || !expected.equals(action.projectile.getId()) || arm.owner == null
                || !arm.work().canThrow(world.getTick())) return false;
        var actor = MachineOwners.player(world, arm.owner);
        if (actor == null) return false;
        var direction = new Vector3d(face.dx, face.dy, face.dz);
        var release = new Vector3d(x + .5, y + .5, z + .5).fma(-.85, direction);
        boolean[] launched = {false};
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (actor.equals(chunk.getReferenceTo(i))) {
                launched[0] = ProjectileModule.get().spawnProjectile(
                    actor, buffer, action.projectile, release, direction) != null;
                break;
            }
        });
        if (!launched[0]) return false;
        arm.work().thrownUntil(world.getTick() + (long) Math.ceil(action.seconds * world.getTps()));
        arm.wear();
        return true;
    }
}
