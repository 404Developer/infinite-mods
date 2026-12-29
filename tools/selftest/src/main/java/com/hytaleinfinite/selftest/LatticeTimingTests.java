package com.hytaleinfinite.selftest;

import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.GridTask;
import com.hytaleinfinite.lattice.GridTask.Rate;
import java.util.ArrayList;
import java.util.List;

/** Use the real world scheduler, sharing one Interface between independent consumers. */
record LatticeTimingTests(SelfTest test,Device node) {
    private boolean check(boolean ok,String name) { return test.expect(ok,"Lattice timing • "+name); }

    private void cadence(Rate rate,List<Long> expected) {
        var calls=new ArrayList<Long>();
        var task=node.schedule(1,10,false,(device,elapsed)->{
            calls.add(elapsed);
            return rate;
        });
        test.later(51,()->{
            var state=task.status();
            task.close();
            boolean rest=rate==Rate.SLEEP;
            check(calls.size()>=expected.size() && calls.subList(0,expected.size()).equals(expected)
                && (!rest || calls.size()==1 && state.interval()==10)
                && state.sleeping()==rest && state.queued()!=rest && task.status().closed(),
                rate+" "+calls.stream().limit(5).toList());
        });
    }

    void run(int pause) {
        cadence(Rate.SLEEP,List.of(5L));
        cadence(Rate.IDLE,List.of(5L,10L,10L,10L,10L));
        cadence(Rate.SLOWER,List.of(5L,6L,7L,8L,9L));
        cadence(Rate.SAME,List.of(5L,5L,5L,5L,5L));
        cadence(Rate.FASTER,List.of(5L,3L,1L,1L,1L));
        cadence(Rate.URGENT,List.of(5L,1L,1L,1L,1L));

        var reentrant=new GridTask[1];
        var blocked=new ArrayList<Long>();
        var neighbor=new ArrayList<Long>();
        reentrant[0]=node.schedule(1,10,false,(device,elapsed)->{
            var current=reentrant[0];
            if (current.status().running() && !current.sleep() && !current.wake() && !current.alert()) blocked.add(elapsed);
            return Rate.IDLE;
        });
        var peer=node.schedule(6,6,false,(device,elapsed)->{ neighbor.add(elapsed); return Rate.SAME; });
        check(!peer.wake() && !peer.status().sleeping(),"awake device refuses a second wake");
        var alerts=new ArrayList<Long>();
        var pulse=node.schedule(10,10,true,(device,elapsed)->{ alerts.add(elapsed); return Rate.SAME; });
        check(pulse.status().sleeping() && !pulse.status().queued() && pulse.status().interval()==10,
            "sleeping pulse has no deadline at interval ten");
        var two=new ArrayList<Long>();
        var steady=node.schedule(2,2,false,(device,elapsed)->{two.add(elapsed);return Rate.SAME;});
        var early=node.schedule(1,1,false,(device,elapsed)->{
            long due=steady.status().due();
            check(!steady.wake() && steady.status().due()==due && two.isEmpty(),"wake on tick one cannot defer tick two");
            return Rate.SLEEP;
        });
        var verify=node.schedule(3,3,false,(device,elapsed)->{
            check(two.equals(List.of(2L)) && steady.status().queued(),"active two-tick task retains cadence");
            steady.close();
            return Rate.SLEEP;
        });
        var initial=new ArrayList<Long>();
        var sleeper=node.schedule(1,1,true,(device,elapsed)->{ initial.add(elapsed); return Rate.SAME; });
        var periodic=new ArrayList<Long>();
        var once=node.schedule(1,1,false,(device,elapsed)->{ periodic.add(elapsed); return Rate.SLEEP; });
        var suspended=new ArrayList<Long>();
        var external=node.schedule(5,5,false,(device,elapsed)->{ suspended.add(elapsed); return Rate.SAME; });
        var canceled=new GridTask[1];
        int[] runs={0};
        canceled[0]=node.schedule(1,100,2,false,(device,elapsed)->{
            runs[0]++;
            canceled[0].close();
            return Rate.URGENT;
        });
        // Other queued work controls these deadlines. SelfTest's callback order is immaterial.
        var stop=node.schedule(7,7,false,(device,elapsed)->{
            external.sleep();
            return Rate.SLEEP;
        });
        var first=node.schedule(10,10,false,(device,elapsed)->{
            check(alerts.isEmpty() && pulse.status().sleeping() && !pulse.status().queued(),
                "pulse remains dormant through tick ten");
            pulse.alert();
            check(pulse.status().queued() && !pulse.status().sleeping(),"alert changes sleep to queued");
            return Rate.SLEEP;
        });
        var second=node.schedule(21,21,false,(device,elapsed)->{
            pulse.alert();
            return Rate.SLEEP;
        });
        var resume=node.schedule(pause,pause,false,(device,elapsed)->{
            check(initial.isEmpty() && sleeper.status().sleeping() && periodic.equals(List.of(1L))
                && once.status().sleeping(),"both sleepers idle until tick "+pause);
            sleeper.wake();
            once.wake();
            return Rate.SLEEP;
        });
        test.later(29,()->{
            check(blocked.equals(List.of(5L,10L,10L)) && neighbor.equals(List.of(6L,6L,6L,6L)),
                "self-rescheduling blocked without starving peer "+blocked+" "+neighbor);
            check(alerts.equals(List.of(11L,10L,1L)),"alert wakes and expedites "+alerts);
            check(suspended.equals(List.of(5L)) && external.status().sleeping(),"external sleep");
            check(runs[0]==1 && canceled[0].status().closed(),"self-cancellation is final");
            for (var task:List.of(peer,reentrant[0],first,second,pulse,external,stop,early,verify)) task.close();
        });
        test.later(pause+9,()->{
            check(initial.size()>=5 && initial.subList(0,5).equals(List.of(pause+1L,1L,1L,1L,1L)),
                "initial sleep includes "+pause+" elapsed ticks "+initial.stream().limit(5).toList());
            check(periodic.equals(List.of(1L,(long)pause)) && once.status().sleeping(),
                "handler sleep includes elapsed ticks "+periodic);
            for (var task:List.of(sleeper,once,resume)) task.close();
        });
    }
}
