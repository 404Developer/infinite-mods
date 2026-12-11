package com.hytaleinfinite.api.side;

/** What a side of a block lets through, as players set it. */
public enum SideMode {
    /** It takes in what's brought to it there. */
    IMPORT,
    /** It gives out what it has there. */
    EXPORT,
    /** It does both, and shares what it has with other blocks that do (see {@link com.hytaleinfinite.api.energy.EnergyNetworks}). */
    BOTH,
    /** Nothing goes through. */
    OFF;

    /** Whether anything goes in. */
    public boolean in() {
        return this == IMPORT || this == BOTH;
    }

    /** Whether anything comes out. */
    public boolean out() {
        return this == EXPORT || this == BOTH;
    }
}
