package com.hytaleinfinite.kinetic;

import java.util.Set;

/** Natural ground shared by the Terrain Tool and moving road equipment. */
public final class GroundMaterials {
    public static final Set<String> NATURAL = Set.of("Soil_Dirt", "Soil_Grass", "Soil_Clay", "Soil_Gravel", "Soil_Sand",
        "Rock_Stone", "Rock_Calcite", "Rock_Basalt", "Rock_Marble", "Rock_Slate", "Rock_Sandstone",
        "Rock_Quartzite", "Rock_Shale", "Rock_Volcanic", "Rock_Lime");

    private GroundMaterials() {}

    public static boolean terrain(String id) {
        return NATURAL.contains(id) || "Rock_Stone_Cobble".equals(id);
    }
}
