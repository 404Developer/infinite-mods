package com.hytaleinfinite.glyph;

import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;

/** Lua owns the complete terminal. Each page has an independent window onto it. */
final class TerminalViewport {
    record Size(int width,int height,int columns,int rows) {
        boolean paged() { return width>columns || height>rows; }
        int lastX() { return (width-1)/columns*columns; }
        int lastY() { return (height-1)/rows*rows; }
    }
    private static int dimension(String name,int fallback) {
        return Math.clamp(Integer.getInteger("infinite.glyph."+name,fallback),1,255);
    }
    private static final Size TERMINAL=new Size(dimension("terminalWidth",51),dimension("terminalHeight",19),51,19);
    private static final Size POCKET=new Size(dimension("pocketWidth",26),dimension("pocketHeight",20),26,20);
    private static final Size ROVER=new Size(dimension("roverWidth",dimension("terminalWidth",39)),
        dimension("roverHeight",dimension("terminalHeight",13)),51,19);
    static Size size(GlyphNode node) { return node.pocket()?POCKET:node.rover()?ROVER:TERMINAL; }

    private int left,top;
    private boolean follow=true;
    private DisplayUpdates.Screen last,projected;

    static void buttons(List<String> list,GlyphNode node) {
        if (size(node).paged()) list.addAll(List.of("PanLeft","PanRight","PanUp","PanDown","PanFollow"));
    }

    void pan(GlyphNode node,String action) {
        Size s=size(node);
        switch (action) {
            case "PanLeft" -> left=Math.max(0,left-s.columns);
            case "PanRight" -> left=Math.min(s.lastX(),left+s.columns);
            case "PanUp" -> top=Math.max(0,top-s.rows);
            case "PanDown" -> top=Math.min(s.lastY(),top+s.rows);
            case "PanFollow" -> { left=0; top=0; }
            default -> { return; }
        }
        follow=action.equals("PanFollow");
        last=null;
    }

    String range(GlyphNode node) {
        Size s=size(node);
        if (!s.paged()) return "";
        return "Cols "+(left+1)+"-"+Math.min(left+s.columns,s.width)+" of "+s.width+
            "    Rows "+(top+1)+"-"+Math.min(top+s.rows,s.height)+" of "+s.height+(follow?"    Auto":"");
    }

    static void show(BlockScreen.View view,String text) {
        if (text.isEmpty()) return;
        view.visible("#ViewControls",true);
        view.text("#ViewRange",text);
    }

    // The physical hit surface always has 51 columns. The Pocket has wider cells.
    int target(GlyphNode node,int cell) {
        Size s=size(node);
        if (cell<0 || cell>=51*s.rows) return -1;
        int x=left+(2*(cell%51)+1)*s.columns/102, y=top+cell/51;
        return x<s.width && y<s.height?y*s.width+x:-1;
    }

    DisplayUpdates.Screen project(GlyphNode node,DisplayUpdates.Screen image) {
        Size s=size(node);
        if (s.width==s.columns && s.height==s.rows) return image;
        if (image.equals(last)) return projected;
        if (image.text().isEmpty() || image.ink().length()!=s.width*s.height ||
                image.paper().length()!=image.ink().length() || image.text().length()!=image.ink().length()+s.height-1) {
            last=null;
            return image;
        }
        int cursor=-1;
        if (image.cursor()>=0) {
            int x=image.cursor()%s.width,y=image.cursor()/s.width;
            if (follow) {
                left=x/s.columns*s.columns;
                top=y/s.rows*s.rows;
            }
            if (x>=left && x<left+s.columns && y>=top && y<top+s.rows) cursor=(y-top)*s.columns+x-left;
        }
        StringBuilder text=new StringBuilder(),ink=new StringBuilder(),paper=new StringBuilder();
        int across=Math.min(s.width-left,s.columns);
        for (int row=0;row<s.rows;row++) {
            if (row!=0) text.append('\n');
            int y=top+row,at=y*s.width+left;
            int count=y<s.height?across:0;
            if (count>0) {
                // The screen has one separator per row. All 256 byte values are valid ink.
                text.append(image.text(),at+y,at+y+count);
                ink.append(image.ink(),at,at+count);
                paper.append(image.paper(),at,at+count);
            }
            int padding=s.columns-count;
            if (padding>0) {
                text.repeat(' ',padding);
                ink.repeat('0',padding);
                paper.repeat('f',padding);
            }
        }
        last=image;
        return projected=new DisplayUpdates.Screen(text.toString(),ink.toString(),paper.toString(),image.palette(),
            cursor,image.cursorInk(),image.layout(),image.scale(),image.fine());
    }
}
