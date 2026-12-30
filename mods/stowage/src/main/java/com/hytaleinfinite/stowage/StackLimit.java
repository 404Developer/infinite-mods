package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** A single fitting keeps its historic save key. A product names all active
 * factors, including repeats, in a stable order independent of socket order. */
sealed interface StackLimit permits StackScale, StackLimit.Product {
    String name();
    int limit(ItemStack sample);

    static StackLimit decode(String key) {
        if ("Native".equals(key)) return null;
        if (key.length() > 100) throw new IllegalArgumentException("Too many stack factors");
        var parts = new ArrayList<StackScale>();
        for (var part : key.split("[+]", -1)) parts.add(StackScale.valueOf(part));
        var result = product(parts);
        if (result == null || !result.name().equals(key)) throw new IllegalArgumentException("Non-canonical stack factors");
        return result;
    }

    static StackLimit product(List<StackScale> parts) {
        if (parts.isEmpty()) return null;
        if (parts.size() == 1) return parts.getFirst();
        // A top-tier limited barrel is the largest host. At five factors the
        // largest possible divisor is 32^5 and 32^5 * INT_MAX fits a signed long.
        if (parts.size() > 5) throw new IllegalArgumentException("Too many stack factors");
        long divisor = 1;
        for (var part : parts) divisor = Math.multiplyExact(divisor, part.denominator);
        long cap = Math.multiplyExact(divisor, Integer.MAX_VALUE);
        long factor = 1;
        for (var part : parts) factor = factor > cap / part.numerator ? cap : factor * part.numerator;
        String key = parts.stream().sorted().map(StackScale::name).collect(Collectors.joining("+"));
        return new Product(key, factor, divisor);
    }

    record Product(String name, long factor, long divisor) implements StackLimit {
        @Override public int limit(ItemStack item) {
            int normal = item.getItem().getMaxStack();
            if (normal <= 1 || !Cargo.stackCandidate(item.withQuantity(1))) return normal;
            if (factor > divisor * Integer.MAX_VALUE / normal) return Integer.MAX_VALUE;
            return (int)Math.max(1L, normal * factor / divisor);
        }
    }
}
