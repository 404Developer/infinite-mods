package com.hytaleinfinite.lattice;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** A pack integration can share one registry across worlds. Register types in
 * dependency order, then bind it through NetworkView.services(). Each observed
 * network gets its own objects. The first binding freezes the registry. */
public final class NetworkServices {
    public enum Phase { WORLD_START, NETWORK_START, NETWORK_END, WORLD_END, REBUILD, READY, REMOVED }

    /** Optional lifecycle for a registered service. Runs on the owning world thread. */
    private static final java.util.Set<Phase> ALL=java.util.Set.of(Phase.values());

    @FunctionalInterface public interface Listener {
        /** Select notifications once when this service binds to its network. */
        default java.util.Set<Phase> phases() { return ALL; }
        void onPhase(Phase phase);
    }
    private record Binding(Class<?> type,Constructor<?> constructor) {}
    private final Map<Class<?>,Binding> bindings=new LinkedHashMap<>();
    private List<Binding> plan;

    /** A service needs exactly one public constructor. It can request the
     * NetworkView and any previously registered public service types. */
    public synchronized <T> NetworkServices register(Class<T> type,Class<? extends T> implementation) {
        if (plan!=null) throw new IllegalStateException("Registry already bound");
        Objects.requireNonNull(type);
        if (type==NetworkView.class || bindings.containsKey(type))
            throw new IllegalArgumentException("Duplicate or reserved service "+type.getName());
        var constructors=implementation.getConstructors();
        if (constructors.length!=1 || !Modifier.isPublic(implementation.getModifiers())
                || Modifier.isAbstract(implementation.getModifiers()) || !type.isAssignableFrom(implementation))
            throw new IllegalArgumentException("Network service "+implementation.getName()+" has "
                +constructors.length+" public constructors. Expected one on a public concrete class");
        var constructor=constructors[0];
        for (var dependency:constructor.getParameterTypes())
            if (dependency!=NetworkView.class && !bindings.containsKey(dependency))
                throw new IllegalArgumentException("Register "+dependency.getName()+" first");
        bindings.put(type,new Binding(type,constructor));
        return this;
    }

    private synchronized List<Binding> plan() {
        if (plan==null) plan=List.copyOf(bindings.values());
        return plan;
    }

    Map<Class<?>,Object> create(NetworkView network) {
        var instances=new LinkedHashMap<Class<?>,Object>();
        try {
            for (var binding:plan()) {
                var ctor=binding.constructor();
                var parameters=ctor.getParameterTypes();
                var args=new Object[parameters.length];
                for (int i=0;i<args.length;i++)
                    args[i]=parameters[i]==NetworkView.class ? network : instances.get(parameters[i]);
                instances.put(binding.type(),ctor.newInstance(args));
            }
            return Collections.unmodifiableMap(instances);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot initialize network services",failure);
        }
    }
}
