package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Explicit, lossless conversions only. A form can belong to just one chain. */
public final class Compaction {
    private Compaction() {}
    public interface Registration extends AutoCloseable { @Override void close(); }
    private record Book(Map<String, Recipe> forms, long revision) {}
    private static volatile Book book = new Book(Map.of(), 0);
    static long revision() { return book.revision; }

    public record Recipe(String id, List<String> items, List<Integer> ratios) {
        public Recipe {
            items = List.copyOf(items);
            ratios = List.copyOf(ratios);
            if (id == null || !id.matches("[a-zA-Z0-9_.-]{1,64}:[a-zA-Z0-9_.-]{1,64}")
                    || items.size() < 2 || items.size() > 3 || ratios.size() != items.size() - 1
                    || new HashSet<>(items).size() != items.size()
                    || items.stream().anyMatch(i -> !i.matches("[a-zA-Z0-9_.:-]{1,160}"))
                    || ratios.stream().anyMatch(r -> r < 2 || r > 64)) {
                throw new IllegalArgumentException("Invalid or cyclic compaction chain");
            }
        }
        int weight(int form) {
            int n = 1;
            for (int i = 0; i < form; i++) n *= ratios.get(i);
            return n;
        }
        String signature() { return id + "/" + String.join("/", items) + "/" + ratios; }
    }

    static {
        register(new Recipe("Stowage:Fibre", List.of(Compactor.FIBRE, Compactor.BALE), List.of(4)));
        for (String metal : List.of("Copper", "Iron", "Gold")) {
            register(new Recipe("Stowage:" + metal, List.of("Ingredient_Bar_" + metal,
                "Stowage_" + metal + "_Bundle", "Stowage_" + metal + "_Crate"), List.of(9, 9)));
        }
    }

    /** Register lower forms first, with one integer price per adjacent pair. */
    public static synchronized Registration register(Recipe chain) {
        var forms = book.forms;
        if (forms.values().stream().anyMatch(r -> r.id.equals(chain.id))
                || chain.items.stream().anyMatch(forms::containsKey)) {
            throw new IllegalArgumentException("Overlapping compaction chain " + chain.id);
        }
        var next = new HashMap<>(forms);
        for (var item : chain.items) next.put(item, chain);
        book = new Book(Map.copyOf(next), book.revision+1);
        var active = new java.util.concurrent.atomic.AtomicBoolean(true);
        return () -> {
            synchronized (Compaction.class) {
                if (!active.compareAndSet(true,false)) return;
                var copy = new HashMap<>(book.forms);
                copy.values().removeIf(r -> r == chain);
                book = new Book(Map.copyOf(copy), book.revision+1);
            }
        };
    }

    static Recipe lookup(String id) { return book.forms.get(id); }

    static Recipe eligible(ItemStack item, int width) {
        if (!Cargo.allowed(item)) return null;
        var chain = lookup(item.getItemId());
        if (chain == null || width > chain.items.size() || chain.items.indexOf(item.getItemId()) >= width
                || !new ItemStack(item.getItemId(), item.getQuantity()).equals(item)) return null;
        for (int i = 0; i < width; i++) {
            var form = new ItemStack(chain.items.get(i));
            if (!Cargo.allowed(form) || form.getItem().getMaxStack() <= 1) return null;
        }
        return chain;
    }
}
