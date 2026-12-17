package com.hytaleinfinite.kinetic.steam;

import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.kinetic.fluid.KineticTank;

/** One firing step, shared by every fitting on a tank. Work is metered in 1/32 mB of boiled water. */
record Boiler(int sections, int water, boolean wrongFluid, int heat, boolean passive, int pressure, boolean freshFeed) {
    static final Boiler DETACHED = new Boiler(0, 0, false, 0, false, 0, false);
    static final int MAX_LEVEL = 18;
    static final int FULL_SPEED = 64;
    static final int STEPS = 20;
    private static final int FLOW = 10;
    private static final int UNITS = 32;
    private static final int PER_RPM = FLOW * UNITS / FULL_SPEED;
    private static final int RESERVE = STEPS * FLOW * UNITS;
    static final int MAX_STEAM = RESERVE * MAX_LEVEL + UNITS - 1;

    record Load(int engines, int rpm, int units) {
        float waterPerSecond() {
            return (float) (units * STEPS) / UNITS;
        }
    }

    static int sizeLimit(int sections) {
        return Math.min(MAX_LEVEL, sections / 4);
    }

    int level() {
        return Math.min(passive ? 1 : heat, sizeLimit(sections));
    }

    /** The signal closes the admission valve progressively, including a positive shutoff at 15. */
    static int throttle(int signal) {
        return Math.round(FULL_SPEED * (15 - Math.clamp(signal, 0, 15)) / 15f);
    }

    int demand(int remaining) {
        return wrongFluid ? 0 : Math.clamp(Math.ceilDiv(RESERVE * level() - remaining, UNITS), 0, FLOW * level());
    }

    static Boiler charge(FluidPort tank, Vessel.Heat fire, int saved, boolean active, boolean fresh) {
        int sections = KineticTank.sections(tank);
        int heat = fire.levels();
        int levels = Math.min(fire.passive() ? 1 : heat, sizeLimit(sections));
        boolean wrong = tank.amount() > 0 && !"Water".equals(tank.fluid());
        if (levels == 0 || wrong) {
            return new Boiler(sections, wrong ? 0 : tank.amount(), wrong, heat, fire.passive(), 0, fresh);
        }
        int capacity = RESERVE * levels;
        // Preserve the sub-millibucket change from the last draw, even at full pressure.
        int pressure = Math.min(saved, capacity + UNITS - 1);
        int supply = fresh ? KineticTank.inflow(tank) : tank.amount();
        if (active && pressure < capacity && supply > 0) {
            int demand = Math.min(FLOW * levels, Math.ceilDiv(capacity - pressure, UNITS));
            pressure += tank.extract("Water", Math.min(supply, demand), false) * UNITS;
        } else if (supply == 0 && pressure < capacity / 4) {
            // Bleed off the unusable tail of a dry charge so the dial returns to zero.
            pressure = Math.max(0, pressure - levels * UNITS);
        }
        return new Boiler(sections, tank.amount(), false, heat, fire.passive(), pressure, fresh);
    }

    /** Four admission steps. A dry boiler can coast only on the steam it has already paid for. */
    int speed() {
        int capacity = level() * RESERVE;
        return capacity == 0 ? 0 : (passive ? 4 : FULL_SPEED / 4) * (4 * pressure / capacity);
    }

    boolean heated() { return passive || heat > 0; }

    /** Budget in equivalent RPM before sharing and gearing. Passive pressure delivers a quarter of the speed. */
    int budget() {
        return speed() * level();
    }

    int units(int allocated) {
        return allocated * PER_RPM * (passive ? 4 : 1);
    }

    int remaining(Load load) {
        return pressure - load.units();
    }

    Reading reading(int mode) {
        return switch (mode) {
            case SteamPart.Gauge.WATER -> new Reading(Kind.FLUID, water, Math.max(water, sections * KineticTank.capacityPerSection()));
            case SteamPart.Gauge.HEAT -> new Reading(Kind.ACTIVITY, passive ? 1 : 8 * heat,
                8 * Math.max(1, sizeLimit(sections)));
            default -> new Reading(Kind.ACTIVITY, pressure, level() * RESERVE);
        };
    }
}
