package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

/** Input from pack generators and power lines on a free face. The grid's
 * existing capacitors and cells hold the charge. There is no cable-sized
 * copy of the grid balance. Dedicated sockets and tunnel faces take priority. */
record GridInlet(Device d,Direction side) implements EnergyStorage {
    static EnergyStorage find(World world,int x,int y,int z,Direction side) {
        var d=Device.at(world,x,y,z);
        return d!=null && open(d,side) ? new GridInlet(d,side) : null;
    }

    static boolean open(Device d,Direction side) {
        if (d.standalone() || d.closed || d.power!=null || d.tunnel() || d.lab()) return false;
        // A refit retires the old face immediately. Do not publish an
        // ordinary inlet in its place until the next wiring pass has adopted
        // the new fittings. This also fences handles held by an adjacent pipe.
        int fittings=d.cable() ? d.fittings() : 0;
        if (fittings!=d.mounted) return false;
        // An installed Acceptor or power tunnel is deliberate routing. Only
        // TunnelPorts may publish that host, on the fitted face(s) alone.
        if (d.parts!=null) for (var part:d.parts)
            if (part!=null && (part.power!=null || part.medium().equals("Power_Tunnel"))) return false;
        if (side==null) return true;
        if (!d.connects(side) || d.isolatedSide()==side) return false;
        if (!d.cable()) return true;
        if ((fittings&(1<<side.ordinal()))==0) return true;
        var part=d.part(side);
        return part!=null && part.fibre();
    }

    // Do not create a data edge to an electrical cable. The pack is still
    // responsible for the power transfer and its per-side permissions.
    static boolean wired(World w,int x,int y,int z,Device d,Direction side) {
        int i=x+side.dx, j=y+side.dy, k=z+side.dz;
        if (j<0 || j>=com.hypixel.hytale.math.util.ChunkUtil.HEIGHT) return false;
        var block=Blocks.type(w,i,j,k);
        if (block==null || Blocks.isClear(block) || !open(d,side)) return false;
        var mode=BlockSides.energy(w,x,y,z,side);
        if (mode==SideMode.OFF || mode==SideMode.EXPORT) return false;
        var back=side.opposite();
        if (EnergyCable.of(block)!=null) return EnergyLookup.connects(w,i,j,k,back);
        var source=EnergyLookup.find(w,i,j,k,back);
        return source!=null && source.canExtract();
    }

    private Grid grid() {
        var g=d.grid;
        return g!=null && g.world.isInThread() && g.current() && d.attached() && open(d,side) ? g : null;
    }

    @Override public boolean canInsert() { return grid()!=null; }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount,boolean simulate) { return 0; }
    @Override public long getAmount() {
        var g=grid();
        return g==null ? 0 : g.energy();
    }
    @Override public long getCapacity() {
        var g=grid();
        return g==null ? 0 : Power.read(g.measuredSupply()).capacity();
    }
    @Override public long insert(long amount,boolean simulate) {
        var g=grid();
        if (g==null || amount<=0) return 0;
        return Power.convert(amount,2*LatticeSettings.forgeMicros(),simulate,g::deposit,()->d.feedMicros,
            n->{d.feedMicros=n;d.persist();});
    }
}
