package com.hytaleinfinite.glyph;

import java.util.HashMap;
import java.util.Map;

/**
 * File identities for one live volume. The Dock owns the index for all its
 * clients. A computer carries its own index when a Rover moves. Only opened
 * paths are indexed, never their bytes or a list of every outstanding handle.
 */
final class FileLinks {
    private final Map<String,String> ids=new HashMap<>();
    private final Map<String,String> names=new HashMap<>();
    private long next;

    String open(String path) {
        return ids.computeIfAbsent(path,p->{
            String id=Long.toString(++next);
            names.put(id,p);
            return id;
        });
    }

    String path(String id) { return names.get(id); }

    /** Apply only after a successful transfer. A null destination unlinks the old files. */
    void relocate(String from,String to) {
        if (names.isEmpty()) return;
        String prefix=from+"/";
        for (var it=names.entrySet().iterator();it.hasNext();) {
            var entry=it.next();
            String path=entry.getValue();
            if (!path.equals(from) && !path.startsWith(prefix)) continue;
            ids.remove(path);
            if (to==null) it.remove();
            else {
                String dest=to+path.substring(from.length());
                entry.setValue(dest);
                ids.put(dest,entry.getKey());
            }
        }
    }
}
