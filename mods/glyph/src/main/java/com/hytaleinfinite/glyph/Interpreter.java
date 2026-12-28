package com.hytaleinfinite.glyph;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.HashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.ValueFactory;
import org.squiddev.cobalt.function.LibFunction;
import org.squiddev.cobalt.function.LuaInterpretedFunction;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.interrupt.InterruptAction;
import org.squiddev.cobalt.lib.Bit32Lib;
import org.squiddev.cobalt.lib.CoreLibraries;

/** A separate JVM, with no game classes on its class path. Only the pure Lua libraries.
 * Every yield is one request. The host verifies it against the requesting machine. */
public final class Interpreter {
    private final LuaState state;
    private final LuaThread thread;
    private static final long QUANTUM=TimeUnit.MILLISECONDS.toNanos(25);
    private static final long WARNING=TimeUnit.SECONDS.toNanos(7);
    private static final long STOP=WARNING+TimeUnit.MILLISECONDS.toNanos(1500);
    // Command-line harnesses without the pool use uninterrupted exchanges.
    private static final boolean SHARING=Boolean.getBoolean("infinite.glyph.timeSharing");
    private final DataInputStream input;
    private final DataOutputStream output;
    private long started,spent;
    private boolean paused,warned,expired;

    private static final String[] MEMORY_FAULT={"error","Not enough memory"};
    private boolean memoryFault;
    private static boolean lowMemory() {
        var vm=Runtime.getRuntime();
        return vm.maxMemory()-vm.totalMemory()+vm.freeMemory()<32L*1024*1024;
    }
    private InterruptAction interrupt() throws LuaError {
        // Do not give a task retaining the whole heap another scheduling turn.
        if (lowMemory()) {
            System.gc();
            if (lowMemory()) {
                memoryFault=true;
                return InterruptAction.SUSPEND;
            }
        }
        long step=System.nanoTime()-started;
        long elapsed=spent+step;
        var frame=state.getCurrentThread().getDebugState().getFrame(0);
        boolean script=frame!=null && frame.func instanceof LuaInterpretedFunction;
        // Pattern matching cannot suspend. A Lua error unwinds it and lets
        // pcall recover. Stop a script repeatedly ignoring this warning before
        // the parent process has to restart the shared interpreter.
        if (script && elapsed>=STOP) {
            expired=true;
            return InterruptAction.SUSPEND;
        }
        if (elapsed>=WARNING && (!warned || !script)) {
            warned=true;
            if (script) throw new LuaError("Too long without yielding");
            throw new LuaError("Too long without yielding",0);
        }
        if (SHARING && script && step>=QUANTUM) {
            // Keep the current stack running when no other task needs the pipe.
            // The next timer check still sees the full elapsed execution time.
            try {
                output.writeInt(Wire.WORK_WAITING);
                output.flush();
                if (input.readBoolean()) return InterruptAction.SUSPEND;
            } catch (IOException lost) {
                throw new java.io.UncheckedIOException(lost);
            }
        }
        return InterruptAction.CONTINUE;
    }

    private Interpreter(byte[] rom,DataInputStream input,DataOutputStream output) throws Exception {
        this.input=input;
        this.output=output;
        state = LuaState.builder().interruptHandler(this::interrupt).build();
        CoreLibraries.standardGlobals(state);
        ScriptDebug.install(state);
        String version=Interpreter.class.getPackage().getImplementationVersion();
        state.globals().rawset("_GLYPH_VERSION",ValueFactory.valueOf(version==null?"development":version));
        Bit32Lib.add(state);
        state.globals().rawset("_GLYPH_ENCODE",LibFunction.create((vm,value)->PacketValues.encode(value)));
        state.globals().rawset("_GLYPH_DECODE",LibFunction.create((vm,value)->PacketValues.decode(value)));
        // Staying on this Lua stack avoids a coroutine unwind and a complete
        // scheduling cycle per byte. The host still commits each operation.
        if (SHARING) state.globals().rawset("_GLYPH_WRITE",LibFunction.create((vm,token,position,value)->{
            var data=value.checkLuaString();
            int offset=position.checkInteger();
            String handle=token.checkString();
            if (data.length()>Wire.MAX_VOLUME || handle.length()>128) throw new LuaError("Out of space",0);
            try {
                output.writeInt(Wire.FILE_WRITE);
                output.writeUTF(handle);
                output.writeInt(offset);
                output.writeInt(data.length());
                data.write((java.io.DataOutput)output);
                output.flush();
                int end=input.readInt();
                if (end==Wire.FAILED) {
                    var reason=input.readUTF();
                    // The polling guard and the VM guard cover the same turn.
                    // A caught host warning must not immediately fire twice.
                    if (Wire.TIMEOUT.equals(reason)) warned=true;
                    throw new LuaError(reason,0);
                }
                if (end==Wire.RECHECK) return org.squiddev.cobalt.Constants.NIL;
                return ValueFactory.valueOf(end);
            } catch (IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }));
        // Expire a clock sample even if a program polls without yielding.
        state.globals().rawset("_GLYPH_MILLIS",LibFunction.create(vm->
            ValueFactory.valueOf((double)TimeUnit.NANOSECONDS.toMillis(System.nanoTime()))));
        // A caller name for argument diagnostics without exposing host frames.
        state.globals().rawset("_GLYPH_CALLER",LibFunction.create(vm->{
            var caller=vm.getCurrentThread().getDebugState().getFrame(2);
            if (caller==null || !(caller.func instanceof LuaInterpretedFunction)) return org.squiddev.cobalt.Constants.NIL;
            var name=caller.getFuncKind();
            return name==null?org.squiddev.cobalt.Constants.NIL:name.name();
        }));
        // Preserve the failing coroutine only until the next protected call catches it.
        var pcall=state.globals().rawget("pcall");
        var xpcall=state.globals().rawget("xpcall");
        state.globals().rawset("_GLYPH_GUARDS",LibFunction.create(vm->{
            var stack=vm.getCurrentThread().getDebugState();
            int depth=0;
            for (int i=1;;i++) {
                var frame=stack.getFrame(i);
                if (frame==null) return ValueFactory.valueOf(depth);
                if (frame.func==pcall || frame.func==xpcall) depth++;
            }
        }));
        state.globals().rawset("_GLYPH_SIGNATURE",LibFunction.create((vm,value,location)->{
            if (!(value instanceof LuaInterpretedFunction fn)) return org.squiddev.cobalt.Constants.NIL;
            var code=fn.getPrototype();
            if (location.toBoolean()) return ValueFactory.valueOf(code.shortSource()+":"+code.lineDefined);
            var signature=new java.util.StringJoiner(", ","(",")");
            for (int i=0;i<code.parameters;i++)
                signature.add(i<code.locals.length?code.locals[i].name.toString():"?");
            if (code.isVarArg) signature.add("...");
            return ValueFactory.valueOf(signature.toString());
        }));
        var fn = LoadState.load(state, new ByteArrayInputStream(rom), "@glyph", state.globals());
        thread = new LuaThread(state,fn);
    }

    private String[] step(String[] input,byte[] body) throws Exception {
        LuaValue[] args = new LuaValue[input.length];
        for (int i = 0; i < args.length; i++) args[i] = ValueFactory.valueOf(input[i]);
        if (body!=null) args[Wire.BODY_INDEX]=org.squiddev.cobalt.LuaString.valueOf(body);
        // A preemption may occur inside a nested Lua coroutine. Resuming the
        // outer shell would lose its caller, arguments and exception handlers.
        var active=paused?state.getCurrentThread():thread;
        var response = LuaThread.run(active, ValueFactory.varargsOf(args));
        if (expired) throw new IOException("Too long without yielding");
        paused=response==null;
        if (paused) return new String[0];
        if (thread.getStatus() == LuaThread.Status.DEAD) return new String[]{"halt"};
        if (response.count() < 1 || response.count() > Wire.FIELDS) throw new IOException("Invalid yield");
        String[] fields = new String[response.count()];
        long bytes = 0;
        for (int i = 0; i < fields.length; i++) {
            fields[i] = response.arg(i+1).checkString();
            bytes += fields[i].length();
            int limit=switch (fields[0]) {
                case "file","peripheral","rednet" -> Wire.MAX_VOLUME;
                case "web" -> Wire.WEB_UPLOAD;
                default -> Wire.PAYLOAD;
            };
            if (bytes > limit+40_000) throw new IOException("Request too large");
        }
        return fields;
    }

    public static void main(String[] ignored) throws Exception {
        var sessions = new HashMap<Integer,Interpreter>();
        var in = new DataInputStream(new BufferedInputStream(System.in));
        var out = new DataOutputStream(new BufferedOutputStream(System.out));
        var timer = new ScheduledThreadPoolExecutor(1,Thread.ofPlatform().daemon().factory());
        timer.setRemoveOnCancelPolicy(true);
        var source = new java.io.ByteArrayOutputStream();
        for (String name : new String[]{"boot","calendar","json","files","library","web","hardware","position","chat","quarry","navigation","shell","tasks"}) {
            try (var file = Interpreter.class.getResourceAsStream("/glyph/" + name + ".lua")) {
                if (file == null) throw new IOException("Missing " + name);
                file.transferTo(source);
                source.write('\n');
            }
        }
        byte[] rom = source.toByteArray();
        while (true) {
            int id;
            try { id = in.readInt(); } catch (EOFException end) { return; }
            int mode = in.readUnsignedByte();
            String[] args = Wire.read(in);
            byte[] body=null;
            if (mode==Wire.WEB_REPLY) {
                int size=in.readInt();
                if (size<0 || size>Wire.WEB_DOWNLOAD || args.length<=Wire.BODY_INDEX || !args[1].equals("web_response"))
                    throw new IOException("Invalid web response");
                // One interpreter serves many computers. Fail just this download
                // if other programs are holding most of its heap.
                var heap=Runtime.getRuntime();
                long required=2L*size+8*1024*1024;
                if (heap.maxMemory()-heap.totalMemory()+heap.freeMemory()<required) heap.gc();
                if (heap.maxMemory()-heap.totalMemory()+heap.freeMemory()<required) {
                    in.skipNBytes(size);
                    args=new String[]{"OK","http_failure",args[2],"Too many pending responses"};
                } else {
                    body=new byte[size];
                    in.readFully(body);
                }
            }
            if (mode == 0) {
                sessions.remove(id);
                Wire.write(out, new String[0]);
                continue;
            }
            String[] reply;
            try {
                if (mode == 1) sessions.put(id, new Interpreter(rom,in,out));
                Interpreter vm = sessions.get(id);
                if (vm == null) throw new IOException("Runtime restarted. Press Reboot.");
                if (vm.paused!=(mode==Wire.CONTINUE)) throw new IOException("Unexpected continuation");
                if (!vm.paused) {
                    vm.spent=0;
                    vm.warned=false;
                }
                vm.started=System.nanoTime();
                var interrupt=timer.scheduleAtFixedRate(vm.state::interrupt,SHARING?QUANTUM:WARNING,QUANTUM,TimeUnit.NANOSECONDS);
                try { reply = vm.step(args,body); }
                finally {
                    interrupt.cancel(false);
                    vm.spent+=System.nanoTime()-vm.started;
                }
                if (vm.memoryFault || lowMemory()) {
                    System.gc();
                    if (vm.memoryFault || lowMemory()) {
                        sessions.remove(id);
                        reply=MEMORY_FAULT;
                        vm=null;
                        System.gc();
                    }
                }
                if (reply.length>0 && reply[0].equals("halt")) sessions.remove(id);
            } catch (OutOfMemoryError exhausted) {
                sessions.remove(id);
                reply=MEMORY_FAULT;
                System.gc();
            } catch (Exception e) {
                sessions.remove(id);
                String message = String.valueOf(e.getMessage());
                reply = new String[]{"error",message.substring(0,Math.min(600,message.length()))};
            }
            Wire.write(out,reply);
        }
    }
}
