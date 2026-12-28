package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hytaleinfinite.api.ui.BlockScreen;

/** Keep a per-viewer record of the fixed cells already sent at each text scale. */
final class TerminalCells {
    // A full client UI atlas rejects whole sets of textures, even when the
    // server supports patch backgrounds. Keep each letter in its own native
    // label by default. The bitmap option is for packs with atlas room.
    static final boolean PATCHES=Boolean.getBoolean("infinite.glyph.bitmapFont") &&
        GlyphPlugin.hasMethod(BlockScreen.View.class,
        "background",String.class,String.class,PatchStyle.class);
    private static final String FONT="Pages/Infinite/Glyph/Font/";
    private final long[][] drawn=new long[23*32][];
    private final String[] bases=new String[drawn.length];
    private int visible=-1;

    interface Panel {
        void visible(String id,boolean show);
        void background(String id,String colour);
        void letter(String id,String text,String colour);
        void patch(String id,String key,PatchStyle style);
        default boolean supportsPatches() { return PATCHES; }
    }

    void render(BlockScreen.View view,GlyphNode node,String[] colours,String[] lines,int cursor) {
        render(view,node,DisplayUpdates.visible(node),colours,lines,cursor);
    }

    void render(BlockScreen.View view,GlyphNode node,DisplayUpdates.Screen image,String[] colours,String[] lines,int cursor) {
        render(view,node,image,colours,lines,cursor,false);
    }

    void render(BlockScreen.View view,GlyphNode node,DisplayUpdates.Screen image,String[] colours,String[] lines,int cursor,boolean wide) {
        render(new Panel() {
            private String target(String id) { return wide?"#Wide"+id.substring(1):id; }
            public void visible(String id,boolean show) { view.visible(target(id),show); }
            public void background(String id,String colour) { view.background(target(id),colour); }
            public boolean supportsPatches() { return PATCHES; }
            public void patch(String id,String key,PatchStyle style) { view.background(target(id),key,style); }
            public void letter(String id,String text,String colour) {
                view.spans(target(id),text+colour,Message.raw(text).color(colour));
            }
        },node,image,colours,lines,cursor);
    }

    void render(Panel view,GlyphNode node,String[] colours,String[] lines,int cursor) {
        render(view,node,DisplayUpdates.visible(node),colours,lines,cursor);
    }

    void render(Panel view,GlyphNode node,DisplayUpdates.Screen image,String[] colours,String[] lines,int cursor) {
        int key=node.pocket()?11:0;
        int cols=key==0?51:26;
        int rows=key==0?19:20;
        if (node.monitor()) {
            var tile=image.tile();
            int k=tile==null?0:tile.index();
            boolean fine=image.fine();
            var grid=tile==null?DisplayWall.Grid.of(1,1,image.scale(),fine):tile.grid();
            cols=grid.across(k);
            rows=grid.down(k);
            key=fine?image.scale():cols*32+rows;
        }
        if (key!=visible) {
            if (visible>=0) view.visible("#Screen"+visible,false);
            view.visible("#Screen"+key,true);
            visible=key;
        }
        boolean first=drawn[key]==null;
        if (first) drawn[key]=new long[cols*rows];
        long[] state=drawn[key];
        long[] rgb=new long[16];
        for (int i=0;i<16;i++) rgb[i]=Integer.parseInt(colours[i].substring(1),16);
        // The screen group supplies the common unpainted background.
        if (!colours[15].equals(bases[key])) {
            bases[key]=colours[15];
            view.background("#Screen"+key,colours[15]);
        }
        for (int y=0;y<rows;y++) {
            String line=y<lines.length?lines[y]:"";
            for (int x=0;x<cols;x++) {
                int k=y*cols+x;
                int bg=GlyphPalette.index(image.paper(),k,15);
                int fg=k==cursor?image.cursorInk():GlyphPalette.index(image.ink(),k,0);
                char c=k==cursor?'_':x<line.length()?line.charAt(x):' ';
                long letter=c==0 || c==' ' || c==128 || c==160?0:(long)c<<24|rgb[fg];
                long next=letter|(rgb[bg]<<40);
                long old=state[k];
                if (old==next && !first) continue;
                state[k]=next;
                String id=key+"x"+k;
                if (first?bg!=15:old>>>40!=rgb[bg]) view.background("#B"+id,colours[bg]);
                if ((old&0xffffffffffL)!=letter) {
                    char code=(char)(letter>>>24);
                    if (view.supportsPatches()) view.patch("#C"+id,code+colours[fg],tile(code,colours[fg]));
                    // print(a,b) uses a single tab cell. The UI font has no
                    // glyph for its control picture and renders a question mark.
                    else view.letter("#C"+id,code=='\t'?"":TerminalAlphabet.letter(code),colours[fg]);
                }
            }
        }
    }

    // A transparent tile erases ink without changing the paper or using UI-file colour syntax in JSON.
    static PatchStyle tile(char code,String colour) {
        int index=code<=255?code:'?';
        return new PatchStyle(Value.of(FONT+index+".png")).setColor(Value.of(colour));
    }
}
