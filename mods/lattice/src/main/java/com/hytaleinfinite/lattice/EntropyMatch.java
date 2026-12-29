package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.bson.BsonDocument;
import org.bson.BsonValue;

/** Compile a server recipe once. Rotation and level comparisons are numeric,
 * while named states use their natural string order. */
final class EntropyMatch {
    private enum Field {
        State, Rotation, Level, Source;

        String parse(BsonValue raw) {
            if (raw==null || !raw.isString() || raw.asString().getValue().isBlank())
                throw new IllegalArgumentException(name()+" needs a non-empty string");
            String text=raw.asString().getValue();
            if (this==Source && !text.equals("true") && !text.equals("false"))
                throw new IllegalArgumentException("Source must be true or false");
            if (this==Rotation || this==Level) {
                int n;
                try { n=Integer.parseInt(text); }
                catch (NumberFormatException invalid) { throw new IllegalArgumentException(name()+" needs a whole number"); }
                if (this==Rotation ? n<0 || n>=RotationTuple.VALUES.length : n<1 || n>9)
                    throw new IllegalArgumentException(name()+" out of range");
                return Integer.toString(n);
            }
            return text;
        }

        int compare(String left,String right) {
            return this==Level || this==Rotation ? Integer.compare(Integer.parseInt(left),Integer.parseInt(right))
                : left.compareTo(right);
        }

        Predicate<String> predicate(BsonValue data) {
            if (data.isString()) return parse(data)::equals;
            if (data.isArray() && !data.asArray().isEmpty()) {
                var list=data.asArray().stream().map(this::parse).toList();
                return list::contains;
            }
            if (data.isDocument()) {
                var bounds=data.asDocument();
                if (!bounds.isEmpty() && bounds.keySet().stream().allMatch(k->k.equals("min") || k.equals("max"))) {
                    String min=bounds.containsKey("min") ? parse(bounds.get("min")) : null;
                    String max=bounds.containsKey("max") ? parse(bounds.get("max")) : null;
                    if (min!=null && max!=null && compare(min,max)>0)
                        throw new IllegalArgumentException(name()+" minimum exceeds maximum");
                    return value->(min==null || compare(min,value)<=0) && (max==null || compare(value,max)<=0);
                }
            }
            throw new IllegalArgumentException(name()+" needs a string, nonempty alternatives or min/max bounds");
        }
    }

    private record Test(Field field,Predicate<String> predicate) {}
    private final List<Test> tests=new ArrayList<>();

    EntropyMatch(BsonDocument data,boolean solid,boolean liquid) {
        if (data==null) return;
        for (var entry:data.entrySet()) {
            var field=Field.valueOf(entry.getKey());
            boolean fluidField=field==Field.Level || field==Field.Source;
            if (fluidField ? !liquid : !solid)
                throw new IllegalArgumentException(field+" does not apply to this input");
            tests.add(new Test(field,field.predicate(entry.getValue())));
        }
    }

    boolean matches(String state,int rotation,int level,boolean source) {
        for (var test:tests) {
            String value=switch (test.field) {
                case State -> state;
                case Rotation -> Integer.toString(rotation);
                case Level -> Integer.toString(level);
                case Source -> Boolean.toString(source);
            };
            if (value==null || !test.predicate.test(value)) return false;
        }
        return true;
    }
}
