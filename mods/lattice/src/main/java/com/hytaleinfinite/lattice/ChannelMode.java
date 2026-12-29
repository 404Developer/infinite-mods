package com.hytaleinfinite.lattice;

import java.util.Locale;

/** Limits for an entire connected network. INFINITE leaves the physical
 * cable size unchanged and removes its allocation limit. */
public enum ChannelMode {
    DEFAULT(1), X2(2), X3(3), X4(4), INFINITE(0);
    final int factor;

    ChannelMode(int factor) { this.factor=factor; }

    int limit(int width) { return factor==0 ? Integer.MAX_VALUE : width*factor; }

    int lamps(int width,int load) {
        return Math.min(width,factor==0 ? load : Math.ceilDiv(load,factor));
    }

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String description() {
        return factor==0 ? "Unlimited channels" :
            limit(8)+" channels without a controller or on standard cables, "+limit(32)+" on dense cables";
    }

    public int standardCapacity() { return limit(8); }
    public int denseCapacity() { return limit(32); }

    static ChannelMode wider(ChannelMode a,ChannelMode b) {
        if (a==null) return b;
        return b!=null && b.standardCapacity()>a.standardCapacity() ? b : a;
    }
}
