package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import java.util.*;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.*;

/** A view of a rectangular set of loaded, accessible panels in screen reading order. */
record DisplayWall(int cols, int rows, List<GlyphNode> panels) {
    static final int MAX_COLS=Math.clamp(Integer.getInteger("infinite.glyph.displayWidth",8),1,32);
    static final int MAX_ROWS=Math.clamp(Integer.getInteger("infinite.glyph.displayHeight",6),1,32);
    private static final int MAX_SEARCH=Math.max(256,2*MAX_COLS*MAX_ROWS);

    // Keep the original encoding for every layout the default settings can produce.
    // Wider or taller walls need five bits per dimension and ten bits for the panel.
    private record Layout(int cols,int rows,int index) {
        private static final int EXTENDED=1<<20;
        static int encode(int cols,int rows,int index) {
            if (cols<=8 && rows<=6) return (cols*10+rows)*64+index;
            return EXTENDED | ((cols-1)<<15) | ((rows-1)<<10) | index;
        }
        static Layout read(int value) {
            if (value<=0 || value>=2*EXTENDED) return null;
            int cols,rows,index;
            if (value>=EXTENDED) {
                cols=((value>>>15)&31)+1;
                rows=((value>>>10)&31)+1;
                index=value&1023;
            } else {
                cols=value/640;
                rows=value/64%10;
                index=value%64;
                if (cols<1 || cols>8 || rows<1 || rows>6) return null;
            }
            return index<cols*rows?new Layout(cols,rows,index):null;
        }
    }
    record Pen(int x,int y,int ink,int paper,boolean blink) {
        static final Pen DEFAULT=new Pen(1,1,0,15,false);

        int[] save() { return new int[]{x,y,ink,paper,blink?1:0}; }

        static Pen read(int[] data) {
            if (data.length!=5 || data[2]<0 || data[2]>15 || data[3]<0 || data[3]>15) return DEFAULT;
            return new Pen(data[0],data[1],data[2],data[3],data[4]!=0);
        }

        void project(GlyphNode panel,Grid grid,int k) {
            int left=grid.left(k),top=grid.top(k),width=grid.across(k);
            panel.cursor=blink && x>left && x<=left+width && y>top && y<=top+grid.down(k)
                ? (y-top-1)*width+x-left-1 : -1;
            panel.cursorInk=ink;
        }

        void restore(GlyphNode panel) {
            var tile=tile(panel);
            if (tile==null) project(panel,Grid.of(1,1,panel.scale,panel.fineGrid),0);
            else project(panel,tile.grid,tile.index);
        }
    }
    private record Cell(int col,int row) {}
    private static final Comparator<Cell> ORDER=Comparator.comparingInt(Cell::row).thenComparingInt(Cell::col);

    static DisplayWall find(World w, Machine m, Devices.Port port) {
        return survey(w,m,port.glyph());
    }

    /** A restored tile can still describe its previous wall, even without a computer attached.
     * Reconcile physical geometry only. A peripheral lookup must still check each panel's claim. */
    static void validate(World w,GlyphNode panel) {
        if (survey(w,null,panel)!=null) panel.checkWall=false;
        else panel.retryWall=w.getTick()+Math.max(1,w.getTps());
    }

    static void neighboursChanged(World w,long position) {
        for (var side:com.hytaleinfinite.api.world.Direction.ALL) {
            var panel=GlyphNode.at(w,offset(position,side.dx,side.dy,side.dz));
            if (panel!=null && panel.monitor()) panel.checkWall=true;
        }
    }

    private static DisplayWall survey(World w,Machine m,GlyphNode start) {
        if (start==null || !start.monitor()) throw new IllegalArgumentException("Display detached");
        var front=Devices.face(w,start,"front");
        var right=Devices.face(w,start,"right");
        var down=Devices.face(w,start,"bottom");
        var candidates=new TreeMap<Cell,GlyphNode>(ORDER);
        var origin=new Cell(0,0);
        var queue=new ArrayDeque<Cell>();
        queue.add(origin);
        var visited=new HashSet<Cell>();
        while (!queue.isEmpty()) {
            var c=queue.removeFirst();
            if (!visited.add(c)) continue;
            long pos=offset(start.pos,c.col*right.dx+c.row*down.dx,c.col*right.dy+c.row*down.dy,
                c.col*right.dz+c.row*down.dz);
            var d=GlyphNode.at(w,pos);
            if (d==null || !d.kind.equals(start.kind) || Devices.face(w,d,"front")!=front || Devices.face(w,d,"right")!=right) continue;
            candidates.put(c,d);
            // Pathological connected surfaces must not stall a world tick.
            if (candidates.size()>MAX_SEARCH) return new DisplayWall(1,1,List.of(start)).align(w);
            queue.add(new Cell(c.col+1,c.row));
            queue.add(new Cell(c.col-1,c.row));
            queue.add(new Cell(c.col,c.row-1));
            queue.add(new Cell(c.col,c.row+1));
        }
        // Partition from the same top-left corner regardless of the port used to access the wall.
        while (!candidates.isEmpty()) {
            var at=candidates.firstKey();
            int cols=1, rows=1;
            while (cols<MAX_COLS && candidates.containsKey(new Cell(at.col+cols,at.row))) cols++;
            extend: while (rows<MAX_ROWS) {
                for (int i=0;i<cols;i++)
                    if (!candidates.containsKey(new Cell(at.col+i,at.row+rows))) break extend;
                rows++;
            }
            var panels=new ArrayList<GlyphNode>(cols*rows);
            for (int j=0;j<rows;j++) for (int i=0;i<cols;i++)
                panels.add(candidates.remove(new Cell(at.col+i,at.row+j)));
            if (!panels.contains(start)) continue;
            // Form the physical rectangle first. A claim on a panel cannot
            // shrink the wall and erase another player's canvas.
            for (int i=0;i<panels.size();i++) {
                var d=panels.get(i);
                if (m!=null && d!=start && !m.accessible(w,d.pos,front)) return null;
                if (d.panelLayout!=0 && d.panelLayout!=Layout.encode(cols,rows,i) && missingSection(w,d)) return null;
            }
            var wall=new DisplayWall(cols,rows,panels);
            // An isolated, unused Display keeps its illustrated standby screen.
            if (m==null && panels.size()==1 && start.panelLayout==0) return wall;
            return wall.align(w);
        }
        return null;
    }

    // A saved wall can straddle chunk sections. Defer resizing until the
    // server can distinguish a broken panel from a section still loading.
    private static boolean missingSection(World w,GlyphNode d) {
        var old=Layout.read(d.panelLayout);
        if (old==null) return false;
        int cols=old.cols,rows=old.rows,k=old.index;
        var right=Devices.face(w,d,"right");
        var up=Devices.face(w,d,"top");
        for (int i=0;i<cols*rows;i++) {
            int dx=i%cols-k%cols,dy=k/cols-i/cols;
            int x=x(d.pos)+dx*right.dx+dy*up.dx,y=y(d.pos)+dx*right.dy+dy*up.dy,
                z=z(d.pos)+dx*right.dz+dy*up.dz;
            if (y>=0 && y<320 && Blocks.type(w,x,y,z)==null) return true;
        }
        return false;
    }
    static int cursor(World world,GlyphNode node) { return cursor(world,node.cursor); }

    static int cursor(World world,int index) {
        return world.getTick()%Math.max(1,world.getTps())*2<world.getTps()?index:-1;
    }

    int scale() { return panels.getFirst().scale; }
    boolean fineGrid() { return panels.getFirst().fineGrid; }
    int signature() { return ((cols*33+rows)*16+scale())*2+(fineGrid()?1:0); }

    // The outer bezel takes 20 of the reference screen's 64 pixels per block.
    // Round once per wall, then divide the cells between the physical panels.
    record Grid(int width,int height,int cols,int rows) {
        static Grid of(int cols,int rows,int scale,boolean fine) {
            int w=fine?58/scale*cols:(int)Math.round((64*cols-20)/(3.0*scale));
            int h=fine?24/scale*rows:(int)Math.round((64*rows-20)*2/(9.0*scale));
            return new Grid(w,h,cols,rows);
        }
        int left(int k) { return width*(k%cols)/cols; }
        int top(int k) { return height*(k/cols)/rows; }
        int across(int k) { return width*(k%cols+1)/cols-left(k); }
        int down(int k) { return height*(k/cols+1)/rows-top(k); }
        int layout(int k) { return Layout.encode(cols,rows,k); }
    }

    Grid grid() { return Grid.of(cols,rows,scale(),fineGrid()); }

    record Tile(Grid grid,int index) {
        int col() { return index%grid.cols; }
        int row() { return index/grid.cols; }
        int joins() {
            return (col()>0?1:0)|(col()+1<grid.cols?2:0)|(row()>0?4:0)|(row()+1<grid.rows?8:0);
        }
    }

    static Tile tile(GlyphNode panel) {
        return tile(panel.panelLayout,panel.scale,panel.fineGrid);
    }

    static Tile tile(int id,int scale,boolean fine) {
        var layout=Layout.read(id);
        if (layout==null || layout.cols*layout.rows==1) return null;
        return new Tile(Grid.of(layout.cols,layout.rows,scale,fine),layout.index);
    }

    private static boolean fits(GlyphNode d,Grid grid,int k) {
        int width=grid.across(k), height=grid.down(k);
        return d.screen.length()==(width+1)*height-1 && d.ink.length()==width*height && d.paper.length()==width*height;
    }

    private DisplayWall align(World w) {
        var origin=panels.getFirst();
        var grid=grid();
        var updates=new DisplayUpdates(w,this,grid);
        boolean clear=false;
        for (int k=0;k<panels.size();k++) {
            var d=panels.get(k);
            if (d.panelLayout==0 && d.screen.isEmpty()) {
                if (panels.size()>1 && origin.panelLayout!=0) clear=true;
            } else if (d.panelLayout!=0 && d.panelLayout!=grid.layout(k) || d.scale!=scale() ||
                d.panelLayout!=0 && d.fineGrid!=fineGrid() || !fits(d,grid,k)) clear=true;
        }
        for (int k=0;k<panels.size();k++) {
            var d=panels.get(k);
            d.checkWall=false;
            if (!clear && d.panelLayout==grid.layout(k)) continue;
            updates.changing(d);
            d.panelLayout=grid.layout(k);
            d.frame=null;
            d.scale=scale();
            d.fineGrid=fineGrid();
            d.palette=origin.palette;
            d.tones=origin.tones;
            if (clear || d.screen.isEmpty()) {
                int width=grid.across(k),height=grid.down(k);
                d.screen=(" ".repeat(width)+"\n").repeat(height-1)+" ".repeat(width);
                d.ink="0".repeat(width*height);
                d.paper="f".repeat(width*height);
                d.cursor=-1;
                d.pen=Pen.DEFAULT;
            }
            d.changed(w);
        }
        return this;
    }

    // A computer's own terminal has exactly one writer. Only attached displays
    // need a shared cursor and an ordered stream of drawing commands.
    record TerminalImage(String text,String ink,String paper,String palette,int cursor,int cursorInk) {
        void apply(GlyphNode d) {
            d.screen=text;
            d.ink=ink;
            d.paper=paper;
            d.palette=palette;
            d.cursor=cursor;
            d.cursorInk=cursorInk;
        }
    }

    static TerminalImage terminalImage(TerminalViewport.Size configured,String[] q) {
        int width=integer(q,5,0,configured.width(),configured.width());
        int height=integer(q,6,0,configured.height(),configured.height());
        if (q[2].length()!=height*width || q[3].length()!=height*width || q[4].length()!=height*width ||
                !GlyphPalette.valid(q[8])) throw new IllegalArgumentException("Invalid screen data");
        int x=integer(q,9,0,0,width),y=integer(q,10,0,0,height);
        var lines=new StringBuilder();
        for (int j=0;j<height;j++) {
            if (j!=0) lines.append('\n');
            lines.append(q[2],j*width,(j+1)*width);
        }
        return new TerminalImage(lines.toString(),q[3],q[4],q[8],x>0 && y>0 ? (y-1)*width+x-1 : -1,
            integer(q,11,0,0,15));
    }

    static void touch(World w,GlyphNode panel,int index) {
        if (!panel.monitor() || !panel.gilded() || index<0 || index>=58*24) return;
        touch(w,panel,(index%58+.5)/58,(index/58+.5)/24,false);
    }

    // Use the same plane and cell pitch as Glass. Crouching or using the
    // bezel deliberately opens the enlarged page, including its touch grid.
    static boolean aim(World w,GlyphNode panel,com.hypixel.hytale.server.core.universe.PlayerRef player) {
        if (!panel.monitor() || !panel.gilded()) return false;
        var ref=player.getReference();
        if (ref==null || !ref.isValid() || ref.getStore()!=w.getEntityStore().getStore()) return false;
        var motion=ref.getStore().getComponent(ref,
            com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent.getComponentType());
        if (motion!=null && motion.getMovementStates().crouching) return false;
        var look=com.hypixel.hytale.server.core.util.TargetUtil.getLook(ref,ref.getStore());
        if (look==null) return false;
        var origin=new org.joml.Vector3d(look.getPosition()).sub(x(panel.pos)+.5,y(panel.pos)+.5,z(panel.pos)+.5);
        var ray=look.getDirection();
        var normal=Devices.face(w,panel,"front");
        var right=Devices.face(w,panel,"right");
        var down=Devices.face(w,panel,"bottom");
        double slope=ray.dot(normal.dx,normal.dy,normal.dz);
        if (slope>=-1e-6) return false;
        double t=(14.31/32-origin.dot(normal.dx,normal.dy,normal.dz))/slope;
        if (!(t>=0 && t<=8)) return false;
        var hit=origin.fma(t,ray);
        double u=.5+hit.dot(right.dx,right.dy,right.dz),v=.5+hit.dot(down.dx,down.dy,down.dz);
        return u>=0 && u<1 && v>=0 && v<1 && touch(w,panel,u,v,true);
    }

    private static boolean touch(World w,GlyphNode panel,double u,double v,boolean worldHit) {
        boolean[] sent={false};
        for (long p:GlyphPlugin.positions(w)) {
            var d=GlyphNode.at(w,p);
            if (d==null || d.machine==null) continue;
            Devices.find(w,d.machine).forEach((side,port)->{
                var wall=port.wall();
                if (wall==null) return;
                int k=wall.panels.indexOf(panel);
                if (k<0) return;
                var grid=wall.grid();
                int x,y;
                if (worldHit) {
                    double unit=Math.min((grid.cols-.25)/(6*grid.width),(grid.rows-.25)/(9*grid.height));
                    x=(int)Math.floor((k%grid.cols+u-grid.cols*.5)/(6*unit)+grid.width*.5);
                    y=(int)Math.floor((k/grid.cols+v-grid.rows*.5)/(9*unit)+grid.height*.5);
                    if (x<0 || y<0 || x>=grid.width || y>=grid.height) return;
                } else {
                    x=grid.left(k)+(int)(u*grid.across(k));
                    y=grid.top(k)+(int)(v*grid.down(k));
                }
                sent[0]|=d.event("monitor_touch",side,""+(x+1),""+(y+1));
            });
        }
        return sent[0];
    }
}
