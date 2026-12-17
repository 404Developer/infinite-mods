package com.hytaleinfinite.kinetic.fluid;

import java.util.HashSet;
import java.util.Set;

/**
 * A finite set of liquid names, or everything except those names. A pipe graph may include an
 * unrestricted detour past a filter, so the second path must be able to exclude the first sample.
 * Immutable values are shared between cached paths and only change when the pipe graph changes.
 */
record FluidSet(boolean except, Set<String> names) {
    static final FluidSet NONE = new FluidSet(false, Set.of());
    static final FluidSet ALL = new FluidSet(true, Set.of());

    static FluidSet only(String liquid) {
        return new FluidSet(false, Set.of(liquid));
    }

    boolean allows(String liquid) {
        return except != names.contains(liquid);
    }

    boolean empty() {
        return !except && names.isEmpty();
    }

    private FluidSet inverse() {
        if (names.isEmpty()) return except ? NONE : ALL;
        return new FluidSet(!except, names);
    }

    FluidSet minus(FluidSet other) {
        return intersect(other.inverse());
    }

    FluidSet union(FluidSet other) {
        if (empty()) return other;
        if (other.empty()) return this;
        return inverse().intersect(other.inverse()).inverse();
    }

    FluidSet intersect(FluidSet other) {
        if (empty() || other.empty()) return NONE;
        if (names.isEmpty()) return other;
        if (other.names.isEmpty() || equals(other)) return this;
        if (except && !other.except) return other.intersect(this);
        var keys = new HashSet<>(names);
        if (except) keys.addAll(other.names);
        else if (other.except) keys.removeAll(other.names);
        else keys.retainAll(other.names);
        return keys.isEmpty() ? NONE : new FluidSet(except, Set.copyOf(keys));
    }
}
