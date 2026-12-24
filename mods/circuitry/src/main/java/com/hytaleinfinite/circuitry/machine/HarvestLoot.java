package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.circuitry.mining.BeamMaterials;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/** Inspect maximum drops without rolling. Laser and Breaker roll one crop harvest at contact. */
public record HarvestLoot(List<ItemStack> maximum, @Nullable String table, int bonus, boolean cropHarvest, boolean jungle,
                          @Nullable String mineral, boolean recoverIntact) {

    public HarvestLoot(List<ItemStack> maximum, @Nullable String table, int bonus, boolean cropHarvest, boolean jungle) {
        this(maximum, table, bonus, cropHarvest, jungle, null, false);
    }

    public HarvestLoot(List<ItemStack> maximum, @Nullable String table, int bonus, boolean cropHarvest) {
        this(maximum, table, bonus, cropHarvest, false);
    }

    /** Intact items must represent exactly the source block. Never manufacture a state or a filler. */
    public static boolean specimen(BlockType type) {
        var item = type.getItem();
        return !type.isState() && item != null && type.getId().equals(item.getId())
            && item.hasBlockType() && type.getId().equals(item.getBlockId()) && new ItemStack(item.getId()).isValid();
    }

    public static HarvestLoot single(String id, int bonus) {
        return new HarvestLoot(List.of(new ItemStack(id)), null, bonus, false);
    }

    public static HarvestLoot mined(String block, String product, int bonus) {
        return material(block, new ItemStack(product), bonus);
    }

    private static HarvestLoot material(String block, ItemStack stack, int bonus) {
        String id = stack.getItemId();
        return new HarvestLoot(List.of(stack), null, bonus, false, false,
            BeamMaterials.isDepositProduct(block, id) ? id : null, false);
    }

    /** Loose moss uses the same random table as its full block. A machine must not
     * turn one placeable piece back into multiple pieces and fibre on every pass. */
    private static boolean repeatable(BlockType type, List<ItemStack> drops) {
        if (type.getBlockEntity() != null || type.getFarming() != null || drops.isEmpty()) return false;
        for (var stack : drops) {
            if (type.getId().equals(stack.getItemId()) && (stack.getQuantity() > 1 || drops.size() > 1))
                return specimen(type);
        }
        return false;
    }

    private static HarvestLoot intact(BlockType type) {
        return new HarvestLoot(List.of(new ItemStack(type.getId())), null, 0, false, false, null, true);
    }

    /** The native block breaker treats missing optional tables as empty. Several stock roots
     * and gravel variants use these. Do not invent an intact block or a bonus for that case. */
    @Nullable
    public static HarvestLoot digging(BlockType type, int bonus) {
        return inspect(type, false, bonus, true);
    }

    @Nullable
    public static HarvestLoot inspect(BlockType type, boolean crops, int bonus) {
        return inspect(type, crops, bonus, false);
    }

    @Nullable
    private static HarvestLoot inspect(BlockType type, boolean crops, int bonus, boolean digging) {
        var gathering = type.getGathering();
        if (gathering == null) return null;
        String item, list;
        int quantity = 1;
        if (crops) {
            var harvest = gathering.getHarvest();
            if (harvest == null) return null;
            item = harvest.getItemId();
            list = harvest.getDropListId();
        } else if (gathering.isSoft() && (!digging || gathering.getBreaking() == null)) {
            item = gathering.getSoft().getItemId();
            list = gathering.getSoft().getDropListId();
        } else {
            var breaking = gathering.getBreaking();
            if (breaking == null) return null;
            item = breaking.getItemId();
            list = breaking.getDropListId();
            quantity = Math.max(1, breaking.getQuantity());
        }
        if (list == null || list.isBlank()) {
            String id = item == null || item.isBlank() ? type.getId() : item;
            var stack = new ItemStack(id, quantity);
            if (!stack.isValid()) return null;
            if (!crops && quantity > 1 && repeatable(type, List.of(stack))) return intact(type);
            return crops ? new HarvestLoot(List.of(stack), null, bonus, true) : material(type.getId(), stack, bonus);
        }
        var table = ItemDropList.getAssetMap().getAsset(list);
        if (table == null || table.getContainer() == null) {
            // The stock Empty and Plant_Leaves assets intentionally have no container.
            boolean empty = table != null && list.equals("Empty")
                || digging && type.getBlockEntity() == null && type.getFarming() == null;
            return empty ? new HarvestLoot(List.of(), null, bonus, crops) : null;
        }
        var drops = new ArrayList<ItemStack>();
        for (var drop : table.getContainer().getAllDrops(new ArrayList<>())) {
            if (drop.getQuantityMax() <= 0) continue;
            var stack = new ItemStack(drop.getItemId(), drop.getQuantityMax(), drop.getMetadata());
            if (!stack.isValid()) return null;
            drops.add(stack);
        }
        if (!crops && repeatable(type, drops)) return intact(type);
        boolean jungle = !crops && JungleFruit.eligible(type);
        if (jungle) drops.add(new ItemStack(JungleFruit.MANGO));
        return new HarvestLoot(List.copyOf(drops), list, bonus, crops, jungle);
    }

    /** Whole plants use the single native break table. Never add the harvest table on top of it. */
    @Nullable
    static HarvestLoot crop(BlockType type, boolean uproot, int bonus) {
        var drops = inspect(type, !uproot, bonus);
        return drops != null && uproot ? new HarvestLoot(drops.maximum, drops.table, bonus, true) : drops;
    }

    /** A harvested food or mineral can itself be placed. Do not multiply it on a second pickup. */
    public ItemStack reward(ItemStack stack) {
        if (bonus <= 0 || stack.getItem() == null
                || stack.getItem().getMaxStack() <= 1 || stack.getMaxDurability() > 0
                || stack.getMetadata() != null || Containers.holdsItems(stack)) return stack;
        String id = stack.getItemId();
        boolean produce = cropHarvest && id.startsWith("Plant_Crop_") && id.endsWith("_Item");
        boolean extracted = id.equals(mineral);
        if (stack.getItem().hasBlockType() && !produce && !extracted) return stack;
        boolean gathered = id.startsWith("Ore_") || id.startsWith("Ingredient_") || id.startsWith("Food_")
            || produce || extracted || id.startsWith("Circuitry_Raw_") || id.startsWith("Circuitry_Dust_");
        return gathered ? stack.withQuantity(Math.addExact(stack.getQuantity(), Math.min(3, bonus))) : stack;
    }

    /** The port is a disposable copy, so repeated products also count against the same slot. */
    public boolean reserve(ItemPort copy, Predicate<String> voids) {
        for (var stack : maximum) {
            if (voids.test(stack.getItemId())) continue;
            var goods = reward(stack);
            if (copy.insert(goods, false) != goods.getQuantity()) return false;
        }
        return true;
    }

    public List<ItemStack> roll() {
        var actual = table == null ? maximum : ItemModule.get().getRandomItemDrops(table);
        var drops = actual.stream().filter(stack -> !ItemStack.isEmpty(stack)).map(this::reward).toList();
        if (!jungle || !JungleFruit.yields(bonus)) return drops;
        var result = new ArrayList<>(drops);
        result.add(new ItemStack(JungleFruit.MANGO));
        return result;
    }
}
