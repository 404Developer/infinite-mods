package com.hytaleinfinite.glyph;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

/** The world owns event creation and filters. The interpreter may consume a
 * contiguous run of peripheral changes, without access to a world or a device. */
final class MachineEvents {
    static final int CAPACITY=256;
    private final ArrayDeque<String[]> events=new ArrayDeque<>();
    private static final int BYTE_LIMIT=Wire.PACKET_BYTES+256000;
    private int pendingBytes,queuedTimers,heldKeys;
    private String[] largeInput;
    private boolean closed;

    synchronized void close() { closed=true; }
    synchronized boolean hasTimer() { return queuedTimers!=0; }
    synchronized boolean canType(int length) { return events.size()+3*length+3<CAPACITY; }

    synchronized boolean offer(String... event) {
        int bytes=Machine.size(event);
        // Reserve a key_up event for every successful key-down, even when a
        // program stops draining the queue while a key is repeating.
        if (closed || events.size()+heldKeys>=CAPACITY) return false;
        // One large editor submission may wait alongside the normal event budget.
        // A transfer must not crowd out key releases, commands or timers.
        if (bytes>65536 && (event[0].equals("file_transfer") || event[0].equals("run"))) {
            int limit=event[0].equals("run")?Wire.MAX_VOLUME:ProgramBuffer.TRANSFER;
            if (largeInput!=null || bytes>limit+ProgramBuffer.NAME*ProgramBuffer.FILES+32) return false;
            largeInput=event;
        } else {
            if (pendingBytes+bytes+heldKeys*12>BYTE_LIMIT) return false;
            pendingBytes+=bytes;
        }
        events.addLast(event);
        if (event[0].equals("timer")) queuedTimers++;
        return true;
    }

    synchronized boolean keyDown(int code,String text,boolean repeat) {
        if (closed || events.size()+heldKeys>CAPACITY-3 || pendingBytes+heldKeys*12>BYTE_LIMIT-32) return false;
        if (!repeat) heldKeys++;
        offer("key",""+code,Boolean.toString(repeat));
        if (text!=null) offer("char",text);
        return true;
    }

    synchronized void keyUp(int code) {
        heldKeys--;
        offer("key_up",""+code);
    }

    synchronized String[] poll() {
        var event=events.pollFirst();
        if (event==null) return null;
        if (event[0].equals("timer")) queuedTimers--;
        if (event==largeInput) largeInput=null;
        else pendingBytes-=Machine.size(event);
        return event;
    }

    static boolean keyboard(String kind) {
        return switch (kind) {
            case "key","char","key_up","paste","glyph_splice" -> true;
            default -> false;
        };
    }

    synchronized String[] nextKey() {
        return !closed && !events.isEmpty() && keyboard(events.getFirst()[0])?poll():null;
    }

    private synchronized String[] nextChange(String filter) {
        if (closed || events.isEmpty()) return null;
        String kind=events.getFirst()[0];
        // A detach must reach Lua even under a filter, to invalidate the wrapped peripheral.
        if (kind.equals("peripheral_detach") ||
                kind.equals("peripheral") && (filter.isEmpty() || filter.equals(kind))) return poll();
        return null;
    }

    // A large network can change hundreds of names in one tick. Stop at the first game
    // request, unrelated event or batch boundary and return control to the world.
    CompletableFuture<String[]> follow(RuntimePool.Session session,CompletableFuture<String[]> response,int budget) {
        if (budget==0) return response;
        return response.thenCompose(request->{
            if (request.length!=0 && request[0].equals("wait")) {
                var next=nextChange(Machine.arg(request,1));
                if (next!=null) return follow(session,RuntimePool.request(session,2,Machine.result((Object[])next)),budget-1);
            }
            return CompletableFuture.completedFuture(request);
        });
    }
}
