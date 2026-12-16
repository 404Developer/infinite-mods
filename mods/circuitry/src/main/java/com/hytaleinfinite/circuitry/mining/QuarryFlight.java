package com.hytaleinfinite.circuitry.mining;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/** One optical cycle. Motion and charge are reversible from the last frame actually shown. */
final class QuarryFlight {
    enum Cue { NONE, LAUNCH, CHARGE, FOCUS, STOW }

    static final float FOLDED = .28f;
    static final float DEPLOYED = 2f;
    final Vector3d center;
    private final int leg;
    private final int rate;
    private Vector3d origin, goal;
    private int elapsed, duration, charge;
    private double depth, previousReach;
    private float initialScale;
    float scale = FOLDED;
    boolean stopping;

    QuarryFlight(Vector3dc aperture, int rate) {
        center = new Vector3d(aperture);
        this.rate = Math.max(1, rate);
        leg = Math.max(1, Math.round(this.rate / 15f));
    }

    boolean moving() { return origin != null; }
    boolean focused() { return !stopping && charge == leg * 2; }
    double across() { return Math.min(charge, leg) / (double) leg; }
    double down() {
        if (charge <= leg) return 0;
        if (charge == 2 * leg) return 1;
        return previousReach + (1 - previousReach) * (charge - leg) / leg;
    }

    Cue aim(Vector3dc destination, double nextDepth) {
        boolean launch = goal == null;
        stopping = false;
        if (launch || !goal.equals(destination)) {
            // An open shutter must never sweep between unrelated columns.
            charge = 0;
            previousReach = 0;
            depth = nextDepth;
            double distance = center.distance(destination);
            double seconds = launch ? Math.clamp(distance / 45, .16, .20) : Math.clamp(distance / 12, .10, .18);
            depart(destination, seconds);
            return launch ? Cue.LAUNCH : Cue.NONE;
        }
        // When a layer clears, grow from its former surface. Clip immediately at newly placed cover.
        if (nextDepth != depth && charge > leg) {
            previousReach = Math.min(1, down() * depth / nextDepth);
            charge = leg;
        }
        depth = nextDepth;
        if (moving()) return move() ? Cue.CHARGE : Cue.NONE;
        if (charge < 2 * leg) {
            charge++;
            if (charge == leg) return Cue.FOCUS;
            if (charge == 2 * leg) previousReach = 0;
        }
        return Cue.NONE;
    }

    Cue stop(Vector3dc home) {
        if (charge > 0) {
            stopping = true;
            charge--;
            if (charge <= leg) previousReach = 0;
            return Cue.NONE;
        }
        if (!stopping || !goal.equals(home)) {
            stopping = true;
            if (center.distanceSquared(home) < 1e-8) return Cue.STOW;
            depart(home, Math.clamp(center.distance(home) / 45, .10, .20));
        }
        return move() ? Cue.STOW : Cue.NONE;
    }

    private void depart(Vector3dc destination, double seconds) {
        origin = new Vector3d(center);
        goal = new Vector3d(destination);
        initialScale = scale;
        elapsed = 0;
        duration = Math.max(2, (int) Math.round(seconds * rate));
    }

    /** Ease out of the housing, unfold clear of the bezel, then settle at the shaft centre. */
    private boolean move() {
        if (++elapsed >= duration) {
            center.set(goal);
            origin = null;
            scale = stopping ? FOLDED : DEPLOYED;
            return true;
        }
        double t = elapsed / (double) duration;
        center.set(origin).lerp(goal, smooth(t));
        center.y = Math.min(goal.y + .10, center.y + .10 * Math.sin(t * Math.PI));
        double unfold = stopping ? 1 - smooth(Math.min(1, (1 - t) * 1.8)) : smooth(Math.min(1, t * 1.8));
        scale = (float) (initialScale + ((stopping ? FOLDED : DEPLOYED) - initialScale) * unfold);
        return false;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }
}
