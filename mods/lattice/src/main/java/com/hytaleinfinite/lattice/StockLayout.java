package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;

/** Optional stock defaults owned by a wired terminal or by one wireless item.
 * Search, pins, theme, tray cleanup and notifications remain personal. */
record StockLayout(int sort,int view,int start) {
    static final KeyedCodec<int[]> KEY=new KeyedCodec<>("LatticeStockLayout",Codec.INT_ARRAY);

    StockLayout(TerminalOptions options) { this(options.sort,options.view,options.start); }
    static StockLayout read(int[] values) {
        if (values==null || values.length!=3 || values[0]<0 || values[0]>5
                || values[1]<0 || values[1]>2 || values[2]<0 || values[2]>3) return null;
        return new StockLayout(values[0],values[1],values[2]);
    }
    static int[] data(StockLayout layout) {
        return layout==null ? null : new int[]{layout.sort,layout.view,layout.start};
    }
    void apply(TerminalOptions options) {
        options.sort=sort;
        options.view=view;
        options.start=start;
    }
}
