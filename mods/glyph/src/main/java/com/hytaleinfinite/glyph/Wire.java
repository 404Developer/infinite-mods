package com.hytaleinfinite.glyph;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Only flat, size-limited strings cross the interpreter boundary. No Java deserialization. */
final class Wire {
    private Wire() {}
    // A server may lower its write quota after a larger drive has been saved.
    // The pipe still has to carry every valid old file. Lua bytes expand in UTF-8.
    static final int MAX_VOLUME=10_000_000;
    static final int CAPACITY=Math.clamp(Integer.getInteger("infinite.glyph.computerSpace",1_000_000),500,MAX_VOLUME);
    static final int PAYLOAD=Math.max(CAPACITY,1_000_000);
    static final int PACKET_BYTES=MAX_VOLUME;
    static final int WEB_UPLOAD=4*1024*1024, WEB_DOWNLOAD=16*1024*1024;
    // A successful web_response may carry one binary field separately. Like the
    // other fields it is length-prefixed. Arbitrary Lua bytes never pass through
    // a UTF-8 decoder, and no other event can exceed the usual queue budget.
    static final int WEB_REPLY=3, BODY_INDEX=6;
    // An empty response to an execution request means the VM paused between
    // instructions. Only the scheduler sends this continuation, with no data.
    static final int CONTINUE=4;
    // A negative field count cannot be a Lua request. On a long computation
    // the worker uses this marker to ask if anyone is queued behind it.
    static final int WORK_WAITING=-1;
    // Inline writes share the active session's pipe. The reply is the new
    // position, CLOSED for a stale handle, or FAILED followed by an error.
    static final int FILE_WRITE=-2, CLOSED=-1, FAILED=-2, RECHECK=-3;
    static final String TIMEOUT="Too long without yielding";
    static final int FIELDS=MAX_VOLUME/500+32, BYTES=2*MAX_VOLUME+100_000;
    static void write(DataOutputStream out, String[] fields) throws IOException {
        int left = BYTES;
        if (fields.length > FIELDS) throw new IOException("Too many arguments");
        out.writeInt(fields.length);
        for (String field : fields) {
            byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
            if ((left -= bytes.length) < 0) throw new IOException("Message too large");
            out.writeInt(bytes.length);
            out.write(bytes);
        }
        out.flush();
    }

    static String[] read(DataInputStream in) throws IOException {
        return read(in,in.readInt());
    }

    static String[] read(DataInputStream in,int count) throws IOException {
        int left = BYTES;
        if (count < 0 || count > FIELDS) throw new IOException("Invalid argument count");
        String[] result = new String[count];
        for (int i = 0; i < count; i++) {
            int n = in.readInt();
            if (n < 0 || n > left) throw new IOException("Invalid field size");
            left -= n;
            byte[] bytes = new byte[n];
            in.readFully(bytes);
            result[i] = new String(bytes, StandardCharsets.UTF_8);
        }
        return result;
    }
}
