package com.hytaleinfinite.selftest;

import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.signals.LeverInteraction;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.FlowTrials.site;

/** Eight paid strokes with one partial receiver, a denied conduit and a persisted stop signal. */
final class PumpCycle {
    private static final long SOURCE=site(6,17), MOTOR=offset(SOURCE,UP), STOP=offset(MOTOR,SOUTH),
        PIPE=offset(MOTOR,EAST), SINK=offset(PIPE,EAST), OTHER=site(10,17);
    private final FlowTrials t;
    private MachinePermissions.Registration claim;

    PumpCycle(FlowTrials trials) { t=trials; }
    private void lever() {
        t.test(LeverInteraction.use(t.world,x(STOP),y(STOP),z(STOP)),"Switch pump stop lever");
    }
    private EnergyStorage power() {
        return EnergyLookup.find(t.world,x(MOTOR),y(MOTOR),z(MOTOR),UP);
    }
    private void pay(int n) {
        for(;n>0;n-=1000) t.test(power().insert(Math.min(n,1000),false)==Math.min(n,1000),"Charge motor");
    }
    private void read(int energy,int motor,int sink,int spare) {
        long actual=power().getAmount();
        int m=t.tank(MOTOR).amount(), s=t.tank(SINK).amount(), o=t.tank(OTHER).amount();
        t.test(actual==energy && motor==m && sink==s && spare==o
            && "Water".equals(t.tank(SINK).fluid()) && (m==0 || "Water".equals(t.tank(MOTOR).fluid()))
            && (o==0 || "Water".equals(t.tank(OTHER).fluid())), "Pump balance / "+actual+" E / "+m+" + "+s+" + "+o+" mB");
    }

    void play(int step) {
        switch(step) {
            case 3 -> {
                for(var side:java.util.List.of(DOWN,NORTH,EAST,SOUTH,WEST)) t.place(offset(SOURCE,side),"Rock_Stone");
                t.place(MOTOR,"Circuitry_Fluid_Pump");
                t.place(STOP,"Signals_Lever");
                t.place(PIPE,"Circuitry_Fluid_Pipe");
                t.put(SINK,"Stowage_Field_Cistern");
                t.put(OTHER,"Stowage_Field_Cistern");
                t.test(Fluids.set(t.world,x(SOURCE),y(SOURCE),z(SOURCE),"Water_Source",1)
                    && t.tank(SINK).insert("Water",6017,false)==6017,"Partial receiver and enclosed water source");
            }
            case 20 -> { lever(); t.pull(MOTOR,true); }
            case 45 -> {
                t.test(SignalInputs.level(t.world,x(MOTOR),y(MOTOR),z(MOTOR))==15,"Stop before charging");
                pay(2683);
            }
            case 72 -> {
                read(2683,0,6017,0);
                claim=MachinePermissions.register(c->c.world()==t.world && c.x()==x(PIPE) && c.y()==y(PIPE)
                    && c.z()==z(PIPE) && c.builder()==null ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                lever();
            }
            case 170 -> {
                read(123,5000,6017,0);
                claim.close();
            }
            case 255 -> { read(123,3017,8000,0); lever(); }
            case 286 -> pay(1536);
            case 795 -> stopped();
        }
    }

    void stopped() {
        int level=SignalInputs.level(t.world,x(MOTOR),y(MOTOR),z(MOTOR));
        t.test(level==15, "Lever holds the motor off / "+level);
        read(1659,3017,8000,0);
    }

    void verify() {
        stopped();
        t.test(FluidLookup.move(t.tank(SINK),t.tank(OTHER),3317)==3317,"Create measured demand on restart");
        lever();
    }

    void resumed() {
        read(2683+1536-8*512,6017+8*1000-8000-3317,8000,3317);
    }
}
