package com.hytaleinfinite.kinetic.building;

import java.util.HashSet;
import java.util.Set;

/** Full wool colours shared by the workshop's swatches and upholstered items. */
public final class WorkshopColours {
    public static final Set<String> WOOL = Set.of("Black", "Blue", "Blue_Light", "Cyan", "Cyan_Light",
        "Gray", "Gray_Light", "Green", "Green_Light", "Orange", "Orange_Light", "Pink", "Pink_Light",
        "Purple", "Purple_Light", "Red", "Red_Light", "White", "Yellow", "Yellow_Light");

    private WorkshopColours() {}

    public static Set<String> upholstered(String base) {
        var ids = new HashSet<String>();
        ids.add(base);
        for (String colour : WOOL) ids.add(base + "_" + colour);
        return Set.copyOf(ids);
    }
}
