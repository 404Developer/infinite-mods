package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.circuitry.transmission.LinkTool.Result;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Saved Link Tool targets. The exposed contact and controller are checked separately.
 * Only the marked installation may accept a saved line or station link. */
public final class LinkMarks {
    private LinkMarks() {}

    private static final String WORLD = "CircuitryTargetWorld", NAME = "CircuitryTargetName",
        CONTACT = "CircuitryTargetCell", BASE = "CircuitryTargetBase", PAD = "CircuitryTargetStation",
        LINE = "CircuitryTargetPole", DEFAULT = "CircuitryTargetDefault", TITLE = "circuitry.link.markTitle";

    record Mark(UUID world, String name, long cell, long base, @Nullable UUID pad, @Nullable UUID line) {
        boolean here(World level) {
            return level.isAlive() && world.equals(level.getWorldConfig().getUuid()) && name.equals(level.getName());
        }

        @Nullable DroneStation stationAt(World level) {
            if (pad == null || !here(level) || !awake(level, cell) || Transmission.base(level, cell) != base
                    || !ready(level, base)) return null;
            var receiver = station(level, base);
            return receiver != null && pad.equals(receiver.waypoint) ? receiver : null;
        }

        @Nullable TransmissionPole lineAt(World level) {
            if (line == null || !here(level) || !awake(level, cell) || Transmission.base(level, cell) != base
                    || !ready(level, base)) return null;
            var socket = Transmission.pole(level, base);
            return socket != null && line.equals(socket.waypoint) ? socket : null;
        }
    }

    @Nullable static Mark read(@Nullable ItemStack tool) {
        if (ItemStack.isEmpty(tool) || !TOOL.equals(tool.getItemId())) return null;
        var world = tool.getFromMetadataOrNull(WORLD, Codec.UUID_STRING);
        var name = tool.getFromMetadataOrNull(NAME, Codec.STRING);
        var contact = tool.getFromMetadataOrNull(CONTACT, Codec.LONG);
        var base = tool.getFromMetadataOrNull(BASE, Codec.LONG);
        var pad = tool.getFromMetadataOrNull(PAD, Codec.UUID_STRING);
        var line = tool.getFromMetadataOrNull(LINE, Codec.UUID_STRING);
        return world == null || name == null || contact == null || base == null || pad != null && line != null ? null
            : new Mark(world, name, contact, base, pad, line);
    }

    public static boolean destination(@Nullable ItemStack tool) {
        var mark = read(tool);
        return mark != null && mark.pad != null;
    }

    static ItemStack write(ItemStack tool, @Nullable Mark mark) {
        var previous = tool.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var title = previous == null ? null : previous.getName();
        var text = previous == null ? null : previous.getDescription();
        if (text != null) {
            var parts = text.getFormattedMessage().children;
            if (parts != null && parts.length == 3 && TITLE.equals(parts[0].messageId))
                text = text.getChildren().getLast();
        }
        if (mark == null) {
            tool = tool.withMetadata(WORLD, null).withMetadata(NAME, null).withMetadata(CONTACT, null)
                .withMetadata(BASE, null).withMetadata(PAD, null).withMetadata(LINE, null);
            var added = tool.getFromMetadataOrNull(DEFAULT, Codec.INTEGER);
            if (added != null) {
                tool = tool.withMetadata(DEFAULT, null);
                if ((added & 1) != 0 && title != null && title.getFormattedMessage().equals(
                        tool.getItem().getTranslationMessage().getFormattedMessage())) title = null;
                if ((added & 2) != 0 && text != null && text.getFormattedMessage().equals(
                        tool.getItem().getDescriptionTranslationMessage().getFormattedMessage())) text = null;
                if (title == null && text == null) return tool.withMetadata(ItemDisplayMetadata.KEYED_CODEC.getKey(), null);
            }
        } else {
            // Restore an absent name or description on clear, including custom titles on otherwise plain tools.
            if (read(tool) == null)
                tool = tool.withMetadata(DEFAULT, Codec.INTEGER, (title == null ? 1 : 0) + (text == null ? 2 : 0));
            tool = tool.withMetadata(WORLD, Codec.UUID_STRING, mark.world).withMetadata(NAME, Codec.STRING, mark.name)
                .withMetadata(CONTACT, Codec.LONG, mark.cell).withMetadata(BASE, Codec.LONG, mark.base);
            tool = mark.pad == null ? tool.withMetadata(PAD, null) : tool.withMetadata(PAD, Codec.UUID_STRING, mark.pad);
            tool = mark.line == null ? tool.withMetadata(LINE, null) : tool.withMetadata(LINE, Codec.UUID_STRING, mark.line);
            if (title == null) title = tool.getItem().getTranslationMessage();
            if (text == null) text = tool.getItem().getDescriptionTranslationMessage();
            text = Message.join(Message.translation(TITLE).param("world", mark.name)
                .param("position", BlockPos.toString(mark.cell)).color("#89e2dd"), Message.raw("\n"), text);
        }
        return tool.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(title, text));
    }

    static boolean near(World world, UUID id, long pos) {
        for (var player : world.getPlayerRefs()) {
            if (!id.equals(player.getUuid())) continue;
            var ref = ChargeStations.live(world, player);
            if (ref == null) return false;
            var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            return body != null && body.getPosition().distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                BlockPos.z(pos) + .5) <= 144;
        }
        return false;
    }

    static boolean use(World world, long hit, long base, UUID operator, String product) {
        return awake(world, hit) && Transmission.base(world, hit) == base
            && FieldImpact.use(world, hit, operator, TOOL, product)
            && (hit == base || FieldImpact.use(world, base, operator, TOOL, product))
            && Transmission.base(world, hit) == base && permitted(world, hit, base, operator, product);
    }

    static boolean permitted(World world, long hit, long base, UUID operator, String product) {
        return FieldImpact.permitted(world, hit, hit, operator, Kind.USE, TOOL, product)
            && (hit == base || FieldImpact.permitted(world, base, base, operator, Kind.USE, TOOL, product));
    }

    /** Ask on the receiving world's thread. No real player needs to travel with the link. */
    static boolean remoteUse(World remote, long cell, long base, UUID operator) {
        return permitted(remote, cell, base, operator, STATION)
            && MachineActor.consult(remote, operator, "Link Tool", user -> {
                var ref = user.getReference();
                var hand = new ItemStack(TOOL);
                return MachineActor.use(remote, ref, cell, InteractionType.Use, hand)
                    && (cell == base || MachineActor.use(remote, ref, base, InteractionType.Use, hand));
            })
            && permitted(remote, cell, base, operator, STATION);
    }

    /** Applying a marked socket is idempotent. The separate two-click control still toggles a span. */
    static Result connectLine(World world, long hit, long pos, TransmissionPole local, Mark mark, UUID operator,
                              BooleanSupplier valid) {
        var far = mark.lineAt(world);
        if (far == null) return Result.MISSING;
        if (pos == mark.base) return Result.CANCELLED;
        String from = local.terminal() ? TERMINAL : POLE;
        String to = far.terminal() ? TERMINAL : POLE;
        if (!ready(world, pos) || !use(world, hit, pos, operator, from) || !valid.getAsBoolean()
                || !use(world, mark.cell, mark.base, operator, to) || !permitted(world, hit, pos, operator, from)
                || !valid.getAsBoolean() || pole(world, pos) != local || !ready(world, pos) || mark.lineAt(world) != far)
            return Result.BLOCKED;
        long key = local.links.keyTo(mark.base);
        return key != 0 && key == far.links.keyTo(pos) ? Result.LINKED : LinkTool.connect(world, pos, mark.base);
    }

    /** Called on the sending world. The guard must confirm an unchanged hand or live page and slot.
     * The caller receives its result on this same thread and retains the marked item on all paths. */
    public static void apply(World world, long pos, DroneStation sender, ItemStack tool, UUID operator,
                             BooleanSupplier valid, Consumer<Result> done) {
        var mark = read(tool);
        if (mark == null || mark.pad == null) {
            done.accept(Result.MISSING);
            return;
        }
        BooleanSupplier current = () -> valid.getAsBoolean() && world.isAlive() && near(world, operator, pos)
            && station(world, pos) == sender && ready(world, pos) && !sender.carrying() && !sender.landing()
            && permitted(world, pos, pos, operator, STATION);
        if (!current.getAsBoolean() || !use(world, pos, pos, operator, STATION) || !current.getAsBoolean()) {
            done.accept(Result.BLOCKED);
            return;
        }
        if (mark.here(world)) {
            long to = mark.base;
            var receiver = mark.stationAt(world);
            if (pos == to || receiver == null) {
                done.accept(pos == to ? Result.CANCELLED : Result.MISSING);
            } else if (!use(world, mark.cell, to, operator, STATION) || mark.stationAt(world) != receiver
                    || !current.getAsBoolean()) {
                done.accept(Result.BLOCKED);
            } else {
                long key = sender.links.keyTo(to);
                var result = key != 0 && key == receiver.links.keyTo(pos)
                    ? Result.LINKED : LinkTool.connect(world, pos, to);
                if (result == Result.LINKED) select(world, pos, sender, sender.links.keyTo(to));
                done.accept(result);
            }
            return;
        }
        var remote = Universe.get().getWorld(mark.world);
        if (remote == null || !mark.here(remote)) {
            done.accept(Result.MISSING);
            return;
        }
        String source = world.getName();
        var existing = peer(sender, mark.name, mark.base);
        long key = existing != null ? existing.key() : ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        // A provisional return address cannot receive a published parcel without its matching sender.
        // No inventory, reference to a station or live actor crosses the world boundary.
        CompletableFuture.supplyAsync(() -> {
            var receiver = mark.stationAt(remote);
            if (receiver == null) return Result.MISSING;
            if (!remoteUse(remote, mark.cell, mark.base, operator)
                    || mark.stationAt(remote) != receiver) return Result.BLOCKED;
            var back = peer(receiver, source, pos);
            if (back != null) return existing != null && back.key() == key ? Result.LINKED : Result.OCCUPIED;
            if (existing != null || receiver.indexOf(key) >= 0) return Result.MISSING;
            receiver.remotes.add(new DroneExchange.Peer(source, pos, key, 0));
            if (!receiver.carrying() && !receiver.landing()) receiver.route(mark.base);
            changed(remote, mark.base);
            return Result.LINKED;
        }, remote).whenCompleteAsync((status, failure) -> {
            if (failure != null || status != Result.LINKED) {
                done.accept(failure == null ? status : Result.MISSING);
                return;
            }
            if (!mark.here(remote) || !current.getAsBoolean() || peer(sender, mark.name, mark.base) != existing
                    || existing == null && sender.indexOf(key) >= 0) {
                if (existing == null && remote.isAlive()) remote.execute(() -> {
                    var receiver = station(remote, mark.base);
                    if (receiver == null) return;
                    var back = peer(receiver, source, pos);
                    if (back != null && back.key() == key) DroneExchange.remove(remote, mark.base, receiver, back, false);
                });
                done.accept(Result.BLOCKED);
                return;
            }
            if (existing == null) sender.remotes.add(new DroneExchange.Peer(mark.name, mark.base, key, 0));
            select(world, pos, sender, key);
            done.accept(Result.LINKED);
        }, world);
    }

    @Nullable private static DroneExchange.Peer peer(DroneStation pad, String name, long pos) {
        for (var peer : pad.remotes) if (peer.position() == pos && name.equals(peer.world())) return peer;
        return null;
    }

    private static void select(World world, long pos, DroneStation sender, long key) {
        sender.next = sender.indexOf(key);
        sender.route(pos);
        changed(world, pos);
    }
}
