package com.hytaleinfinite.glyph;

import java.util.LinkedHashSet;
import java.util.concurrent.TimeUnit;

/**
 * Charge completed Lua requests on their owning world thread. All worlds
 * use the same 50 ms clock. Each retains its own native tick rate for input,
 * timers and animation. A slow operation can finish and consume future credit.
 */
final class WorldWork {
    private static long limit(String name,int fallback) {
        return TimeUnit.MILLISECONDS.toNanos(Math.max(1,Integer.getInteger("infinite.glyph."+name,fallback)));
    }
    private static final Scheduler SERVER=new Scheduler(limit("maxMainGlobalTime",10));
    private static final long PER_COMPUTER=limit("maxMainComputerTime",5);
    private final Credit local;
    private long requested;

    WorldWork() { this(PER_COMPUTER); }
    WorldWork(long nanos) { local=new Credit(nanos); }

    private static final class Credit {
        final long capacity;
        long left,last=Long.MIN_VALUE;

        Credit(long nanos) { left=capacity=nanos; }
        boolean available(long now) {
            if (now>last) {
                if (left<capacity) {
                    long elapsed=now-last;
                    left=elapsed>=Math.ceilDiv(capacity-left,capacity)?capacity:left+elapsed*capacity;
                }
                last=now;
            }
            return left>0;
        }
    }

    static final class Scheduler {
        private final Credit shared;
        private final LinkedHashSet<WorldWork> waiting=new LinkedHashSet<>();
        private boolean reserveFirst;

        Scheduler(long nanos) { shared=new Credit(nanos); }

        synchronized boolean admit(WorldWork pc,long now) {
            if (!pc.local.available(now)) return false;
            // The machine keeps its request while deferred. Favour a waiting
            // machine over a fresh one, even if world tick order never changes.
            // An unloaded world cannot hold the head of the queue indefinitely.
            while (!waiting.isEmpty() && now-waiting.getFirst().requested>2) waiting.removeFirst();
            // Reserve only the first turn after exhaustion. Strict FIFO for
            // every call wastes the rest of the interval when the next waiter
            // has already ticked in this world, or belongs to another world.
            if (shared.available(now) && (!reserveFirst || waiting.isEmpty() || waiting.getFirst()==pc)) {
                reserveFirst=false;
                waiting.remove(pc);
                return true;
            }
            pc.requested=now;
            waiting.add(pc);
            return false;
        }

        synchronized void finish(WorldWork pc,long nanos) {
            shared.left-=nanos;
            if (shared.left<=0) reserveFirst=true;
            pc.local.left-=nanos;
        }

        synchronized void cancel(WorldWork pc) { waiting.remove(pc); }
    }

    // The interpreter uses the same pipe for local operations such as reading
    // the ROM and repainting its own screen. They are not queued game actions.
    static boolean required(String[] request) {
        return switch (request[0]) {
            case "rover" -> switch (request[1]) {
                case "getFuelLimit","getFuelLevel","getSelectedSlot","getItemCount","getItemSpace",
                     "getEquippedLeft","getEquippedRight","getColour" -> false;
                default -> true;
            };
            case "commands","devices","peripheral","library","pocket","signal","rednet","locate" -> true;
            default -> false;
        };
    }

    boolean start() { return SERVER.admit(this,Math.floorDiv(System.nanoTime(),50_000_000L)); }
    void finish(long elapsed) { SERVER.finish(this,elapsed); }
    void close() { SERVER.cancel(this); }
}
