package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PowerWatch;
import com.hytaleinfinite.lattice.EnergyOrder;
import com.hytaleinfinite.lattice.EnergyBuffer;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.lattice.PowerWatch.Kind.*;

/** The two fibres have no passive draw, so every threshold crossing is attributable. */
record LatticePowerWatchTests(SelfTest test,World world,int x,int y,int z) {
    private Device node(int dx) { return Device.at(world,x+dx,y,z); }
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice power watch • "+label); }
    private void place(int dx) { test.place(x+dx,y,z,"Lattice_Power_Fibre",UP); }

    void run(boolean resume) {
        if (resume) return;
        place(0);
        test.when(()->node(0)!=null && node(0).networkEnergy().getCapacity()==25,75,this::observe);
    }

    private void scale() {
        test.place(x,y,z,"Lattice_Energy_Cell",UP);
        place(1);
        test.when(()->node(0)!=null && node(1)!=null && node(1).networkEnergy().getCapacity()>=1000,75,()->{
            var a=node(0);
            var b=node(1);
            var bank=a.networkEnergy();
            var view=a.network();
            long capacity=bank.getCapacity();
            bank.extract(Long.MAX_VALUE,false);
            check(bank.insert(100,false)==100 && view.draw(.0000001,false)==0 && view.power().stored()==100
                && view.draw(10,false)==10 && bank.getAmount()==90,
                "sub-micro request leaves a 100 E source registered for the next ten");
            bank.extract(Long.MAX_VALUE,false);
            bank.insert(capacity-1000,false);
            var payment=new EnergyOrder();
            check(payment.offer(a,500)==500 && bank.insert(800,false)==800 && payment.commit((n,pay)->pay.applyAsLong(n)).unused()==300
                && bank.getAmount()==capacity,"500 E offer clipped to 200 after a concurrent 800 E deposit");
            bank.extract(1000,false);
            payment=new EnergyOrder();
            check(payment.offer(a,500)==500 && payment.commit((n,pay)->pay.applyAsLong(n)).delivered()==500
                && bank.getAmount()==capacity-500,"fresh 500 E offer after clipping");
            bank.extract(140,false);
            payment=new EnergyOrder();
            check(payment.offer(a,512)==512 && payment.offer(b,512)==512
                && payment.commit((n,pay)->pay.applyAsLong(n)).delivered()==640 && bank.getAmount()==capacity,
                "independent 512 E offers share 640 E of space");
            bank.extract(640,false);
            payment=new EnergyOrder();
            check(payment.offer(b,512)==512 && payment.commit((n,pay)->pay.applyAsLong(n)).delivered()==512
                && bank.getAmount()==capacity-128,"second endpoint can send another 512 E");
            bank.extract(22,false);
            payment=new EnergyOrder();
            check(payment.offer(a,100)==100 && payment.offer(a,100)==50 && payment.offer(a,100)==0
                && payment.commit((n,pay)->pay.applyAsLong(n)).delivered()==150 && bank.getAmount()==capacity,
                "single endpoint quotes 100 then 50 then zero");
            bank.extract(500,false);
            try (var aborted=new EnergyOrder()) { check(aborted.offer(a,300)==300,"abort 300 E before delivery"); }
            payment=new EnergyOrder();
            check(bank.getAmount()==capacity-500 && payment.offer(a,500)==500
                && payment.commit((n,pay)->pay.applyAsLong(n)).delivered()==500 && bank.getAmount()==capacity,
                "all 500 E still accepted after abort");
        });
    }

    private void deliveries() {
        var a=node(0);
        var b=node(1);
        var bank=a.networkEnergy();
        bank.extract(Long.MAX_VALUE,false);
        var attempted=new EnergyOrder();
        check(attempted.offer(a,0.999)==0 && attempted.offer(a,Double.NaN)==0 && attempted.offer(a,-5)==0
            && attempted.offer(a,30.9)==30 && attempted.offer(a,30)==20 && attempted.offer(a,1)==0
            && attempted.pending()==50 && bank.getAmount()==0,"repeated offers respect remaining whole-unit demand");
        attempted.close();
        check(attempted.pending()==0 && bank.getAmount()==0,"abort leaves no credit");
        var order=new EnergyOrder();
        check(order.offer(a,40)==40 && order.offer(b,40)==40 && bank.getAmount()==0,"two independent offers share a sink");
        long[] generator={100};
        var paid=order.commit((demand,deposit)->{
            long used=deposit.applyAsLong(Math.min(generator[0],demand));
            generator[0]-=used;
            return used;
        });
        check(paid.delivered()==50 && paid.unused()==30 && paid.accepted().get(a)==40 && paid.accepted().get(b)==10
            && bank.getAmount()==50 && generator[0]==50,"one payment for each accepted unit, no excess debit");
        bank.extract(50,false);
        var retry=new EnergyOrder();
        retry.offer(b,35);
        bank.insert(41,false);
        var limited=retry.commit((n,deposit)->deposit.applyAsLong(n));
        check(limited.delivered()==9 && limited.unused()==26 && bank.getAmount()==50,
            "a racing deposit reduces acceptance at commit");
        bank.extract(50,false);
        var next=new EnergyOrder();
        var late=new java.util.function.LongUnaryOperator[1];
        check(next.offer(b,40)==40 && next.commit((n,deposit)->{
            late[0]=deposit;
            return deposit.applyAsLong(21);
        }).delivered()==21 && late[0].applyAsLong(3)==0 && bank.getAmount()==21,
            "fresh order after a short commit and expired callback");
        bank.extract(50,false);
    }

    private void fractions() {
        var events=new ArrayList<PowerWatch.Kind>();
        var cell=new EnergyBuffer(0,100,events::add);
        check(events.isEmpty() && cell.balance()==0 && cell.remaining()==100,"fractional buffer starts silently");
        check(cell.deposit(-100,false)==0 && cell.deposit(-100,true)==0
            && cell.deposit(.0000005,false)==0 && cell.deposit(.0000005,true)==0
            && cell.deposit(Double.NaN,false)==0 && cell.balance()==0 && events.isEmpty(),
            "negative and sub-micro deposits ignored");
        check(cell.deposit(.0000025,false)>0 && cell.balance()>0 && cell.withdraw(.000002,false)>0
            && cell.balance()==0,"residual half micro unit removed");
        events.clear();
        cell=new EnergyBuffer(0,100,events::add);
        check(cell.deposit(100,true)==100 && cell.balance()==0 && events.isEmpty(),"whole preview stays silent");
        check(cell.deposit(1,false)==1 && events.isEmpty(),"first delivery requires no supply alert");
        cell.restore(0);
        check(events.isEmpty() && cell.deposit(1,false)==1 && events.equals(List.of(SUPPLY)),
            "renewed supply after depletion");
        events.clear();
        cell=new EnergyBuffer(0,100,events::add);
        check(cell.deposit(100,false)==100 && cell.withdraw(.2,true)==.2 && cell.balance()==100
            && cell.withdraw(.0000005,true)==0 && cell.withdraw(.0000005,false)==0 && events.isEmpty(),
            "fractional simulated draw and sub-micro withdrawal leave full buffer");
        check(cell.withdraw(.2,false)==.2 && events.equals(List.of(RECEIVE)) && cell.balance()==99.8,
            "two tenths of room reopen receiving");
        events.clear();
        cell=new EnergyBuffer(0,100,events::add);
        cell.deposit(100,false);
        cell.resize(101);
        check(events.equals(List.of(RECEIVE)) && cell.capacity()==101 && cell.remaining()==1,
            "capacity increase opens receiving");
        events.clear();
        cell=new EnergyBuffer(0,100,events::add);
        cell.restore(100);
        for (int i=0;i<100;i++) cell.withdraw(1,false);
        check(cell.withdraw(1,false)==0 && events.equals(List.of(RECEIVE)),"one receive alert over one hundred draws");
        cell.restore(100);
        cell.restore(0);
        events.clear();
        for (int i=0;i<100;i++) cell.deposit(1,false);
        check(cell.deposit(1,false)==0 && events.equals(List.of(SUPPLY)),"one supply alert over one hundred deposits");
        var source=new EnergyBuffer(0,10,events::add);
        for (int i=0;i<17;i++) source.deposit(.1,false);
        var network=node(0).networkEnergy();
        var order=new EnergyOrder();
        check(source.balance()==1.7 && source.getAmount()==1 && source.insert(10,true)==8
            && source.extract(10,true)==1 && order.offer(node(0),10)==10,
            "seventeen tenths expose just one whole E");
        var bill=order.commit((request,deposit)->source.extract(deposit.applyAsLong(source.extract(request,true)),false));
        check(bill.delivered()==1 && source.balance()==.7 && network.getAmount()==1,
            "whole payment through a live network leaves seven tenths");
        var moved=source.receive(5,(request,deposit)->network.extract(deposit.applyAsLong(network.extract(request,true)),false));
        check(moved==1 && source.balance()==1.7 && network.getAmount()==0,
            "reciprocal socket puts the whole unit back once");
    }

    private void observe() {
        if (!check(node(0)!=null && node(0).networkEnergy().getCapacity()==25,"one passive fibre")) return;
        var energy=node(0).networkEnergy();
        var events=new ArrayList<PowerWatch.Event>();
        var watch=node(0).watchPower(4,3,events::add);
        var closed=node(0).watchPower(1,1,e->check(false,"closed watch notified"));
        closed.close();
        check(events.isEmpty() && closed.closed() && energy.insert(100,true)==25 && energy.getAmount()==0,
            "subscribe and preview without notifications");
        test.later(3,()->{
            check(events.isEmpty() && energy.insert(25,false)==25 && energy.extract(25,true)==25
                && energy.getAmount()==25,"initial fill and simulated drain");
            test.later(3,()->{
                check(events.isEmpty() && energy.extract(2,false)==2,"two free units below the room threshold");
                for (int i=0;i<6;i++) energy.extract(1,false);
                test.later(3,()->{
                    check(events.equals(List.of(new PowerWatch.Event(RECEIVE,22,3))),
                        "one receive notification across repeated draws "+events);
                    energy.extract(17,false);
                    check(energy.insert(4,true)==4 && energy.insert(3,false)==3 && energy.getAmount()==3,
                        "preview crosses supply threshold without committing");
                    test.later(3,()->{
                        check(events.size()==1,"no event until four units are available");
                        for (int i=0;i<22;i++) energy.insert(1,false);
                        test.later(3,()->{
                            check(events.size()==2 && events.get(1).equals(new PowerWatch.Event(SUPPLY,4,21))
                                && energy.getAmount()==25,"one supply notification across 22 deposits "+events);
                            place(1);
                            test.when(()->events.size()>=3,70,()->{
                                check(events.size()==3 && events.get(2).equals(new PowerWatch.Event(RECEIVE,25,25))
                                    && energy.getCapacity()==50,"added capacity wakes the receiver "+events);
                                watch.close();
                                deliveries();
                                fractions();
                                var stale=new EnergyOrder();
                                stale.offer(node(1),10);
                                var gone=node(1).watchPower(1,1,events::add);
                                test.place(x+1,y,z,"air",UP);
                                check(stale.commit((n,deposit)->deposit.applyAsLong(n)).delivered()==0,
                                    "removed socket cannot redirect a pending delivery");
                                test.when(gone::closed,70,()->{
                                    check(watch.closed() && gone.closed() && events.size()==3,
                                        "detaching the endpoint releases the remaining listener");
                                    test.place(x,y,z,"air",UP);
                                    test.later(4,this::scale);
                                });
                            });
                        });
                    });
                });
            });
        });
    }
}
