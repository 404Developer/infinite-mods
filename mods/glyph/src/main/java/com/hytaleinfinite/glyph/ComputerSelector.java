package com.hytaleinfinite.glyph;

import java.util.*;
import java.util.regex.Pattern;

/** Parse the command line without losing quoted labels or empty event arguments. */
final class ComputerSelector extends SelectorReader {
    private static final Pattern RADIUS=Pattern.compile("(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)");
    ComputerSelector(String source) { super(source); }
    private static final List<String> FIELDS=List.of("family","id","instance","label","distance");
    private static final List<String> FAMILIES=List.of("normal","advanced","command","gilded","runic");

    // Complete syntax only. The public queue command does not reveal the
    // directory of computers, their locations, labels or instance IDs.
    List<String> suggest() {
        if (source.startsWith("~")) return FAMILIES.stream().map(s->"~"+s).filter(s->s.startsWith(source)).toList();
        if ("@c[".startsWith(source) && source.length()<3) return List.of("@c[");
        if (!source.startsWith("@c[")) return List.of();
        pos=3;
        var options=new ArrayList<>(FIELDS);
        var filter=new Filter();
        try {
            while (true) {
                if (!more()) return options.stream().map(k->source+k).toList();
                int keyStart=pos;
                String key=token("=,]");
                if (!more() && !options.contains(key)) return options.stream()
                    .filter(k->k.startsWith(key)).map(k->source.substring(0,keyStart)+k).toList();
                if (!options.remove(key)) break;
                if (!more()) return List.of(source+"=");
                require('=');
                boolean has=more();
                int valueStart=pos;
                String value=has?token(",]"):"";
                if (!more() && key.equals("family") && !FAMILIES.contains(value)) {
                    return FAMILIES.stream().filter(s->s.startsWith(value)).map(s->source.substring(0,valueStart)+s).toList();
                }
                filter.option(key,value);
                if (!more()) return options.isEmpty()?List.of(source+"]"):List.of(source+",",source+"]");
                require(',');
            }
        } catch (IllegalArgumentException ignored) {
            // No useful continuation for an incomplete quoted label or a bad value.
        }
        return List.of();
    }

    static final class Filter {
        private int number=-1,serial=-1;
        private UUID instance;
        private String label,family;
        private double min=-1,max=Double.POSITIVE_INFINITY;
        boolean local() { return min>=0; }

        boolean matches(ComputerDirectory.Entry e,double distance) {
            return (number<0 || number==e.number()) && (serial<0 || serial==e.serial())
                && (instance==null || instance.equals(e.instance()))
                && (label==null || label.equals(e.label())) && (family==null || family.equals(e.family()))
                && (!local() || distance>=min && distance<=max);
        }
        private static int id(String value) {
            try {
                int n=Integer.parseInt(value);
                if (n>=0) return n;
            } catch (NumberFormatException ignored) {}
            throw new IllegalArgumentException("Expected a non-negative computer number");
        }
        private static double radius(String value) {
            if (RADIUS.matcher(value).matches()) {
                double n=Double.parseDouble(value);
                if (Double.isFinite(n)) return n;
            }
            throw new IllegalArgumentException("Expected a distance or a range such as 5..30");
        }
        void option(String key,String value) {
            switch (key) {
                case "instance" -> {
                    try { instance=UUID.fromString(value); }
                    catch (IllegalArgumentException e) { throw new IllegalArgumentException("Expected an instance UUID"); }
                }
                case "id" -> serial=id(value);
                case "label" -> label=value;
                case "family" -> family=switch (value.toLowerCase(Locale.ROOT)) {
                    case "normal" -> "normal";
                    case "advanced","gilded" -> "advanced";
                    case "command","runic" -> "command";
                    default -> throw new IllegalArgumentException("Use normal, gilded or runic");
                };
                case "distance" -> {
                    int split=value.indexOf("..");
                    if (split<0) min=max=radius(value);
                    else {
                        min=split==0?0:radius(value.substring(0,split));
                        if (split+2<value.length()) max=radius(value.substring(split+2));
                        if (min>max || value.equals("..")) throw new IllegalArgumentException("Invalid distance range");
                    }
                }
                default -> throw new IllegalArgumentException("Unknown selector field "+key);
            }
        }
    }

    Filter read() {
        if (!more()) throw new IllegalArgumentException("Choose a computer with #ID, @label, ~family or @c[...]");
        // Quoting the entire selector also permits a trailing comma, which
        // Hytale's native list parser would otherwise reject before dispatch.
        if (source.charAt(pos)=='"' || source.charAt(pos)=='\'') {
            var nested=new ComputerSelector(word());
            if (!nested.source.startsWith("@c[")) throw new IllegalArgumentException("Expected @c[...]");
            var result=nested.read();
            if (nested.more()) throw new IllegalArgumentException("Expected one selector");
            return finish(result);
        }
        var filter=new Filter();
        if (source.startsWith("@c[",pos)) {
            pos+=3;
            var seen=new HashSet<String>();
            while (more() && !take(']')) {
                var key=token("=,]");
                if (!seen.add(key)) throw new IllegalArgumentException("Repeated selector field "+key);
                require('=');
                filter.option(key,token(",]"));
                if (more() && take(']')) return finish(filter);
                require(',');
            }
            if (source.charAt(pos-1)!=']') throw new IllegalArgumentException("Expected ]");
        } else if (take('@')) filter.option("label",word());
        else if (take('~')) filter.option("family",word());
        else if (take('#')) filter.option("id",word());
        else filter.number=Filter.id(word());
        return finish(filter);
    }
    private Filter finish(Filter filter) {
        if (pos<source.length() && !Character.isWhitespace(source.charAt(pos)))
            throw new IllegalArgumentException("Expected a space at "+pos);
        return filter;
    }
}
