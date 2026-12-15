package com.hytaleinfinite.kinetic.steam;

import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.kinetic.fluid.KineticTank;

/** One firing step, shared by every fitting on a tank. Work is metered in 1/32 mB of boiled water. */
record Boiler(int sections, int water, boolean wrongFluid, int heat, int pressure) {
    static final Boiler DETACHED = new Boiler(0, 0, false, 0, 0);
    static final int MAX_LEVEL = 18;
    static final int FULL_SPEED = 64;
    static final int STEPS = 20;
    private static final int FLOW = 10;
    private static final int UNITS = 32;
    private static final int PER_RPM = FLOW * UNITS / FULL_SPEED;
    private static final int PER_WHISTLE = UNITS / 2;
    private static final int RESERVE = STEPS * FLOW * UNITS;
    static final int MAX_STEAM = RESERVE * MAX_LEVEL + UNITS - 1;

    record Load(int engines, int rpm, int blowing) {
        int units() {
            return rpm * PER_RPM + blowing * PER_WHISTLE;
        }

        float waterPerSecond() {
            return (float) (units() * STEPS) / UNITS;
        }
    }

    static int sizeLimit(int sections) {
        return Math.min(MAX_LEVEL, sections / 4);
    }

    int level() {
        return Math.min(heat, sizeLimit(sections));
    }

    /** The signal closes the admission valve progressively, including a positive shutoff at 15. */
    static int throttle(int signal) {
        return Math.round(FULL_SPEED * (15 - Math.clamp(signal, 0, 15)) / 15f);
    }

    static Boiler charge(FluidPort tank, int heat, int saved, boolean active) {
        int sections = tank.capacity() / KineticTank.CAPACITY;
        int levels = Math.min(heat, sizeLimit(sections));
        boolean wrong = tank.amount() > 0 && !"Water".equals(tank.fluid());
        if (levels == 0 || wrong) {
            return new Boiler(sections, wrong ? 0 : tank.amount(), wrong, heat, 0);
        }
        int capacity = RESERVE * levels;
        // Preserve the sub-millibucket change from the last draw, even at full pressure.
        int pressure = Math.min(saved, capacity + UNITS - 1);
        if (active && pressure < capacity && tank.amount() > 0) {
            int demand = Math.min(FLOW * levels, Math.ceilDiv(capacity - pressure, UNITS));
            pressure += tank.extract("Water", demand, false) * UNITS;
        } else if (tank.amount() == 0 && pressure < capacity / 4) {
            // Bleed off the unusable tail of a dry charge so the dial returns to zero.
            pressure = Math.max(0, pressure - levels * UNITS);
        }
        return new Boiler(sections, tank.amount(), false, heat, pressure);
    }

    /** Four admission steps. A dry boiler can coast only on the steam it has already paid for. */
    int speed() {
        int capacity = level() * RESERVE;
        return capacity == 0 ? 0 : FULL_SPEED / 4 * (4 * pressure / capacity);
    }

    int whistles(int requested) {
        return speed() == 0 ? 0 : Math.min(requested, level() * FLOW * UNITS / PER_WHISTLE);
    }

    int budget(int blowing) {
        int flow = level() * FLOW * UNITS - blowing * PER_WHISTLE;
        return Math.min(speed() * level(), flow / PER_RPM);
    }

    int remaining(Load load) {
        return pressure - load.units();
    }

    Reading reading(int mode) {
        return switch (mode) {
            case SteamPart.Gauge.WATER -> new Reading(Kind.FLUID, water, sections * KineticTank.CAPACITY);
            case SteamPart.Gauge.HEAT -> new Reading(Kind.ACTIVITY, heat, Math.max(1, sizeLimit(sections)));
            default -> new Reading(Kind.ACTIVITY, pressure, level() * RESERVE);
        };
    }
}
