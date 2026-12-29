package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.stowage.Finish.Shade;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** One native wearable shell per grade and dye. No colour field can grant inventory space. */
record PackCanvas(int grade, Shade shade) {
    static final List<Shade> SWATCHES = List.of(Shade.Natural, Shade.Red, Shade.Yellow, Shade.Blue, Shade.Orange, Shade.Green, Shade.Violet);
    static final Map<String, PackCanvas> SHELLS = shells();

    private static Map<String, PackCanvas> shells() {
        var shells = new HashMap<String, PackCanvas>();
        for (int grade = 0; grade < StoreKind.TIERS.size(); grade++) {
            for (var shade : SWATCHES) {
                var canvas = new PackCanvas(grade, shade);
                shells.put(canvas.id(), canvas);
            }
        }
        return Map.copyOf(shells);
    }

    String id() {
        return "Stowage_" + StoreKind.TIERS.get(grade) + (shade == Shade.Natural ? "" : "_" + shade.name()) + "_Pack";
    }

    static Shade next(Shade current) {
        return SWATCHES.get((SWATCHES.indexOf(current) + 1) % SWATCHES.size());
    }

    static String cost(Shade swatch) {
        return swatch == Shade.Natural ? "1 Fibre" : swatch.materials.stream()
            .map(id -> "1 " + id.substring("Plant_Flower_Common_".length()) + " Flower").collect(Collectors.joining(" + "));
    }

    static String paint(Carry carry, Slot slot, ItemStack expected, Shade swatch) {
        var pack = Pack.read(expected);
        if (pack == null || slot.get() != expected || !SWATCHES.contains(swatch)) return "Check the pack again.";
        if (pack.shade() == swatch) return "Already matches. Nothing spent.";
        var written = pack.recolour(expected, swatch);
        if (written == null) return "Unable to save this colour safely.";
        var costs = swatch.materials.stream().collect(Collectors.toMap(Function.identity(), id -> 1));
        if (!Materials.spend(carry, costs, () -> slot.replace(expected, written))) {
            return "Need " + cost(swatch) + " and the same pack. Nothing spent.";
        }
        return swatch == Shade.Natural ? "Canvas washed." : "Canvas dyed " + swatch.label + ".";
    }
}
