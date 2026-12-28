package com.hytaleinfinite.glyph;

import org.squiddev.cobalt.*;
import org.squiddev.cobalt.function.LibFunction;
import org.squiddev.cobalt.function.LuaInterpretedFunction;
import org.squiddev.cobalt.lib.DebugLib;
import static org.squiddev.cobalt.Constants.NIL;
import static org.squiddev.cobalt.ValueFactory.varargsOf;

/** Debuggers may inspect and edit guest frames. Keep the resident driver's
 * private state and host registry outside the guest debugging API. */
final class ScriptDebug {
    private ScriptDebug() {}

    static void install(LuaState state) throws LuaError {
        DebugLib.add(state);
        var debug=state.globals().rawget("debug").checkTable();
        var api=new LuaTable();
        for (var key:new String[]{"debug","getinfo","traceback","gethook","sethook","getmetatable","setmetatable"})
            api.rawset(key,debug.rawget(key));
        // Keep guest registry entries across calls without sharing any of
        // the host's Cobalt library registrations or another guest's tables.
        var registry=new LuaTable();
        api.rawset("getregistry",LibFunction.create(vm->registry));
        api.rawset("getlocal",LibFunction.createV(ScriptDebug::local));
        api.rawset("getupvalue",LibFunction.createV(ScriptDebug::upvalue));
        for (var key:new String[]{"setupvalue","upvalueid","upvaluejoin","setlocal","getfenv","setfenv"}) {
            var action=debug.rawget(key);
            api.rawset(key,LibFunction.createV((vm,args)->{
                if (key.equals("setlocal")) {
                    boolean specific=args.first().isThread();
                    var thread=specific?args.first().checkThread():vm.getCurrentThread();
                    var frame=thread.getDebugState().getFrame(args.arg(specific?2:1).checkInteger());
                    if (frame==null || resident(frame.func) || frame.stack==null) return NIL;
                    int index=args.arg(specific?3:2).checkInteger();
                    if (index<1 || index>frame.stack.length) return NIL;
                    var name=frame.getLocalName(index);
                    if (name==null) return NIL;
                    frame.stack[index-1]=args.arg(specific?4:3);
                    return name;
                } else if (resident(args.first()) || key.equals("upvaluejoin") && resident(args.arg(3))) return NIL;
                try { return org.squiddev.cobalt.function.Dispatch.invoke(vm,action,args); }
                catch (UnwindThrowable impossible) { throw new LuaError("Unexpected debug suspension"); }
            }));
        }
        LibFunction.setGlobalLibrary(state,"debug",api);
    }

    private static boolean resident(LuaValue value) {
        return value instanceof LuaInterpretedFunction fn && fn.getPrototype().source.toString().equals("@glyph");
    }

    private static Varargs pair(LuaString name,LuaValue value) {
        return name==null?NIL:varargsOf(name,value==null || resident(value)?NIL:value);
    }

    private static Varargs upvalue(LuaState state,Varargs args) throws LuaError {
        var function=args.first().checkFunction();
        int index=args.arg(2).checkInteger()-1;
        if (!(function instanceof LuaInterpretedFunction fn) || resident(fn) || index<0 || index>=fn.upvalues.length) return NIL;
        var captured=fn.getUpvalue(index);
        return pair(fn.getPrototype().getUpvalueName(index),captured==null?NIL:captured.getValue());
    }

    private static Varargs local(LuaState state,Varargs args) throws LuaError {
        int arg=1;
        var thread=args.first().isThread()?args.arg(arg++).checkThread():state.getCurrentThread();
        var target=args.arg(arg);
        int index=args.arg(arg+1).checkInteger();
        if (index<1) return NIL;
        if (target instanceof org.squiddev.cobalt.function.LuaFunction) {
            if (!(target instanceof LuaInterpretedFunction fn) || resident(fn)) return NIL;
            var code=fn.getPrototype();
            return index<=code.parameters && index<=code.locals.length?code.locals[index-1].name:NIL;
        }
        int level=target.checkInteger();
        if (level<0) throw new LuaError("level out of range");
        var frame=thread.getDebugState().getFrame(level);
        if (frame==null) throw new LuaError("level out of range");
        if (resident(frame.func) || frame.stack==null || index>frame.stack.length) return NIL;
        return pair(frame.getLocalName(index),frame.stack[index-1]);
    }
}
