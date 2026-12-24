package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Supplemental fruit never replaces the leaf's native drops. Machines reserve room in HarvestLoot. */
public final class JungleFruit extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    static final String MANGO = "Plant_Fruit_Mango";
    JungleFruit() { super(BreakBlockEvent.class); }

    static boolean eligible(@Nullable BlockType block) {
        return block != null && "Plant_Leaves_Jungle".equals(block.getId());
    }

    public static int oneIn(int level) {
        return switch (Math.clamp(level, 0, 4)) {
            case 0 -> 200;
            case 1 -> 180;
            case 2 -> 160;
            case 3 -> 120;
            default -> 40;
        };
    }

    static boolean yields(int level) { return ThreadLocalRandom.current().nextInt(oneIn(level)) == 0; }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
    @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
        if (!eligible(event.getBlockType()) || event.isCancelled() || BlockBreaks.consulting(event)
                || event.getTargetBlock() == null || !event.getChunkGrid().isMainChunkGrid()) return;
        var held = event.getItemInHand();
        // The laser and railgun invoke protection events but collect their own entire loot table.
        if (!ItemStack.isEmpty(held) && (held.getItemId().startsWith("Tool_Shears_")
                || MiningMachines.LASER.equals(held.getItemId()) || Equipment.of(held) == Equipment.RAILGUN)) return;
        var actor = chunk.getComponent(index, Player.getComponentType());
        var player = chunk.getComponent(index, PlayerRef.getComponentType());
        if (actor == null || actor.getGameMode() == GameMode.Creative || player == null) return;
        var world = store.getExternalData().getWorld();
        var block = event.getBlockType();
        var pos = new Vector3i(event.getTargetBlock());
        if (event.getChunkGrid() != world.getChunkStore() || Blocks.type(world, pos.x, pos.y, pos.z) != block) return;
        int level = Glyph.HARVEST.level(held) + (Augmentations.active(player, Implant.FORTUNE) ? 1 : 0);
        if (!yields(level)) return;
        world.execute(() -> {
            if (!event.isCancelled() && event.getChunkGrid() == world.getChunkStore() && block == event.getBlockType()
                    && pos.equals(event.getTargetBlock()) && Blocks.type(world, pos.x, pos.y, pos.z) == BlockType.EMPTY)
                DroppedItems.drop(world, pos.x + .5, pos.y + .5, pos.z + .5, new ItemStack(MANGO));
        });
    }
}
