package com.hytaleinfinite.lattice;

import java.util.Set;

/** Cycle in declaration order. The current option may just have become
 * unavailable, for example when a machine loses a Fuzzy Card. */
public final class OptionCycle {
    private OptionCycle() {}

    public static <E extends Enum<E>> E next(E current) { return step(current,false,null); }
    public static <E extends Enum<E>> E previous(E current) { return step(current,true,null); }

    public static <E extends Enum<E>> E step(E current,boolean reverse,Set<E> allowed) {
        var values=current.getDeclaringClass().getEnumConstants();
        for (int n=1;n<=values.length;n++) {
            int index=Math.floorMod(current.ordinal()+(reverse ? -n : n),values.length);
            if (allowed==null || allowed.contains(values[index])) return values[index];
        }
        throw new IllegalArgumentException("No enabled options");
    }
}
