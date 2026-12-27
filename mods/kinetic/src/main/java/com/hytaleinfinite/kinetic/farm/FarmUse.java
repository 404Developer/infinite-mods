package com.hytaleinfinite.kinetic.farm;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A pass begins at the selected bed and extends two places either way across the player. */
public final class FarmUse extends BlockInteraction {
    public static final BuilderCodec<FarmUse> CODEC = BuilderCodec
        .builder(FarmUse.class, FarmUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Sow a row from the adjacent hotbar slot or feed a growing crop.").build();

    private static final String SEEDS = "Plant_Seeds_";
    private static final Set<String> CROPS = Set.of("Aubergine", "Carrot", "Cauliflower", "Chilli", "Corn",
        "Cotton", "Lettuce", "Onion", "Potato", "Pumpkin", "Rice", "Tomato", "Turnip", "Wheat");

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var ref = context.getEntity();
        var player = ref == null ? null : buffer.getComponent(ref, PlayerRef.getComponentType());
        return player != null && use(world, player, block, buffer, context);
    }

    /** The server selects the active hand, source slot, direction and eligible beds. */
    public static boolean use(World world, PlayerRef player, Vector3i block) {
        return use(world, player, block, null, null);
    }

    private static boolean use(World world, PlayerRef player, Vector3i block, @Nullable CommandBuffer<EntityStore> buffer,
                               @Nullable InteractionContext context) {
        if (!world.isInThread() || !player.isValid()) return false;
        var ref = player.getReference();
        var store = world.getEntityStore().getStore();
        if (ref == null || !ref.isValid() || ref.getStore() != store) return false;
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var body = store.getComponent(ref, Player.getComponentType());
        if (bar == null || body == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) {
            return false;
        }
        short slot = bar.getActiveSlot();
        var items = bar.getInventory();
        var held = items.getItemStack(slot);
        if (ItemStack.isEmpty(held) || (context != null && (context.getHeldItemContainer() != items
                || context.getHeldItemSlot() != slot || !held.equals(context.getHeldItem())))) return false;
        boolean sow = FarmSupplies.WHEEL.equals(held.getItemId());
        if (!sow && !FarmSupplies.dressing(held.getItemId())) return false;
        var eye = BlockHit.eye(store, ref);
        if (eye == null) return false;
        var sight = new Vector3d(block.x + .5, block.y + (sow ? .95 : .5), block.z + .5).sub(eye);
        if (!(sight.lengthSquared() <= 36) || !block.equals(WorkshopAim.trace(world, eye, sight, 6))) return false;
        var pass = new Pass(world, player, ref, bar, items, slot, held, body.getGameMode(), buffer);
        int x = block.x, z = block.z;
        if (!sow) {
            long origin = Blocks.origin(world, x, block.y, z);
            int y = BlockPos.y(origin);
            if (BlockPos.x(origin) != x || BlockPos.z(origin) != z || y < block.y - 1 || y > block.y) return false;
            boolean fed = pass.apply(x, y, z, slot, null);
            if (fed && context != null) context.setHeldItem(items.getItemStack(slot));
            if (!fed) player.sendMessage(Message.translation(FarmSupplies.TREE.equals(held.getItemId())
                ? "kinetic.farm.sapling" : "kinetic.farm.growing"));
            return fed;
        }
        short source = (short) ((slot + 1) % items.getCapacity());
        var crop = crop(items.getItemStack(source));
        if (crop == null) {
            player.sendMessage(Message.translation("kinetic.farm.seeds").param("slot", source + 1));
            return false;
        }

        int y = block.y + 1;
        if (!pass.apply(x, y, z, source, crop)) {
            player.sendMessage(Message.translation("kinetic.farm.bed"));
            return false;
        }
        boolean acrossX = Math.abs(sight.z) >= Math.abs(sight.x);
        // Work outwards evenly when seeds run low. A wall or denied bed stops that side.
        boolean left = true, right = true;
        for (int i = 1; i <= 2; i++) {
            int dx = acrossX ? i : 0;
            int dz = acrossX ? 0 : i;
            left = left && pass.apply(x - dx, y, z - dz, source, crop);
            right = right && pass.apply(x + dx, y, z + dz, source, crop);
        }
        FarmSupplies.scatterSound(world, x, y, z);
        return true;
    }

    @Nullable
    public static BlockType crop(@Nullable ItemStack seed) {
        if (ItemStack.isEmpty(seed) || !seed.getItemId().startsWith(SEEDS)) return null;
        String kind = seed.getItemId().substring(SEEDS.length());
        String suffix = kind.endsWith("_Eternal") ? "_Eternal" : "";
        String name = kind.substring(0, kind.length() - suffix.length());
        var crop = BlockType.getAssetMap().getAsset("Plant_Crop_" + name + "_Block" + suffix);
        if (crop == null || crop.getFarming() == null) return null;
        if (CROPS.contains(name)) {
            if (crop.getBlockForState("StageFinal") == null) return null;
        } else {
            int tag = com.hypixel.hytale.assetstore.AssetRegistry.getTagIndex("Infinite=RowCrop");
            if (tag == com.hypixel.hytale.assetstore.AssetRegistry.TAG_NOT_FOUND || !crop.hasTag(tag)
                    || crop.getFarming().getStages() == null) return null;
            var stages = crop.getFarming().getStages().get(crop.getFarming().getStartingStageSet());
            if (stages == null || stages.length < 2 || !(stages[stages.length-1] instanceof
                    com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData end)) return null;
            var ripe = crop.getBlockForState(end.getState());
            if (ripe == null || ripe.getGathering() == null || !ripe.getGathering().isHarvestable()) return null;
        }
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(crop.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox() ? crop : null;
    }

    private record Pass(World world, PlayerRef player, Ref<EntityStore> ref, InventoryComponent.Hotbar bar,
                        ItemContainer items, short slot, ItemStack held, GameMode mode,
                        @Nullable CommandBuffer<EntityStore> buffer) {
        private boolean live(int x, int y, int z) {
            if (!player.isValid() || !ref.equals(player.getReference()) || !ref.isValid()) return false;
            var store = world.getEntityStore().getStore();
            if (ref.getStore() != store || store.getComponent(ref, PlayerRef.getComponentType()) != player
                    || store.getComponent(ref, DeathComponent.getComponentType()) != null
                    || store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) != bar
                    || bar.getInventory() != items || bar.getActiveSlot() != slot) return false;
            var body = store.getComponent(ref, Player.getComponentType());
            var eye = BlockHit.eye(store, ref);
            return body != null && body.getGameMode() == mode && eye != null
                && eye.distanceSquared(x + .5, y + .5, z + .5) <= 36;
        }

        private boolean ready(int x, int y, int z, boolean sow) {
            return live(x, y, z) && (sow ? held.equals(items.getItemStack(slot)) && FarmSupplies.bed(world, x, y, z)
                && BlockMotion.clear(world, BlockPos.pack(x, y, z)) : FarmSupplies.canFeed(world, x, y, z, held.getItemId()));
        }

        private boolean apply(int x, int y, int z, short source, @Nullable BlockType crop) {
            boolean sow = crop != null;
            if (!ready(x, y, z, sow)) return false;
            var stock = items.getItemStack(source);
            if (sow ? crop(stock) != crop : !held.equals(stock)) return false;
            var before = Blocks.type(world, x, y, z);
            var target = new Vector3i(x, y, z);
            var rotation = sow ? RotationTuple.NONE : Blocks.rotation(world, x, y, z);
            var event = new PlaceBlockEvent(world.getChunkStore(), stock.withQuantity(1), new Vector3i(target), rotation);
            if (buffer == null) ref.getStore().invoke(ref, event);
            else buffer.invoke(ref, event);
            if (event.isCancelled() || !target.equals(event.getTargetBlock()) || !rotation.equals(event.getRotation())
                    || !stock.withQuantity(1).equals(event.getItemInHand())
                    || !ready(x, y, z, sow) || before != Blocks.type(world, x, y, z)
                    || !stock.equals(items.getItemStack(source))) return false;

            boolean pay = mode != GameMode.Creative;
            if (pay && !items.removeItemStackFromSlot(source, stock, 1).succeeded()) return false;
            boolean attempted = false, done = false;
            try {
                // Inventory listeners and other users can change this plot while payment is in flight.
                if (!ready(x, y, z, sow) || before != Blocks.type(world, x, y, z)) return false;
                attempted = true;
                done = sow ? Blocks.place(world, x, y, z, crop.getId(), rotation)
                    : FarmSupplies.feed(world, x, y, z, stock, !pay);
                return done;
            } finally {
                if (pay && !done && (!attempted || before == Blocks.type(world, x, y, z))) {
                    var unit = stock.withQuantity(1);
                    if (!items.addItemStackToSlot(source, unit, true, false).succeeded()) {
                        DroppedItems.scatter(world, x, y, z, List.of(unit));
                    }
                }
            }
        }
    }
}
