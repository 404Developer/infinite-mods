package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.math.BigInteger;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

/** The Infinite energy socket is separate from the data connection. */
public final class Power implements Component<ChunkStore>, EnergyStorage, EnergyLookup.ControllerPorts {
    static final int ALL_FACES=(1<<Direction.ALL.length)-1;

    // Both open work trays are item-only faces. Network edges and
    // external power cables follow the same orientation as the model.
    static boolean directional(String kind) {
        return kind.equals("Charger") || kind.equals("Inscriber") || kind.equals("Growth_Accelerator");
    }

    static int sockets(String kind,World world,int x,int y,int z) {
        if (!directional(kind)) return ALL_FACES;
        return sockets(kind,Blocks.rotation(world,x,y,z));
    }

    static int sockets(String kind,RotationTuple rotation) {
        return switch (kind) {
            case "Charger", "Inscriber" -> ALL_FACES ^ (1<<Direction.SOUTH.toWorld(rotation).ordinal());
            case "Growth_Accelerator" -> {
                var cap=Direction.UP.toWorld(rotation);
                yield (1<<cap.ordinal()) | (1<<cap.opposite().ordinal());
            }
            default -> ALL_FACES;
        };
    }

    @Override public boolean hasPort(World world,int x,int y,int z,Direction face) {
        var block=Blocks.withoutState(Blocks.type(world,x,y,z));
        if (block==null) return false;
        String id=block.getId();
        return id.startsWith("Lattice_") && (sockets(id.substring(8),world,x,y,z)&(1<<face.ordinal()))!=0;
    }

    /** Price of one discrete operation in E. Energy moved into a battery or
     * through an external socket is a transfer and keeps its face value. */
    public static long operatingCost(long base) {
        return LatticeSettings.usage().bill(base,0).amount();
    }

    static long craftingCost(long steps) {
        long each=operatingCost(20);
        return steps>Long.MAX_VALUE/each ? Long.MAX_VALUE : steps*each;
    }

    record Bill(long amount,int credit) {}
    record Usage(long micros) {
        private static final long ONE=1_000_000;
        static Usage of(double multiplier) {
            if (!Double.isFinite(multiplier)) throw new IllegalArgumentException("Invalid power usage");
            return new Usage(Math.round(Math.clamp(multiplier,0.01,1_000_000)*ONE));
        }
        double multiplier() { return (double)micros/ONE; }

        // Prepay the fractional E and carry the excess on a running grid. A
        // failed draw never advances the credit. Split before multiplication.
        Bill bill(long base,int prepaid) { return bill(base,prepaid,0); }

        Bill bill(long base,int prepaid,double fraction) {
            if (base<0 || !(fraction>=0 && fraction<1)) throw new IllegalArgumentException("Invalid operating cost");
            if (micros==ONE && fraction==0) return new Bill(base,prepaid);
            long tail=(base%ONE)*micros+Math.round(fraction*micros)-prepaid;
            long last=Math.ceilDiv(tail,ONE);
            long groups=base/ONE;
            if (groups>(Long.MAX_VALUE-last)/micros) return new Bill(Long.MAX_VALUE,0);
            return new Bill(groups*micros+last,(int)(last*ONE-tail));
        }
    }

    private static final int ONE=1_000_000;
    static final KeyedCodec<Integer> INCOMING=new KeyedCodec<>("LatticeInputMicros",Codec.INTEGER);
    static ComponentType<ChunkStore, Power> type;
    static final BuilderCodec<Power> CODEC = BuilderCodec.builder(Power.class, Power::new)
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (p,v) -> p.reserve.capacity = Math.max(1, v), p -> p.reserve.capacity).add()
        .append(new KeyedCodec<>("Charge", Codec.LONG), Power::set, Power::getAmount).add()
        .append(INCOMING,(p,v)->p.fraction=Math.clamp(v,0,ONE-1),p->p.fraction).add()
        .build();

    // A published supply contains only numbers. Never pass the component to a
    // different world. All multi-battery payments use the route lock, including
    // shared local supplies which might be reachable through another grid.
    static class Reserve {
        volatile long energy;
        volatile boolean creative;
        long held;
        long capacity=8000,received,spent;
        volatile boolean dirty;
        long available() { return energy; }

        // On-demand generation for an oversized internal bill passes straight
        // through a Creative Cell. Neither the socket nor its stored buffer grows.
        void generate(long amount,Ticket ticket) {
            if (ticket!=null) ticket.generated(this,amount);
            else {
                received+=amount;
                spent+=amount;
            }
        }
        boolean refresh() {
            if (!dirty) return false;
            synchronized (Interworld.class) { dirty=false; }
            return true;
        }
        long deposit(long amount,boolean simulate,boolean remote) {
            long n=Math.clamp(amount,0,capacity-held-energy);
            if (!simulate && n>0) {
                energy+=n;
                received+=n;
                if (remote) dirty=true;
            }
            return n;
        }
        void settle(long amount,boolean commit) {
            held-=amount;
            if (commit) spent+=amount;
            else energy+=amount;
            dirty=true;
        }
        long take(long cost,Ticket ticket,boolean remote) {
            long n=Math.min(cost,energy);
            if (n<=0) return 0;
            energy-=n;
            if (ticket!=null) {
                held+=n;
                ticket.paid.merge(this,n,Long::sum);
            } else spent+=n;
            if (remote) dirty=true;
            return n;
        }
    }

    /** Hold room for an exact refund even if the peer keeps charging while the
     * spatial transaction is in flight. Settling never needs a live route. */
    static final class Ticket {
        private final java.util.Map<Reserve,Long> paid=new java.util.LinkedHashMap<>();
        private java.util.Map<Reserve,Long> produced;
        private void generated(Reserve source,long amount) {
            if (produced==null) produced=new java.util.HashMap<>();
            produced.merge(source,amount,Long::sum);
        }
        void settle(boolean commit) { settle(0,commit); }

        boolean holds(Reserve reserve) { return paid.containsKey(reserve); }

        // Spatial rollback can restore a paying block as a fresh component.
        // Its snapshot was taken after payment. Move the hold there so that
        // the refund reaches the installed copy and only that copy.
        void restore(Reserve previous,Reserve current) {
            if (previous==null || current==null || previous==current) return;
            synchronized (Interworld.class) {
                Long held=paid.remove(previous);
                if (held==null) return;
                previous.settle(held,true);
                current.held+=held;
                paid.merge(current,held,Long::sum);
            }
        }

        // A native port may accept less than advertised. Spend in draw
        // order and return every unused E to the actual paying reserves.
        void spend(long cost) { settle(cost,false); }
        private void settle(long cost,boolean all) {
            synchronized (Interworld.class) {
                for (var entry:paid.entrySet()) {
                    long held=entry.getValue(), used=all ? held : Math.min(cost,held);
                    if (used>0) entry.getKey().settle(used,true);
                    if (held>used) entry.getKey().settle(held-used,false);
                    if (!all) cost-=used;
                }
                paid.clear();
                if (produced!=null) {
                    for (var entry:produced.entrySet()) {
                        if (!all && cost==0) break;
                        long n=all ? entry.getValue() : Math.min(cost,entry.getValue());
                        entry.getKey().generate(n,null);
                        if (!all) cost-=n;
                    }
                    produced=null;
                }
            }
        }
    }

    /** Energy and cumulative traffic across the currently attached sources.
     * Rewiring changes the set of counters. A refunded hold is never a spend. */
    public record Reading(long stored,long capacity,long received,long spent) {}

    // Count only energy crossing the shared supply boundary. Moving surplus into
    // a cell is internal, and a refunded reservation never enters the spend total.
    static Reading read(java.util.Collection<Reserve> sources) {
        long stored=0,cap=0,in=0,out=0;
        synchronized (Interworld.class) {
            for (var s:sources) {
                stored+=s.energy;
                cap+=s.capacity;
                in+=s.received;
                out+=s.spent;
            }
        }
        return new Reading(stored,cap,in,out);
    }

    final Reserve reserve=new Reserve();
    Device inlet; // Bound to the current Controller or Acceptor by Grid, never serialized.

    // Paid parts of a single E stay with this socket through unloads, moves and placement.
    private volatile int fraction;
    static int fraction(ItemStack stack) {
        Integer v=stack.getFromMetadataOrNull(INCOMING);
        return v==null ? 0 : Math.clamp(v,0,ONE-1);
    }
    int fraction() { return fraction; }
    void restore(ItemStack item,long whole) {
        set(whole);
        fraction=fraction(item);
    }
    static ItemStack balance(ItemStack stack,int fraction) {
        return stack.withMetadata(INCOMING,fraction==0 ? null : Integer.valueOf(fraction));
    }

    void set(long value) {
        synchronized (Interworld.class) {
            reserve.energy=Math.clamp(value,0,reserve.capacity-reserve.held);
            fraction=0;
        }
    }

    @Override public long getAmount() { return reserve.available(); }
    @Override public long getCapacity() { return reserve.capacity; }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }
    // A physical pack socket offers two FE per incoming pack E. The
    // default conversion therefore preserves the pack's ordinary 1:1 flow.
    @Override public long insert(long amount, boolean simulate) {
        return convert(amount,2*LatticeSettings.forgeMicros(),simulate);
    }

    /** For integrations supplying FE directly. Returns the accepted FE. */
    public long insertForgeEnergy(long amount,boolean simulate) {
        return convert(amount,LatticeSettings.forgeMicros(),simulate);
    }

    private long convert(long amount,long rate,boolean simulate) {
        if (rate==ONE) return amount<=0 ? 0 : insertInternal(amount,simulate);
        return convert(amount,rate,simulate,this::insertInternal,()->fraction,value->{
            fraction=value;
            reserve.dirty=true;
        });
    }

    @FunctionalInterface interface Receiver { long accept(long amount,boolean simulate); }
    static long convert(long amount,long rate,boolean simulate,Receiver receiver,
                        java.util.function.IntSupplier remainder,java.util.function.IntConsumer save) {
        if (amount<=0) return 0;
        if (rate==ONE) return receiver.accept(amount,simulate);
        synchronized (Interworld.class) {
            int fraction=remainder.getAsInt();
            // Quote the room and settle the same offer under the supply lock.
            // Include previously paid fractions, even on a one-unit offer.
            long room=receiver.accept(Long.MAX_VALUE,true);
            if (room<=0) return 0;
            long accepted,whole;
            int carry;
            if (room<=Long.MAX_VALUE/ONE) {
                accepted=Math.min(amount,(room*ONE-fraction)/rate);
                long paid=accepted*rate+fraction;
                whole=paid/ONE;
                carry=(int)(paid%ONE);
            } else {
                var scale=BigInteger.valueOf(ONE);
                var cost=BigInteger.valueOf(rate);
                var credit=BigInteger.valueOf(fraction);
                accepted=BigInteger.valueOf(room).multiply(scale).subtract(credit).divide(cost)
                    .min(BigInteger.valueOf(amount)).longValueExact();
                var paid=BigInteger.valueOf(accepted).multiply(cost).add(credit).divideAndRemainder(scale);
                whole=paid[0].longValueExact();
                carry=paid[1].intValueExact();
            }
            if (!simulate && accepted>0) {
                if (whole>0 && receiver.accept(whole,false)!=whole) throw new IllegalStateException("Power inlet changed during delivery");
                save.accept(carry);
            }
            return accepted;
        }
    }

    long insertInternal(long amount,boolean simulate) {
        return offer(inlet,amount,simulate);
    }

    // A generator can supply the whole grid even when its own battery is
    // full. Only Controllers and Acceptors also route external socket input.
    long offer(Device source,long amount,boolean simulate) {
        long local;
        synchronized (Interworld.class) {
            // External callers can fill an idle machine while its grid covers
            // operation. Persist that charge even if no local power was spent.
            local=reserve.deposit(amount,simulate,true);
        }
        if (amount<=local || source==null || source.power!=this) return local;
        var grid=source.grid;
        if (grid==null || !grid.world.isInThread() || !grid.attached() || !source.attached()) return local;
        return local+grid.deposit(amount-local,simulate,this);
    }

    /** World-thread network access for integrated devices. Physical sockets
     * still only take input. Resolve again after each topology change. */
    record Network(Device endpoint) implements EnergyStorage {
        private Grid service() {
            var grid=endpoint.grid;
            return grid!=null && grid.current() && endpoint.attached() ? grid : null;
        }
        @Override public boolean canInsert() { return service()!=null; }
        @Override public boolean canExtract() { return service()!=null; }
        @Override public long getAmount() {
            var grid=service();
            return grid==null ? 0 : grid.energy();
        }
        @Override public long getCapacity() {
            var grid=service();
            return grid==null ? 0 : read(grid.measuredSupply()).capacity();
        }
        @Override public long insert(long amount,boolean simulate) {
            var grid=service();
            return grid==null || amount<=0 ? 0 : grid.deposit(amount,simulate);
        }
        @Override public long extract(long amount,boolean simulate) {
            var grid=service();
            return grid==null || amount<=0 ? 0 : grid.draw(amount,simulate,true,null);
        }
    }

    static long move(Power from,Power to) {
        synchronized (Interworld.class) {
            long n=to.reserve.deposit(from.reserve.energy,false,false);
            from.reserve.energy-=n;
            to.reserve.received-=n;
            return n;
        }
    }

    @Override public Power clone() {
        Power copy=new Power();
        copy.reserve.capacity=reserve.capacity;
        copy.reserve.energy=getAmount();
        copy.fraction=fraction;
        return copy;
    }
}
