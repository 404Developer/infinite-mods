package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Geometry is rebuilt from the loaded components. A ring may not belong to two bridges. */
final class Quantum {
    private Quantum() {}
    static final int ENERGY_PER_TICK=22;

    // The connection may change on another world between local rebuilds.
    // Publish the signal only after both sides have accepted the same route.
    enum Signal { EMPTY, PRIMED, LINKED, CONFLICT }

    static void display(World world,Device tile) {
        var core=tile.bridge;
        String state=Blocks.DEFAULT_STATE;
        if (tile.bridgeSignal==Signal.CONFLICT && core==null) state="Conflict";
        if (core!=null) {
            if (!core.grid.fault.isEmpty() || core.bridgeSignal==Signal.CONFLICT) state="Conflict";
            else if (core.online()) state=switch (core.bridgeSignal) {
                case LINKED -> "Linked";
                case PRIMED -> tile==core ? "Primed" : "Powered";
                default -> "Powered";
            };
        }
        Blocks.setState(world,BlockPos.x(tile.pos),BlockPos.y(tile.pos),BlockPos.z(tile.pos),state);
    }

    static final String PAIR="Lattice_Entangled_Singularity";
    static final KeyedCodec<String> KEY=new KeyedCodec<>("LatticePair",Codec.STRING);

    static ItemStack token() {
        String id=UUID.randomUUID().toString();
        var token=new ItemStack(PAIR).withMetadata(KEY,id);
        return token.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(
            token.getItem().getTranslationMessage(),Message.raw("Pair "+id.substring(0,8))));
    }

    static String key(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity()!=1 || !stack.getItemId().equals(PAIR)) return "";
        String id=stack.getFromMetadataOrNull(KEY);
        if (id==null || id.length()!=36) return "";
        try { return UUID.fromString(id).toString().equals(id) ? id : ""; }
        catch (IllegalArgumentException e) { return ""; }
    }

    static ItemPort port(Device d) {
        return new ItemPort() {
            @Override public int insert(ItemStack stack,boolean simulate) {
                if (!d.accepts(stack)) return 0;
                int n=ContainerPort.of(d.bays()).insert(stack,simulate);
                if (!simulate && n>0) d.changed();
                return n;
            }
            @Override public ItemStack extract(int n,Predicate<ItemStack> filter,boolean simulate) {
                var item=ContainerPort.of(d.bays()).extract(n,filter,simulate);
                if (!simulate && !ItemStack.isEmpty(item)) d.changed();
                return item;
            }
        };
    }

    private record Frame(Device core,List<Device> tiles) {}
    private static final Direction[] AXES={Direction.UP,Direction.SOUTH,Direction.EAST};

    static void connect(World world,Map<Long,Device> devices,Map<Device,List<Device>> edges) {
        var frames=new ArrayList<Frame>();
        var claims=new HashMap<Device,Integer>();
        var pairs=new HashMap<String,List<Device>>();
        for (Device d:devices.values()) {
            if (!d.quantum()) continue;
            d.bridge=null;
            d.bridgeSignal=Signal.EMPTY;
            d.localPair=d.foreignConflict=false;
            d.corner=false;
            d.status="Incomplete ring";
            if (!d.chamber()) continue;
            d.socket=d.bays().getItemStack((short)0);
            if (ItemStack.isEmpty(d.socket) && d.setting>0) {
                // Keep the original tuned link usable on existing worlds.
                pairs.computeIfAbsent("frequency."+d.setting,k->new ArrayList<>()).add(d);
                d.status="Tuned link   /   "+d.setting;
                continue;
            }
            for (int axis=0;axis<3;axis++) {
                var a=AXES[axis];
                var b=AXES[(axis+1)%3];
                var tiles=new ArrayList<Device>(8);
                for (int i=-1;i<=1;i++) for (int j=-1;j<=1;j++) {
                    if (i==0 && j==0) continue;
                    var p=BlockPos.offset(d.pos,a.dx*i+b.dx*j,a.dy*i+b.dy*j,a.dz*i+b.dz*j);
                    var tile=devices.get(p);
                    if (tile!=null && tile.kind.equals("Quantum_Ring")) tiles.add(tile);
                }
                if (tiles.size()!=8) continue;
                frames.add(new Frame(d,tiles));
                claims.merge(d,1,Integer::sum);
                for (Device tile:tiles) claims.merge(tile,1,Integer::sum);
            }
        }
        for (var frame:frames) {
            var d=frame.core;
            if (claims.get(d)!=1 || frame.tiles.stream().anyMatch(t->claims.get(t)!=1)) {
                d.bridgeSignal=Signal.CONFLICT;
                d.status="Overlapping rings";
                continue;
            }
            d.bridge=d;
            for (int i=0;i<8;i++) {
                Device ring=frame.tiles.get(i);
                ring.bridge=d;
                ring.corner=i==0 || i==2 || i==5 || i==7;
                ring.status=ring.corner ? "Bridge corner" : "Bridge port";
            }
            // The four external ports share a local junction. A connection from
            // one port to another must not spend a channel on the distant link.
            for (var a:frame.tiles) if (!a.corner) for (var b:frame.tiles)
                if (a!=b && !b.corner) edges.get(a).add(b);
            String id=key(d.socket);
            if (id.isEmpty()) d.status="Insert a paired singularity";
            else {
                d.bridgeSignal=Signal.PRIMED;
                d.status="Waiting for pair "+id.substring(0,8);
                pairs.computeIfAbsent(id,k->new ArrayList<>()).add(d);
            }
        }
        for (var endpoints:pairs.values()) {
            if (endpoints.size()>2) {
                for (var d:endpoints) {
                    d.bridgeSignal=Signal.CONFLICT;
                    d.status="Conflicting pair";
                }
                continue;
            }
            if (endpoints.size()!=2) continue;
            Device a=endpoints.getFirst(), b=endpoints.getLast();
            String key=key(a.socket);
            if (!key.isEmpty()) {
                a.localPair=b.localPair=true;
                if (Interworld.foreign(world,key)) {
                    a.foreignConflict=b.foreignConflict=true;
                    a.bridgeSignal=b.bridgeSignal=Signal.CONFLICT;
                    a.status=b.status="Conflicting pair";
                    continue;
                }
            }
            edges.get(a).add(b);
            edges.get(b).add(a);
            a.bridgeSignal=b.bridgeSignal=Signal.LINKED;
            a.status=b.status=linkStatus(LatticeSettings.mode());
        }
    }

    static String linkStatus(ChannelMode mode) {
        return "Linked   /   "+(mode.factor==0 ? "unlimited" : mode.limit(32))+" channels";
    }

    static boolean permits(Device d,Device neighbor) {
        if (!d.quantum()) return true;
        if (d.bridge==null) return d.chamber() && d.setting>0 && ItemStack.isEmpty(d.socket);
        return d.bridge==neighbor.bridge || !d.chamber() && !d.corner;
    }
}
