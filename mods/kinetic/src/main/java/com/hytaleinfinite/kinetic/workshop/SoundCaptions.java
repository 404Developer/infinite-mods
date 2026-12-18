package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent2D;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEventEntity;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEventLocalPlayer;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.steam.SteamPart;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.Captions;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Only caption sounds actually sent to this player. The packet callback never touches the world. */
public final class SoundCaptions {
    private static final String PREFIX = "SFX_Kinetic_";
    private static final String[] COMPASS = {"S", "SE", "E", "NE", "N", "NW", "W", "SW"};
    private static final Map<PlayerRef, SoundCaptions> LISTENERS = Collections.synchronizedMap(new WeakHashMap<>());
    private static PacketFilter listener;

    static void start() {
        if (listener == null) listener = PacketAdapters.registerOutbound((PlayerPacketWatcher) SoundCaptions::hear);
    }

    public static void shutdown() {
        if (listener != null) {
            PacketAdapters.deregisterOutbound(listener);
            listener = null;
        }
        LISTENERS.clear();
    }

    private record Cue(String family, String note, boolean alert) {
        @Nullable String text(String language) {
            String label = I18nModule.get().getMessage(language, "kinetic.caption." + family);
            if (label == null && !I18nModule.DEFAULT_LANGUAGE.equals(language)) {
                label = I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE, "kinetic.caption." + family);
            }
            return label == null || note.isEmpty() ? label : label + " " + note;
        }
    }

    @Nullable private static Cue cue(String id) {
        if (!id.startsWith(PREFIX)) return null;
        String family = id.substring(PREFIX.length());
        int suffix = family.lastIndexOf('_') + 1;
        int variant = 0;
        if (suffix > 0 && suffix < family.length() && Character.isDigit(family.charAt(suffix))) {
            for (int i = suffix; i < family.length(); i++) {
                int digit = family.charAt(i) - '0';
                if (digit < 0 || digit > 9 || variant > 99) return null;
                variant = variant * 10 + digit;
            }
            family = family.substring(0, suffix - 1);
        }
        String note = switch (family) {
            case "Whistle" -> SteamPart.Whistle.noteName(0, variant);
            case "Whistle_Low" -> SteamPart.Whistle.noteName(-1, variant);
            case "Whistle_High" -> SteamPart.Whistle.noteName(1, variant);
            default -> "";
        };
        boolean alert = switch (family) {
            case "Whistle", "Whistle_Low", "Whistle_High", "Chime", "Chime_Low", "Chime_High",
                "Deliver", "Dock", "Chain_Dock", "Elevator_Arrive", "Elevator_Gate", "Order", "Sale",
                "Rail_Arrive", "Rail_Brake", "Rail_Couple", "Rail_Depart", "Rail_Switch", "Rail_Whistle",
                "Windmill_Start", "Windmill_Stop" -> true;
            default -> false;
        };
        return new Cue(family, note, alert);
    }

    @Nullable public static String describe(String event, String language) {
        var cue = cue(event);
        return cue == null ? null : cue.text(language);
    }

    private record Sound(Cue cue, double x, double y, double z) {
        String direction(@Nullable Vector3d here) {
            if (here == null || !Double.isFinite(x + y + z)) return "";
            double dx = x - here.x, dy = y - here.y, dz = z - here.z;
            double across = Math.hypot(dx, dz), distance = Math.hypot(across, dy);
            if (distance < 1.5) return "Here";
            String bearing = Math.abs(dy) > across ? (dy > 0 ? "Up" : "Down")
                : COMPASS[Math.floorMod(Math.round(Math.atan2(dx, dz) * 4 / Math.PI), 8)];
            return bearing + " " + Math.round(distance);
        }
    }

    private static void hear(PlayerRef player, Packet packet) {
        Position position = null;
        int index;
        switch (packet) {
            case PlaySoundEvent3D sound -> {
                index = sound.soundEventIndex;
                position = sound.position;
            }
            case PlaySoundEvent2D sound -> index = sound.soundEventIndex;
            case PlaySoundEventEntity sound -> index = sound.soundEventIndex;
            case PlaySoundEventLocalPlayer sound -> index = sound.localSoundEventIndex;
            default -> { return; }
        }
        var target = LISTENERS.get(player);
        if (target == null || index < 0) return;
        var sounds = SoundEvent.getAssetMap();
        var asset = index < sounds.getNextIndex() ? sounds.getAsset(index) : null;
        if (asset == null) return;
        var cue = cue(asset.getId());
        if (cue == null || !cue.alert && target.mode == Captions.ALERTS) return;
        target.offer(position == null ? new Sound(cue, Double.NaN, 0, 0)
            : new Sound(cue, position.x, position.y, position.z));
    }

    private final WeakReference<PlayerRef> player;
    private final Captions mode;
    private final LinkedHashMap<String, Sound> pending = new LinkedHashMap<>();
    private final LinkedHashMap<String, Heard> visible = new LinkedHashMap<>();

    private SoundCaptions(PlayerRef player, Captions mode) {
        this.player = new WeakReference<>(player);
        this.mode = mode;
    }

    /** Coalesce variations of a repeating sound, with a hard bound even for extra sound packs. */
    private synchronized void offer(Sound sound) {
        pending.putLast(sound.cue.family, sound);
        if (pending.size() > 32) pending.pollFirstEntry();
    }

    private record Heard(Sound sound, long until) {}

    private synchronized void collect(long until) {
        for (var sound : pending.values()) {
            visible.putLast(sound.cue.family, new Heard(sound, until));
        }
        pending.clear();
        while (visible.size() > 32) visible.pollFirstEntry();
    }

    private List<CaptionHud.Row> lines(World world, Ref<EntityStore> ref, PlayerRef viewer) {
        var rules = KineticSettings.current();
        long now = world.getTick();
        collect(now + (long) rules.captionSeconds() * Math.max(1, world.getTps()));
        visible.values().removeIf(event -> event.until <= now);
        if (visible.isEmpty()) return List.of();
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        var here = transform == null ? null : transform.getPosition();
        var lines = new ArrayList<CaptionHud.Row>(rules.captionRows());
        // Keep a warning legible when several machines hum continuously around the listener.
        for (int pass = 0; pass <= 1; pass++) {
            for (var entry : visible.reversed().values()) {
                Sound sound = entry.sound;
                if (sound.cue.alert != (pass == 0)) continue;
                String label = sound.cue.text(viewer.getLanguage());
                if (label == null) continue;
                lines.add(new CaptionHud.Row(label, sound.direction(here), sound.cue.alert));
                if (lines.size() >= rules.captionRows()) return lines;
            }
        }
        return lines;
    }

    static void refresh(World world, Ref<EntityStore> ref, PlayerRef player, WorkshopKit.Session visit) {
        var mode = WorkshopPreferences.captions(ref);
        var stream = visit.captions;
        if (stream != null && (stream.mode != mode || stream.player.get() != player)) {
            stream.detach(world, ref);
            stream = visit.captions = null;
        }
        if (mode == Captions.OFF) return;
        if (stream == null) {
            stream = visit.captions = new SoundCaptions(player, mode);
            LISTENERS.put(player, stream);
        }
        var actor = ref.getStore().getComponent(ref, Player.getComponentType());
        if (actor == null) return;
        var rows = stream.lines(world, ref, player);
        CaptionHud.show(actor, player, actor.getPageManager().getCustomPage() == null ? rows : List.of());
    }

    void detach(World world, Ref<EntityStore> ref) {
        var viewer = player.get();
        if (viewer == null || !LISTENERS.remove(viewer, this) || !ref.isValid()
                || ref.getStore() != world.getEntityStore().getStore()) return;
        var actor = ref.getStore().getComponent(ref, Player.getComponentType());
        if (actor != null && viewer.getReference() == ref) CaptionHud.show(actor, viewer, List.of());
    }
}
