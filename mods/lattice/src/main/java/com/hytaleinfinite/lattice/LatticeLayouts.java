package com.hytaleinfinite.lattice;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Each digit identifies a Hytale input in declaration order. The grid
 * arranges the material already available. Only the recipe sets its price. */
final class LatticeLayouts {
    private static final Map<String,GridLayout> SHAPES=new ConcurrentHashMap<>();
    private LatticeLayouts() {}

    static GridLayout find(String id,int inputs) {
        if (!id.startsWith("Lattice_")) return null;
        String pattern=layout(id.substring(8),inputs);
        return pattern==null ? null : SHAPES.computeIfAbsent(pattern,GridLayout::shape);
    }

    private static String layout(String key,int inputs) {
        if (key.startsWith("Workshop_")) {
            if (key.endsWith("_Slab")) return "111......";
            if (key.endsWith("_Wall")) return "111111...";
            if (key.endsWith("_Stairs")) return "1..11.111";
            if (key.startsWith("Workshop_Lumen_Paintball_")) return "111121111";
        }
        if (key.endsWith("_Recipe_Generated_0")) {
            if (key.startsWith("Paintball_")) return inputs==3 ? "111123111" : "111121111";
            if (key.contains("_Cable_") && inputs==2 && !key.endsWith("_Cable_Recipe_Generated_0")) return "111121111";
        }
        return switch (key) {
            case "Workshop_Advanced_Card", "Workshop_Basic_Card" -> "21.34121.";
            case "Workshop_Annihilation_Core", "Workshop_Formation_Core" -> "321......";
            case "Workshop_Assembler" -> "151423151";
            case "Workshop_Blank_Pattern" -> "454515232";
            case "Workshop_Cell_Chest" -> "1514.4323";
            case "Workshop_Cell_Workbench" -> "242313333";
            case "Workshop_Charged_Staff" -> "2...1...1";
            case "Workshop_Charger" -> "1211..121";
            case "Workshop_Colour_Applicator" -> "21.13...4";
            case "Workshop_Condenser" -> "212131212";
            case "Workshop_Controller", "Workshop_Memory_1K", "Workshop_Spatial_Component_2",
                "Workshop_Spatial_Component_16", "Workshop_Spatial_Component_128" -> "323212323";
            case "Workshop_Crank" -> "222..2..1";
            case "Workshop_Drive" -> "1213.3121";
            case "Workshop_Energy_Acceptor" -> "131323131";
            case "Workshop_Energy_Cell" -> "121232121";
            case "Workshop_Entropy_Manipulator" -> "34.21...1";
            case "Workshop_Export_Bus" -> "121.3....";
            case "Workshop_Fluid_Cell_16K", "Workshop_Fluid_Cell_1K", "Workshop_Fluid_Cell_256K",
                "Workshop_Fluid_Cell_4K", "Workshop_Fluid_Cell_64K", "Workshop_Spatial_Cell_128",
                "Workshop_Spatial_Cell_16", "Workshop_Spatial_Cell_2", "Workshop_View_Cell" -> "121242333";
            case "Workshop_Fluid_Housing" -> "2323.3111";
            case "Workshop_Growth_Accelerator", "Workshop_Crafting_Unit" -> "121343121";
            case "Workshop_Illuminated_Panel" -> ".14324.14";
            case "Workshop_Import_Bus" -> ".2.131...";
            case "Workshop_Inscriber" -> "1312.1131";
            case "Workshop_Interface", "Workshop_Pattern_Provider" -> "2124.3212";
            case "Workshop_IO_Port" -> "111343252";
            case "Workshop_Item_Cell_16K", "Workshop_Item_Cell_1K", "Workshop_Item_Cell_256K",
                "Workshop_Item_Cell_4K", "Workshop_Item_Cell_64K" -> "121252343";
            case "Workshop_Item_Housing" -> "3434.4121";
            case "Workshop_Light_Detector", "Workshop_Energy_Card" -> "21.......";
            case "Workshop_Matter_Cannon" -> "11234.1..";
            case "Workshop_Memory_16K", "Workshop_Memory_256K", "Workshop_Memory_4K", "Workshop_Memory_64K" -> "424131414";
            case "Workshop_Memory_Card" -> "411232...";
            case "Workshop_Network_Tunnel" -> ".1.121333";
            case "Workshop_Phase_Pearl" -> "232313232";
            case "Workshop_Power_Fibre" -> "111222111";
            case "Workshop_Prism_Axe", "Workshop_Ember_Axe" -> "11.12..2.";
            case "Workshop_Prism_Brick", "Workshop_Cut_Prism", "Phase_Block_Recipe_Generated_0",
                "Prism_Block_Recipe_Generated_0", "Workshop_Sky_Stone_Brick", "Workshop_Sky_Stone_Small_Brick" -> "11.11....";
            case "Workshop_Prism_Glass" -> "121212121";
            case "Workshop_Prism_Hoe", "Workshop_Ember_Hoe" -> "11..2..2.";
            case "Workshop_Prism_Knife", "Workshop_Ember_Knife" -> "..323.11.";
            case "Workshop_Prism_Pickaxe", "Workshop_Ember_Pickaxe" -> "111.2..2.";
            case "Workshop_Prism_Pillar", "Workshop_Chiseled_Prism" -> "1..1.....";
            case "Workshop_Prism_Shovel", "Workshop_Ember_Shovel" -> "1..2..2..";
            case "Workshop_Prism_Sword", "Workshop_Ember_Sword" -> "1..1..2..";
            case "Workshop_Prism_Wrench", "Workshop_Ember_Wrench" -> "1.1.1.1.1";
            case "Workshop_Pulse_Charge" -> "21.12....";
            case "Workshop_Quantum_Link" -> "2121.1212";
            case "Workshop_Quantum_Ring" -> "141325141";
            case "Workshop_Radiant_Glass" -> "212......";
            case "Workshop_Resonance_Generator" -> "131141222";
            case "Workshop_Sky_Stone_Tank", "Dense_Energy_Cell_Recipe_Generated_0" -> "111121111";
            case "Workshop_Spatial_Anchor" -> "555343121";
            case "Workshop_Spatial_IO_Port" -> "111454232";
            case "Workshop_Spatial_Pylon" -> "414323414";
            case "Workshop_Spent_Core" -> "131425161";
            case "Workshop_Toggle_Bus" -> ".1.232.1.";
            case "Workshop_Vibration_Chamber" -> "252313343";
            case "Workshop_Wireless_Access_Point", "Workshop_Wireless_Crafting_Terminal",
                "Workshop_Wireless_Terminal" -> "3..1..2..";
            case "Workshop_Wireless_Booster" -> "234111...";
            case "Workshop_Wireless_Receiver" -> ".1.232.2.";
            case "Direct_Annihilation_Plane", "Direct_Formation_Plane" -> "111232...";
            case "Prism_Fixture_Recipe_Generated_0", "Fixture_Anchor" -> "12.......";
            case "Sky_Stone_Chest_Recipe_Generated_0", "Smooth_Sky_Stone_Chest_Recipe_Generated_0" -> "1111.1111";
            default -> null;
        };
    }
}
