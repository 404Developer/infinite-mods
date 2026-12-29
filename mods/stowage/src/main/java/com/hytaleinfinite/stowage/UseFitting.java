package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import org.joml.Vector3i;

/** Deliberate secondary use on a nearby store or placed pack, with the same checks as its screen. */
public final class UseFitting extends BlockInteraction {
    static final BuilderCodec<UseFitting> CODEC = BuilderCodec.builder(UseFitting.class, UseFitting::new,
        SimpleBlockInteraction.CODEC).build();

    @Override protected boolean interact(World world, CommandBuffer<EntityStore> buffer, InteractionContext context,
                                         ItemStack held, Vector3i block) {
        var entity = context.getEntity();
        var player = buffer.getComponent(entity, PlayerRef.getComponentType());
        if (player == null || FittingRule.read(held) == null) return false;
        var carry = Carry.of(world, player);
        if (carry == null || context.getHeldItemContainer() != carry.bar() || context.getHeldItemSlot() != carry.active()
                || !held.equals(carry.hand().get()) || carry.at().distanceSquared(block.x+.5,block.y+.5,block.z+.5) > 36) return false;
        var hit = BlockHit.of(world, buffer, entity, block);
        if (hit == null) return false;
        var pos = BlockPos.pack(block.x,block.y,block.z);
        var wall = Wall.open(world, pos, null, player.getUuid());
        if (wall != null) return StoreGear.install(wall, carry, carry.hand());
        var placed = com.hytaleinfinite.api.world.BlockEntities.get(PlacedPack.type, world, block.x,block.y,block.z);
        return placed != null && placed.live(world, pos, null, player.getUuid()) && Pack.fitting(held)
            && carry.load(placed.slot(), carry.hand(), 1, false) == 1;
    }
}
