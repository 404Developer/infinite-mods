package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import org.joml.Vector3i;

/** Use opens the bench. Secondary with a brush opens a costed preview at the target. */
public final class Finishing extends BlockInteraction {
    private static final BuilderCodec<Finishing> CODEC = BuilderCodec.builder(Finishing.class, Finishing::new,
        SimpleBlockInteraction.CODEC).build();

    /** The bench owns no items. Identify the exact placement for the lifetime of a page. */
    public static final class Table implements Component<ChunkStore> {
        static ComponentType<ChunkStore, Table> type;
        @Override public Table clone() { return new Table(); }
    }

    static void register(JavaPlugin plugin) {
        Table.type = plugin.getChunkStoreRegistry().registerComponent(Table.class, "StowageFinishingTable",
            BuilderCodec.builder(Table.class, Table::new).documentation("Stowage finishing station.").build());
        ItemMetadataValidation.registerCodec(Finish.DATA);
        plugin.getCodecRegistry(Interaction.CODEC).register("StowageUseBrush", Finishing.class, CODEC);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, FinishPage.class, "StowageFinishing", (player, ref) -> {
            if (ref == null || !ref.isValid() || ref.getStore().getComponent(ref, Table.type) == null) return null;
            var pos = BlockEntities.position(ref, ref.getStore());
            return pos == null ? null : FinishPage.open(ref.getStore().getExternalData().getWorld(), player, pos);
        });
    }

    @Override protected boolean interact(World world, CommandBuffer<EntityStore> buffer, InteractionContext context,
                                         ItemStack held, Vector3i block) {
        if (!Finish.brush(held)) return false;
        var entity = context.getEntity();
        var ref = buffer.getComponent(entity, PlayerRef.getComponentType());
        var player = buffer.getComponent(entity, Player.getComponentType());
        if (ref == null || player == null) return false;
        var carry = Carry.of(world, ref);
        if (carry == null || context.getHeldItemContainer() != carry.bar() || context.getHeldItemSlot() != carry.active()
                || !held.equals(carry.hand().get()) || BlockHit.of(world, buffer, entity, block) == null) return false;
        var page = FinishPage.open(world, ref, block);
        if (page == null) return false;
        player.getPageManager().openCustomPage(entity, buffer.getStore(), page);
        return true;
    }
}
