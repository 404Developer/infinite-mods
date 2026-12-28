package com.hytaleinfinite.glyph;

import java.util.*;

/** A console view owns its drafts. Only one page crosses the UI connection per edit. */
final class ProgramBuffer {
    static final int PAGE=16_384;
    static final int FILES=32, NAME=128;
    static final int TRANSFER=Math.clamp(Integer.getInteger("infinite.glyph.uploadMaxSize",512*1024),1024,Wire.MAX_VOLUME);
    private final List<String> pages=new ArrayList<>();
    private static final int REMINDER=Math.clamp(Integer.getInteger("infinite.glyph.uploadNagDelay",5),0,60);
    private long submitted;
    private int cursor, length;
    private final Map<String,String> staged=new LinkedHashMap<>();

    ProgramBuffer() { load(""); }

    void load(String text) {
        if (text.length()>Wire.MAX_VOLUME) throw new IllegalArgumentException("File too large for editor");
        pages.clear();
        cursor=0;
        length=text.length();
        int start=0;
        do {
            int stop=Math.min(length,start+PAGE);
            if (stop<length) {
                int line=text.lastIndexOf('\n',stop-1)+1;
                if (line>=start+PAGE/2) stop=line;
            }
            pages.add(text.substring(start,stop));
            start=stop;
        } while (start<length);
    }

    boolean edit(String value) {
        int nextLength=length-pages.get(cursor).length()+value.length();
        if (value.length()>PAGE || nextLength>Wire.MAX_VOLUME) return false;
        length=nextLength;
        pages.set(cursor,value);
        return true;
    }

    String text() { return pages.size()==1?page():String.join("",pages); }
    String page() { return pages.get(cursor); }
    boolean canGoBack() { return cursor>0; }
    String position() { return "Page "+(cursor+1)+" / "+pages.size(); }
    String forward() { return cursor==pages.size()-1?"Add page":"Next >"; }
    void turn(boolean next) {
        if (!next) { if (cursor>0) cursor--; return; }
        if (cursor==pages.size()-1) {
            if (page().isEmpty() || length>=Wire.MAX_VOLUME) return;
            if (pages.size()>=2048) throw new IllegalArgumentException("Page limit reached");
            pages.add("");
        }
        cursor++;
    }

    boolean unclaimed(Machine current) {
        if (submitted==0 || System.nanoTime()-submitted<REMINDER*1_000_000_000L) return false;
        submitted=0;
        return current!=null && current.unclaimed.remove(this)!=null;
    }

    String addCaption() { return staged.isEmpty()?"Add file":"Add ("+staged.size()+")"; }
    void clear() { staged.clear(); }

    String submit(String path,boolean send,Machine computer) {
        String name=path.replace('\\','/');
        name=name.substring(name.lastIndexOf('/')+1);
        if (name.isBlank() || !name.equals(name.strip()) || name.chars().allMatch(c->c=='.') ||
            name.chars().anyMatch(c->c<32 || c==127 || c>255 || "\":<>|".indexOf(c)>=0))
            throw new IllegalArgumentException("Choose a file name");
        if (name.length()>NAME) throw new IllegalArgumentException("Name exceeds "+NAME+" characters");
        if (!staged.containsKey(name) && staged.size()>=FILES) throw new IllegalArgumentException("At most "+FILES+" files");
        int total=length;
        for (var entry:staged.entrySet()) if (!entry.getKey().equals(name)) total+=entry.getValue().length();
        if (total>=TRANSFER) throw new IllegalArgumentException("Keep under "+TRANSFER+" bytes");
        String content=text();
        if (content.chars().anyMatch(c->c>255)) throw new IllegalArgumentException("Use Latin-1 text");
        staged.put(name,content);
        int count=staged.size();
        if (!send) return "Staged "+count+"  /  "+total+" bytes";
        var args=new String[1+count*2+(REMINDER>0?1:0)];
        args[0]="file_transfer";
        int i=1;
        for (var entry:staged.entrySet()) {
            args[i++]=entry.getKey();
            args[i++]=entry.getValue();
        }
        if (REMINDER>0) args[i]=Long.toString(++computer.nextReceipt);
        if (!computer.offer(args)) return "Queue full. Files kept";
        if (REMINDER>0) {
            submitted=System.nanoTime();
            computer.unclaimed.put(this,args[i]);
        }
        clear();
        return "Transferred "+(count==1?name:count+" files");
    }
}
