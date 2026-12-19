package com.hytaleinfinite.kinetic.steam;

/** A read-only sample of the last complete firing step. No references to a world or block entity. */
public record BoilerPanel(long tick, int level, int sizeLimit, int heat, boolean passive, boolean wrongFluid,
                          int pressure, int engines, int supply, float consumption, int waterRequest) {
    static BoilerPanel sample(long tick, Boiler boiler, Boiler.Load load, int allocated) {
        return new BoilerPanel(tick, boiler.level(), Boiler.sizeLimit(boiler.sections()), boiler.heat(),
            boiler.passive(), boiler.wrongFluid(), boiler.speed() / (boiler.passive() ? 4 : 16),
            load.engines(), allocated * (boiler.passive() ? 128 : 256), load.waterPerSecond(),
            load.engines() > 0 && boiler.freshFeed() ? boiler.demand(boiler.remaining(load)) : -1);
    }

    public boolean freshFeed() { return waterRequest >= 0; }
}
