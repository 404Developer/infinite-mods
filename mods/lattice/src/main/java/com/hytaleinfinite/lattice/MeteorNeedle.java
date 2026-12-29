package com.hytaleinfinite.lattice;

/** Horizontal angles are clockwise from world north. The needle is a damped
 * torsion spring. Integrating the motion directly between samples keeps the
 * oscillation independent of how frequently the server updates the HUD. */
public final class MeteorNeedle {
    private static final double RATE=12, FRICTION=3.6;
    private static final double WAVE=Math.sqrt(RATE*RATE-FRICTION*FRICTION);
    private double lastTime=Double.NaN,heading,position,velocity;

    public static double bearing(double dx,double dz) {
        return dx==0 && dz==0 ? Double.NaN : Math.atan2(dx,-dz);
    }
    private static double principal(double angle) {
        return Math.atan2(Math.sin(angle),Math.cos(angle));
    }

    /** An absent bearing allows free spin. At a pause or a world change never
     * integrate a long interval using a target that was just acquired. */
    public double advance(double seconds,double facing,double bearing,double spin) {
        double elapsed=seconds-lastTime;
        if (elapsed<=0) return principal(position-heading);
        if (!Double.isFinite(elapsed) || elapsed>.5) {
            velocity=0;
            if (Double.isNaN(lastTime)) position=facing;
        } else if (Double.isNaN(bearing)) {
            velocity=spin;
            position+=spin*elapsed;
        } else {
            double displacement=principal(position-bearing);
            double impulse=velocity+4*principal(facing-heading);
            double fade=Math.exp(-elapsed*FRICTION);
            double a=fade*Math.cos(elapsed*WAVE);
            double b=fade*Math.sin(elapsed*WAVE)/WAVE;
            position=bearing+displacement*(a+FRICTION*b)+impulse*b;
            velocity=impulse*(a-FRICTION*b)-displacement*(RATE*RATE*b);
        }
        position=principal(position);
        heading=facing;
        lastTime=seconds;
        return principal(position-heading);
    }
}
