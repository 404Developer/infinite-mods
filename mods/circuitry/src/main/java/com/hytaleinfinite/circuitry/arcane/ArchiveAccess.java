package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.UUID;
import org.joml.Vector3i;

/** Claims guard both the Archive control and the one stone being withdrawn. */
final class ArchiveAccess {
    private ArchiveAccess() {}

    static boolean approve(World world, int x, int y, int z, int top, UUID user) {
        var controller = Blocks.type(world, x, y, z);
        var lid = Blocks.type(world, x, top, z);
        if (controller == null || lid == null || !gather(world, lid)) return false;
        var owner = world.getPlayerRefs().stream().filter(player -> user.equals(player.getUuid())).findFirst().orElse(null);
        var actor = owner == null ? null : ChargeStations.live(world, owner);
        if (owner != null && actor == null) return false;
        String action = Blocks.withoutState(controller).getId();
        var use = new MachinePermissions.Contact(world, user, x, y, z, Direction.DOWN,
            Kind.USE, action, controller, ItemStack.EMPTY, lid.getId());
        var take = new MachinePermissions.Contact(world, user, x, top, z, Direction.UP,
            Kind.BREAK, action, lid, ItemStack.EMPTY, lid.getId());
        if (!allowed(use, actor == null) || !allowed(take, actor == null)) return false;
        if (actor != null) {
            var event = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(x, top, z), lid);
            BlockBreaks.consult(actor, event);
            if (event.isCancelled() || event.getBlockType() != lid || event.getChunkGrid() != world.getChunkStore()
                    || !new Vector3i(x, top, z).equals(event.getTargetBlock()) || !allowed(use, false) || !allowed(take, false)
                    || ChargeStations.live(world, owner) != actor) return false;
            var body = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
            if (body == null || !(body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64)) return false;
        }
        return Blocks.type(world, x, y, z) == controller && Blocks.type(world, x, top, z) == lid && gather(world, lid);
    }

    private static boolean allowed(MachinePermissions.Contact contact, boolean unattended) {
        var vote = MachinePermissions.check(contact);
        return vote == Decision.ALLOW || !unattended && vote == Decision.PASS;
    }

    private static boolean gather(World world, BlockType lid) {
        var rules = world.getGameplayConfig().getWorldConfig();
        return rules.isBlockGatheringAllowed() && rules.isBlockBreakingAllowed(lid) && BlockBreaking.hardness(lid) >= 0;
    }
}
