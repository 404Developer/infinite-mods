package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.kinetic.fluid.FluidSet;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.Base64;
import javax.annotation.Nullable;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

/** Detached selector stored in one timetable row. No hotbar slot is consulted during service. */
public final class DepartureFilter {
    private static final int MAX_BYTES = 12 * 1024;
    private final String value;
    private final HandlingFilter rule;
    @Nullable private final FluidSet liquids;

    private DepartureFilter(String saved, HandlingFilter rule, boolean fluid) {
        if (rule == null || !rule.ready()) throw new IllegalArgumentException("Incomplete departure filter");
        this.value = saved;
        this.rule = rule;
        this.liquids = fluid ? FluidSet.from(rule) : null;
        if (fluid && liquids == null) throw new IllegalArgumentException("Choose filled containers for fluid checks");
    }

    static DepartureFilter sample(ItemStack source, boolean fluid) {
        if (ItemStack.isEmpty(source)) throw new IllegalArgumentException("Choose a filled slot");
        var rule = RoutingTools.card(source) ? HandlingFilter.read(source) : new HandlingFilter().sample(source);
        if (!rule.ready()) throw new IllegalArgumentException("Incomplete departure filter");
        var doc = HandlingFilter.CODEC.encode(rule, new ExtraInfo()).asDocument();
        var raw = new RawBsonDocument(doc, new BsonDocumentCodec()).getByteBuffer();
        if (raw.remaining() > MAX_BYTES) throw new IllegalArgumentException("Departure filter is too large");
        byte[] bytes = new byte[raw.remaining()];
        raw.get(bytes);
        return decode(Base64.getEncoder().encodeToString(bytes), fluid);
    }

    static DepartureFilter decode(String saved, boolean fluid) {
        if (saved.isEmpty() || saved.length() > MAX_BYTES * 4 / 3)
            throw new IllegalArgumentException("Invalid departure filter length");
        try {
            var bytes = Base64.getDecoder().decode(saved);
            var rule = HandlingFilter.CODEC.decode(new RawBsonDocument(bytes), new ExtraInfo());
            return new DepartureFilter(saved, rule, fluid);
        } catch (RuntimeException malformed) {
            throw new IllegalArgumentException("Invalid departure filter", malformed);
        }
    }

    boolean fluid() { return liquids != null; }
    String encoded() { return value; }
    String label() { return rule.describe(); }
    public boolean matches(ItemStack item) { return liquids == null && !ItemStack.isEmpty(item) && rule.accepts(item); }
    public boolean matches(String liquid) { return liquids != null && liquids.allows(liquid); }
    @Override public int hashCode() { return 31 * value.hashCode() + Boolean.hashCode(fluid()); }
    @Override public boolean equals(Object other) {
        return other instanceof DepartureFilter f && value.equals(f.value) && fluid() == f.fluid();
    }
}
