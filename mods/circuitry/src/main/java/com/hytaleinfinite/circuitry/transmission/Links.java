package com.hytaleinfinite.circuitry.transmission;

import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Saved ends of a physical link. Both endpoints must attest to the same connection. In
 * particular, a new block placed at the old address doesn't automatically join its network.
 */
final class Links {
    private final int limit;
    private long[] pairs = {};

    Links() { this(Integer.MAX_VALUE); }

    Links(int limit) {
        this.limit = limit;
    }

    int count() { return pairs.length / 2; }
    long position(int index) { return pairs[2 * index]; }
    long key(int index) { return pairs[2 * index + 1]; }

    long keyTo(long target) {
        for (int i = 0; i < count(); i++) {
            if (position(i) == target) {
                return key(i);
            }
        }
        return 0;
    }

    boolean join(long here, Links other, long there) {
        if (here == there || count() >= limit || other.count() >= other.limit
            || keyTo(there) != 0 || other.keyTo(here) != 0) {
            return false;
        }
        long key = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        add(there, key);
        other.add(here, key);
        return true;
    }

    private void add(long target, long key) {
        int next = pairs.length;
        pairs = Arrays.copyOf(pairs, next + 2);
        pairs[next] = target;
        pairs[next + 1] = key;
    }

    void forget(long target) {
        for (int i = 0; i < pairs.length; i += 2) {
            if (pairs[i] == target) {
                System.arraycopy(pairs, i + 2, pairs, i, pairs.length - i - 2);
                pairs = Arrays.copyOf(pairs, pairs.length - 2);
                return;
            }
        }
    }

    long[] save() { return pairs.clone(); }

    boolean matches(Links other) { return other != null && Arrays.equals(pairs, other.pairs); }

    Links copy() {
        var result = new Links(limit);
        result.pairs = save();
        return result;
    }

    void restore(long[] saved) {
        pairs = new long[0];
        for (int i = 0; i + 1 < saved.length && count() < limit; i += 2) {
            if (saved[i + 1] != 0 && keyTo(saved[i]) == 0) {
                add(saved[i], saved[i + 1]);
            }
        }
    }
}
