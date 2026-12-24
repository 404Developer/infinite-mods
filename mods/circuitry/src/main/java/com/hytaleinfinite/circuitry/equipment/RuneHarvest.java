package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.machine.HarvestLoot;
import com.hytaleinfinite.circuitry.machine.WorkBlocks;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Only tools whose cut we own may change the loot. No second roll or interception of unrelated player breaks. */
final class RuneHarvest {
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER;

    private RuneHarvest() {}

    @Nullable static HarvestLoot inspect(BlockType block, ItemStack held, @Nullable String refined) {
        int bonus = Math.min(6, Glyph.YIELD.level(held));
        boolean specimen = Glyph.SPECIMEN.level(held) > 0;
        if (!specimen && bonus == 0 || !Glyph.SPECIMEN.supports(held) || !WorkBlocks.ordinary(block)) return null;
        if (specimen && HarvestLoot.specimen(block)) return HarvestLoot.single(block.getId(), 0);
        if (bonus <= 0) return null;
        if (refined != null) return new HarvestLoot(List.of(new ItemStack(refined, bonus + 1)), null, 0, false);
        if (!EquipmentWork.naturalOre(block.getId())) return null;
        var loot = HarvestLoot.inspect(block, false, bonus);
        return loot == null || loot.maximum().stream().noneMatch(item -> loot.reward(item) != item) ? null : loot;
    }

    static List<ItemStack> roll(HarvestLoot loot) {
        var drops = loot.roll();
        // The industrial Yield module stops at three. Overcharged handheld tools get up to three more.
        int extra = Math.clamp(loot.bonus() - 3, 0, 3);
        if (extra == 0) return drops;
        return drops.stream().map(item -> loot.reward(item) == item ? item
            : item.withQuantity(Math.addExact(item.getQuantity(), extra))).toList();
    }

    static boolean cut(World world, Ref<EntityStore> actor, ComponentAccessor<EntityStore> entities,
                       ItemStack held, EquipmentWork.Cut cut, HarvestLoot loot) {
        int x = cut.x(), y = cut.y(), z = cut.z();
        var region = Blocks.sectionRef(world, x, y, z);
        if (region == null) return false;
        var section = region.getStore().getComponent(region, BlockSection.getComponentType());
        if (section == null) return false;
        int version = section.getLocalChangeCounter();
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (player == null || bar == null || bar.getActiveSlot() < 0) return false;
        short slot = bar.getActiveSlot();
        var contact = new MachinePermissions.Contact(world, player.getUuid(), x, y, z, Direction.DOWN,
            MachinePermissions.Kind.BREAK, held.getItemId(), cut.type(), held, loot.maximum().getFirst().getItemId());
        java.util.function.BooleanSupplier ready = () -> {
            if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY || !region.isValid()
                    || section != region.getStore().getComponent(region, BlockSection.getComponentType())
                    || version != section.getLocalChangeCounter() || !actor.equals(ChargeStations.live(world, player))
                    || entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType()) != bar
                    || slot != bar.getActiveSlot() || !held.equals(bar.getInventory().getItemStack(slot))
                    || Assemblies.parts(world, cut.pos()).length != 0 || !Blocks.finish(world, x, y, z).isEmpty()
                    || !cut.standing(world) || EquipmentWork.supportsNeighbour(world, cut.pos(), cut.type())) return false;
            var data = region.getStore().getComponent(region, BlockComponentSection.getComponentType());
            return data == null || !data.hasBlockComponents(ChunkUtil.indexBlock(x, y, z));
        };
        if (!ready.getAsBoolean()) return false;
        var grid = world.getChunkStore();
        var pos = new Vector3i(x, y, z);
        var damage = new DamageBlockEvent(grid, held, new Vector3i(pos), cut.type(), 0f, 100f);
        entities.invoke(actor, damage);
        if (damage.isCancelled() || damage.getChunkGrid() != grid || !pos.equals(damage.getTargetBlock())
                || damage.getBlockType() != cut.type() || !held.equals(damage.getItemInHand())
                || !Float.isFinite(damage.getDamage()) || damage.getDamage() < 1 || !ready.getAsBoolean()) return false;
        if (!QuarryGround.checkBreak(world, cut.pos(), () -> {
            var breaking = new BreakBlockEvent(grid, held, new Vector3i(pos), cut.type());
            entities.invoke(actor, breaking);
            return !breaking.isCancelled() && breaking.getChunkGrid() == grid && pos.equals(breaking.getTargetBlock())
                && breaking.getBlockType() == cut.type() && held.equals(breaking.getItemInHand());
        }) || !ready.getAsBoolean()) return false;
        var drops = roll(loot);
        if (!BlockOperations.setBlock(grid, region, x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY,
                RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, FLAGS)) return false;
        QuarryGround.protect(world, cut.pos());
        var bag = actor.isValid() ? ContainerPort.of(InventoryComponent.getCombined(
            entities, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK)) : null;
        for (var drop : drops) {
            int sent = bag == null ? 0 : bag.insert(drop, false);
            if (sent >= drop.getQuantity()) continue;
            var leftover = drop.withQuantity(drop.getQuantity() - sent);
            if (entities instanceof CommandBuffer<EntityStore> commands) {
                commands.run(after -> DroppedItems.drop(world, x + .5, y + .5, z + .5, leftover));
            } else DroppedItems.drop(world, x + .5, y + .5, z + .5, leftover);
        }
        return true;
    }
}
