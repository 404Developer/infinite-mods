package com.hytaleinfinite.glyph;

import com.google.gson.JsonElement;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Libraries offered by a server plugin to every computer. Use Peripherals for a
 * physical device instead. Methods run on the caller's world thread and must
 * only expose operations suitable for ordinary programs, including disk startup.
 * Register before boot and close the registration when unloading the plugin.
 */
public final class LuaApis {
    private LuaApis() {}
    private static final Pattern NAME=Pattern.compile("[a-zA-Z_][a-zA-Z_0-9]{0,63}");
    private static final Pattern MODULE=Pattern.compile(NAME.pattern()+"(?:\\."+NAME.pattern()+")*");
    private static final Set<String> RESERVED=Set.of(
        "_G","_ENV","_HOST","_VERSION","package","require","bit32","coroutine","debug","io","math","os",
        "string","table","utf8","cc","fs","term","turtle","commands","pocket","multishell","shell","http",
        "settings","disk","peripheral","rednet","redstone","rs","colors","colours","textutils","paintutils",
        "help","parallel","keys","vector","gps","window","arg","print","write","read","printError","sleep",
        "assert","error","getmetatable","ipairs","load","loadfile","dofile","next","pairs","pcall","rawequal",
        "rawget","rawlen","rawset","select","setmetatable","tonumber","tostring","type","xpcall","unpack",
        "and","break","do","else","elseif","end","false","for","function","goto","if","in","local","nil",
        "not","or","repeat","return","then","true","until","while");
    private record Entry(String global,String module,Peripherals.Device device) {}
    private static final Map<String,Entry> installed=new ConcurrentHashMap<>();
    private static long sequence;

    /**
     * Supply a global name, a require path, or both. Use null for an unused name.
     * Each method follows Peripherals.Method, including nil and references.
     * Registration changes take effect on boot. Removal disables existing calls immediately.
     */
    public static synchronized Peripherals.Registration register(String global,String module,
                                                                  Map<String,Peripherals.Method> methods) {
        if (global==null && module==null ||
                global!=null && (!NAME.matcher(global).matches() || RESERVED.contains(global)) ||
                module!=null && (module.length()>192 || !MODULE.matcher(module).matches()
                    || RESERVED.contains(module) || module.startsWith("cc.")))
            throw new IllegalArgumentException("Choose a distinct Lua API name");
        if (installed.size()>=64 || methods.isEmpty()) throw new IllegalArgumentException("Invalid Lua API size");
        for (var other:installed.values()) {
            if (global!=null && global.equals(other.global) || module!=null && module.equals(other.module))
                throw new IllegalArgumentException("Lua API name already registered");
        }
        var entry=new Entry(global,module,new Peripherals.Device("lua_api",methods));
        String key=Long.toString(++sequence);
        installed.put(key,entry);
        return ()->unregister(key);
    }

    private static synchronized void unregister(String key) {
        installed.remove(key);
    }

    /** The consecutive numeric prefix of an array argument, stopping at the first Lua nil. */
    public static int sequenceLength(JsonElement value) {
        if (value==null || !value.isJsonArray()) return 0;
        int n=0;
        for (var element:value.getAsJsonArray()) {
            if (element.isJsonNull()) break;
            n++;
        }
        return n;
    }

    // Keep only serials and public names in the session. A program cannot keep
    // a plugin loaded or accidentally bind to a later library with the same name.
    record Index(String description,Set<String> keys) {
        String[] call(int computer,String[] request) {
            var entry=keys.contains(request[1])?installed.get(request[1]):null;
            if (entry==null) throw new IllegalArgumentException("Lua API unavailable");
            return entry.device.invoke(computer,request);
        }
    }

    static synchronized Index snapshot() {
        var description=new StringBuilder();
        installed.forEach((key,entry)->description.append(key).append('|')
            .append(Objects.toString(entry.global,"")).append('|').append(Objects.toString(entry.module,""))
            .append('|').append(entry.device.names()).append('\n'));
        return new Index(description.toString(),Set.copyOf(installed.keySet()));
    }
}
