package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import org.joml.Vector3i;

/** Secondary with a case previews a column on top of the chosen support. */
public final class DeployColumn extends BlockInteraction {
    static final BuilderCodec<DeployColumn> CODEC = BuilderCodec.builder(DeployColumn.class, DeployColumn::new,
        SimpleBlockInteraction.CODEC).build();

    @Override protected boolean interact(World world, CommandBuffer<EntityStore> buffer, InteractionContext context,
                                         ItemStack held, Vector3i block) {
        var entity = context.getEntity();
        var ref = buffer.getComponent(entity, PlayerRef.getComponentType());
        var player = buffer.getComponent(entity, Player.getComponentType());
        if (ref == null || player == null || ItemStack.isEmpty(held)) return false;
        var carry = Carry.of(world, ref);
        if (carry == null || context.getHeldItemContainer() != carry.bar() || context.getHeldItemSlot() != carry.active()
                || !held.equals(carry.hand().get()) || BlockHit.of(world, buffer, entity, block) == null) return false;
        var page = ColumnPage.open(world, ref, block);
        if (page == null) return false;
        player.getPageManager().openCustomPage(entity, buffer.getStore(), page);
        return true;
    }
}
