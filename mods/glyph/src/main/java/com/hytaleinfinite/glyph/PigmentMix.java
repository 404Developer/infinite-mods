package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.ui.BlockScreen.View;

/** One sample per occupied slot. Mix the hue without dulling complementary paints. */
final class PigmentMix {
    private static final String SPONGE="Kinetic_Soaked_Sponge";
    private static final int[] RGB=new int[17];
    static {
        RGB[0]=-1;
        for (int i=1;i<=16;i++) RGB[i]=Integer.parseInt(GlyphPalette.NATIVE,6*i-6,6*i,16);
    }

    private int red,green,blue,light;
    private boolean rinse;
    private int samples,mask;
    int mask() { return mask; }
    boolean unique() { return !rinse && Integer.bitCount(mask)==samples; }
    boolean valid() { return rinse || samples>0; }
    boolean rinse() { return rinse; }

    boolean add(String id) {
        if (rinse) return false;
        if (id.equals(SPONGE) || id.equals("Lattice_Solvent")) {
            if (samples!=0) return false;
            rinse=true;
            return true;
        }
        int colour=RoverCoat.pigment(id);
        if (colour==0) return false;
        int value=RGB[colour];
        int r=value>>16,g=value>>8&255,b=value&255;
        red+=r;
        green+=g;
        blue+=b;
        light+=Math.max(r,Math.max(g,b));
        mask|=1<<colour;
        samples++;
        return true;
    }

    int rgb() {
        if (samples==0) return -1;
        int r=red/samples,g=green/samples,b=blue/samples;
        int peak=Math.max(r,Math.max(g,b));
        float brightness=(float)light/samples;
        return (int)(r*brightness/peak)<<16 | (int)(g*brightness/peak)<<8 | (int)(b*brightness/peak);
    }

    static int colour(int ink) { return RGB[ink]; }
    static int nearest(int rgb) {
        if (rgb<0) return 0;
        int nearest=0,best=Integer.MAX_VALUE;
        for (int i=1;i<=16;i++) {
            int shade=RGB[i];
            int r=(rgb>>16)-(shade>>16),g=(rgb>>8&255)-(shade>>8&255),b=(rgb&255)-(shade&255);
            int distance=r*r+g*g+b*b;
            if (distance<best) { best=distance; nearest=i; }
        }
        return nearest;
    }

    static String hex(int rgb) { return "#"+Integer.toHexString(0x1000000|rgb).substring(1); }

    static void swatch(View view,int rgb) {
        if (!Console.CELLS) return;
        view.visible("#FinishSwatch",rgb>=0);
        if (rgb>=0) view.background("#FinishSwatch",hex(rgb));
    }

    // Only used with a validated recipe on a private tray. A wet sponge can be used again.
    static boolean pay(SimpleItemContainer tray,short target,int quantity) {
        for (short i=0;i<tray.getCapacity();i++) {
            var stack=tray.getItemStack(i);
            if (i==target || ItemStack.isEmpty(stack) || SPONGE.equals(stack.getItemId())) continue;
            if (!tray.removeItemStackFromSlot(i,quantity).succeeded()) return false;
        }
        return true;
    }

    private static final int NO_MIX=-1;
    static int custom(int shade,int rgb) { return rgb==RGB[shade]?NO_MIX:rgb; }
}
