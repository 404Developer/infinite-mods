package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import javax.annotation.Nullable;

/**
 * Shared by the Rune Infuser and Soul Crucible. Providers register the reader and writer for their
 * own item metadata, retaining control of the gameplay effect. Callbacks must be pure, work on
 * individual stacks and tolerate unfamiliar items. Close registrations when unloading a provider.
 */
public final class Enchantments {
    public static final String BOOK = "Circuitry_Rune_Book";
    private static final int MAX_WEIGHT = 1000;
    private static final int MAX_RANK = 255;
    static final int MAX_INFUSION_STEPS = 1 + 5 * MAX_WEIGHT * MAX_RANK;
    private static final String BOOK_ID = "CircuitryBookDesign";
    private static final String BOOK_RANK = "CircuitryBookRank";
    private static final Map<String, Design> DESIGNS = new LinkedHashMap<>();
    private static volatile List<Design> choices;
    private static final Map<String, Function<ItemStack, Stored>> BOOKS = new ConcurrentHashMap<>();

    private Enchantments() {}

    /** A reader returns zero for an unenchanted target. A writer sets an absolute rank. */
    public record Design(String id, String title, String detail, int normal, int weight,
                         Predicate<ItemStack> supports, ToIntFunction<ItemStack> read,
                         BiFunction<ItemStack, Integer, ItemStack> write) {
        public Design {
            if (id == null || id.length() > 128 || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                    || title == null || title.isBlank() || detail == null || normal < 1 || normal > MAX_RANK
                    || weight < 1 || weight > MAX_WEIGHT) throw new IllegalArgumentException("Invalid enchantment " + id);
            Objects.requireNonNull(supports);
            Objects.requireNonNull(read);
            Objects.requireNonNull(write);
        }

        public int level(@Nullable ItemStack item) {
            if (!single(item)) return 0;
            if (BOOK.equals(item.getItemId())) {
                var inscription = stored(item);
                return inscription != null && inscription.id.equals(id) ? inscription.rank : 0;
            }
            try {
                int rank = read.applyAsInt(item);
                return rank < 0 || rank > MAX_RANK ? -1 : rank;
            } catch (RuntimeException unavailable) {
                // An unreadable rank must never look like a fresh item.
                return -1;
            }
        }

        boolean accepts(ItemStack item) {
            try {
                return supports.test(item);
            } catch (RuntimeException unavailable) {
                return false;
            }
        }

        int price(int rank, boolean crucible) {
            if (rank < 1 || rank > MAX_RANK || !crucible && rank > normal) return 0;
            if (!crucible) return 1 + 5 * weight * rank;
            int cost = 2 * weight * rank;
            return rank <= normal ? cost : 50 + (int) Math.pow(2 * cost, 1.15);
        }
    }

    public record Stored(String id, int rank) {}
    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    static {
        for (var glyph : Glyph.values()) {
            var design = new Design(id(glyph), glyph.title, glyph.detail, glyph.normal, glyph.weight,
                glyph::supports, glyph::read, glyph::write);
            DESIGNS.put(design.id, design);
        }
        choices = List.copyOf(DESIGNS.values());
    }

    static String id(Glyph glyph) {
        return "circuitry:" + glyph.name().toLowerCase(Locale.ROOT);
    }

    /** Save the identifier, never an ordinal. Older controllers stored the bare glyph name. */
    static String canonical(String saved) {
        for (var glyph : Glyph.values()) if (glyph.name().equals(saved)) return id(glyph);
        return saved;
    }

    public static synchronized Registration register(Design design) {
        if (DESIGNS.putIfAbsent(design.id, design) != null) {
            throw new IllegalArgumentException("Already registered " + design.id);
        }
        choices = List.copyOf(DESIGNS.values());
        return () -> {
            synchronized (Enchantments.class) {
                if (DESIGNS.get(design.id) != design) return;
                DESIGNS.remove(design.id);
                choices = List.copyOf(DESIGNS.values());
            }
        };
    }

    /** A provider with its own enchanted book item can expose its first stored enchantment. */
    public static Registration registerBook(String itemId, Function<ItemStack, Stored> read) {
        if (itemId.isBlank() || BOOK.equals(itemId)) throw new IllegalArgumentException("Invalid book " + itemId);
        Objects.requireNonNull(read);
        Function<ItemStack, Stored> adapter = read::apply;
        if (BOOKS.putIfAbsent(itemId, adapter) != null) throw new IllegalArgumentException("Already registered " + itemId);
        return () -> BOOKS.remove(itemId, adapter);
    }

    public static List<Design> choices() { return choices; }

    /** A full book can override ordinary affinity. Count its applied result, never a stored inscription. */
    public static boolean appliedAtLeast(@Nullable ItemStack gear, int rank) {
        if (rank < 1 || !single(gear) || book(gear)) return false;
        for (var design : choices) {
            if (design.level(gear) >= rank) return true;
        }
        return false;
    }

    @Nullable public static Design find(String id) {
        for (var design : choices) if (design.id.equals(id)) return design;
        return null;
    }

    static boolean single(@Nullable ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getQuantity() == 1 && item.getItem() != Item.UNKNOWN;
    }

    static boolean book(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (BOOK.equals(stack.getItemId()) || BOOKS.containsKey(stack.getItemId()));
    }

    @Nullable public static Stored stored(@Nullable ItemStack book) {
        if (!single(book)) return null;
        try {
            if (BOOK.equals(book.getItemId())) {
                var id = book.getFromMetadataOrNull(BOOK_ID, Codec.STRING);
                var rank = book.getFromMetadataOrNull(BOOK_RANK, Codec.INTEGER);
                return id != null && rank != null && rank > 0 && rank <= MAX_RANK ? new Stored(id, rank) : null;
            }
            var read = BOOKS.get(book.getItemId());
            if (read == null) return null;
            var data = read.apply(book);
            return data != null && data.id != null && data.rank > 0 && data.rank <= MAX_RANK ? data : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** An invalid inscription must never be treated as a blank page. */
    private static boolean writable(ItemStack book, Design design) {
        try {
            var id = book.getFromMetadataOrNull(BOOK_ID, Codec.STRING);
            var rank = book.getFromMetadataOrNull(BOOK_RANK, Codec.INTEGER);
            if (id == null || rank == null) return id == null && rank == null;
            return id.equals(design.id) && rank > 0 && rank < design.normal;
        } catch (RuntimeException malformed) {
            return false;
        }
    }

    private static ItemStack inscribe(ItemStack book, Design design, int rank) {
        var name = Message.join(book.getItem().getTranslationMessage(), Message.raw(" · " + design.title + " " + rank));
        var text = Message.translation(rank == design.normal ? "circuitry.soul.bookFull" : "circuitry.soul.bookMore")
            .param("rank", rank).param("limit", design.normal);
        return book.withMetadata(BOOK_ID, Codec.STRING, design.id).withMetadata(BOOK_RANK, Codec.INTEGER, rank)
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(name, text));
    }

    /** A full book overrides affinity. It is spent only when the target exceeds the ordinary limit. */
    record Binding(Design design, int rank, int souls, boolean spendReagent) {
        @Nullable ItemStack finish(ItemStack target) {
            if (BOOK.equals(target.getItemId())) return inscribe(target, design, rank);
            try {
                var result = design.write.apply(target, rank);
                return single(result) && target.getItemId().equals(result.getItemId()) && design.level(result) == rank
                    ? result : null;
            } catch (RuntimeException unavailable) {
                return null;
            }
        }
    }

    static boolean infusable(ItemStack target) {
        if (!single(target)) return false;
        if (book(target)) return BOOK.equals(target.getItemId());
        for (var design : choices) if (design.accepts(target)) return true;
        return false;
    }

    /** Explicit browsing may skip unsuitable glyphs. Inserting gear never changes a saved selection. */
    @Nullable static Design browse(String current, int delta, @Nullable ItemStack target) {
        var all = choices;
        var selected = find(current);
        int index = selected == null ? -1 : all.indexOf(selected);
        if (index < 0 && delta < 0) index = 0;
        int start = Math.floorMod((long) index + delta, all.size());
        for (int i = 0; i < all.size(); i++) {
            var candidate = all.get(Math.floorMod(start + i * Integer.signum(delta), all.size()));
            if (ItemStack.isEmpty(target) || (book(target)
                    ? BOOK.equals(target.getItemId()) && writable(target, candidate) : candidate.accepts(target))) {
                return candidate;
            }
        }
        return null;
    }

    @Nullable static Binding plan(@Nullable Design selected, @Nullable ItemStack target,
                                  @Nullable ItemStack reagent, boolean crucible) {
        if (selected == null || !single(target)) return null;
        boolean fromBook = crucible && book(reagent);
        if (fromBook) {
            var inscription = stored(reagent);
            if (inscription == null || !selected.id.equals(inscription.id) || inscription.rank != selected.normal
                    || book(target)) return null;
        } else if (BOOK.equals(target.getItemId())) {
            if (crucible || !writable(target, selected)) return null;
        } else if (!selected.accepts(target)) return null;
        int level = selected.level(target);
        int price = selected.price(level + 1, crucible);
        if (price == 0) return null;
        return new Binding(selected, level + 1, price, crucible && (!fromBook || level >= selected.normal));
    }
}
