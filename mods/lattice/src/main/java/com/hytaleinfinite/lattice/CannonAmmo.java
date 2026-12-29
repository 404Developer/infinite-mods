package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Locale;

/** Server-side ammunition weights. A material is available only when a
 * real stack supplies it. Other packs may use Tags.Nugget or the same
 * <pack>_Nugget_<material> item naming convention as Circuitry. */
public final class CannonAmmo {
    private CannonAmmo() {}

    public static float weight(ItemStack stack) {
        if (!IndexEntry.known(stack)) return 0;
        String id=stack.getItemId();
        // Preserve the strength of existing Lattice bar magazines.
        return switch (id) {
            case "Lattice_Matter_Ball" -> 32;
            case "Ingredient_Bar_Copper" -> 100;
            case "Ingredient_Bar_Iron" -> 120;
            case "Ingredient_Bar_Silver" -> 160;
            case "Ingredient_Bar_Gold" -> 200;
            default -> {
                var data=stack.getItem().getData();
                var tags=data==null ? null : data.getRawTags();
                String[] types=tags==null ? null : tags.get("Nugget");
                if (types!=null) yield types.length==1 ? nuggetWeight(types[0]) : 0;
                int split=id.lastIndexOf("_Nugget_");
                yield split>0 ? nuggetWeight(id.substring(split+8)) : 0;
            }
        };
    }

    public static int damage(float weight) {
        return weight>0 && Float.isFinite(weight) ? (int)(5*Math.ceil(weight/20.0)) : 0;
    }

    /** Relative atomic weights, with one common weight for food and Matter Balls. */
    public static float nuggetWeight(String material) {
        if (material==null) return 0;
        return switch (material.toLowerCase(Locale.ROOT)) {
            case "aluminum","aluminium" -> 26.9815f;
            case "antimony" -> 121.76f;
            case "barium" -> 137.327f;
            case "beef","chicken","fish","meat","meatcooked","meatraw","sheep" -> 32;
            case "beryllium" -> 9.0122f;
            case "bismuth" -> 208.9804f;
            case "boron" -> 10.811f;
            case "bromine" -> 79.904f;
            case "cadmium" -> 112.411f;
            case "calcium" -> 40.078f;
            case "carbon","charcoal","coal" -> 12.0107f;
            case "cerium" -> 140.116f;
            case "cesium","caesium" -> 132.9055f;
            case "cobalt" -> 58.9332f;
            case "copper" -> 63.546f;
            case "electrum" -> (nuggetWeight("silver")+nuggetWeight("gold"))/2;
            case "gallium" -> 69.723f;
            case "germanium" -> 72.64f;
            case "gold" -> 196.96655f;
            case "indium" -> 114.818f;
            case "invar" -> (nuggetWeight("nickel")+2*nuggetWeight("iron"))/3;
            case "iodine" -> 126.9045f;
            case "iridium" -> 192.217f;
            case "iron" -> 55.845f;
            case "krypton" -> 83.8f;
            case "lanthanum" -> 138.9055f;
            case "lead" -> 207.2f;
            case "lithium" -> 6.941f;
            case "magnesium" -> 24.305f;
            case "manganese" -> 54.938f;
            case "nickel" -> 58.6934f;
            case "niobium" -> 92.9064f;
            case "osmium" -> 190.23f;
            case "palladium" -> 106.42f;
            case "phosphorus" -> 30.9738f;
            case "platinum" -> 195.078f;
            case "plutonium" -> 244;
            case "potassium" -> 39.0983f;
            case "rhodium" -> 102.9055f;
            case "rubidium" -> 85.4678f;
            case "ruthenium" -> 101.07f;
            case "scandium" -> 44.9559f;
            case "silicon" -> 28.0855f;
            case "silver" -> 107.8682f;
            case "sodium" -> 22.9897f;
            case "strontium" -> 87.62f;
            case "sulfur","sulphur" -> 32.065f;
            case "tantalum" -> 180.9479f;
            case "technetium" -> 98;
            case "tellurium" -> 127.6f;
            case "tin" -> 118.71f;
            case "titanium" -> 47.867f;
            case "tungsten" -> 183.84f;
            case "uranium" -> 238.0289f;
            case "vanadium" -> 50.9415f;
            case "xenon" -> 131.293f;
            case "yttrium" -> 88.9059f;
            case "zinc" -> 65.39f;
            case "zirconium" -> 91.224f;
            default -> 0;
        };
    }
}
