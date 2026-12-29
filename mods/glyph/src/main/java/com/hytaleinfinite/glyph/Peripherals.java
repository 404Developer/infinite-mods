package com.hytaleinfinite.glyph;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * Opt-in peripherals for Hytale plugins. Resolve a block face on the world thread.
 * A lookup is a read-only probe and may be repeated. Method arguments and return
 * values are ordered arrays of JSON-compatible Lua values. In a hub, all child
 * devices belong to the same block and share that block's permissions.
 */
public final class Peripherals {
    private Peripherals() {}
    private static final System.Logger LOG=System.getLogger(Peripherals.class.getName());
    private static final boolean LOG_CALL_ERRORS=!"false".equalsIgnoreCase(System.getProperty("infinite.glyph.logComputerErrors"));
    private static final List<Lookup> lookups=new CopyOnWriteArrayList<>();
    private static final List<Lookup> inventories=new CopyOnWriteArrayList<>();
    private static final Map<String,RoverDevice> roverDevices=new java.util.concurrent.ConcurrentHashMap<>();

    /** Opaque variant used by list and getItemDetail. A plain stack uses the empty string. */
    public static String itemVariant(com.hypixel.hytale.server.core.inventory.ItemStack stack) {
        return ItemVariant.of(stack);
    }

    @FunctionalInterface
    public interface RoverDevice {
        /** Called on the owning world thread. A moving Rover may have a new node since the last call. */
        Device connect(GlyphNode rover,String side,com.hypixel.hytale.server.core.inventory.ItemStack module);
    }

    /** Register an add-on's item as a peripheral upgrade on either Rover mount. */
    public static Registration registerRover(String item,RoverDevice provider) {
        Objects.requireNonNull(provider);
        if (item==null || item.isBlank() || item.startsWith("Glyph_") || Equipment.form(item)!=0
                || roverDevices.putIfAbsent(item,provider)!=null) throw new IllegalArgumentException("Invalid or busy upgrade ID");
        return ()->roverDevices.remove(item,provider);
    }
    static RoverDevice rover(String item) { return roverDevices.get(item); }
    private static final Pattern NAME=Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");
    private static final Set<String> RESERVED=Set.of("computer","modem","drive","printer","redstone_relay",
        "command","turtle","speaker","monitor","inventory","energy_storage","fluid_storage","kinetic","workbench");
    private static final Set<String> HUB_METHODS=Set.of("getNamesRemote","isPresentRemote","getMethodsRemote",
        "getTypeRemote","hasTypeRemote","callRemote");

    @FunctionalInterface
    public interface Lookup {
        /** Return null for blocks owned by another provider. */
        Device find(World world,int x,int y,int z,Direction face);
    }

    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    @FunctionalInterface
    public interface Method {
        /** Return an empty array for no results. Throw IllegalArgumentException for a player-facing error. */
        JsonArray call(int computerId,JsonArray arguments);
    }

    /**
     * Return live functions from this device. Each result is the name of a
     * registered method, a JSON object mapping field names to method names,
     * or null. Lua binds the names to the usual checked peripheral calls.
     */
    public static Method references(Method factory) {
        return new References(Objects.requireNonNull(factory));
    }

    private record References(Method factory) implements Method {
        @Override public JsonArray call(int id,JsonArray arguments) {
            return factory.call(id,arguments);
        }
    }

    /** A provider may use a simple device or expose individually named devices through a hub. */
    public record Device(String type,Map<String,Method> methods,Map<String,Device> remotes) {
        public Device(String type,Map<String,Method> methods) { this(type,methods,Map.of()); }
        public static Device hub(Map<String,Device> remotes) { return new Device("peripheral_hub",Map.of(),remotes); }

        public Device {
            if (!NAME.matcher(type).matches() || RESERVED.contains(type))
                throw new IllegalArgumentException("Choose a distinct peripheral type");
            if (methods.size()>64 || remotes.size()>128) throw new IllegalArgumentException("Peripheral too large");
            if (!type.equals("peripheral_hub") && !remotes.isEmpty()) throw new IllegalArgumentException("Expected a hub");
            for (String key:methods.keySet()) if (!NAME.matcher(key).matches() || HUB_METHODS.contains(key))
                throw new IllegalArgumentException("Invalid peripheral method "+key);
            for (var entry:remotes.entrySet()) {
                String key=entry.getKey();
                if (!NAME.matcher(key).matches() || Devices.SIDES.contains(key) || entry.getValue().type.equals("peripheral_hub"))
                    throw new IllegalArgumentException("Invalid remote device "+key);
            }
            methods=Map.copyOf(methods);
            remotes=Map.copyOf(remotes);
        }

        String names() { return String.join(" ",new TreeSet<>(methods.keySet())); }

        String[] invoke(int computer,String[] request) {
            try {
                return dispatch(computer,request);
            } catch (IllegalArgumentException failure) {
                throw failure;
            } catch (RuntimeException failure) {
                if (LOG_CALL_ERRORS) FailureReport.log(LOG,System.Logger.Level.WARNING,"Failed to call peripheral "+type,failure);
                throw new IllegalArgumentException("Peripheral call failed",failure);
            }
        }

        private boolean defined(JsonElement value) {
            return value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                && methods.containsKey(value.getAsString());
        }

        private boolean validReference(JsonElement value) {
            if (!value.isJsonObject()) return defined(value);
            var entries=value.getAsJsonObject().entrySet();
            if (entries.size()>64) return false;
            for (var entry:entries)
                if (!NAME.matcher(entry.getKey()).matches() || !defined(entry.getValue())) return false;
            return true;
        }

        private String[] dispatch(int computer,String[] request) {
            Method action=methods.get(request[3]);
            if (action==null) throw new IllegalArgumentException("No such peripheral method");
            if (request.length>260) throw new IllegalArgumentException("Too many peripheral arguments");
            var arguments=new JsonArray();
            for (int i=4;i<request.length;i++) arguments.add(JsonParser.parseString(request[i]));
            JsonArray result=action.call(computer,arguments);
            if (result==null || result.size()>256) throw new IllegalArgumentException("Invalid peripheral result");
            var values=new ArrayList<String>();
            int remaining=262144;
            for (var element:result) {
                boolean binding=action instanceof References && !element.isJsonNull();
                if (binding && !validReference(element)) throw new IllegalArgumentException("Invalid peripheral method reference");
                String json=element.toString();
                // An ordinary JSON result cannot start with an unquoted @.
                if (binding) json="@"+json;
                if ((remaining-=json.length())<0) throw new IllegalArgumentException("Peripheral reply too large");
                values.add(json);
            }
            return Machine.strings(values);
        }
    }

    /** Retain the registration and close it when the plugin stops. */
    public static Registration register(Lookup lookup) {
        return register(lookups,lookup);
    }

    /**
     * Offer extra read methods on an existing generic inventory without changing its primary
     * type or Link Port address. Explicit devices take precedence. Disabling either inventory
     * listing or detail on the server disables these catalogues too.
     */
    public static Registration registerInventory(Lookup lookup) {
        return register(inventories,lookup);
    }

    private static Registration register(List<Lookup> providers,Lookup lookup) {
        Objects.requireNonNull(lookup);
        Lookup registered=lookup::find;
        providers.add(registered);
        return ()->providers.remove(registered);
    }

    static Device find(World world,int x,int y,int z,Direction face) {
        return find(lookups,world,x,y,z,face);
    }

    static Device inventory(World world,int x,int y,int z,Direction face) {
        if (inventories.isEmpty() || !GenericMethods.allowed("list") || !GenericMethods.allowed("getItemDetail")) return null;
        return find(inventories,world,x,y,z,face);
    }

    private static Device find(List<Lookup> providers,World world,int x,int y,int z,Direction face) {
        for (var lookup:providers) {
            try {
                var device=lookup.find(world,x,y,z,face);
                if (device!=null) return device;
            } catch (RuntimeException failure) {
                if (providers.remove(lookup)) FailureReport.log(LOG,System.Logger.Level.WARNING,"Disabled failed peripheral lookup",failure);
            }
        }
        return null;
    }
}
