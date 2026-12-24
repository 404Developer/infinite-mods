package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.adventure.farming.states.CoopBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.world.Blocks;
import java.util.UUID;
import javax.annotation.Nullable;

/** A native coop can adopt nearby birds on a farming tick. Keep the installer on site and
 * refuse a transfer around an eligible bird, including one added by a permission listener. */
final class CoopFixtures {
    static final String ID = "Coop_Chicken";

    private CoopFixtures() {}

    static boolean stock(BlockType block) {
        var data = block.getBlockEntity();
        if (block.isState() || data == null || data.getArchetype().count() != 1) return false;
        var coop = Blocks.template(block, CoopBlock.getComponentType());
        return coop != null && coop.getCoopAsset() != null && ID.equals(coop.getCoopAsset().getId());
    }

    static boolean clear(World world, FieldWork.Cell at, BlockType block, @Nullable UUID builder) {
        if (!FieldFixtures.nearby(world, at, builder)) return false;
        var coop = Blocks.template(block, CoopBlock.getComponentType());
        var rules = coop == null ? null : coop.getCoopAsset();
        if (rules == null || !ID.equals(rules.getId())) return false;
        if (!rules.getCaptureWildNPCsInRange()) return true;
        double radius = rules.getWildCaptureRadius();
        if (!Double.isFinite(radius) || radius < 0) return false;
        // The spatial index can lag a spawn or a move within the same server tick.
        // Check the live transforms, using the same origin and accepted groups as the coop.
        boolean[] vacant = {true};
        world.getEntityStore().getStore().forEachChunk(NPCComponent.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; vacant[0] && i < chunk.size(); i++) {
                var body = chunk.getComponent(i, TransformComponent.getComponentType());
                if (body == null || body.getPosition().distanceSquared(at.x(), at.y(), at.z()) > radius * radius) continue;
                var npc = chunk.getComponent(i, NPCComponent.getComponentType());
                if (npc == null || npc.getRoleName() == null || coop.getCoopAcceptsNPC(npc.getRoleName())) vacant[0] = false;
            }
        });
        return vacant[0];
    }
}
