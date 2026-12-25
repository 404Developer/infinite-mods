package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.signals.Sensors.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.pack;

/** The spool never edits the world on its first click. Only a complete, checked pair can connect. */
public final class SensorInteraction extends BlockInteraction {
    private static final String SPOOL = "Signals_Wire_Spool", SHEARS = "Tool_Shears_Basic";
    public static final BuilderCodec<SensorInteraction> CODEC = BuilderCodec
        .builder(SensorInteraction.class, SensorInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Links signal terminals, sets a relay delay or chooses a sensor filter.").build();

    private record Selection(long pos, SignalSensor sensor, long expires) {}

    static final class Spool {
        private final Map<UUID, Selection> pending = new HashMap<>();

        void expire(long step) {
            if (!pending.isEmpty()) {
                pending.values().removeIf(s -> s.expires() <= step);
            }
        }

        String click(World world, UUID player, long pos) {
            long step = SignalNetwork.of(world).stepCount();
            Selection start = pending.remove(player);
            Kind kind = Sensors.kind(world, pos);
            SignalSensor second = SignalSensor.at(world, pos);
            if (kind == null || !kind.terminal() || second == null) {
                return "invalid";
            }
            if (start == null || start.expires <= step) {
                pending.put(player, new Selection(pos, second, step + 600));
                return kind == Kind.HOOK ? "hook" : "start";
            }
            if (start.pos == pos) {
                return "cancel";
            }
            SignalSensor first = SignalSensor.at(world, start.pos);
            Kind from = Sensors.kind(world, start.pos);
            if (first != start.sensor || from == null || !from.terminal()) {
                return "missing";
            }
            boolean hook = kind == Kind.HOOK;
            if (hook != (from == Kind.HOOK)) {
                return "mixed";
            }
            if (first.has(pos, true) || first.has(pos, false)) {
                remove(world, first, start.pos, pos, first.has(pos, true));
                return "removed";
            }
            if (!WireRun.inRange(start.pos, pos, hook)) {
                return hook ? "length" : "range";
            }
            if (hook && !WireRun.straight(start.pos, pos)) {
                return "align";
            }
            int limit = hook ? 1 : SignalSensor.MAX_LINKS;
            if (first.connections() >= limit || second.connections() >= limit) {
                return "full";
            }
            var path = new WireRun(new WireRun.Ends(start.pos, pos, hook)).path(world);
            if (path == WireRun.Path.BLOCKED) {
                return "blocked";
            }
            if (path == WireRun.Path.UNLOADED) {
                return "unloaded";
            }
            first.link(pos, true, true);
            second.link(start.pos, false, true);
            if (hook) {
                // A preset on the second hook survives pairing with a fresh first hook.
                if (first.setting == 0 && second.setting != 0) {
                    sync(second, first);
                } else {
                    sync(first, second);
                }
            }
            Sensors.save(world, start.pos);
            Sensors.save(world, pos);
            return hook ? "armed" : "linked";
        }
    }

    /** The selection belongs to the acting player in this world and expires after thirty seconds. */
    public static String select(World world, UUID player, long pos) {
        return Sensors.of(world).spool.click(world, player, pos);
    }

    private static void remove(World world, SignalSensor s, long pos, long peer, boolean outgoing) {
        s.link(peer, outgoing, false);
        Sensors.save(world, pos);
        SignalSensor other = SignalSensor.at(world, peer);
        if (other != null && other.has(pos, !outgoing)) {
            other.link(pos, !outgoing, false);
            Sensors.save(world, peer);
        }
    }

    private static void sync(SignalSensor a, SignalSensor b) {
        a.reset();
        b.reset();
        b.filter = a.filter;
        b.setting = a.setting;
    }

    /** A held sample selects an item without consuming it. Empty use clears it before changing modes. */
    @Nullable
    public static String configure(World world, long pos, @Nullable ItemStack held, boolean wrench) {
        Kind kind = Sensors.kind(world, pos);
        SignalSensor s = SignalSensor.at(world, pos);
        if (kind == null || s == null) {
            return null;
        }
        boolean cut = wrench || kind == Kind.HOOK && shears(held);
        if (kind == Kind.POST || kind == Kind.HOOK && cut) {
            if (cut) {
                for (long from : s.sources) {
                    remove(world, s, pos, from, false);
                }
                for (long to : s.targets) {
                    remove(world, s, pos, to, true);
                }
                return "cleared";
            }
            return "";
        }
        long peer = 0;
        SignalSensor mate = null;
        if (kind == Kind.HOOK && s.connections() > 0) {
            boolean outgoing = s.targets.length > 0;
            peer = outgoing ? s.targets[0] : s.sources[0];
            mate = SignalSensor.at(world, peer);
            if (mate == null || Sensors.kind(world, peer) != Kind.HOOK || !mate.has(pos, !outgoing)) {
                return "mate";
            }
        }
        if (kind == Kind.RELAY) {
            if (wrench) {
                s.boost = !s.boost;
            } else {
                s.setting = (s.setting + 1) % 4;
            }
        } else if (wrench) {
            s.setting = 0;
            s.filter = "";
        } else if (!ItemStack.isEmpty(held)) {
            s.filter = held.getItemId();
            s.setting = kind == Kind.READER ? Math.max(1, s.setting) : kind.plate() ? Math.max(3, s.setting) : 3;
        } else if (!s.filter.isEmpty()) {
            s.filter = "";
        } else {
            s.setting = (s.setting + 1) % (kind == Kind.VIBRATION || kind.plate() ? 5 : 4);
        }
        s.reset();
        if (kind == Kind.READER) {
            // Establish the baseline before a same-step inventory change. F also reports the real chest.
            SensorContacts.read(world, s, pos, Sensors.front(world, pos));
        }
        if (mate != null) {
            sync(s, mate);
            Sensors.save(world, peer);
        }
        Sensors.save(world, pos);
        return "";
    }

    static boolean shears(@Nullable ItemStack held) { return !ItemStack.isEmpty(held) && SHEARS.equals(held.getItemId()); }

    /** Cuts the nearest tripwire line in this line of sight, without a pulse. */
    public static boolean snip(World world, Vector3d eye, Vector3d look) {
        var run = Sensors.of(world).line(world, eye, look);
        if (run == null || !"cleared".equals(configure(world, run.from(), new ItemStack(SHEARS), false))) return false;
        LeverInteraction.sound(world, BlockPos.x(run.from()), BlockPos.y(run.from()), BlockPos.z(run.from()), "Release");
        return true;
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        if (ref == null) {
            return false;
        }
        return feedback(world, ref, block, configure(world, pack(block.x, block.y, block.z), null, true));
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        PlayerRef ref = entity == null ? null : buffer.getComponent(entity, PlayerRef.getComponentType());
        if (ref == null) {
            return false;
        }
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        ItemStack actual = hand == null || slot < 0 || slot >= hand.getCapacity() ? null : hand.getItemStack(slot);
        if (ItemStack.isEmpty(held) ? !ItemStack.isEmpty(actual) : !held.equals(actual)) {
            return false;
        }
        long pos = pack(block.x, block.y, block.z);
        String result = !ItemStack.isEmpty(actual) && SPOOL.equals(actual.getItemId())
            ? select(world, ref.getUuid(), pos) : configure(world, pos, actual, false);
        return feedback(world, ref, block, result);
    }

    private static boolean feedback(World world, PlayerRef player, Vector3i block, @Nullable String result) {
        if (result == null) {
            return false;
        }
        if (result.isEmpty()) {
            List<String> lines = new ArrayList<>();
            inspect(world, block.x, block.y, block.z, lines);
            player.sendMessage(Message.raw(String.join("\n", lines)));
        } else {
            player.sendMessage(Message.translation("signals.sense." + result));
        }
        String sound = switch (result) {
            case "armed", "linked" -> "Link";
            case "cleared", "removed", "cancel" -> "Release";
            default -> "Press";
        };
        LeverInteraction.sound(world, block.x, block.y, block.z, sound);
        return true;
    }

    static void inspect(World world, int x, int y, int z, List<String> lines) {
        long pos = pack(x, y, z);
        Kind kind = Sensors.kind(world, pos);
        if (kind == null) {
            return;
        }
        SignalSensor s = SignalSensor.at(world, pos);
        if (s == null) {
            return;
        }
        if (kind.wire() || kind == Kind.READER) {
            var front = Sensors.front(world, pos);
            lines.add("In " + front.opposite().name().toLowerCase(Locale.ROOT)
                + " · Out " + front.name().toLowerCase(Locale.ROOT));
        }
        if (kind.terminal()) {
            if (s.connections() == 0) {
                lines.add(kind == Kind.HOOK ? "Use a spool on two aligned hooks with up to 40 blocks between them" : "Use a spool to run wire up to 32 blocks");
            }
            for (long from : s.sources) {
                lines.add((kind == Kind.HOOK ? "Hook at " : "From ") + BlockPos.toString(from));
            }
            for (long to : s.targets) {
                lines.add((kind == Kind.HOOK ? "Hook at " : "To ") + BlockPos.toString(to));
            }
            if (s.blocked > 0) lines.add("Obstructed runs " + s.blocked + " · Clear the path");
            if (s.sleeping > 0) lines.add("Unloaded runs " + s.sleeping);
        }
        switch (kind) {
            case POST -> lines.add("Repeat a link to cut it · Wrench clears all");
            case RELAY -> {
                lines.add("Delay " + (s.delay() * 50) + " ms · F to change");
                lines.add((s.boost ? "Boost to 15" : "Preserve strength") + " · Wrench to switch");
            }
            case HOOK -> lines.add("Half-second release · Trips when broken · Wrench to cut");
            case LIGHT, HEAVY -> {
                lines.add(kind == Kind.LIGHT ? "One level each · Full at 15" : "One level per ten, rounded up · Full at 150");
                lines.add(s.setting == SensorContacts.EACH ? "Each item in a stack counts" : "A stack of items counts once");
            }
            case VIBRATION -> {
                lines.add("Range 8 · Crouch to move quietly");
                lines.add(s.travel > 0 ? "Incoming " + s.echo + " in " + s.travel * 50 + " ms"
                    : s.hold > 0 ? "Active for " + s.hold * 50 + " ms"
                    : s.cooldown > 0 ? "Cooling for " + s.cooldown * 50 + " ms" : "Listening");
                if (s.tone > 0) lines.add("Heard " + s.tone + " · " + SensorContacts.name(s.tone));
                if (s.tuned > 0) lines.add("Tuned to " + s.tuned + " · " + SensorContacts.name(s.tuned));
            }
            case READER -> {
                if (s.chest == null) lines.add("Place a chest behind the reader");
                lines.add(s.setting == 0 ? "One level per viewer" : "Half-second pulse · One level per item changed");
            }
            case RAIL -> { }
        }
        if (kind == Kind.RAIL) {
            lines.add(s.level > 0 ? "Cart on the rail · Looks again in " + s.hold * 50 + " ms" : "No cart on the rail");
        } else if (!kind.wire()) {
            String mode = kind == Kind.READER ? SensorContacts.READER[s.setting & 3]
                : kind.plate() && s.setting == SensorContacts.EACH ? "Every item" : SensorContacts.GROUPS[s.setting];
            lines.add(mode + (s.filter.isEmpty() ? " · F to change or hold a sample" : " · Empty F clears sample"));
            if (!s.filter.isEmpty()) {
                Item item = Item.getAssetMap().getAsset(s.filter);
                lines.add("Filter · " + (item == null ? s.filter : Format.name(item, I18nModule.DEFAULT_LANGUAGE)));
            }
        }
    }
}
