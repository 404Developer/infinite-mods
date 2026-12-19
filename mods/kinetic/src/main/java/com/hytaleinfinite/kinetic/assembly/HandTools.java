package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.builtin.adventure.farming.interactions.FertilizeSoilInteraction;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.protocol.ModifyInventoryInteraction;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.BlockGroup;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.ChangeBlockInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.CycleBlockGroupInteraction;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.interaction.MachineUse.Cost;
import com.hytaleinfinite.api.interaction.MachineUse.Offer;
import com.hytaleinfinite.api.interaction.MachineUse.Site;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

/** Resolve a physical operation from the held item's Secondary interaction. The permission check
 * and the final stroke see the same destination state and payment, including for a borrowed tool. */
final class HandTools implements MachineUse.Handler {
    private static final String FEED = "fertilize";

    static Runnable register() {
        return MachineUse.register("kinetic:tools", MachineUse.Trigger.OPERATION, Set.of(
            FertilizeSoilInteraction.class.getName(), CycleBlockGroupInteraction.class.getName(),
            ChangeBlockInteraction.class.getName()), new HandTools());
    }

    @Override @Nullable public Offer preview(Site site) {
        var world = site.world();
        var target = site.target();
        int x = site.x(), y = site.y(), z = site.z();
        var rules = world.getGameplayConfig().getWorldConfig();
        if (target == BlockType.EMPTY || !rules.isBlockPlacementAllowed()
                || Blocks.base(world, x, y, z) != site.position() || Blocks.spaces(world, x, y, z).length != 1
                || Fluids.fluid(world, x, y, z) != null || Bonds.group(world, site.position()).length > 1) return null;
        var operation = MachineUse.operation(site.supply());
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
        if (operation instanceof FertilizeSoilInteraction) {
            if (soil == null || soil.isFertilized() || site.supply().getMaxDurability() <= 0) return null;
            return new Offer(FEED, "Fertilize the tilled soil",
                site.supply().getDurability() <= 1 ? Cost.CONSUME : Cost.WEAR, null);
        }
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(target) || !simple(target, soil != null)) return null;
        if (operation instanceof CycleBlockGroupInteraction) {
            var item = target.getItem();
            var group = item == null ? null : BlockGroup.findItemGroup(item);
            if (group == null || group.size() < 2) return null;
            int index = group.getIndex(item);
            if (index < 0) return null;
            var next = BlockType.getAssetMap().getAsset(group.get((index + 1) % group.size()));
            if (!simple(next, false) || next == target) return null;
            return new Offer(next.getId(), "Cycle to the next block variant", Cost.WEAR, null);
        }
        if (operation instanceof ChangeBlockInteraction && operation.toPacket() instanceof com.hypixel.hytale.protocol.ChangeBlockInteraction step
                && step.blockChanges != null && step.failed < 0) {
            var blocks = BlockType.getAssetMap();
            var to = step.blockChanges.get(blocks.getIndex(target.getId()));
            if (to == null || to < 0) return null;
            var next = blocks.getAsset(to.intValue());
            if (next == target || !simple(next, false)) return null;
            var cost = payment(step.next);
            if (cost != null) return new Offer(next.getId(), "Apply the held item to this block", cost, null);
        }
        return null;
    }

    /** No player inventory, conditional branches, delegated actions or follow-up scripts. */
    @Nullable private static Cost payment(int id) {
        if (id < 0) return Cost.KEEP;
        var operation = Interaction.getAssetMap().getAsset(id);
        if (operation == null || !(operation.toPacket() instanceof ModifyInventoryInteraction payment)
                || payment.failed >= 0 || payment.requiredGameMode != null || payment.itemToAdd != null
                || payment.itemToRemove != null || payment.brokenItem != null) return null;
        if (payment.next >= 0) {
            var after = Interaction.getAssetMap().getAsset(payment.next);
            if (after == null || !(after.toPacket() instanceof SimpleInteraction end)
                    || end.getClass() != SimpleInteraction.class || end.next >= 0 || end.failed >= 0) return null;
        }
        if (payment.adjustHeldItemQuantity == -1 && payment.adjustHeldItemDurability == 0) return Cost.CONSUME;
        return payment.adjustHeldItemQuantity == 0 && payment.adjustHeldItemDurability == -1 ? Cost.WEAR : null;
    }

    private static boolean simple(@Nullable BlockType block, boolean soil) {
        if (block == null || block.isUnknown() || Blocks.isClear(block) || block.isDoor()
                || !soil && block.getBlockEntity() != null || block.getBench() != null
                || block.getExplosionConfig() != null || block.getDamageToEntities() > 0) return false;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }

    @Override public boolean use(Site site, Offer offer, @Nullable UUID builder) {
        var world = site.world();
        int x = site.x(), y = site.y(), z = site.z();
        if (!FEED.equals(offer.key())) return Blocks.place(world, x, y, z, offer.key(), Blocks.rotation(world, x, y, z));
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
        var section = Blocks.section(world, x, y, z);
        if (soil == null || soil.isFertilized() || section == null) return false;
        soil.setFertilized(true);
        section.setTicking(x, y, z, true);
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }
}
