package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import java.util.Map;

/** A pack-supplied transport between two loaded cables. The owning mod
 * supplies its own hardware and authorization, opens this link on placement
 * or load, and closes it when that transport stops. The link cannot migrate
 * to a replacement block. Normal color, channel and power rules still apply. */
public final class CableLink implements AutoCloseable {
    private final Networks networks;
    private final World world;
    private final long a,b;
    private final Device first,second;
    private boolean closed,wired;
    /** These are the original block entities in the order supplied to connect. */
    public Device first() { return first; }
    public Device second() { return second; }

    public Device other(Device end) {
        if (end==first) return second;
        if (end==second) return first;
        throw new IllegalArgumentException("Not an endpoint of this cable link");
    }

    /** Whether this link actually carries a connection in the current topology.
     * A link may be open but inactive due to a switch or a colour mismatch. */
    public boolean connected() {
        if (!world.isInThread()) throw new IllegalStateException("Inspect links on the world thread");
        return wired && !closed && first.grid!=null && first.grid==second.grid && first.grid.current()
            && first.attached() && second.attached();
    }


    private CableLink(Networks networks,World world,long a,long b,Device first,Device second) {
        this.networks=networks;
        this.world=world;
        this.a=a;
        this.b=b;
        this.first=first;
        this.second=second;
    }

    /** Positions use Infinite API BlockPos packing. May be called before the
     * first grid update, once both cable block entities have loaded. */
    public static CableLink connect(World world,long from,long to) {
        if (!world.isInThread()) throw new IllegalStateException("Connect cables on the world thread");
        if (from==to) throw new IllegalArgumentException("A cable cannot connect to itself");
        if (Math.abs(BlockPos.x(from)-BlockPos.x(to))+Math.abs(BlockPos.y(from)-BlockPos.y(to))
            +Math.abs(BlockPos.z(from)-BlockPos.z(to))==1)
            throw new IllegalStateException("Adjacent cables already use their physical faces");
        var first=Device.at(world,BlockPos.x(from),BlockPos.y(from),BlockPos.z(from));
        var second=Device.at(world,BlockPos.x(to),BlockPos.y(to),BlockPos.z(to));
        if (first==null || second==null || !first.cable() || !second.cable())
            throw new IllegalArgumentException("Two loaded cable blocks required");
        var networks=Networks.local(world);
        for (var link:networks.links) if (link.first==first && link.second==second
                || link.first==second && link.second==first)
            throw new IllegalStateException("These cables are already linked");
        var link=new CableLink(networks,world,from,to,first,second);
        networks.links.add(link);
        link.invalidate();
        return link;
    }

    public boolean closed() { return closed; }

    boolean wire(Map<Long,Device> devices,Map<Device,List<Device>> edges) {
        wired=false;
        if (first!=devices.get(a) || second!=devices.get(b)) {
            closed=true;
            return false;
        }
        if (!first.closed && !second.closed && (first.setting==0 || second.setting==0 || first.setting==second.setting)) {
            wired=true;
            edges.get(first).add(second);
            edges.get(second).add(first);
        }
        return true;
    }

    private void invalidate() {
        Networks.changed(world,a);
        Networks.changed(world,b);
    }

    @Override public void close() {
        if (closed) return;
        if (!world.isInThread()) throw new IllegalStateException("Disconnect cables on the world thread");
        closed=true;
        networks.links.remove(this);
        invalidate();
    }
}
