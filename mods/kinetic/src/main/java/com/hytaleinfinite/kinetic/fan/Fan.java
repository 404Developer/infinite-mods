package com.hytaleinfinite.kinetic.fan;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

/**
 * "KineticFan": blows air out of its front as its shaft turns it one way, and draws air in there
 * as it turns the other; see {@link Fans}. It keeps nothing: its stream is worked out afresh.
 */
public final class Fan implements Component<ChunkStore> {
    public static final String ID = "KineticFan";

    public static final BuilderCodec<Fan> CODEC = BuilderCodec.builder(Fan.class, Fan::new)
        .documentation("Blows air out of its front as its shaft turns it one way, and draws it in as it turns the other.")
        .build();

    /** Its stream of air, as it was last worked out; null while it's still. */
    @Nullable
    AirStream stream;
    /** Ticks until its stream is worked out again. */
    int rebuild;
    /** Ticks until it looks again for what's in its stream. */
    int search;
    /** Scatter neighboring fans independently and spread each one's wisps over the whole stream. */
    double wispBudget = ThreadLocalRandom.current().nextDouble();
    double wispPhase = ThreadLocalRandom.current().nextDouble();
    /** Who and what it last found in its stream. */
    List<Ref<EntityStore>> caught = List.of();
    private final Map<Ref<EntityStore>, Contact> contacts = new HashMap<>();

    private static final class Contact {
        Airing airing;
        long seen;
        long applied;
    }

    /** Start on first contact. A player entering between scans must not also wait for a global effect tick. */
    boolean due(Ref<EntityStore> ref, Airing airing, long tick) {
        var contact = contacts.computeIfAbsent(ref, unused -> new Contact());
        boolean apply = contact.airing != airing || contact.seen < tick - 1 || tick - contact.applied >= Fans.AFFECT_TICKS;
        contact.seen = tick;
        contact.airing = airing;
        if (apply) contact.applied = tick;
        return apply;
    }

    void forget(long tick) {
        contacts.values().removeIf(contact -> contact.seen < tick - 1);
    }
    /** The blocks in its stream with things lying out on them, and what the air does at each. */
    List<Open> open = List.of();

    /** A block in a fan's stream with things lying out on it. */
    record Open(int x, int y, int z, @Nullable Airing airing) {}

    public Fan() {}

    public boolean idleStock() {
        return stream == null && caught.isEmpty() && open.isEmpty() && contacts.isEmpty();
    }

    /** Forgets its stream, as it stops. */
    void still() {
        stream = null;
        contacts.clear();
        caught = List.of();
        open = List.of();
        rebuild = 0;
        search = 0;
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Fan();
    }
}
