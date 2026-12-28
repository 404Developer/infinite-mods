package com.hytaleinfinite.glyph;

import java.util.LinkedHashMap;
import java.util.concurrent.CompletableFuture;
import static com.hytaleinfinite.glyph.Machine.result;

/** The VM may register and cancel timers between world ticks. Only the world
 * advances the clock or puts a timer in the event queue. No game objects are
 * accessed from the interpreter thread. */
final class MachineTimers {
    private final LinkedHashMap<Integer,Long> due=new LinkedHashMap<>();
    private int next,remainder,rate;
    private long steps,lastWrite;

    // Inline writes do not return through follow(). A timer registered after
    // a long run of them must not inherit the start time of the whole run.
    synchronized void wrote() { lastWrite=steps; }

    synchronized void tick(int tps) {
        // 50 ms logical ticks, retaining partial ticks if Hytale changes rate.
        if (tps!=rate) {
            remainder=rate==0?0:remainder*tps/rate;
            rate=tps;
        }
        remainder+=20;
        steps+=remainder/rate;
        remainder%=rate;
    }

    // Completing a file, paint or clock request does not end a Lua turn.
    // Only commit the next deadline when Lua asks for its next event.
    synchronized void deliver(Machine owner) {
        if (due.isEmpty()) return;
        long first=Long.MAX_VALUE;
        for (long deadline:due.values()) first=Math.min(first,deadline);
        if (first>steps) return;
        // Preserve the order of deadlines even after a world or worker stall.
        long deadline=first;
        due.entrySet().removeIf(e->e.getValue()==deadline && owner.offer("timer",""+e.getKey()));
    }

    synchronized String[] call(String[] request) {
        return call(request,steps);
    }

    private synchronized String[] call(String[] request,long start) {
        if (request[0].equals("clock")) return result(steps*0.05);
        double value=Double.parseDouble(request[1]);
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Invalid time");
        if (request[0].equals("cancel")) {
            due.remove((int)(long)value);
            return result();
        }
        int id=next++;
        due.put(id,Math.max(start,lastWrite)+Math.clamp(Math.round(value/0.05),1,Long.MAX_VALUE/2));
        return result(id);
    }

    // Bound consecutive fast calls so polling the clock cannot starve another computer.
    synchronized CompletableFuture<String[]> follow(RuntimePool.Session session,CompletableFuture<String[]> future,int remaining) {
        // Consecutive requests from one Lua turn share the same registration
        // time, independent of other computers waiting for the pipe.
        return follow(session,future,remaining,steps);
    }

    private CompletableFuture<String[]> follow(RuntimePool.Session session,CompletableFuture<String[]> future,int remaining,long start) {
        if (remaining==0) return future;
        return future.thenCompose(request->{
            switch (request[0]) {
                case "timer","cancel","clock" -> {
                    String[] reply;
                    try { reply=call(request,start); }
                    catch (IllegalArgumentException invalid) { reply=new String[]{"ERR",invalid.getMessage()}; }
                    return follow(session,RuntimePool.request(session,2,reply),remaining-1,start);
                }
                default -> { return CompletableFuture.completedFuture(request); }
            }
        });
    }
}
