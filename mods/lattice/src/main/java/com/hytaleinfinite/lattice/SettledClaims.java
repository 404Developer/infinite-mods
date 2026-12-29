package com.hytaleinfinite.lattice;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** A strict shipment closes at both ends. Keep its ID with the device whose
 * inventory changed, so either endpoint can prove delivery after an uneven save.
 * A published history must remain immutable while other worlds read it. */
final class SettledClaims {
    private static final int LIMIT=256;

    private SettledClaims() {}

    static Set<UUID> history(Collection<UUID> values) {
        var ordered=new LinkedHashSet<>(values);
        while (ordered.size()>LIMIT) ordered.removeFirst();
        return Collections.unmodifiableSet(ordered);
    }

    static void remember(Device d,UUID claim) {
        if (claim==null || d.settled.contains(claim)) return;
        var keys=new LinkedHashSet<>(d.settled);
        keys.add(claim);
        if (keys.size()>LIMIT) keys.removeFirst();
        d.settled=Collections.unmodifiableSet(keys);
    }

    static void paid(Device provider) {
        remember(provider,provider.linkedClaim);
        provider.linkedClaim=null;
        provider.linkedDue=null;
        provider.linkedSession=null;
    }
}
