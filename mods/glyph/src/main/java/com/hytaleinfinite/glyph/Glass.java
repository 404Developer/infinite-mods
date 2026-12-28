package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.*;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.*;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Client-only rows of lettering. No server entities or hitboxes. */
final class Glass {
    private static final String ROOT="Characters/Infinite/Glyph/";
    private static final int STRIP=58, BURST=80, LAYERS=1536;
    static final int RADIUS=Math.clamp(Integer.getInteger("infinite.glyph.screenDistance",65),16,1024);
    // Room for a full fine grid, plus local terminals. Keep per-update work bounded for large walls.
    private static final int LIMIT=Math.max(48,DisplayWall.MAX_COLS*DisplayWall.MAX_ROWS)*24+320;
    private static final Map<World, Map<UUID,Glass>> WORLDS=Collections.synchronizedMap(new WeakHashMap<>());
    private static final int[] INKS=new int[16];
    static {
        for (int i=0;i<16;i++) INKS[i]=Integer.parseInt(GlyphPalette.NATIVE.substring(6*i,6*i+6),16);
    }

    private record Key(long pos,int row,int col) {}
    private record Visible(int id,Surface strip) {}
    private record Draw(EntityUpdate packet,int layers) {}
    private interface Surface {
        Draw draw(Key key,int id,Model template,boolean spawn,LiveInk ink);
    }
    private record Miniature(Direction front,RoverItem item) implements Surface {
        public Draw draw(Key key,int id,Model template,boolean spawn,LiveInk ink) {
            var model=new Model(template);
            model.scale=.82f;
            model.attachments=item.parts();
            var p=new Position(x(key.pos)+.5-front.dx*.12,y(key.pos)+.5+(item.inverted()?1:-1)*model.scale*.21,
                z(key.pos)+.5-front.dz*.12);
            boolean showLeft=!item.left().isEmpty() && item.right().isEmpty();
            float yaw=showLeft!=item.inverted()?-.47f:.47f;
            var rot=new com.hypixel.hytale.protocol.Direction((float)Math.atan2(-front.dx,-front.dz)+yaw,
                0,item.inverted()?(float)Math.PI:0);
            return prop(id,model,p,rot,spawn);
        }
    }
    private record Strip(int width,int height,DisplayWall.Tile tile,boolean display,boolean sign,boolean print,
                         Direction front,Direction right,Direction top,String cells,String palette) implements Surface {
        private String rgb(int slot) { return palette.substring(6*slot,6*slot+6); }
        private boolean custom(int slot) { return !palette.regionMatches(6*slot,GlyphPalette.NATIVE,6*slot,6); }
        public Draw draw(Key key, int id, Model template, boolean spawn,LiveInk ink) {
            List<ModelAttachment> layers=new ArrayList<>();
            for (int i=0;i<cells.length();i++) {
                int cell=cells.charAt(i);
                int ch=cell&255, fg=(cell>>8)&15, bg=cell>>12;
                if (bg!=15 || custom(bg)) layers.add(new ModelAttachment(ROOT+"Cell"+i+"_16.blockymodel",
                    custom(bg)?ink.texture(-1,rgb(bg)):ROOT+"Paper"+bg+".png",null,null));
                if (ch!=32 && (print || fg!=bg)) layers.add(new ModelAttachment(ROOT+"Cell"+i+"_"+(custom(fg)?0:fg)+".blockymodel",
                    custom(fg)?ink.texture(ch,rgb(fg)):ROOT+(print?"Print":"Ink")+ch+".png",null,null));
            }
            // Props are authored at 32 units per block, character rigs at 64.
            double unit=Math.min((print?21:24.4)/(32.*6*width),(print?23:display?21.4:16.4)/(32*9*height));
            double across=(key.col-(width-1)*.5)*6*unit, out=(print?-12.36:sign?1.8:14.31)/32;
            double up=(print?16:sign?20:display?15:18.5)/32+((height-1)*.5-key.row)*9*unit;
            // Project the entire wall once. Unequal slices still share the same cell pitch.
            if (tile!=null) {
                var grid=tile.grid();
                unit=Math.min((grid.cols()-.25)/(6*grid.width()),(grid.rows()-.25)/(9*grid.height()));
                across=(grid.left(tile.index())+key.col-(grid.width()-1)*.5)*6*unit
                    +(grid.cols()-1)*.5-tile.col();
                up=.5+((grid.height()-1)*.5-grid.top(tile.index())-key.row)*9*unit
                    -(grid.rows()-1)*.5+tile.row();
            }
            // Place the Display prop in the middle of this slice. Its sockets
            // run equally far to both sides, keeping every cell on the same grid.
            if (display) across+=3*(cells.length()-1)*unit;
            var p=new Position(x(key.pos)+.5+front.dx*out+right.dx*across+top.dx*(up-.5),
                y(key.pos)+.5+front.dy*out+right.dy*across+top.dy*(up-.5),
                z(key.pos)+.5+front.dz*out+right.dz*across+top.dz*(up-.5));
            var rot=new com.hypixel.hytale.protocol.Direction((float)Math.atan2(right.dz,-right.dx),
                front.dy*(float)(Math.PI/2),0);
            var model=new Model(template);
            model.attachments=layers.toArray(ModelAttachment[]::new);
            model.scale=(float)(64*unit);
            if (display) {
                model.path=ROOT+"PanelLine"+cells.length()+".blockymodel";
                // Model packet bounds are in world units. Enclose rotated
                // rows as well. Props remain intangible, with no server body.
                float r=(float)((3*cells.length()+1)*unit), h=(float)(5*unit);
                float side=Math.max(h,r);
                float ey=front.dy==0?h:side;
                model.hitbox=new Hitbox(-side,-ey,-side,side,ey,side);
            }
            return prop(id,model,p,rot,spawn);
        }
    }

    private static Draw prop(int id,Model model,Position p,com.hypixel.hytale.protocol.Direction rot,boolean spawn) {
        var draw=new ModelUpdate(model,model.scale);
        var at=new TransformUpdate(new ModelTransform(p,rot,rot));
        var packet=new EntityUpdate(id,null,spawn
            ? new ComponentUpdate[]{new PropUpdate(),new IntangibleUpdate(),draw,at}
            : new ComponentUpdate[]{draw,at});
        return new Draw(packet,model.attachments.length);
    }

    /** Fixed textures for signs, printed pages and device chassis. */
    private static int[] inks(GlyphNode d,String palette) {
        var rgb=GlyphPalette.colours(d,palette);
        int[] mapping=new int[16];
        for (int i=0;i<16;i++) {
            int value=Integer.parseInt(rgb[i].substring(1),16);
            int min=Integer.MAX_VALUE;
            for (int j=0;j<16;j++) {
                if (!d.gilded() && j!=0 && j!=7 && j!=8 && j!=15) continue;
                int r=(value>>16)-(INKS[j]>>16);
                int g=((value>>8)&255)-((INKS[j]>>8)&255);
                int b=(value&255)-(INKS[j]&255);
                int delta=2*r*r+4*g*g+b*b;
                if (delta<min) { min=delta; mapping[i]=j; }
            }
        }
        return mapping;
    }

    record Frame(DisplayUpdates.Screen image,int cursor,Direction front,Direction right,Map<Key,Surface> strips) {}

    private static Frame frame(GlyphNode d,DisplayUpdates.Screen image,int cursor,Direction front,Direction right,Direction top) {
        if (d.frame!=null && d.frame.cursor==cursor && d.frame.front==front && d.frame.right==right && d.frame.image.equals(image)) return d.frame;
        return d.frame=render(d,image,cursor,front,right,top);
    }

    private static Frame render(GlyphNode d,DisplayUpdates.Screen image,int cursor,Direction front,Direction right,Direction top) {
        var strips=new LinkedHashMap<Key,Surface>();
        if (d.picture() && d.exhibit().rover()!=null) {
            strips.put(new Key(d.pos,-1,0),new Miniature(front,d.exhibit().rover()));
            return new Frame(image,cursor,front,right,strips);
        }
        int[] map=inks(d,image.palette());
        String palette=GlyphPalette.NATIVE;
        if (d.monitor()) {
            var rgb=GlyphPalette.colours(d,image.palette());
            StringBuilder exact=new StringBuilder(96);
            for (int slot=0;slot<16;slot++) {
                map[slot]=slot;
                if (slot==15 && image.palette().endsWith(GlyphPalette.NATIVE.substring(90)))
                    exact.append(GlyphPalette.NATIVE,90,96);
                else exact.append(rgb[slot],1,7);
            }
            palette=exact.toString();
        }
        boolean painted=!palette.endsWith(GlyphPalette.NATIVE.substring(90));
        String[] lines=d.sign()?CopperSign.centred(d):d.lines(image.text(),image.ink());
        var tile=d.monitor()?image.tile():null;
        int width=lines[0].length(), height=lines.length;
        for (int row=0;row<height;row++) {
            String line=lines[row];
            for (int col=0;col<line.length();col+=STRIP) {
                StringBuilder text=new StringBuilder(STRIP);
                boolean blank=!painted;
                for (int i=col;i<Math.min(col+STRIP,line.length());i++) {
                    int k=row*width+i;
                    int fg=d.picture()?GlyphPalette.index(image.ink(),k,15):map[cursor==k?image.cursorInk():GlyphPalette.index(image.ink(),k,0)];
                    int bg=map[GlyphPalette.index(image.paper(),k,15)];
                    int ch=cursor==k?'_':line.charAt(i)&255;
                    if ((ch!=32 && (d.picture() || fg!=bg)) || bg!=15) blank=false;
                    text.append((char)(ch|(fg<<8)|(bg<<12)));
                }
                if (!blank) strips.put(new Key(d.pos,row,col),new Strip(width,height,tile,d.monitor(),d.sign(),d.picture(),front,right,top,text.toString(),palette));
            }
        }
        return new Frame(image,cursor,front,right,strips);
    }

    private final Map<Key,Visible> seen=new HashMap<>();
    private final Set<Key> pending=new LinkedHashSet<>();
    private final LiveInk live=new LiveInk();
    private Frame lastFocused;
    private final int connection;
    private Glass(PlayerRef reader) { connection=System.identityHashCode(reader.getPacketHandler()); }

    static void tick(World w,long[] positions,long revision) {
        boolean refresh=w.getTick()%Math.max(1,w.getTps()/5)==0;
        var readers=w.getPlayerRefs();
        if (readers.isEmpty()) { WORLDS.remove(w); return; }
        var active=WORLDS.computeIfAbsent(w,k->new HashMap<>());
        var online=refresh?new HashSet<UUID>():null;
        Model model=null;
        for (var reader:readers) {
            if (!reader.isValid() || reader.getTransform()==null) continue;
            var ref=reader.getReference();
            var player=ref!=null && ref.isValid() && ref.getStore().getExternalData().getWorld()==w
                ?ref.getStore().getComponent(ref,Player.getComponentType()):null;
            var focus=player!=null && player.getPageManager().getCustomPage() instanceof Console page && page.glassTarget()?page:null;
            if (!refresh && focus==null) continue;
            if (model==null) {
                var asset=ModelAsset.getAssetMap().getAsset("Glyph_Line");
                if (asset==null) return;
                model=com.hypixel.hytale.server.core.asset.type.model.config.Model.createUnitScaleModel(asset).toPacket();
            }
            UUID id=reader.getUuid();
            if (refresh) online.add(id);
            var viewer=active.compute(id,(k,v)->v!=null && v.connection==System.identityHashCode(reader.getPacketHandler())
                ?v:new Glass(reader));
            var selected=focus==null?null:focused(w,reader,focus,revision);
            if (selected!=null && viewer.lastFocused!=selected)
                viewer.sendFocused(w,reader,focus.device().pos,selected,model);
            if (refresh) viewer.draw(w,reader,positions,model,revision,selected==null?null:focus.device(),selected);
            if (selected==null) viewer.lastFocused=null;
        }
        if (refresh) active.keySet().retainAll(online);
    }

    // One keyboard can bypass the scenery cadence without walking the network
    // or draining the wall queue. Reuse the same ids as the full pass.
    private static Frame focused(World w,PlayerRef reader,Console page,long revision) {
        var d=page.device();
        if (d.screen.isEmpty()) return null;
        var eye=reader.getTransform().getPosition();
        var front=Devices.face(w,d,"front");
        if ((eye.x-x(d.pos)-.5)*front.dx+(eye.y-y(d.pos)+1)*front.dy+(eye.z-z(d.pos)-.5)*front.dz<=.43) return null;
        var actual=DisplayUpdates.visible(d,revision);
        var image=page.glassImage(actual);
        var right=Devices.face(w,d,"right");
        var top=Devices.face(w,d,"top");
        // Only authoritative images belong in the shared block cache.
        return image==actual?frame(d,image,image.blinkingCursor(w),front,right,top)
            :render(d,image,image.blinkingCursor(w),front,right,top);
    }

    private void sendFocused(World w,PlayerRef reader,long position,Frame next,Model model) {
        var changes=new ArrayList<EntityUpdate>();
        var removed=new ArrayList<Integer>();
        seen.entrySet().removeIf(e->{
            if (e.getKey().pos!=position || next.strips.containsKey(e.getKey())) return false;
            removed.add(e.getValue().id);
            pending.remove(e.getKey());
            return true;
        });
        int cost=0;
        lastFocused=next;
        for (var entry:next.strips.entrySet()) {
            var key=entry.getKey();
            var old=seen.get(key);
            if (old!=null && old.strip.equals(entry.getValue())) continue;
            if (changes.size()>=BURST || cost>=LAYERS) { lastFocused=null; break; }
            pending.remove(key);
            cost+=update(w,key,entry.getValue(),model,changes);
        }
        if (!changes.isEmpty() || !removed.isEmpty())
            reader.getPacketHandler().writeNoCache(new EntityUpdates(removed.stream().mapToInt(i->i).toArray(),changes.toArray(EntityUpdate[]::new)));
    }

    private int update(World w,Key key,Surface strip,Model model,List<EntityUpdate> changes) {
        var old=seen.get(key);
        int id=old==null?w.getEntityStore().takeNextNetworkId():old.id;
        var draw=strip.draw(key,id,model,old==null,live);
        changes.add(draw.packet);
        seen.put(key,new Visible(id,strip));
        return draw.layers;
    }

    private void draw(World w,PlayerRef reader,long[] positions,Model model,long revision,GlyphNode focus,Frame selected) {
        var eye=reader.getTransform().getPosition();
        record Nearby(double distance, GlyphNode d, Direction front) {}
        var nearby=new ArrayList<Nearby>();
        for (long pos:positions) {
            if (focus!=null && pos==focus.pos) continue;
            double dx=eye.x-x(pos)-.5, dy=eye.y-y(pos)+1, dz=eye.z-z(pos)-.5;
            double range=dx*dx+dy*dy+dz*dz;
            if (range>RADIUS*RADIUS) continue;
            GlyphNode d=GlyphNode.at(w,pos);
            if (d==null || d.stand() || !(d.glass() || d.sign() || d.picture())) continue;
            if (d.screen.isEmpty() && !(d.picture() && d.exhibit().rover()!=null)) continue;
            var front=Devices.face(w,d,"front");
            if (dx*front.dx+dy*front.dy+dz*front.dz<=(d.picture()?-.38:d.sign()?.06:.43)) continue;
            nearby.add(new Nearby(range,d,front));
        }
        if (nearby.isEmpty() && seen.isEmpty() && selected==null) return;
        nearby.sort(Comparator.comparingDouble(Nearby::distance));
        var keep=new LinkedHashMap<Key,Surface>();
        if (selected!=null) keep.putAll(selected.strips);
        var changes=new ArrayList<EntityUpdate>();
        for (var n:nearby) {
            var image=DisplayUpdates.visible(n.d,revision);
            var strips=frame(n.d,image,image.blinkingCursor(w),n.front,Devices.face(w,n.d,"right"),Devices.face(w,n.d,"top")).strips;
            if (keep.size()+strips.size()>LIMIT) continue;
            keep.putAll(strips);
        }
        int[] removed=seen.entrySet().stream().filter(e->!keep.containsKey(e.getKey()))
            .mapToInt(e->e.getValue().id).toArray();
        seen.keySet().retainAll(keep.keySet());
        // Keep the first dirty time, but always send the latest value. A scrolling
        // Terminal cannot repeatedly pre-empt a still-loading row of a larger wall.
        pending.retainAll(keep.keySet());
        keep.forEach((key,surface)->{
            var old=seen.get(key);
            if (old==null || !old.strip.equals(surface)) pending.add(key);
            else pending.remove(key);
        });
        int cost=0;
        var queue=pending.iterator();
        while (queue.hasNext() && changes.size()<BURST && cost<LAYERS) {
            var key=queue.next();
            queue.remove();
            cost+=update(w,key,keep.get(key),model,changes);
        }
        live.deliver(reader.getPacketHandler());
        if (!changes.isEmpty() || removed.length>0)
            reader.getPacketHandler().writeNoCache(new EntityUpdates(removed,changes.toArray(EntityUpdate[]::new)));
    }
}
