package com.hytaleinfinite.lattice;

import com.hytaleinfinite.api.energy.EnergyStorage;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.function.Consumer;

/** A world-thread buffer for integrations whose machines generate or consume
 * fractional E. Whole-unit sockets can use it directly. Amounts below one
 * millionth of an E cannot start a transfer. Store the buffer on the machine
 * and persist its balance alongside the rest of that machine's settings. */
public final class EnergyBuffer implements EnergyStorage {
    private static final BigDecimal MIN=BigDecimal.valueOf(1,6);
    private static final BigDecimal MAX=BigDecimal.valueOf(Long.MAX_VALUE/10_000);
    private final BigDecimal supplyAt,receiveAt;
    private Consumer<PowerWatch.Kind> listener;
    private BigDecimal stored,limit;
    private boolean supply=true,receive=true;

    public EnergyBuffer(double initial,double capacity,Consumer<PowerWatch.Kind> listener) {
        this(initial,capacity,.1,.1,listener);
    }

    public EnergyBuffer(double initial,double capacity,double supplyAt,double receiveAt,
                        Consumer<PowerWatch.Kind> listener) {
        this.listener=Objects.requireNonNull(listener);
        this.supplyAt=threshold(supplyAt);
        this.receiveAt=threshold(receiveAt);
        limit=maximum(capacity);
        stored=normalize(BigDecimal.valueOf(initial));
    }

    private static BigDecimal threshold(double amount) {
        var value=BigDecimal.valueOf(amount);
        if (value.compareTo(MIN)<0) throw new IllegalArgumentException("Threshold below minimum transfer");
        return value;
    }

    private static BigDecimal maximum(double amount) {
        if (amount<0) throw new IllegalArgumentException("Negative buffer size");
        return BigDecimal.valueOf(amount).min(MAX);
    }

    private BigDecimal normalize(BigDecimal amount) {
        var clipped=amount.min(limit);
        return clipped.compareTo(MIN)<0 ? BigDecimal.ZERO : clipped;
    }

    public double balance() { return stored.doubleValue(); }
    public double capacity() { return limit.doubleValue(); }
    public double remaining() { return limit.subtract(stored).doubleValue(); }
    public void resize(double capacity) {
        limit=maximum(capacity);
        update(stored);
    }

    public void restore(double amount) { update(BigDecimal.valueOf(amount)); }

    /** Fractional requests use the same simulation flag as Infinite sockets. */
    public double deposit(double amount,boolean simulate) { return precise(amount,true,simulate); }
    public double withdraw(double amount,boolean simulate) { return precise(amount,false,simulate); }

    private double precise(double amount,boolean add,boolean simulate) {
        if (!Double.isFinite(amount) || amount<1e-6) return 0;
        return transfer(BigDecimal.valueOf(amount),add,false,simulate).doubleValue();
    }

    // Cable payments may only spend whole units. Clip to room or balance
    // before rounding, leaving any fractional remainder in this buffer.
    @Override public long insert(long amount,boolean simulate) {
        return amount<=0 ? 0 : transfer(BigDecimal.valueOf(amount),true,true,simulate).longValueExact();
    }
    @Override public long extract(long amount,boolean simulate) {
        return amount<=0 ? 0 : transfer(BigDecimal.valueOf(amount),false,true,simulate).longValueExact();
    }
    @Override public long getAmount() { return stored.longValue(); }
    @Override public long getCapacity() { return limit.longValue(); }

    private BigDecimal transfer(BigDecimal request,boolean add,boolean whole,boolean simulate) {
        var moved=request.min(add ? limit.subtract(stored) : stored);
        if (whole) moved=BigDecimal.valueOf(moved.longValue());
        if (!simulate && moved.signum()>0) update(add ? stored.add(moved) : stored.subtract(moved));
        return moved;
    }

    private void update(BigDecimal next) {
        stored=normalize(next);
        boolean beforeSupply=supply,beforeReceive=receive;
        supply=stored.compareTo(supplyAt)>=0;
        receive=limit.subtract(stored).compareTo(receiveAt)>=0;
        // Publish only after the balance and both availability flags agree.
        if (!beforeSupply && supply) notifyReady(PowerWatch.Kind.SUPPLY);
        if (!beforeReceive && receive) notifyReady(PowerWatch.Kind.RECEIVE);
    }

    private void notifyReady(PowerWatch.Kind kind) {
        if (listener==null) return;
        try { listener.accept(kind); }
        catch (RuntimeException failure) {
            // The energy was already delivered. Do not let an observer
            // failure convince a connected source to refund its payment.
            listener=null;
            System.getLogger(EnergyBuffer.class.getName()).log(System.Logger.Level.WARNING,
                "Stopped a failing buffer listener",failure);
        }
    }
}
