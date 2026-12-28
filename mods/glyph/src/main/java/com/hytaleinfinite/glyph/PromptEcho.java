package com.hytaleinfinite.glyph;

/** A short-lived, viewer-private copy of the shell row while Lua handles a field edit. */
record PromptEcho(String text,long edit,long until,DisplayUpdates.Screen image) {
    static PromptEcho type(GlyphNode node,PromptEcho previous,String before,String after,long tick) {
        var m=node.machine;
        if (m==null || !m.ready || m.reading || after.length()>512
                || !after.chars().allMatch(c->c>=32 && c<=126)) return null;
        // Leave cursor movement, selections, character conversion and programs to Lua.
        if (!after.startsWith(before) && !before.startsWith(after)) return null;
        var source=DisplayUpdates.Screen.of(node);
        if (previous!=null && previous.valid(m,tick) && before.equals(previous.text)) source=previous.image;
        else if (!before.equals(m.promptText)) return null;
        int width=TerminalViewport.size(node).width(), cursor=source.cursor();
        if (cursor<0 || cursor>=source.paper().length()) return null;
        int row=cursor/width, start=cursor%width-before.length();
        if (start<2 || start+after.length()>=width) return null;
        int at=row*width+start;
        if (!source.text().startsWith("> "+before,at+row-2)) return null;
        int room=width-start;
        String line=after+" ".repeat(room-after.length());
        String ink=Integer.toHexString(source.cursorInk()).repeat(room);
        String paper=source.paper().substring(at-1,at).repeat(room);
        var view=new DisplayUpdates.Screen(replace(source.text(),at+row,line),replace(source.ink(),at,ink),
            replace(source.paper(),at,paper),source.palette(),at+after.length(),source.cursorInk(),
            source.layout(),source.scale(),source.fine());
        return new PromptEcho(after,m.promptEdit,tick+4,view);
    }

    private static String replace(String source,int at,String part) {
        return source.substring(0,at)+part+source.substring(at+part.length());
    }

    boolean valid(Machine m,long tick) {
        return tick<until && m!=null && m.ready && !m.reading && m.promptEdit==edit && !m.promptText.equals(text);
    }
}
