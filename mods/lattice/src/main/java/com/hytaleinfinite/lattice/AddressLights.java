package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

/** Four small lenses per visible tunnel. The address itself lives on the device,
 * so turning off the LEDs never changes the number or the neighbours' connection. */
final class AddressLights {
    private static final ItemDisplays LED=new ItemDisplays();
    private static final String PREFIX="*"+IndexEntry.ENTRY+"_State_Tone_";
    private static final ItemStack[] LENSES=Arrays.stream(Frequency.Tone.values())
        .map(t->new ItemStack(PREFIX+t.name())).toArray(ItemStack[]::new);
    private final List<Device> hosts=new ArrayList<>();

    void index(Iterable<Device> nodes) {
        hosts.clear();
        for (var d:nodes) {
            if (d.tunnel()) hosts.add(d);
            else if (d.parts!=null) for (var part:d.parts) {
                if (part!=null && part.tunnel()) { hosts.add(d); break; }
            }
        }
    }

    void show(World w,List<Vector3d> viewers) {
        var positions=new long[hosts.size()];
        int used=0;
        if (!viewers.isEmpty()) for (var host:hosts) {
            var centre=new Vector3d(BlockPos.x(host.pos)+.5,BlockPos.y(host.pos)+.5,BlockPos.z(host.pos)+.5);
            if (viewers.stream().noneMatch(p->p.distanceSquared(centre)<=16*16)) continue;
            if (host.tunnel()) {
                if (!host.online() || host.setting==0) continue;
                var face=Direction.SOUTH.toWorld(Blocks.rotation(w,BlockPos.x(host.pos),BlockPos.y(host.pos),BlockPos.z(host.pos)));
                var row=new ItemDisplays.Shown[4];
                add(row,host,face,centre);
                LED.showVariants(w,host.pos,row);
            } else {
                ItemDisplays.Shown[] rows=null;
                for (Device part:host.parts) {
                    if (part==null || !part.tunnel() || part.setting==0 || !part.online()) continue;
                    if (rows==null) rows=new ItemDisplays.Shown[24];
                    add(rows,part,part.face,centre);
                }
                if (rows==null) continue;
                LED.showVariants(w,host.pos,rows);
                for (int i=0;i<rows.length;i++) if (rows[i]!=null) {
                    boolean covered=SurfaceDisplays.facade(host.bays().getItemStack((short)(6+i/4)));
                    FacadeView.mark(LED.live(w,host.pos,i),covered,false);
                }
            }
            positions[used++]=host.pos;
        }
        LED.keep(w,used==positions.length ? positions : Arrays.copyOf(positions,used));
    }

    private static void add(ItemDisplays.Shown[] row,Device d,Direction face,Vector3d centre) {
        boolean mounted=d.host!=null;
        int start=mounted ? face.ordinal()*4 : 0;
        float yaw=face.dy==0 ? (float)Math.atan2(face.dx,face.dz) : 0;
        float pitch=(float)(-face.dy*Math.PI/2);
        double front=mounted ? .4875 : .464;
        double scale=mounted ? .68 : 1;
        var base=new Vector3d(centre).add(face.dx*front,face.dy*front,face.dz*front);
        if (mounted) {
            if (face.dy==0) base.y-=6./32;
            else base.z+=face.dy*6./32;
        }
        for (int i=0;i<4;i++) {
            double shift=(i-1.5)*3.1*scale/32;
            var p=new Vector3d(base).add(face.dy==0 ? face.dz*shift : shift,0,-face.dx*shift);
            var lens=LENSES[Frequency.tone(d.setting,i).ordinal()];
            row[start+i]=new ItemDisplays.Shown(lens,p,yaw,pitch,ItemDisplays.blockScale(scale));
        }
    }

    static int displayed(Device d) {
        if (d.grid==null || !d.tunnel()) return -1;
        var items=LED.shown(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos));
        int start=d.host==null ? 0 : d.face.ordinal()*4;
        if (items.size()<start+4) return -1;
        int value=0;
        for (int i=0;i<4;i++) {
            var item=items.get(start+i);
            if (ItemStack.isEmpty(item) || !item.isValid() || !item.getItemId().startsWith(PREFIX)) return -1;
            value=(value<<4) | Frequency.Tone.valueOf(item.getItemId().substring(PREFIX.length())).ordinal();
        }
        return value;
    }
}
