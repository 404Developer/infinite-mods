package com.hytaleinfinite.api.item;

/**
 * A block component whose block a machine works on from above, two blocks over it, with a block's
 * space clear between them: a {@link Worktop}, which holds things out on its top, or a basin, which
 * a mixer's head goes down into. A machine that works from above, put on one, goes a block higher,
 * where it works. Implement this (or {@link Worktop}) on a block's component, and register the
 * component with {@link ItemLookup#registerComponent}.
 */
public interface Workplace {}
