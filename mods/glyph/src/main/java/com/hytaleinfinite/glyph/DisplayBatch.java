package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.Arrays;
import static com.hytaleinfinite.glyph.Machine.*;

/** World-thread drawing for every port on a joined Display. A Lua worker may
 * batch writes between yields, but never replaces cells from an old frame. */
final class DisplayBatch {
    private final DisplayWall wall;
    private DisplayWall.Grid grid;
    private int x,y,fg,bg,scale;
    private boolean blink,fine;
    private String palette;
    private DisplayTones tones;
    private char[] text,ink,paper;

    static String[] apply(World w,DisplayWall wall,String[] q) {
        var batch=new DisplayBatch(wall);
        if (q.length>3) {
            batch.execute(q);
            batch.commit(w);
        }
        return result(batch.grid.width(),batch.grid.height(),batch.scale,batch.fine,batch.palette,
            batch.x,batch.y,batch.fg,batch.bg,batch.blink,batch.tones.encoded());
    }

    private DisplayBatch(DisplayWall wall) {
        this.wall=wall;
        var origin=wall.panels().getFirst();
        var pen=origin.pen;
        x=pen.x();
        y=pen.y();
        fg=pen.ink();
        bg=pen.paper();
        blink=pen.blink();
        palette=origin.palette;
        tones=origin.tones;
        scale=wall.scale();
        fine=wall.fineGrid();
        grid=wall.grid();
    }

    private void execute(String[] q) {
        if (q.length>264) throw new IllegalArgumentException("Too many drawing operations");
        for (int i=3;i<q.length;i++) {
            switch (q[i]) {
                case "at" -> { x=Integer.parseInt(q[++i]); y=Integer.parseInt(q[++i]); }
                case "fg" -> fg=integer(q,++i,0,0,15);
                case "bg" -> bg=integer(q,++i,15,0,15);
                case "blink" -> blink=Boolean.parseBoolean(q[++i]);
                case "palette" -> {
                    int at=integer(q,++i,0,0,15)*6;
                    String value=q[++i];
                    if (value.length()!=6 || !value.chars().allMatch(c->Character.digit(c,16)>=0))
                        throw new IllegalArgumentException("Invalid colour");
                    palette=palette.substring(0,at)+value+palette.substring(at+6);
                    tones=tones.with(at/6,q[++i]);
                }
                case "scale" -> resize(integer(q,++i,2,1,10),fine);
                case "fine" -> resize(scale,Boolean.parseBoolean(q[++i]));
                case "clear" -> { allocate(); erase(0,text.length); }
                case "line" -> {
                    if (y>=1 && y<=grid.height()) {
                        read();
                        erase((y-1)*grid.width(),y*grid.width());
                    }
                }
                case "scroll" -> scroll(Integer.parseInt(q[++i]));
                case "write" -> draw(q[++i],null,null);
                case "blit" -> draw(q[++i],q[++i],q[++i]);
                default -> throw new IllegalArgumentException("Unknown drawing operation");
            }
        }
    }

    private void resize(int nextScale,boolean dense) {
        scale=nextScale;
        fine=dense;
        var next=DisplayWall.Grid.of(wall.cols(),wall.rows(),scale,fine);
        if (next.equals(grid)) return;
        grid=next;
        allocate();
        erase(0,text.length);
    }

    private void allocate() {
        int size=grid.width()*grid.height();
        if (text!=null && text.length==size) return;
        text=new char[size];
        ink=new char[size];
        paper=new char[size];
    }

    private void read() {
        if (text!=null) return;
        allocate();
        for (int k=0;k<wall.panels().size();k++) {
            var d=wall.panels().get(k);
            int width=grid.across(k),at=grid.top(k)*grid.width()+grid.left(k);
            for (int j=0;j<grid.down(k);j++,at+=grid.width()) {
                int start=j*width;
                d.screen.getChars(start+j,start+j+width,text,at);
                d.ink.getChars(start,start+width,ink,at);
                d.paper.getChars(start,start+width,paper,at);
            }
        }
    }

    private void erase(int from,int to) {
        Arrays.fill(text,from,to,' ');
        Arrays.fill(ink,from,to,Character.forDigit(fg,16));
        Arrays.fill(paper,from,to,Character.forDigit(bg,16));
    }

    private void scroll(int rows) {
        if (rows==0) return;
        int h=grid.height();
        if (rows>=h || rows<=-h) {
            allocate();
            erase(0,text.length);
            return;
        }
        read();
        int count=Math.abs(rows)*grid.width(),from=rows>0?count:0,to=rows>0?0:count;
        for (var data:new char[][]{text,ink,paper}) System.arraycopy(data,from,data,to,text.length-count);
        if (rows>0) erase(text.length-count,text.length);
        else erase(0,count);
    }

    private void draw(String s,String f,String b) {
        if (f!=null && (s.length()!=f.length() || s.length()!=b.length()))
            throw new IllegalArgumentException("Unequal blit lengths");
        long end=(long)x+s.length();
        if (y>=1 && y<=grid.height() && x<=grid.width() && end>1) {
            read();
            int left=Math.max(1,x),start=left-x,count=(int)Math.min(grid.width()+1,end)-left;
            int at=(y-1)*grid.width()+left-1;
            for (int j=0;j<count;j++) {
                text[at+j]=s.charAt(start+j);
                ink[at+j]=f==null?Character.forDigit(fg,16):Character.toLowerCase(f.charAt(start+j));
                paper[at+j]=b==null?Character.forDigit(bg,16):Character.toLowerCase(b.charAt(start+j));
            }
        }
        // Clip using the full end position above. Only the saved cursor wraps.
        x=(int)end;
    }

    private void commit(World w) {
        var pen=new DisplayWall.Pen(x,y,fg,bg,blink);
        var updates=new DisplayUpdates(w,wall,grid);
        for (int k=0;k<wall.panels().size();k++) {
            var d=wall.panels().get(k);
            int left=grid.left(k),top=grid.top(k),width=grid.across(k),height=grid.down(k);
            boolean changed=d.scale!=scale || d.fineGrid!=fine || !d.palette.equals(palette)
                || !d.tones.equals(tones) || !d.pen.equals(pen);
            if (changed) updates.changing(d);
            if (text!=null) {
                var chars=new StringBuilder();
                var colours=new StringBuilder();
                var backgrounds=new StringBuilder();
                for (int j=0,at=top*grid.width()+left;j<height;j++,at+=grid.width()) {
                    if (j!=0) chars.append('\n');
                    chars.append(text,at,width);
                    colours.append(ink,at,width);
                    backgrounds.append(paper,at,width);
                }
                if (!d.screen.contentEquals(chars) || !d.ink.contentEquals(colours) || !d.paper.contentEquals(backgrounds)) {
                    if (!changed) updates.changing(d);
                    d.screen=chars.toString();
                    d.ink=colours.toString();
                    d.paper=backgrounds.toString();
                    changed=true;
                }
            }
            d.scale=scale;
            d.fineGrid=fine;
            d.palette=palette;
            d.tones=tones;
            d.pen=pen;
            pen.project(d,grid,k);
            if (changed) d.changed(w);
        }
    }
}
