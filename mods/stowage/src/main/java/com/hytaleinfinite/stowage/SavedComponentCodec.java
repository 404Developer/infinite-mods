package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.bson.BsonDocument;
import org.bson.BsonValue;

/** A component must survive a world save even when this installation cannot understand
 * all of it. Keep the original BSON on failed or lossy reads, before a default can replace it. */
final class SavedComponentCodec<T> extends BuilderCodec<T> {
    private final Function<T, BsonDocument> original;
    private final BiConsumer<T, BsonDocument> freeze;

    SavedComponentCodec(BuilderBase<T, ?> builder, Function<T, BsonDocument> original,
                        BiConsumer<T, BsonDocument> freeze) {
        super(builder);
        this.original = original;
        this.freeze = freeze;
    }

    @Override public void decode(BsonValue value, T target, ExtraInfo info) {
        var raw = value.asDocument();
        if (!raw.containsKey(RecoveryShell.RECOVERY) && (!raw.containsKey("Version")
                || raw.isInt32("Version") && raw.getInt32("Version").getValue() == 1)) {
            try {
                super.decode(value, target, info);
                // A bare asset template has no persisted tray. New optional fields may
                // acquire defaults, but every field that was actually saved must survive.
                if (raw.size() == 1 && raw.isString("Kind") || raw.isEmpty()) return;
                var encoded = super.encode(target, new ExtraInfo());
                if (encoded.entrySet().containsAll(SaveNumbers.widen(raw, "Revision").entrySet())) return;
            } catch (RuntimeException unreadable) {
                // Keep the entire document. There is no safe subset to spill or edit.
            }
        }
        freeze.accept(target, raw.clone());
    }

    @Override public BsonDocument encode(T component, ExtraInfo info) {
        var raw = original.apply(component);
        return raw == null ? super.encode(component, info) : raw.clone();
    }
}
