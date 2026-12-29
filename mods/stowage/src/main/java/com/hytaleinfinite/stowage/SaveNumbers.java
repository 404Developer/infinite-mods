package com.hytaleinfinite.stowage;

import org.bson.BsonDocument;
import org.bson.BsonInt64;

/** Player storage is JSON. The same signed integer may return as Int32 after a save.
 * Widen only known long fields without changing the live item, accepting floats or filling omissions. */
final class SaveNumbers {
    static BsonDocument widen(BsonDocument data, String field) {
        if (!data.isInt32(field)) return data;
        var copy = new BsonDocument();
        copy.putAll(data);
        copy.put(field, new BsonInt64(data.getInt32(field).getValue()));
        return copy;
    }

    static BsonDocument fitting(BsonDocument data) {
        if (!data.isDocument("Unit")) return data;
        var unit = data.getDocument("Unit");
        var expanded = widen(unit, "Stored");
        if (unit == expanded) return data;
        var copy = new BsonDocument();
        copy.putAll(data);
        copy.put("Unit", expanded);
        return copy;
    }
}
