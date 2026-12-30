package com.hytaleinfinite.stowage;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** One private listening session per player. The host owns the reels throughout. */
final class ReelSession {
    private static final ConcurrentHashMap<UUID,ReelSession> ACTIVE = new ConcurrentHashMap<>();

    static void register(StowagePlugin plugin) {
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, event -> {
            var listener = event.getPlayerRef();
            ACTIVE.computeIfPresent(listener.getUuid(), (id,session) -> session.player == listener ? null : session);
        });
        plugin.getEventRegistry().registerGlobal(RemoveWorldEvent.class, event ->
            ACTIVE.entrySet().removeIf(e -> e.getValue().world == event.getWorld()));
        WorldTicks.register(world -> {
            if (ACTIVE.isEmpty()) return;
            long now = System.nanoTime();
            for (var session : ACTIVE.values()) {
                if (session.world != world || now < session.next) continue;
                if (!session.play(now)) session.close();
            }
        });
        Registrations.undo(ACTIVE::clear);
    }

    private final World world;
    private final PlayerRef player;
    private final UUID id;
    private final Wall wall;
    private final PlacedPack placed;
    private final long pos;
    private final ReturnTrip.Slot held;
    private final short socket;
    private ItemStack module;
    private ReelDeck deck;
    private final ReelMedia.Entry[] playlist;
    private int current, frame, heard;
    private long next, pausedAt;

    private ReelSession(ServiceHost host, short socket, Wall wall, PlacedPack placed, ReturnTrip.Slot held,
                        ReelDeck deck, int start) {
        this.id = host.id;
        this.world = host.carry.world();
        this.player = host.carry.player();
        this.wall = wall;
        this.placed = placed;
        this.pos = host.pos;
        this.held = held;
        this.socket = socket;
        this.module = host.module(socket);
        this.deck = deck;
        this.current = start;
        playlist = new ReelMedia.Entry[deck.slots.getCapacity()];
        for (short i = 0; i < playlist.length; i++)
            playlist[i] = ReelMedia.entry(deck.slots.getItemStack(i));
    }

    static ReelSession on(PlayerRef player, UUID source) {
        var session = ACTIVE.get(player.getUuid());
        if (session == null || session.player != player || !session.id.equals(source)) return null;
        if (session.activeTrack() != null) return session;
        session.close();
        return null;
    }

    static String start(ServiceHost host, short socket, Wall wall, PlacedPack placed, ReturnTrip.Slot held, ReelDeck deck) {
        int start = deck.first();
        if (start < 0) return "Select a compatible reel in cargo first.";
        var session = new ReelSession(host,socket,wall,placed,held,deck,start);
        if (!host.live() || !session.play(System.nanoTime())) return "Check the registered sound events and access to this pack or store.";
        ACTIVE.put(session.player.getUuid(),session);
        return "Playing " + session.playlist[start].recording.title() + ".";
    }

    private boolean valid() {
        var carry = Carry.of(world,player);
        if (carry == null) return false;
        if (placed != null || wall != null) {
            if (carry.at().distanceSquared(BlockPos.x(pos)+.5, BlockPos.y(pos)+.5, BlockPos.z(pos)+.5) > 100) return false;
        }
        if (wall != null) {
            if (!wall.live() || !id.equals(wall.root.id()) || !wall.root.supportsGear()) return false;
            var tray = wall.root.gear();
            return socket < tray.getCapacity() && module.equals(tray.getItemStack(socket));
        }
        if (placed == null ? !held.equals(carry.pack()) : held != placed.slot() || !placed.live(world,pos,null,player.getUuid()))
            return false;
        var pack = Pack.read(held.get());
        return pack != null && id.equals(pack.id()) && socket < pack.sockets().getCapacity()
            && module.equals(pack.sockets().getItemStack(socket));
    }

    // A provider reload must never substitute a different sound in a listener's current queue.
    private ReelMedia.Recording activeTrack() {
        var expected = playlist[current];
        return expected != null && expected == ReelMedia.entry(deck.slots.getItemStack((short)current))
            ? expected.recording : null;
    }

    private boolean advance(boolean manual) {
        heard |= 1 << current;
        int following = deck.next(current,heard,manual,ThreadLocalRandom.current());
        if (following < 0) return false;
        if ((heard & 1 << following) != 0) heard = 0;
        current = following;
        frame = 0;
        return activeTrack() != null;
    }

    private boolean play(long now) {
        if (!valid()) return false;
        var media = activeTrack();
        if (media == null) return false;
        if (paused()) {
            next = now + 750_000_000L;
            return now - pausedAt < 300_000_000_000L;
        }
        if (frame >= media.events().size()) {
            if (!advance(false)) return false;
            media = activeTrack();
            if (media == null) return false;
        }
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(media.events().get(frame++),-1);
        if (sound <= 0) return false;
        SoundUtil.playSoundEvent2dToPlayer(player,sound,SoundCategory.SFX);
        next = now + media.intervalMillis() * 1_000_000L;
        return true;
    }

    void close() { ACTIVE.remove(player.getUuid(),this); }
    int track() { return current; }
    boolean paused() { return pausedAt != 0; }

    String toggle() {
        pausedAt = paused() ? 0 : System.nanoTime();
        next = 0;
        return paused() ? "Paused." : "Resumed.";
    }

    String skip(boolean restart) {
        if (!restart && !advance(true)) {
            close();
            return "No playable reels.";
        }
        frame = 0;
        next = 0;
        return restart ? "Back to the start of this reel." : "Selected reel " + (current+1) + ".";
    }

    void settings(ItemStack updated, ReelDeck changed) {
        module = updated;
        deck = changed;
    }
}
