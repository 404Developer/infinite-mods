package com.hytaleinfinite.stowage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A port is an entrance only. Neither the port nor a connector owns a storage tray. */
enum NetworkNode {
    CONNECTOR("Store_Connector", 3), GROUP("Wall_Link", 3),
    INPUT("Store_Input", 2), OUTPUT("Store_Output", 1),
    IO("Store_IO", 0), ACCESS("Store_Access", 0);

    static final String RANGE = "Stowage_Range_Fitting";
    static final int MAX_LINKS = 256;
    // Old hubs can hold three paid fittings. Keep every one recoverable.
    static final int SAVED_FITTINGS = 3;
    static int reach() { return StowageSettings.current().reach(); }

    final String id;
    final int closed;
    private static final Map<String, NetworkNode> NODES = new LinkedHashMap<>();
    private static final Map<String, StoreKind> TYPES = new LinkedHashMap<>();
    NetworkNode(String name, int closed) {
        this.id = "Stowage_" + name;
        this.closed = closed;
    }

    static {
        for (var node : values()) {
            NODES.put(node.id, node);
            TYPES.put(node.id, new StoreKind(node.id, "Field", StoreKind.Family.CONTROLLER, 0, 0, 0));
        }
    }
    static NetworkNode of(String id) { return NODES.get(id); }
    static StoreKind kind(String id) { return TYPES.get(id); }
    static List<String> ids() { return List.copyOf(NODES.keySet()); }
    boolean entrance() { return closed != 3; }
}
