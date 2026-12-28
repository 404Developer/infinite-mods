package com.hytaleinfinite.glyph;

import java.util.*;
import java.util.regex.Pattern;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** A read-only entity query. Never pass a selector to the command dispatcher. */
final class EntitySelector extends SelectorReader {
    private static final Pattern NUMBER=Pattern.compile("-?(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)");
    private static final Set<String> REPEATABLE=Set.of("name","type","tag","gamemode");
    private final Set<String> seen=new HashSet<>();
    private final List<Filter> filters=new ArrayList<>();
    private final Vector3d extent=new Vector3d();
    final Vector3d origin;
    Vector3d low,high;
    String sort="arbitrary",username;
    UUID uuid;
    boolean players,self;
    int limit=Integer.MAX_VALUE;
    private Range distance,pitch,yaw;

    EntitySelector(String selector,long position) {
        super(selector);
        origin=new Vector3d(x(position)+.5,y(position)+.5,z(position)+.5);
        if (!more()) throw new IllegalArgumentException("Expected an entity selector");
        if (!take('@')) {
            String name=word();
            if (more() || !name.matches("[\\w-]+")) throw new IllegalArgumentException("Expected a player name or UUID");
            if (name.length()==36) {
                try { uuid=UUID.fromString(name); }
                catch (IllegalArgumentException ignored) { /* Try a player name. */ }
            }
            if (uuid==null) { players=true; username=name; }
            limit=1;
            return;
        }
        switch (token("[")) {
            case "a" -> players=true;
            case "e" -> {}
            case "p" -> { players=true; sort="nearest"; limit=1; }
            case "r" -> { players=true; sort="random"; limit=1; }
            case "n" -> { sort="nearest"; limit=1; }
            case "s" -> { players=true; self=true; limit=1; }
            default -> throw new IllegalArgumentException("Unknown entity selector");
        }
        if (more()) {
            require('[');
            while (true) {
                if (!more()) throw new IllegalArgumentException("Expected ]");
                if (take(']')) break;
                var key=token("=,]");
                require('=');
                more();
                boolean negative=take('!');
                if (negative && !REPEATABLE.contains(key)) throw new IllegalArgumentException("Unexpected ! for "+key);
                boolean empty=more() && ",]".indexOf(source.charAt(pos))>=0;
                String value=empty && key.equals("tag")?"":token(",]");
                boolean unique=!REPEATABLE.contains(key) || !negative && !key.equals("tag");
                if (unique && !seen.add(key)) throw new IllegalArgumentException("Repeated selector field "+key);
                option(key,value,negative);
                if (more() && take(']')) break;
                require(',');
            }
            if (more()) throw new IllegalArgumentException("Unexpected text after selector");
        }
        if (seen.contains("dx") || seen.contains("dy") || seen.contains("dz")) {
            var end=new Vector3d(origin).add(extent);
            low=new Vector3d(origin).min(end);
            high=new Vector3d(origin).max(end).add(1,1,1);
        }
    }

    boolean local() {
        return self || distance!=null || low!=null || seen.contains("x") || seen.contains("y") || seen.contains("z");
    }

    private void option(String key,String value,boolean negative) {
        switch (key) {
            case "name","tag","type","gamemode" -> {
                if (key.equals("type") && !value.matches("#?[a-zA-Z0-9_./:-]+"))
                    throw new IllegalArgumentException("Expected an entity type or #group");
                if (key.equals("gamemode")) {
                    value=value.toLowerCase(Locale.ROOT);
                    if (!value.equals("creative") && !value.equals("adventure"))
                        throw new IllegalArgumentException("Expected adventure or creative");
                    players=true;
                }
                filters.add(new Filter(key,value,negative));
            }
            case "limit" -> {
                if (self) throw new IllegalArgumentException("Cannot limit @s");
                try { limit=Integer.parseInt(value); }
                catch (NumberFormatException e) { limit=0; }
                if (limit<1) throw new IllegalArgumentException("Expected a positive limit");
            }
            case "sort" -> {
                if (self || !Set.of("arbitrary","nearest","furthest","random").contains(value))
                    throw new IllegalArgumentException("Invalid entity sort");
                sort=value;
            }
            case "x","y","z" -> origin.setComponent("xyz".indexOf(key),number(value));
            case "dx","dy","dz" -> extent.setComponent("xyz".indexOf(key.charAt(1)),number(value));
            case "distance" -> distance=range(value,false);
            case "x_rotation" -> pitch=range(value,true);
            case "y_rotation" -> yaw=range(value,true);
            default -> throw new IllegalArgumentException("Unknown entity selector field "+key);
        }
    }

    private static double number(String s) {
        if (NUMBER.matcher(s).matches()) {
            double value=Double.parseDouble(s);
            if (Double.isFinite(value)) return value;
        }
        throw new IllegalArgumentException("Expected a finite number");
    }

    private record Range(double min,double max) {
        boolean contains(double v) { return min<=max?v>=min && v<=max:v>=min || v<=max; }
    }

    private static double degrees(double n) { return n-360*Math.floor((n+180)/360); }

    private static Range range(String value,boolean rotation) {
        int i=value.indexOf("..");
        if (i<0) {
            double v=number(value);
            if (!rotation && v<0) throw new IllegalArgumentException("Negative distance");
            if (rotation) v=degrees(v);
            return new Range(v,v);
        }
        if (value.equals("..") || value.contains("...")) throw new IllegalArgumentException("Invalid selector range");
        double min=i==0?(rotation?-180:0):number(value.substring(0,i));
        double max=i+2==value.length()?(rotation?180:Double.POSITIVE_INFINITY):number(value.substring(i+2));
        if (!rotation && (min<0 || min>max)) throw new IllegalArgumentException("Invalid distance range");
        return rotation?new Range(i==0?min:degrees(min),i+2==value.length()?max:degrees(max)):new Range(min,max);
    }

    boolean matchesPosition(double dist2,double xAngle,double yAngle) {
        return (distance==null || distance.contains(Math.sqrt(dist2))) &&
            (pitch==null || pitch.contains(degrees(xAngle))) && (yaw==null || yaw.contains(degrees(yAngle)));
    }

    private record Filter(String key,String value,boolean negative) {}
    boolean matches(String kind,String type,String role,String label,String mode,Set<String> tags) {
        for (var f:filters) {
            var v=f.value;
            boolean ok=switch (f.key) {
                case "name" -> v.equals(label);
                case "type" -> v.startsWith("#")?tags.contains(v.substring(1)):
                    v.equals(kind) || v.equalsIgnoreCase(type) || !kind.equals("player") && v.equalsIgnoreCase(role)
                    || type.equals("hytale:"+v) || v.startsWith("minecraft:") && type.equals("hytale:"+v.substring(10));
                case "tag" -> v.isEmpty()?tags.isEmpty():tags.contains(v);
                case "gamemode" -> v.equals(mode);
                default -> false;
            };
            if (ok==f.negative) return false;
        }
        return true;
    }
}
