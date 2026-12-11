package com.hytaleinfinite.api.item;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * How far a stack lying somewhere has got with a {@link Treatment}. Keep one with each stack that
 * can be treated, and save it with it ({@link #CODEC}), so that it carries on where it was.
 */
public final class Treated {
    public static final BuilderCodec<Treated> CODEC = BuilderCodec.builder(Treated.class, Treated::new)
        .documentation("How far a stack has got with being treated where it lies.")
        .append(new KeyedCodec<>("By", Codec.STRING), (t, v) -> t.by = v, t -> t.by)
        .documentation("The treatment it's under.")
        .add()
        .append(new KeyedCodec<>("Of", Codec.STRING), (t, v) -> t.of = v, t -> t.of)
        .documentation("The item it was started on.")
        .add()
        .append(new KeyedCodec<>("Left", Codec.INTEGER), (t, v) -> t.left = v, t -> t.left)
        .documentation("Ticks it has left; -1 once there's nothing more to do.")
        .add()
        .build();

    /** The treatment it's under, or null for none. */
    @Nullable
    private String by;
    /** The item it was started on: another put in its place starts again. */
    @Nullable
    private String of;
    /** Ticks it has left; -1 once there's nothing more to do. */
    private int left = -1;

    public Treated() {}

    public Treated(@Nonnull Treated other) {
        by = other.by;
        of = other.of;
        left = other.left;
    }

    /**
     * A tick of a treatment on a stack: what the stack becomes, in the tick it's done; null in the
     * ticks before and after, and if the treatment does nothing to it. Under a new treatment, or
     * for a new item, it starts from the beginning, and that tick only starts it. What it becomes
     * isn't treated again, until it comes under another treatment.
     *
     * @param treatment what it's under now: null for nothing
     */
    @Nullable
    public List<ItemStack> tick(@Nonnull ItemStack stack, @Nullable Treatment treatment) {
        String id = treatment == null ? null : treatment.id();
        if (!Objects.equals(id, by) || !Objects.equals(stack.getItemId(), of)) {
            by = id;
            of = stack.getItemId();
            left = treatment != null && treatment.treats(stack) ? treatment.ticks(stack) : -1;
            return null;
        }
        if (treatment == null || left < 0 || left-- > 0) {
            return null;
        }
        List<ItemStack> made = treatment.result(stack);
        of = made.isEmpty() ? null : made.getFirst().getItemId();
        return made;
    }

    /** Whether it's being treated, with more to do. */
    public boolean isUnderway() {
        return by != null && left >= 0;
    }

    /** The treatment it's under, or null. */
    @Nullable
    public String by() {
        return by;
    }

    /** Ticks it has left, or -1. */
    public int left() {
        return left;
    }
}
