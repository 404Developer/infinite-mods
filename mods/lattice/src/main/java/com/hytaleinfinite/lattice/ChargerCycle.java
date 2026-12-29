package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.concurrent.ThreadLocalRandom;

/** One recipe at a time. The socket is a reusable buffer, not a job timer. */
final class ChargerCycle {
    private final String key;
    private int pulses;
    private long ticks;
    private int percent;

    private ChargerCycle(String key) {
        this.key=key;
        // Same independent one-in-five chance per fully powered poll.
        // Drawing the wait up front gives the meter an actual finish line.
        do pulses++; while (ThreadLocalRandom.current().nextInt(5)!=0);
    }

    static void run(Device d,String key,int speedTicks) {
        if (d.chargeCycle==null || !d.chargeCycle.key.equals(key)) d.chargeCycle=new ChargerCycle(key);
        d.chargeCycle.ticks+=speedTicks;
    }

    boolean ready() {
        if (pulses>1) {
            pulses--;
            return false;
        }
        return true;
    }

    void update(Device d,long missing) {
        // Include every scheduled reservoir refill and finishing poll.
        // A faster polling interval shortens the remaining wait immediately.
        int left=pulses+(int)((Math.max(0,missing)+799)/800);
        int period=d.transferPeriod;
        long wait=Math.max(1,d.transferDelay);
        var clock=LatticeSettings.chargerPolling();
        for (int i=1;i<left;i++) {
            period=clock.adjust(period,true);
            wait+=period;
        }
        percent=Math.max(percent,Math.min(99,MachineMeters.fraction(ticks,ticks+wait)));
    }

    static int percent(Device d) {
        return d.chargeCycle==null || d.chargerInput!=d.bays().getItemStack((short)0) ? 0 : d.chargeCycle.percent;
    }

    // The running block state owns the continuous coil loop on each client.
    // Only the brief mechanical release needs a separate one-shot event.
    static void release(Device d) {
        var world=d.grid.world;
        long now=world.getTick();
        if (now<d.nextChargeClick) return;
        d.nextChargeClick=now+Math.max(1,Math.round(.23*world.getTps()));
        var name="SFX_Lattice_Charger_Release";
        int id=SoundEvent.getAssetMap().getIndexOrDefault(name,-1);
        if (id>=0) SoundUtil.playSoundEvent3d(id,SoundCategory.SFX,BlockPos.x(d.pos)+.5,BlockPos.y(d.pos)+.5,
            BlockPos.z(d.pos)+.5,1f,1f,world.getEntityStore().getStore());
    }
}
