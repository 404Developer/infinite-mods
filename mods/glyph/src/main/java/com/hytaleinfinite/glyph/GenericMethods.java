package com.hytaleinfinite.glyph;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Startup exclusions apply to methods supplied by storage and kinetic lookups.
 * Explicit add-on methods use a separate dispatch path even when names match. */
final class GenericMethods {
    private GenericMethods() {}

    private record Source(String type,Set<String> names) {}
    private static final Source ITEMS=new Source("inventory",
        Set.of("size","list","getItemDetail","getItemLimit","pushItems","pullItems"));
    private static final Source FLUIDS=new Source("fluid_storage",Set.of("tanks","pushFluid","pullFluid"));
    private static final Source ENERGY=new Source("energy_storage",Set.of("getEnergy","getEnergyCapacity"));
    private static final Source KINETIC=new Source("kinetic",Set.of("getSpeed"));
    private static final List<Source> SOURCES=List.of(ITEMS,FLUIDS,ENERGY,KINETIC);
    private static final Set<String> OMITTED=exclusions();

    private static Set<String> exclusions() {
        var omitted=new HashSet<String>();
        for (String raw:System.getProperty("infinite.glyph.disabledGenericMethods","").split(",")) {
            String key=raw.trim();
            if (key.startsWith("computercraft:") || key.startsWith("glyph:")) key=key.substring(key.indexOf(':')+1);
            for (var source:SOURCES) {
                if (key.equals(source.type)) omitted.addAll(source.names);
                else if (key.startsWith(source.type+"#")) {
                    String method=key.substring(source.type.length()+1);
                    if (source.names.contains(method)) omitted.add(method);
                }
            }
        }
        return Set.copyOf(omitted);
    }

    static final boolean INVENTORY=!OMITTED.containsAll(ITEMS.names);
    static final boolean FLUID_STORAGE=!OMITTED.containsAll(FLUIDS.names);
    static final boolean ENERGY_STORAGE=!OMITTED.containsAll(ENERGY.names);
    static final boolean SPEED=!OMITTED.containsAll(KINETIC.names);
    static boolean inventoryAction(String action) { return ITEMS.names.contains(action); }
    static boolean allowed(String action) { return !OMITTED.contains(action); }

    // Only the affected ports need an exclusion suffix. A pipe cannot occur
    // in an extension's method name. The Lua binding retains any explicit method.
    static String directory(String types,String extra) {
        if (OMITTED.isEmpty()) return extra;
        StringBuilder hidden=null;
        var present=List.of(types.split(" "));
        for (var source:SOURCES) {
            if (!present.contains(source.type)) continue;
            for (String name:source.names) {
                if (allowed(name)) continue;
                if (hidden==null) hidden=new StringBuilder(extra).append('|');
                else hidden.append(' ');
                hidden.append(name);
            }
        }
        return hidden==null?extra:hidden.toString();
    }
}
