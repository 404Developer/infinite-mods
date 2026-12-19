package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** Use always adjusts a placed instrument. Only copying a frequency writes to a held item. */
public final class InstrumentUse extends BlockInteraction {
    public static final BuilderCodec<InstrumentUse> CODEC = BuilderCodec
        .builder(InstrumentUse.class, InstrumentUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Adjust a dial, select a sample or tune a row of displays.").build();

    static boolean crouching(CommandBuffer<EntityStore> entities, Ref<EntityStore> player) {
        var motion = entities.getComponent(player, MovementStatesComponent.getComponentType());
        return motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
    }

    private static boolean withinReach(CommandBuffer<EntityStore> entities, Ref<EntityStore> player, Vector3i at) {
        var transform = entities.getComponent(player, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 144;
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        var player = entity == null ? null : entities.getComponent(entity, PlayerRef.getComponentType());
        if (player == null || !withinReach(entities, entity, at)) {
            return false;
        }
        String id = block(world, at.x, at.y, at.z);
        boolean crouch = crouching(entities, entity);
        if ((BOARD.equals(id) || TUBE.equals(id) || SIGN.equals(id)) && !ItemStack.isEmpty(held) && LINK.equals(held.getItemId())) {
            return DisplayPairing.select(world, player, at, crouch);
        }
        if (PLACARD.equals(id) || STAND.equals(id) || OUTFIT.equals(id)) {
            var bar = entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
            if (bar == null) return false;
            short slot = bar.getActiveSlot();
            var items = bar.getInventory();
            if (slot < 0 || slot >= items.getCapacity()) return false;
            var stack = items.getItemStack(slot);
            if (ItemStack.isEmpty(stack) ? !ItemStack.isEmpty(held)
                : !stack.equals(held) || context.getHeldItemContainer() != items || context.getHeldItemSlot() != slot) return false;
            String result;
            if (STAND.equals(id)) result = RemoteStand.use(world, entity, at, crouch);
            else if (OUTFIT.equals(id)) result = OutfitStand.use(world, at, crouch, items, slot);
            else {
                var action = ItemPlacard.use(world, at, crouch, items, slot);
                result = action == null ? null : action.label;
            }
            if (result == null) return false;
            if (context.getHeldItemContainer() == items && context.getHeldItemSlot() == slot) context.setHeldItem(items.getItemStack(slot));
            player.sendMessage(Message.raw(result));
            return true;
        }
        if (SIGN.equals(id) && (ItemStack.isEmpty(held) || !Parcel.TAG.equals(held.getItemId()))) {
            return BlockScreen.open(SIGN, entity, entities.getStore(), world, at);
        }
        if (LINK.equals(id) && !crouch) {
            return BlockScreen.open(LINK, entity, entities.getStore(), world, at);
        }
        if (!ItemStack.isEmpty(held) && RemoteControl.ITEM.equals(held.getItemId()) && WIRELESS.equals(id)) {
            var link = Instrument.at(world, at.x, at.y, at.z);
            if (link == null || !RemoteControl.tune(context, player, link.frequency())) {
                return false;
            }
        } else {
            String result = adjust(world, at.x, at.y, at.z, crouch, held, false);
            if (result == null) {
                return false;
            }
            if (isBell(id) && !crouch) {
                return true;
            }
            player.sendMessage(Message.raw(result));
        }
        click(world, at.x, at.y, at.z);
        return true;
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        if (player == null || !withinReach(entities, entity, at)) {
            return false;
        }
        String result = adjust(world, at.x, at.y, at.z, crouching(entities, entity), null, true);
        if (result == null) {
            return false;
        }
        click(world, at.x, at.y, at.z);
        player.sendMessage(Message.raw(result));
        return true;
    }

    @Nullable
    public static String adjust(World world, int x, int y, int z, boolean crouch, @Nullable ItemStack held, boolean wrench) {
        Instrument s = Instrument.at(world, x, y, z);
        if (s == null) {
            return null;
        }
        String id = block(world, x, y, z);
        switch (id) {
            case SIGN -> {
                if (wrench || ItemStack.isEmpty(held) || !Parcel.TAG.equals(held.getItemId())) return null;
                var stamp = WorkshopSign.stamp(Parcel.destination(held));
                if (stamp == null) return null;
                s.sign = stamp;
            }
            case WIRELESS -> {
                if (!wrench && !ItemStack.isEmpty(held)) {
                    var frequency = s.frequency().sample(held.getItemId(), crouch);
                    if (!Instruments.tune(world, x, y, z, frequency)) return null;
                    return setting(id, s);
                } else if (crouch || wrench) {
                    if (s.pair == null) s.channel = Instrument.tune(s.channel, wrench);
                    s.pair = null;
                } else {
                    s.receiving = !s.receiving;
                }
                s.output = 0;
                s.pendingTaps = 0;
                s.sampleBy = 0;
            }
            case OBSERVER -> {
                if (crouch || wrench) {
                    s.mode = s.mode.next(true);
                } else {
                    var rule = RoutingTools.card(held) ? HandlingFilter.read(held) : null;
                    if (rule != null && !rule.ready()) return "Finish setting the filter card first";
                    s.rule = rule;
                    s.filter = rule != null || ItemStack.isEmpty(held) ? "" : held.getItemId();
                    s.mode = Instrument.Mode.AUTO;
                }
                s.holdUntil = 0;
                s.output = 0;
            }
            case LINK -> {
                if (s.mode == Instrument.Mode.PLUGIN && !wrench) s.clearPublication();
                if (wrench) {
                    s.count = s.elapsed = s.throughput = 0;
                    s.rate = null;
                } else if (crouch) {
                    s.tuned = true;
                    if (s.destination != null) s.destination = null;
                    else s.channel = Instrument.tune(s.channel, false);
                } else {
                    s.mode = s.mode.next(false);
                    if (s.mode == Instrument.Mode.PLUGIN) s.clearPublication();
                }
            }
            case BELL, VEIL -> {
                if (wrench || crouch) {
                    var tones = Instrument.Tone.values();
                    s.tone = tones[Math.floorMod(s.tone.ordinal() + (crouch ? -1 : 1), tones.length)];
                } else if (world.getTick() >= s.holdUntil) {
                    ring(world, new Station(BlockPos.pack(x, y, z), id, front(world, x, y, z), s));
                    return setting(id, s);
                } else {
                    return null;
                }
            }
            case BOARD, TUBE -> {
                if (BOARD.equals(id) && !wrench && !ItemStack.isEmpty(held) && "Kinetic_Paper".equals(held.getItemId())) {
                    var cells = collect(world, x, y, z, id, s.channel, true);
                    if (cells == null || cells.isEmpty()) return "Sign too large to change together";
                    boolean next = !s.twoLines;
                    for (Station at : cells) {
                        at.device().twoLines = next;
                        at.save(world);
                    }
                    return next ? "Two lines · Four characters across per board" : "Large lettering";
                }
                var ink = DisplayInk.swatch(held);
                boolean crystal = BOARD.equals(id) && !ItemStack.isEmpty(held) && "Ingredient_Crystal_Yellow".equals(held.getItemId());
                if (!wrench && (ink != null || crystal)) {
                    var cells = collect(world, x, y, z, id, s.channel, false);
                    if (cells == null || cells.isEmpty()) return "Row too wide to colour";
                    boolean lower = crouch && s.twoLines;
                    boolean glow = lower ? !s.lowerGlow : !s.glowing;
                    for (Station at : cells) {
                        if (lower) {
                            if (crystal) at.device().lowerGlow = glow;
                            else {
                                at.device().lowerInk = ink;
                                if (ink.isEmpty()) at.device().lowerGlow = false;
                            }
                        } else if (crystal) at.device().glowing = glow;
                        else {
                            at.device().ink = ink;
                            if (ink.isEmpty()) at.device().glowing = false;
                        }
                        at.save(world);
                    }
                    if (crystal) return glow ? "Glowing letters" : "Ordinary letters";
                    return ink.isEmpty() ? "Restored the original colour" : "Row colour · " + ink.replace('_', ' ');
                }
                if (!wrench && !crouch) {
                    if (!ItemStack.isEmpty(held) && WorkshopKit.CLIPBOARD.equals(held.getItemId())) {
                        var notes = ClipboardBook.lines(held, false).stream().filter(note -> !note.done())
                            .map(ClipboardBook.Line::text).toList();
                        if (notes.isEmpty()) return "Write an unchecked note on the clipboard first";
                        return write(world, x, y, z, id, s.channel, notes);
                    }
                    if (!ItemStack.isEmpty(held) && Parcel.TAG.equals(held.getItemId())) {
                        String address = Parcel.destination(held);
                        if (address.isEmpty()) return "Name the address tag first";
                        return write(world, x, y, z, id, s.channel, List.of(address));
                    }
                    if (ItemStack.isEmpty(held) && (!s.caption.isEmpty() || s.twoLines && !s.lowerCaption.isEmpty())) {
                        return write(world, x, y, z, id, s.channel, List.of(""));
                    }
                }
                int channel = Instrument.tune(s.channel, crouch || wrench);
                if (!tuneRow(world, x, y, z, id, s.channel, channel, BOARD.equals(id) && !wrench)) {
                    return "Sign too large to tune together · Wrench to tune a single row";
                }
                return setting(id, s);
            }
            case LAMP -> {
                if (wrench && !crouch) {
                    s.latched = !s.latched;
                    s.selectLamp = s.latched;
                    BlockEntities.markChanged(world, x, y, z);
                    return s.latched ? "Lamp selected" : "Lamp off";
                }
                if (wrench) {
                    var colours = Instrument.Colour.values();
                    s.colour = colours[(s.colour.ordinal() + 1) % colours.length];
                } else if (crouch) {
                    s.channel = Instrument.tune(s.channel, false);
                } else {
                    s.limit = (s.limit + 1) % Instrument.LIMITS.length;
                }
                s.high = false;
                s.latched = false;
                s.selectLamp = false;
            }
            case CLOCK, SURPRISE -> s.alarm = Math.floorMod(s.alarm + (crouch || wrench ? -1 : 1), 24);
            default -> { return null; }
        }
        BlockEntities.markChanged(world, x, y, z);
        return setting(id, s);
    }

    /** Unchecked notes fill matching rows downward, without retuning live sources. */
    private static String write(World world, int x, int y, int z, String id, int channel, List<String> notes) {
        var first = collect(world, x, y, z, id, channel, false);
        if (first == null || first.isEmpty()) return "Row too wide to write";
        int count = 0;
        for (int i = 0; count < notes.size(); i++) {
            var cells = i == 0 ? first : collect(world, x, y - i, z, id, channel, false);
            if (cells == null || cells.size() != first.size() || cells.getFirst().front() != first.getFirst().front()
                || cells.getFirst().pos() != BlockPos.offset(first.getFirst().pos(), 0, -i, 0)) break;
            String text = DisplayText.clean(notes.get(count).replace('|', ' '));
            if (text.isEmpty() && !notes.get(count).isEmpty()) break;
            boolean pair = cells.getFirst().device().twoLines && count + 1 < notes.size();
            String bottom = pair ? DisplayText.clean(notes.get(count + 1).replace('|', ' ')) : "";
            if (pair && bottom.isEmpty() && !notes.get(count + 1).isEmpty()) break;
            for (Station at : cells) {
                at.device().caption = text;
                at.device().lowerCaption = bottom;
                at.save(world);
            }
            count += pair ? 2 : 1;
        }
        if (count == 0) return "Use letters, numbers or punctuation on the sign";
        if (notes.getFirst().isEmpty()) return "Cleared row · Listening on channel " + channel;
        return "Written " + count + " of " + notes.size() + " rows · Empty hand clears one row";
    }

    /** Change only a loaded rectangle. Check its shape before changing any channel. */
    private static boolean tuneRow(World world, int x, int y, int z, String id, int old, int channel, boolean sign) {
        var cells = collect(world, x, y, z, id, old, sign);
        if (cells == null || cells.isEmpty()) return false;
        for (Station at : cells) {
            at.device().channel = channel;
            at.save(world);
        }
        return true;
    }

    @Nullable
    private static List<Station> collect(World world, int x, int y, int z, String id, int old, boolean sign) {
        Direction face = front(world, x, y, z);
        Direction right = Direction.of(face.dz, 0, -face.dx);
        long here = BlockPos.pack(x, y, z);
        long left = here;
        for (int distance = 0; ; distance++) {
            long next = BlockPos.offset(left, right.opposite());
            if (cell(world, next, id, old, face) == null) {
                break;
            }
            if (distance >= 63) {
                return null;
            }
            left = next;
        }
        var cells = new ArrayList<Station>();
        for (long pos = left; ; pos = BlockPos.offset(pos, right)) {
            Station at = cell(world, pos, id, old, face);
            if (at == null) {
                break;
            }
            if (cells.size() >= 64) {
                return null;
            }
            cells.add(at);
        }
        int width = cells.size();
        if (sign) {
            for (Direction side : new Direction[]{Direction.UP, Direction.DOWN}) {
                long start = left;
                while (true) {
                    start = BlockPos.offset(start, side);
                    if (cell(world, BlockPos.offset(start, right.opposite()), id, old, face) != null) {
                        break;
                    }
                    var row = new ArrayList<Station>(width);
                    long pos = start;
                    while (row.size() < width) {
                        Station at = cell(world, pos, id, old, face);
                        if (at == null) {
                            break;
                        }
                        row.add(at);
                        pos = BlockPos.offset(pos, right);
                    }
                    if (row.size() != width || cell(world, pos, id, old, face) != null) {
                        break;
                    }
                    if (cells.size() + width > 1024) {
                        return null;
                    }
                    cells.addAll(row);
                }
            }
        }
        return cells;
    }

    @Nullable
    private static Station cell(World world, long pos, String id, int channel, Direction face) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var s = Instrument.at(world, x, y, z);
        return s != null && s.channel == channel && id.equals(block(world, x, y, z)) && face == front(world, x, y, z)
            ? new Station(pos, id, face, s) : null;
    }

    static void click(World world, int x, int y, int z) {
        sound(world, x, y, z, "SFX_Kinetic_Shift");
    }

    static void sound(World world, int x, int y, int z, String event) {
        int index = SoundEvent.getAssetMap().getIndexOrDefault(event, -1);
        if (index >= 0) {
            SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
    }
}
