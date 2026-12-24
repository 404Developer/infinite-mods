package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import java.util.LinkedHashMap;
import java.util.List;

import static com.hytaleinfinite.circuitry.augmentation.Implant.*;

/** Materials accepted together for a single line of a study or fitting order. */
public final class StudyMaterials {
    private StudyMaterials() {}

    /** Keep the original supplies first. An equivalent material is specific to the job it performs. */
    public static List<String> options(Implant design, Part part) {
        String id = part.item();
        return switch (id) {
            case "Circuitry_Enamel_Casing" -> List.of(id, "Circuitry_Hazard_Casing", "Circuitry_Graphite_Casing",
                "Circuitry_Marine_Casing", "Circuitry_Jade_Casing", "Circuitry_Violet_Casing");
            case "Circuitry_Ingot_Carbide" -> List.of(id, "Circuitry_Ingot_Spring_Steel");
            case "Circuitry_Ingot_Steel" -> List.of(id, "Circuitry_Ingot_Spring_Steel");
            case "Circuitry_Induction_Motor" -> List.of(id, "Circuitry_Servo_Motor");
            case "Circuitry_Dust_Iron" -> List.of(id, "Ingredient_Bar_Iron");
            case "Circuitry_Crystal_Prisma" -> switch (design) {
                case FORCE, PLATE, VEIL -> List.of(id, "Rock_Gem_Diamond");
                case GILLS -> List.of(id, "Ingredient_Crystal_Cyan");
                case FORTUNE -> List.of(id, design.research.contains(part) ? "Rock_Crystal_Blue_Block" : "Ingredient_Crystal_Blue");
                default -> List.of(id);
            };
            case "Circuitry_Biomass" -> List.of(id, "Plant_Crop_Wheat_Item", "Plant_Hay_Bundle", "Ingredient_Hay",
                "Circuitry_Packed_Wheat", "Circuitry_Soul_Bloom");
            case "Circuitry_Bio_Briquette" -> List.of(id, "Ingredient_Life_Essence_Concentrated");
            case "Circuitry_Power_Pack" -> List.of(id, "Circuitry_Battery_Cell");
            case "Circuitry_Dust_Copper" -> List.of(id, "Ingredient_Bar_Copper");
            case "Circuitry_Dust_Gold" -> List.of(id, "Ingredient_Bar_Gold");
            case "Circuitry_Processor" -> List.of(id, "Circuitry_Logic_Board");
            case "Circuitry_Plastic" -> List.of(id, "Circuitry_Raw_Resin");
            case "Circuitry_Quantum_Core" -> List.of(id, "Circuitry_Phase_Anchor");
            case "Circuitry_Logic_Array" -> List.of(id, design == SIGHT ? "Circuitry_Field_Detector" : "Circuitry_Power_Switch");
            case "Circuitry_Ingot_Starsteel" -> design == BOOST || design == PRECISE
                ? List.of(id, "Circuitry_Ingot_Silvered_Adamantite") : List.of(id);
            case "Circuitry_Prism_Wafer" -> List.of(id, design == IMMORTAL ? "Circuitry_Prism_Dust_Block" : "Circuitry_Prism_Dust");
            case "Circuitry_Phase_Crystal" -> List.of(id, design == IMPACT ? "Circuitry_Exotic_Matter" : "Ingredient_Voidheart");
            case "Circuitry_Carbon_Sheet" -> List.of(id, "Circuitry_Carbon_Lattice");
            case "Circuitry_Echo_Shard" -> List.of(id, "Ingredient_Void_Essence");
            case "Circuitry_Prism_Dust" -> List.of(id, "Ingredient_Crystal_Yellow");
            case "Circuitry_Crystal_Gold" -> List.of(id, "Rock_Gold_Brick", "Circuitry_Rose_Gold_Block");
            case "Circuitry_Prospector" -> List.of(id, "Tool_Spyglass");
            case "Circuitry_Carbon_Lattice" -> List.of(id, "Rock_Basalt_Brick");
            case "Circuitry_Ingot_Silvered_Adamantite" -> List.of(id, "Circuitry_Ingot_Carbide");
            case "Circuitry_Drone_Rotor" -> List.of(id, "Ingredient_Lightning_Essence");
            case "Circuitry_Carbon_Fibre" -> design == GRAVITY ? List.of(id, "Ingredient_Feathers_Dark") : List.of(id);
            default -> List.of(id);
        };
    }

    static boolean plant(String id) {
        return CompactGenerator.isBiomass(id) && !id.equals("Plant_Seeds_Test_Tree")
            && !(id.startsWith("Plant_Crop_") && !id.startsWith("Plant_Crop_Mushroom_") && id.endsWith("_Block"));
    }

    static boolean plain(ItemStack stack) {
        // Native stack equality includes quality, durability and the entire metadata document.
        return stack.getItem() != Item.UNKNOWN && !Containers.holdsItems(stack)
            && stack.isStackableWith(new ItemStack(stack.getItemId()));
    }

    private record Line(Part part, List<String> choices) {
        boolean accepts(String id) {
            return choices.contains(id) || part.item().equals("Circuitry_Biomass") && plant(id);
        }

        int spare(List<ItemStack> stock, int[] remaining, int wanted) {
            long units = -part.quantity();
            for (int i = 0; i < remaining.length && units < wanted; i++) {
                if (remaining[i] > 0 && accepts(stock.get(i).getItemId())) units += remaining[i];
            }
            return Math.clamp(units, 0, wanted);
        }
    }

    /** Reserve each unit at most once, then let the native combined container check and commit the entire order. */
    static boolean pay(Implant design, boolean research, ItemContainer shared, ItemContainer carried) {
        var items = new CombinedItemContainer(shared, carried);
        var stock = Containers.stacks(shared);
        int supplied = stock.size();
        stock.addAll(Containers.stacks(carried));
        int[] remaining = stock.stream().mapToInt(stack -> plain(stack) ? stack.getQuantity() : 0).toArray();
        var charge = new LinkedHashMap<String, Integer>();
        var lines = (research ? design.research : design.fitting).stream()
            .map(part -> new Line(part, options(design, part))).toList();
        for (int row = 0; row < lines.size(); row++) {
            var line = lines.get(row);
            int need = line.part().quantity();
            // Consume explicit deposits before carried materials. Spend the original carried item before a substitute.
            for (int pass = 0; pass < 3 && need > 0; pass++) {
                int end = pass == 0 ? supplied : stock.size();
                for (int i = pass == 0 ? 0 : supplied; i < end && need > 0; i++) {
                    if (remaining[i] == 0) continue;
                    String id = stock.get(i).getItemId();
                    if (pass == 1 && !line.part().item().equals(id) || !line.accepts(id)) continue;
                    int used = Math.min(need, remaining[i]);
                    // Spring Steel fits both of Shell's lines. Leave enough for the second, even if this
                    // deposit is the first stack we encounter and the other supplies are all carried.
                    for (int next = row + 1; next < lines.size() && used > 0; next++) {
                        var later = lines.get(next);
                        if (later.accepts(id)) used = later.spare(stock, remaining, used);
                    }
                    if (used == 0) continue;
                    remaining[i] -= used;
                    need -= used;
                    charge.merge(id, used, Integer::sum);
                }
            }
            if (need > 0) return false;
        }
        var cost = charge.entrySet().stream().map(row -> new ItemStack(row.getKey(), row.getValue())).toList();
        return items.canRemoveItemStacks(cost, true, true) && items.removeItemStacks(cost, true, true).succeeded();
    }
}
