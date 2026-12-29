package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Small interactive schematics. Top and bottom lanes carry the moving
 * samples. The stationary middle lane is the equipment in process order.
 * The scene never acquires a reference to a player's inventory. */
record GuideScene(List<ItemStack> line,List<ItemStack> flow) {
    private static List<ItemStack> parts(String ids) {
        return java.util.Arrays.stream(ids.split(" ")).map(id->new ItemStack("Lattice_"+id)).toList();
    }

    private static GuideScene demo(String line,String flow) { return new GuideScene(parts(line),parts(flow)); }

    static GuideScene forTopic(int topic,List<ItemStack> related) {
        return switch(topic) {
            case 1,16,35 -> demo("Vibration_Chamber Cell_Chest Terminal","Prism Prism Prism");
            case 2,24,25,26,27,107 -> demo("Inscriber Inscriber Inscriber Drive",
                "Logic_Press Logic_Print Silicon_Print Logic_Processor");
            case 3,36,37,38,39,40,41 -> demo("Cell_Workbench IO_Port Drive Terminal","Item_Cell_1K Item_Cell_1K Item_Cell_1K Prism");
            case 4,43,44,45,46,47,48,49,50,51,52,53 -> demo("Controller Smart_Dense_Cable Smart_Cable Drive Terminal",
                "Controller Smart_Dense_Cable Smart_Cable Drive Terminal");
            case 5,54,55,56,57,58,59,60 -> demo("Drive Glass_Cable Wireless_Access_Point Wireless_Terminal",
                "Prism Prism Prism Prism");
            case 6,61,62,63,64,65,66,67,68,69,70,71,72 -> demo("Sky_Stone_Chest Import_Bus Drive Export_Bus Sky_Stone_Chest",
                "Silicon Silicon Silicon Silicon Silicon");
            case 7,73,74,75,76,77,78,79,80,81,82 -> demo("Growth_Accelerator Flawless_Budding_Prism Annihilation_Plane Drive",
                "Flawless_Budding_Prism Prism Prism Prism");
            case 8,9,15,83,84,85,86,87,88,89,90,91,92,93,94,95,96,97 -> demo(
                "Pattern_Terminal Pattern_Provider Assembler Drive Crafting_Terminal",
                "Blank_Pattern Encoded_Pattern Glass_Fibre Glass_Fibre Glass_Fibre");
            case 10,18,28,32,98,99,100,101,102,103,104,105,106 -> demo(
                "Drive Pattern_Provider Charger Pattern_Provider Drive","Prism Prism Charged_Prism Charged_Prism Charged_Prism");
            case 11,108,109,110,111,112 -> demo("Drive Quantum_Link Quantum_Link Terminal","Prism Prism Prism Prism");
            case 12,116,117,118,119,120,121,122,123 -> demo("Spatial_Pylon Spatial_IO_Port Spatial_IO_Port Spatial_Pylon",
                "Drive Spatial_Cell_2 Spatial_Cell_2 Drive");
            case 19,20,21 -> demo("Resonance_Generator Energy_Cell Charger","Energy_Cell Prism Charged_Prism");
            case 42 -> demo("Condenser Pulse_Charge Quantum_Link","Singularity Rift_Dust Entangled_Singularity");
            case 113,114,115 -> demo("Drive Network_Tunnel Network_Tunnel Terminal","Prism Prism Prism Prism");
            default -> {
                var items=related.isEmpty() ? parts("Guide") : related;
                yield new GuideScene(items,items);
            }
        };
    }

    int frames() { return line.size(); }
    String part(int step) { return line.get(step).getItemId(); }

    List<ItemStack> frame(int step) {
        var result=new ArrayList<>(Collections.nCopies(24,ItemStack.EMPTY));
        int first=(8-line.size())/2;
        for (int i=0;i<line.size();i++) result.set(8+first+i,line.get(i));
        result.set(first+step,flow.get(step));
        for (int i=0;i<step;i++) result.set(16+first+i,new ItemStack("Lattice_Glass_Cable"));
        result.set(16+first+step,new ItemStack("Lattice_Smart_Cable"));
        return result;
    }
}
