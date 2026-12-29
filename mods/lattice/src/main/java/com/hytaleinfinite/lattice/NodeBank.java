package com.hytaleinfinite.lattice;

import java.util.List;

/** Each network node has a small serializable capacitor. Publish just one
 * numerical reserve per electrical network. Even a very large idle grid can
 * query the total without enumerating every cable or calling another world. */
final class NodeBank extends Power.Reserve {

    static final class Share extends Power.Reserve {
        private NodeBank bank;
        Share() { capacity=LatticeSettings.nodeCapacity(); }
        void load(int charge) { energy=Math.clamp(charge,0,LatticeSettings.nodeCapacity()); }
        int saved() { return (int)energy; }

        // A delayed payment may outlive the original network. Its refund goes
        // back to the same nodes and hence to their current electrical bank.
        @Override void settle(long n,boolean commit) {
            super.settle(n,commit);
            if (bank!=null) bank.settle(n,commit);
        }
    }

    private final Share[] shares;
    NodeBank(List<Device> members) {
        shares=new Share[members.size()];
        capacity=(long)shares.length*LatticeSettings.nodeCapacity();
        synchronized (Interworld.class) {
            for (int i=0;i<shares.length;i++) {
                var s=shares[i]=members.get(i).local;
                s.bank=this;
                energy+=s.energy;
                held+=s.held;
                dirty|=s.dirty;
            }
        }
    }

    boolean matches(List<Device> members) {
        if (shares.length!=members.size()) return false;
        for (int i=0;i<shares.length;i++) {
            if (shares[i]!=members.get(i).local || shares[i].bank!=this) return false;
        }
        return true;
    }

    @Override long deposit(long amount,boolean simulate,boolean remote) {
        long moved=super.deposit(amount,simulate,true);
        if (!simulate && moved>0) balance();
        return moved;
    }

    @Override long take(long cost,Power.Ticket ticket,boolean remote) {
        long amount=Math.min(cost,energy);
        if (amount<=0) return 0;
        if (ticket==null) spent+=amount;
        else {
            long left=amount;
            for (var s:shares) {
                left-=s.take(left,ticket,true);
                if (left==0) break;
            }
            held+=amount;
        }
        energy-=amount;
        dirty=true;
        balance();
        return amount;
    }

    private void balance() {
        long left=energy,room=capacity-held;
        for (var s:shares) {
            long free=s.capacity-s.held;
            long assigned=room==0 ? 0 : (left*free+room-1)/room;
            room-=free;
            left-=assigned;
            if (s.energy!=assigned) {
                s.energy=assigned;
                s.dirty=true;
            }
        }
    }

    // The device list belongs to the local grid. Never publish it to a peer.
    void persist(List<Device> members) {
        if (!refresh()) return;
        for (var d:members) if (d.local.refresh()) d.persist();
    }
}
