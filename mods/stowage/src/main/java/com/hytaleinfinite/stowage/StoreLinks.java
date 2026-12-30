package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import java.util.Arrays;
import java.util.HashSet;
import java.util.UUID;

/** Immutable once installed. Both sides must name the same physical controller and member. */
final class StoreLinks {
    static final class Point {
        private long pos;
        private UUID id;
        private Point() {}
        Point(long pos, UUID id) { this.pos = pos; this.id = id; }
        long pos() { return pos; }
        UUID id() { return id; }
        boolean matches(long at, UUID actual) { return pos == at && id != null && id.equals(actual); }
        static final BuilderCodec<Point> CODEC = BuilderCodec.builder(Point.class, Point::new)
            .append(new KeyedCodec<>("Position", Codec.LONG), (p, v) -> p.pos = v, p -> p.pos).add()
            .append(new KeyedCodec<>("Identity", Codec.UUID_STRING), (p, v) -> p.id = v, p -> p.id).add().build();
    }

    private Point parent;
    private Point[] links = new Point[0];
    private boolean connected, isolated;
    private int range;
    private int hidden, priority;
    static final StoreLinks EMPTY = new StoreLinks();
    static StoreLinks freshController() { return StowageSettings.current().discovery() ? EMPTY.expand() : EMPTY; }
    static final BuilderCodec<StoreLinks> CODEC = BuilderCodec.builder(StoreLinks.class, StoreLinks::new)
        .append(new KeyedCodec<>("Controller", Point.CODEC), (t, v) -> t.parent = v, t -> t.parent).add()
        .append(new KeyedCodec<>("Links", new ArrayCodec<>(Point.CODEC, n -> {
            if (n > NetworkNode.MAX_LINKS) throw new IllegalArgumentException("Too many Stowage links");
            return new Point[n];
        })), (t, v) -> t.links = v, t -> t.links).add()
        .append(new KeyedCodec<>("Connected", Codec.BOOLEAN), (t, v) -> t.connected = v, t -> t.connected).add()
        .append(new KeyedCodec<>("Isolated", Codec.BOOLEAN), (t, v) -> t.isolated = v, t -> t.isolated).add()
        .append(new KeyedCodec<>("Boost", Codec.INTEGER), (t, v) -> t.range = v, t -> t.range).add()
        .append(new KeyedCodec<>("Conceal", Codec.INTEGER), (t, v) -> t.hidden = v, t -> t.hidden).add()
        .append(new KeyedCodec<>("Priority", Codec.INTEGER),
            (t, v) -> t.priority = v, t -> t.priority == 0 ? null : t.priority).add()
        .build();

    private StoreLinks() {}
    private StoreLinks(StoreLinks old) {
        parent = old.parent;
        links = old.links;
        connected = old.connected;
        isolated = old.isolated;
        range = old.range;
        hidden = old.hidden;
        priority = old.priority;
    }

    boolean valid(boolean hub) {
        if (links == null || links.length > NetworkNode.MAX_LINKS || range < 0 || range > NetworkNode.SAVED_FITTINGS
                || priority < 0 || hub && priority != 0
                || (hidden & ~63) != 0 || parent != null && (parent.id == null || isolated || hub)
                || !hub && (connected || range > 0 || links.length != 0)) return false;
        var ids = new HashSet<UUID>();
        var places = new HashSet<Long>();
        for (var p : links) if (p == null || p.id == null || !ids.add(p.id) || !places.add(p.pos)) return false;
        return true;
    }

    Point parent() { return parent; }
    int size() { return links.length; }
    Point get(int i) { return links[i]; }
    int range() { return range; }
    int radius() { return StowageSettings.current().drawerRadius(range > 0); }
    int priority() { return priority; }
    StoreLinks priority(int value) {
        var copy = new StoreLinks(this);
        copy.priority = value;
        return copy;
    }
    boolean connected() { return connected; }
    boolean isolated() { return isolated; }
    boolean hidden(int bit) { return (hidden & bit) != 0; }
    StoreLinks visibility(int bit) { var copy = new StoreLinks(this); copy.hidden ^= bit; return copy; }
    StoreLinks expand() { var copy = new StoreLinks(this); copy.connected = !connected; return copy; }
    StoreLinks boost(int delta) { var copy = new StoreLinks(this); copy.range += delta; return copy; }
    StoreLinks bind(Point point) {
        var copy = new StoreLinks(this);
        copy.parent = point;
        copy.isolated = point == null;
        return copy;
    }
    StoreLinks reset() { var copy = new StoreLinks(this); copy.parent = null; copy.isolated = false; return copy; }
    int index(long p) {
        for (int i = 0; i < links.length; i++) if (links[i].pos == p) return i;
        return -1;
    }
    boolean contains(long pos, UUID id) {
        int i = index(pos);
        return i >= 0 && links[i].id.equals(id);
    }
    StoreLinks edit(long pos, UUID id) {
        var copy = new StoreLinks(this);
        int i = index(pos);
        if (i >= 0 && id == null) {
            copy.links = Arrays.copyOf(links, links.length - 1);
            System.arraycopy(links, i + 1, copy.links, i, links.length - i - 1);
        } else if (id != null) {
            copy.links = Arrays.copyOf(links, links.length + (i < 0 ? 1 : 0));
            copy.links[i < 0 ? links.length : i] = new Point(pos, id);
        }
        return copy;
    }
}
