package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;

/** Heat remaining in the current fuel, independent of the cards currently fitted. */
final class ChamberBurn {
    static final BuilderCodec<ChamberBurn> CODEC=BuilderCodec.builder(ChamberBurn.class,ChamberBurn::new)
        .append(new KeyedCodec<>("Heat",Codec.LONG),(b,v)->b.heat=Math.max(0,v),b->b.heat).add()
        .append(new KeyedCodec<>("FuelHeat",Codec.LONG),(b,v)->b.fullHeat=Math.max(0,v),b->b.fullHeat).add()
        .append(new KeyedCodec<>("Rate",Codec.INTEGER),(b,v)->b.rate=Math.max(0,v),b->b.rate).add()
        .append(new KeyedCodec<>("Period",Codec.INTEGER),(b,v)->b.period=Math.max(0,v),b->b.period).add()
        .append(new KeyedCodec<>("Elapsed",Codec.INTEGER),(b,v)->b.elapsed=Math.max(0,v),b->b.elapsed).add()
        .append(new KeyedCodec<>("Fraction",Codec.INTEGER),(b,v)->b.fraction=Math.clamp(v,0,999),b->b.fraction).add()
        .build();

    // Thirty units per milli-E divide exactly by 1, 1.5, 2 and 2.5. A card
    // change alters future consumption, never the heat already spent.
    private long heat,fullHeat;
    private int rate, fraction, period, elapsed;
    private int output;
    private long nextBurnSound;
    private void rumble(Device d) {
        var world=d.grid.world;
        if (world.getTick()<nextBurnSound) return;
        nextBurnSound=world.getTick()+Math.max(1,Math.round(.60*world.getTps()));
        int id=SoundEvent.getAssetMap()
            .getIndexOrDefault("SFX_Lattice_Chamber_Burn",-1);
        if (id<0) return;
        SoundUtil.playSoundEvent3d(id,SoundCategory.SFX,BlockPos.x(d.pos)+.5,BlockPos.y(d.pos)+.5,
            BlockPos.z(d.pos)+.5,1f,1f,world.getEntityStore().getStore());
    }

    ChamberBurn copy() {
        var b=new ChamberBurn();
        b.heat=heat;
        b.fullHeat=fullHeat;
        b.rate=rate;
        b.fraction=fraction;
        b.output=output;
        b.period=period;
        b.elapsed=elapsed;
        return b;
    }

    private static int cost(Device d) { return 60000/(2+d.upgrades("Energy")); }
    long remaining(Device d) { return heat/cost(d); }
    int output() { return output; }

    static int fuelPercent(Device d) {
        var fire=d.burn;
        // Older saves have a balance but no starting value for this fuel.
        if (fire==null || fire.fullHeat==0 || d.fuelRemaining()==0) return 0;
        return Math.clamp((int)Math.ceil(100.0*fire.heat/fire.fullHeat),1,100);
    }

    static boolean blocked(Device d) {
        var stack=d.bays().getItemStack((short)0);
        return d.fuelRemaining()==0 && stack!=null && FluidContainers.LAVA.equals(stack.getItemId())
            && ContainerPort.of(d.result()).insert(FluidContainers.drain(stack),true)==0;
    }

    static String summary(Device d,EnergyDisplay energy) {
        int pct=fuelPercent(d);
        return (pct==0 ? "Fuel" : "Fuel "+pct+"%")+"   /   "+energy.stored(d.fuelRemaining());
    }

    static int current(Device d) { return d.fuelRemaining()==0 ? 0 : d.burnOutput(); }

    static String detail(Device d,EnergyDisplay energy,boolean blocked) {
        if (blocked) return "Collect empty canisters";
        return energy.output(5*current(d),ceiling(d)/200d)+"   /   "+(100+50*d.upgrades("Energy"))+"% yield";
    }

    static void generate(Device d) {
        if (d.burn==null) {
            if (d.progress==0 && d.bays().isEmpty()) return;
            d.burn=new ChamberBurn();
            // Older saves stored the already upgraded yield in steps of 100 E.
            d.burn.heat=(long)d.progress*100*cost(d);
            d.progress=0;
        }
        d.burn.prepare(d);
    }

    static int ceiling(Device d) { return 2000*LatticeSettings.maxRate()*(2+d.upgrades("Speed")); }

    // Canisters stack. Reserve space for the spent container before consuming
    // one so a full return tray pauses ignition without wasting the fuel.
    private static int ignite(Device d) {
        var bay=d.bays();
        var stack=bay.getItemStack((short)0);
        int fuel=Machines.fuelSteps(stack);
        if (fuel==0) return 0;
        if (!FluidContainers.LAVA.equals(stack.getItemId()))
            return bay.removeItemStackFromSlot((short)0,1).succeeded() ? fuel : 0;
        var empty=FluidContainers.drain(stack);
        var tray=ContainerPort.of(d.result());
        if (empty==null || tray.insert(empty,true)!=1) return 0;
        if (!bay.removeItemStackFromSlot((short)0,1).succeeded()) return 0;
        if (tray.insert(empty,false)==1) return fuel;
        // A synchronous slot listener can fill the tray during the removal.
        var refund=stack.withQuantity(1);
        if (ContainerPort.of(bay).insert(refund,false)!=1) {
            com.hytaleinfinite.api.item.DroppedItems.scatter(d.grid.world,
                BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),java.util.List.of(refund));
        }
        d.changed();
        return 0;
    }

    private void prepare(Device d) {
        int cost=cost(d);
        if (heat<cost) {
            int fuel=ignite(d);
            if (fuel==0) {
                if (rate!=0 || output!=0 || period!=0) {
                    rate=fraction=output=period=elapsed=0;
                    display(d,false);
                    d.changed();
                }
                return;
            }
            heat+=600L*fuel*LatticeSettings.perFuel();
            fullHeat=heat;
            if (rate==0) rate=4*LatticeSettings.perFuel();
            period=elapsed=0;
        }
        var clock=LatticeSettings.burnPolling();
        if (period==0) {
            period=clock.period(true);
            d.changed();
        }
        // A restored timer may have been saved with another server's limits.
        period=Math.clamp(period,clock.period(true),clock.period(false));
        elapsed=Math.clamp(elapsed,0,period-1);
        rate=Math.clamp(rate,4000*LatticeSettings.minRate(),ceiling(d));
        output=rate/1000;
        display(d,true);
        rumble(d);
    }

    // Ignition is checked before network demand. A warm generator continues
    // burning independently of its own grid's supply and channel state.
    static void tick(Device d,int ticks) {
        var fire=d.burn;
        if (fire==null || fire.period==0 || d.power==null || d.grid==null || !d.grid.attached()) return;
        while (ticks>0 && fire.period>0 && fire.heat>=cost(d)) {
            int step=Math.min(ticks,fire.period-fire.elapsed);
            fire.elapsed+=step;
            ticks-=step;
            if (fire.elapsed==fire.period) {
                if (!d.attached()) return;
                fire.generateBatch(d);
            }
        }
    }

    int period() { return period; }

    private void generateBatch(Device d) {
        int cost=cost(d);
        int min=4000*LatticeSettings.minRate();
        int max=ceiling(d);
        rate=Math.clamp(rate,min,max);
        // The save format and meter store a four-tick rate. Accumulate the
        // actual elapsed time in milli-E, including odd-length intervals.
        long offer=(long)rate*elapsed/4+fraction;
        fraction=(int)(offer%1000);
        long produced=Math.min(heat/cost,offer/1000);
        long used=d.power.offer(d,produced,false);
        heat-=produced*cost;

        // Overflow still spends fuel. The ramp covers its full range in
        // 100 game ticks under load, independent of the number of batches.
        boolean room=produced==0 ? d.power.offer(d,1,true)>0 : used==produced;
        long delta=(long)(max-min)*elapsed/100;
        rate=Math.clamp(rate+(room ? delta : -delta),min,max);
        output=rate/1000;
        var clock=LatticeSettings.burnPolling();
        period=rate==0 && !room ? clock.period(false) : clock.adjust(period,room);
        elapsed=0;
        d.changed();
    }

    static void display(Device d,boolean lit) {
        Blocks.setState(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),
            lit ? "Producing" : Blocks.DEFAULT_STATE);
    }
}
