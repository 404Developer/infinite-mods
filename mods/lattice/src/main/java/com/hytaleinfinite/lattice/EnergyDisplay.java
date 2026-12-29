package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Per-view formatting. Server balances and all device operations stay in pack E. */
class EnergyDisplay {
    enum Units {
        E_SECOND, E_TICK, FE_SECOND, FE_TICK;
        static Units of(boolean ticks,boolean forge) {
            return forge ? (ticks ? FE_TICK : FE_SECOND) : (ticks ? E_TICK : E_SECOND);
        }
        boolean perTick() { return this==E_TICK || this==FE_TICK; }
        boolean forge() { return this==FE_SECOND || this==FE_TICK; }
        String symbol() { return forge() ? "FE" : "E"; }
        String rate() { return symbol()+(perTick() ? "/tick" : "/s"); }
    }

    final PlayerRef user;
    private Units units;

    EnergyDisplay(PlayerRef user) {
        this.user=user;
        units=PanelTheme.meter(user.getUuid());
    }

    String timeButton() { return units.perTick() ? "Per second" : "Per game tick"; }
    String energyButton() { return units.forge() ? "Show E" : "Show FE"; }

    String toggleTime() { return save(Units.of(!units.perTick(),units.forge())); }
    String toggleEnergy() { return save(Units.of(units.perTick(),!units.forge())); }

    private String save(Units next) {
        try { PanelTheme.meter(user.getUuid(),next); }
        catch (RuntimeException failure) { return "Could not save display units"; }
        units=next;
        return "Saved   /   "+units.rate()+(units.forge() ? "   /   1 FE = "
            +BigDecimal.valueOf(LatticeSettings.forgeEnergy()).stripTrailingZeros().toPlainString()+" E" : "");
    }

    private double displayedRate(double value) {
        double amount=units.perTick() ? value/20 : value;
        if (units.forge()) amount/=LatticeSettings.forgeEnergy();
        return amount;
    }

    String rate(double value) {
        return String.format(Locale.ROOT,"%.2f %s",displayedRate(value),units.rate());
    }

    private String compactRate(double value) {
        return BigDecimal.valueOf(displayedRate(value)).setScale(2,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    String output(double current,double max) {
        return compactRate(current)+"/"+compactRate(max)+" "+units.rate();
    }

    private String amount(long value) {
        if (!units.forge()) return Long.toString(value);
        return BigDecimal.valueOf(value).divide(BigDecimal.valueOf(LatticeSettings.forgeEnergy()),6,RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString();
    }

    String stored(long value) { return amount(value)+" "+units.symbol(); }
    String capacity(Power.Reading total) {
        return amount(total.stored())+" / "+amount(total.capacity())+" "+units.symbol()+" stored";
    }
}
