package com.hytaleinfinite.circuitry.mining;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/** One optical cycle. Motion and charge are reversible from the last frame actually shown. */
final class QuarryFlight {
    enum Cue { NONE, LAUNCH, CHARGE, FOCUS, STOW }

    static final float FOLDED = .28f;
    static final float DEPLOYED = 2f;
    final Vector3d center;
    private int leg;
    private final int rate;
    private Vector3d origin, goal;
    private int elapsed, duration, charge;
    private double depth, initialDepth, previousReach;
    private float initialScale;
    float scale = FOLDED;
    boolean stopping;

    QuarryFlight(Vector3dc aperture, int rate) {
        center = new Vector3d(aperture);
        this.rate = Math.max(1, rate);
        leg = Math.max(1, Math.round(this.rate / 15f));
    }

    boolean moving() { return origin != null; }
    boolean focused() { return !stopping && !moving() && charge == leg * 2; }
    double across() { return Math.min(charge, leg) / (double) leg; }
    double down() {
        if (charge <= leg) return 0;
        if (charge == 2 * leg) return 1;
        return previousReach + (1 - previousReach) * (charge - leg) / leg;
    }

    /** Interpolate length only. The moving outlet supplies both horizontal coordinates. */
    double shaftDepth() {
        if (!moving()) return depth;
        return initialDepth + (depth - initialDepth) * smooth(elapsed / (double) duration);
    }

    Cue aim(Vector3dc destination, double nextDepth, int steps) {
        boolean launch = goal == null;
        stopping = false;
        if (launch || !goal.equals(destination)) {
            // A paid stroke can select another shaft without switching the optics off.
            initialDepth = launch ? nextDepth : shaftDepth();
            depth = nextDepth;
            double distance = center.distance(destination);
            double seconds = launch ? Math.clamp(distance / 45, .16, .20) : Math.clamp(distance / 14, .13, .22);
            depart(destination, seconds);
            // The first paid step can coincide with launch. Fit the remaining motion and
            // charge to the softer face's work time, keeping a hidden frame for the outlet.
            int remaining = (steps - 1) * rate / 20;
            if (launch) leg = Math.clamp((remaining - 2) / 2, 1, leg);
            duration = Math.clamp(remaining - (2 * leg - charge), 1, duration);
            return launch ? Cue.LAUNCH : Cue.NONE;
        }
        if (moving()) {
            depth = nextDepth;
            return move() && charge == 0 ? Cue.CHARGE : Cue.NONE;
        }
        // When a layer clears, grow from its former surface. Clip immediately at newly placed cover.
        if (nextDepth != depth && charge > leg) {
            previousReach = Math.min(1, down() * depth / nextDepth);
            charge = leg;
        }
        depth = nextDepth;
        if (charge < 2 * leg) {
            charge++;
            if (charge == leg) return Cue.FOCUS;
            if (charge == 2 * leg) previousReach = 0;
        }
        return Cue.NONE;
    }

    Cue stop(Vector3dc home) {
        if (charge > 0) {
            if (moving()) {
                // Reverse at the current column, even on a stop halfway across a row.
                depth = shaftDepth();
                goal = new Vector3d(center);
                origin = null;
            }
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
        // Keep the lower lens above marker-level cover as it crosses the column boundary.
        // Climb during the first half of a hop and descend during the second.
        if (charge > 0 && goal.y != origin.y) {
            double lift = goal.y > origin.y ? Math.min(1, t * 2) : Math.max(0, t * 2 - 1);
            center.y = origin.y + (goal.y - origin.y) * smooth(lift);
        }
        // A small arc is only for a dark departure or return to the housing.
        if (charge == 0 && Math.abs(goal.y - origin.y) < .11) {
            center.y = Math.min(goal.y + .10, center.y + .10 * Math.sin(t * Math.PI));
        }
        double unfold = stopping ? 1 - smooth(Math.min(1, (1 - t) * 1.8)) : smooth(Math.min(1, t * 1.8));
        scale = (float) (initialScale + ((stopping ? FOLDED : DEPLOYED) - initialScale) * unfold);
        return false;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }
}
