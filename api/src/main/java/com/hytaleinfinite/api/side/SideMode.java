package com.hytaleinfinite.api.side;

/** What a side of a block lets through, as players set it. */
public enum SideMode {
    /** It takes in what's brought to it there. */
    IMPORT,
    /** It gives out what it has there. */
    EXPORT,
    /** Nothing goes through. */
    OFF
}
