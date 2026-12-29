package com.hytaleinfinite.stowage;

import com.hypixel.hytale.builtin.adventure.memories.MemoriesPlugin;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.hytaleinfinite.stowage.ServiceJob.*;

/** Work in the pack, including the materials. Closing a preview never needs a recovery drop. */
final class PortableTrade {
    private static final List<String> METALS = List.of("Copper", "Iron", "Thorium", "Cobalt", "Adamantite");
    private static final Set<String> BENCHES = Set.of("Weapon_Bench", "Armor_Bench", "Workbench");

    static boolean equipment(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1 || !Cargo.allowed(stack)
                || stack.getItem().getMaxStack() != 1 || !Double.isFinite(stack.getDurability())
                || !(stack.getMaxDurability() > 0) || !Double.isFinite(stack.getMaxDurability())
                || stack.getDurability() < 0 || stack.getDurability() > stack.getMaxDurability()) return false;
        var type = stack.getItem();
        return type.getWeapon() != null || type.getArmor() != null || type.getTool() != null;
    }

    static boolean validName(String name) {
        return name != null && !name.isBlank() && name.equals(name.strip()) && name.length() <= 28
            && name.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT);
    }

    static int repaired(double base, double maximum, double current, String kit) {
        double penalty = switch (kit) {
            case "Crude" -> .2;
            case "Iron" -> .1;
            case "Rare" -> .15;
            case "Goblin" -> 0;
            default -> Double.NaN;
        };
        double next = Math.floor(maximum - base * penalty * (1 - current / maximum));
        return next > current && maximum >= 10 ? (int) Math.max(next, 10) : -1;
    }

    static String upgrade(String id) {
        if (!id.startsWith("Tool_") && !id.startsWith("Weapon_") && !id.startsWith("Armor_")) return null;
        var parts = id.split("_");
        if (parts.length < 3) return null;
        int field = id.startsWith("Armor_") ? 1 : parts.length - 1;
        int index = METALS.indexOf(parts[field]);
        if (index < 0 || index + 1 >= METALS.size()) return null;
        parts[field] = METALS.get(index + 1);
        return String.join("_", parts);
    }

    @SuppressWarnings("deprecation")
    private static boolean plain(ItemStack item, boolean display) {
        var meta = item.getMetadata();
        return meta == null || meta.isEmpty() || display && meta.size() == 1 && meta.isDocument(ItemDisplayMetadata.KEY)
            && item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC) != null;
    }

    static ServiceJob plan(ServiceHost host, Fitting fitting, ServiceMode mode, short selected, String draft, short donorSlot) {
        var item = host.usable(selected);
        if (host.bag == null || !equipment(item) || host.units(selected) != 1) return stop("Choose one unguarded tool, weapon or piece of armour.");
        ItemStack result;
        var costs = new ArrayList<ItemStack>();
        String action;
        if (fitting == Fitting.SMITHY) {
            String target = upgrade(item.getItemId());
            if (target == null || !plain(item, true) || item.getMaxDurability() != item.getItem().getMaxDurability())
                return stop("Choose standard, unmodified metal gear.");
            var recipe = recipe(host, target);
            if (recipe == null) return stop("No accessible ordinary recipe at this smithy tier.");
            for (var input : recipe.getInput()) {
                if (input.getItemId() == null || input.getQuantity() <= 0 || input.getQuantity() > 999
                        || input.getMetadata() != null && !input.getMetadata().isEmpty()) return stop("Unsupported material.");
                costs.add(new ItemStack(input.getItemId(), input.getQuantity()));
            }
            result = new ItemStack(target);
            if (!equipment(result)) return stop("That upgrade is unavailable.");
            result = result.withDurability(Math.floor(result.getMaxDurability() * (item.getDurability() / item.getMaxDurability())));
            var label = item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            if (label != null) result = result.withMetadata(ItemDisplayMetadata.KEYED_CODEC, label);
            action = "Forge " + name(result);
        } else if (mode == ServiceMode.RENAME) {
            if (!validName(draft)) return stop("Type a name of 1 to 28 characters.");
            var label = item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            result = item.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(Message.raw(draft), label == null ? null : label.getDescription()));
            if (result.equals(item)) return stop("This item already has that name.");
            costs.add(new ItemStack("Ingredient_Fibre"));
            action = "Rename to " + draft;
        } else if (mode == ServiceMode.COMBINE) {
            if (item.getDurability() >= item.getMaxDurability() || !item.getItem().isRepairable()) return stop("No repair needed or possible.");
            ItemStack donor = null;
            for (short i = 0; i < host.stock.getCapacity(); i++) {
                if (i == selected || donorSlot >= 0 && i != donorSlot) continue;
                var other = host.usable(i);
                if (!equipment(other) || !item.getItemId().equals(other.getItemId()) || other.getDurability() <= 0
                        || host.units(i) != 1 || !plain(other, false)) continue;
                donor = other;
                donorSlot = i;
                host.debit(i, 1);
                break;
            }
            if (donor == null) return stop("Add a matching plain donor with durability left.");
            result = item.withDurability(Math.min(item.getMaxDurability(), item.getDurability() + donor.getDurability()));
            action = "Combine and spend slot " + (donorSlot + 1);
            return finish(host, selected, item, result, List.of(donor), action);
        } else {
            if (!item.getItem().isRepairable()) return stop("This item cannot be repaired.");
            String kit = switch (mode) {
                case CRUDE -> "Crude";
                case RARE -> "Rare";
                case GOBLIN -> "Goblin";
                default -> "Iron";
            };
            int maximum = repaired(item.getItem().getMaxDurability(), item.getMaxDurability(), item.getDurability(), kit);
            if (maximum < 0) return stop("This kit would not improve durability.");
            result = item.withRestoredDurability(maximum);
            costs.add(new ItemStack("Tool_Repair_Kit_" + kit));
            action = "Repair with " + kit + " kit";
        }
        boolean paid = true;
        for (var cost : costs) {
            int left = cost.getQuantity();
            for (short i = 0; i < host.stock.getCapacity() && left > 0; i++) {
                var from = host.usable(i);
                if (i == selected || !Cargo.same(from, cost)) continue;
                int take = Math.min(left, host.units(i));
                host.debit(i, take);
                left -= take;
            }
            if (left != 0) paid = false;
        }
        if (!paid) return new ServiceJob(new Quote(null, selected, item, result, costs, "Missing materials", "Supply these in cargo.", false), null);
        return finish(host, selected, item, result, costs, action);
    }

    private static ServiceJob finish(ServiceHost host, short selected, ItemStack item, ItemStack result, List<ItemStack> cost, String action) {
        if (!host.replace(selected, result)) return stop("Check input, output and slot guards.");
        String details = "Durability    " + wear(item) + "  →  " + wear(result);
        return new ServiceJob(new Quote(host.version(), selected, item, result, List.copyOf(cost), action, details, false), host::save);
    }

    private static String wear(ItemStack item) {
        return (int) item.getDurability() + "/" + (int) item.getMaxDurability();
    }

    private static CraftingRecipe recipe(ServiceHost host, String target) {
        var ref = host.carry.player().getReference();
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player == null) return null;
        CraftingRecipe found = null;
        for (var recipe : CraftingRecipe.getAssetMap().getAssetMap().values()) {
            var out = recipe.getPrimaryOutput();
            if (out == null || !target.equals(out.getItemId()) || out.getQuantity() != 1
                    || out.getMetadata() != null && !out.getMetadata().isEmpty() || recipe.getInput() == null
                    || recipe.getInput().length == 0 || recipe.getInput().length > 6 || recipe.getBenchRequirement() == null
                    || recipe.getOutputs() == null || recipe.getOutputs().length != 1
                    || !target.equals(recipe.getOutputs()[0].getItemId()) || recipe.getOutputs()[0].getQuantity() != 1
                    || MachineRecipes.chance(recipe.getOutputs()[0]) != 1 || MachineRecipes.burnsFuel(recipe)
                    || MachineRecipes.heat(recipe) != MachineRecipes.Heat.NONE
                    || recipe.isKnowledgeRequired() && !player.getPlayerConfigData().getKnownRecipes().contains(recipe.getId())) continue;
            if (recipe.getRequiredMemoriesLevel() > 1 && (MemoriesPlugin.get() == null
                    || MemoriesPlugin.get().getMemoriesLevel(host.carry.world().getGameplayConfig()) < recipe.getRequiredMemoriesLevel())) continue;
            for (var need : recipe.getBenchRequirement()) {
                if (need.type != BenchType.Crafting || need.id == null || !BENCHES.contains(need.id)
                        || need.requiredTierLevel > host.smithTier() || recipe.isRestrictedByBenchTierLevel(need.id, host.smithTier())
                        || need.requiredAugmentTags != null && need.requiredAugmentTags.length > 0) continue;
                if (found != null) return null;
                found = recipe;
                break;
            }
        }
        return found;
    }
}
