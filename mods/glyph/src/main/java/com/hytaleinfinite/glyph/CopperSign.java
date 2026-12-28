package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import java.util.Arrays;
import java.util.List;

/** Four fixed rows shared by the physical sign, its editor and Rover placement. */
final class CopperSign {
    static final int WIDTH=15;
    static final List<String> FIELDS=List.of("Line0","Line1","Line2","Line3");

    private static String row(String raw) {
        var text=new StringBuilder(WIDTH);
        for (int i=0;i<raw.length() && text.length()<WIDTH;) {
            int c=raw.codePointAt(i);
            i+=Character.charCount(c);
            text.append((char)(c<32 || c==127?' ':c>255?'?':c));
        }
        return text.toString();
    }

    static void place(World world,GlyphNode sign,String message) {
        String[] lines=message.replace("\r\n","\n").split("\n",5);
        String[] rows={"","","",""};
        int offset=lines.length<=2?1:0;
        for (int i=0;i<Math.min(lines.length,4);i++) rows[offset+i]=row(lines[i]);
        write(world,sign,rows);
    }

    private static void write(World world,GlyphNode sign,String[] rows) {
        sign.screen=String.join("\n",rows);
        sign.changed(world);
    }

    static String[] lines(GlyphNode sign) {
        String[] rows={"","","",""};
        var raw=sign.screen.split("\n",5);
        for (int i=0;i<Math.min(4,raw.length);i++) rows[i]=row(raw[i]);
        return rows;
    }

    static String[] centred(GlyphNode sign) {
        var rows=lines(sign);
        for (int i=0;i<4;i++) {
            int pad=WIDTH-rows[i].length();
            rows[i]=" ".repeat(pad/2)+rows[i]+" ".repeat(pad-pad/2);
        }
        return rows;
    }

    private final GlyphNode node;
    private String[] draft;
    private String original,reply="";
    private boolean refresh;

    CopperSign(GlyphNode node) {
        this.node=node;
        reload();
    }

    private void reload() {
        draft=lines(node);
        original=node.screen;
        refresh=true;
    }

    void input(String field,String text) {
        int i=FIELDS.indexOf(field);
        if (i>=0) draft[i]=row(text);
    }

    void click(World world,String button) {
        if (button.equals("Restore")) {
            reload();
            reply="Message reloaded";
        } else if (button.equals("Write") && original.equals(node.screen)) {
            write(world,node,draft);
            reload();
            reply="Message saved";
        }
    }

    void show(View view) {
        if (!refresh) return;
        for (int i=0;i<4;i++) view.inputValue("#"+FIELDS.get(i),draft[i]);
        refresh=false;
    }

    void live(View view) {
        String[] current=lines(node);
        for (int i=0;i<4;i++) view.text("#Written"+i,current[i]);
        view.text("#State","4 lines   /   15 characters each");
        view.text("#Reply",!original.equals(node.screen)?"Sign changed. Reload before editing.":
            !Arrays.equals(current,draft)?"Unsaved changes":reply);
    }
}
