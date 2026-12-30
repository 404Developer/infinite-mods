package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.stowage.Finish.Shade;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** The native item's state carries both colours. The six grades stay independent of the dyes. */
record PackCanvas(int grade, Shade shade, Shade trim) {
    static final List<Shade> SWATCHES = List.of(Shade.Natural, Shade.Red, Shade.Yellow, Shade.Blue, Shade.Orange, Shade.Green, Shade.Violet);
    static final Map<String, PackCanvas> SHELLS = shells();

    private static Map<String, PackCanvas> shells() {
        var shells = new HashMap<String, PackCanvas>();
        for (int grade = 0; grade < StoreKind.TIERS.size(); grade++) {
            for (var shade : SWATCHES) for (var trim : SWATCHES) {
                var canvas = new PackCanvas(grade, shade, trim);
                shells.put(canvas.id(), canvas);
            }
        }
        return Map.copyOf(shells);
    }

    String id() {
        var base = "Stowage_" + StoreKind.TIERS.get(grade) + (shade == Shade.Natural ? "" : "_" + shade.name()) + "_Pack";
        return trim == Shade.Natural ? base : "*" + base + "_State_Trim" + trim.name();
    }

    static Shade next(Shade current) {
        return SWATCHES.get((SWATCHES.indexOf(current) + 1) % SWATCHES.size());
    }

    static Map<String, Integer> bill(Pack pack, Shade body, Shade trim) {
        var costs = new LinkedHashMap<String, Integer>();
        if (pack.shade() != body) for (var id : body.materials) costs.merge(id, 1, Integer::sum);
        if (pack.trim() != trim) for (var id : trim.materials) costs.merge(id, 1, Integer::sum);
        return costs;
    }

    private static String cost(Map<String,Integer> bill) {
        return bill.entrySet().stream().map(e -> e.getValue() + " " + (Finish.CLOTH.equals(e.getKey()) ? "Fibre"
            : e.getKey().substring("Plant_Flower_Common_".length()) + " Flower")).collect(Collectors.joining(" + "));
    }

    static String quote(Pack pack, Shade body, Shade trim) {
        var costs = bill(pack, body, trim);
        return costs.isEmpty() ? "Current colours. Nothing to spend." : "Apply both    /    " + cost(costs);
    }

    static String paint(Carry carry, Slot slot, ItemStack expected, Shade body, Shade trim) {
        var pack = Pack.read(expected);
        if (pack == null || slot.get() != expected || !SWATCHES.contains(body) || !SWATCHES.contains(trim))
            return "Check the pack again.";
        var costs = bill(pack, body, trim);
        if (costs.isEmpty()) return "Already matches. Nothing spent.";
        var written = pack.recolour(expected, body, trim);
        if (written == null) return "Unable to save these colours safely.";
        if (!Materials.spend(carry, costs, () -> slot.replace(expected, written))) {
            return "Need " + cost(costs) + " and the same pack. Nothing spent.";
        }
        return "Canvas " + body.label + "    /    Trim " + trim.label + "    /    Spent " + cost(costs);
    }
}
